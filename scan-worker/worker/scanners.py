"""The scanners, how to run them, and how to clean their reports.

Each scanner runs as its own process group, so a stop or a time limit kills
it and everything it started. Its report is SARIF, the format the control
plane already imports.
"""

import json
import os
import signal
import subprocess  # noqa: S404 - the commands are fixed lists, never a shell
import threading
import time
from collections.abc import Callable
from dataclasses import dataclass
from pathlib import Path

# The largest report we send for one scanner (the control plane takes 10 MB).
MAX_REPORT_CHARS = 10 * 1024 * 1024

# Opengrep names a rule after the folder it was read from (/opt/rules).
RULE_PREFIX = "opt.rules."


@dataclass(frozen=True)
class Scanner:
    """``command`` builds the command line from the source folder and the report path."""

    name: str
    command: Callable[[Path, Path], list[str]]
    # Exit codes that mean "ran fine" (some scanners use 1 for "found something").
    ok_codes: tuple[int, ...] = (0, 1)


def opengrep(source: Path, report: Path) -> list[str]:
    # The rules are GitLab's MIT-licensed rules, copied into the image.
    return [
        "opengrep",
        "scan",
        "--config",
        os.environ.get("RULES_DIR", "/opt/rules"),
        "--sarif",
        "--output",
        str(report),
        "--quiet",
        "--timeout",
        "30",
        "--max-target-bytes",
        "1000000",
        "--jobs",
        "2",
        str(source),
    ]


def trivy(source: Path, report: Path) -> list[str]:
    # No internet: the vulnerability database is in the image. Secrets found
    # are shown masked in the report, never in full.
    return [
        "trivy",
        "fs",
        "--cache-dir",
        os.environ.get("TRIVY_CACHE_DIR", "/opt/trivy-cache"),
        "--cache-backend",
        "memory",
        "--skip-db-update",
        "--skip-java-db-update",
        "--skip-check-update",
        "--offline-scan",
        "--scanners",
        "vuln,misconfig,secret",
        "--format",
        "sarif",
        "--output",
        str(report),
        "--quiet",
        str(source),
    ]


SCANNERS = (
    # 2: some files or rules could not be read, but the report is there.
    Scanner("opengrep", opengrep, ok_codes=(0, 1, 2)),
    Scanner("trivy", trivy, ok_codes=(0,)),
)


class Stopped(Exception):
    """The job was cancelled or ran out of time; ``reason`` says which."""

    def __init__(self, reason: str) -> None:
        super().__init__(reason)
        self.reason = reason


def run(command: list[str], deadline: float, stop: threading.Event, cwd: Path) -> int:
    """Runs one scanner; returns its exit code. Raises Stopped on stop or deadline."""
    process = subprocess.Popen(  # noqa: S603 - fixed command list, no shell
        command,
        cwd=cwd,
        stdin=subprocess.DEVNULL,
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
        start_new_session=True,
    )
    try:
        while True:
            try:
                return process.wait(timeout=0.5)
            except subprocess.TimeoutExpired:
                pass
            if stop.is_set():
                raise Stopped("cancelled")
            if time.monotonic() >= deadline:
                raise Stopped("timed_out")
    finally:
        if process.poll() is None:
            kill(process)


def kill(process: subprocess.Popen) -> None:
    """Kills the scanner and every process it started."""
    try:
        os.killpg(process.pid, signal.SIGKILL)
    except (ProcessLookupError, PermissionError):
        process.kill()
    process.wait()


def clean_report(text: str, source: Path) -> str | None:
    """The SARIF report with paths relative to the source folder, or None if unusable.

    The control plane matches these paths with the files of the zip, to show
    the code around each finding.
    """
    try:
        report = json.loads(text)
    except ValueError:
        return None
    if not isinstance(report, dict) or not isinstance(report.get("runs"), list):
        return None
    prefixes = [f"file://{source.as_posix()}/", f"{source.as_posix()}/", "file://", "./"]
    for run_ in report["runs"]:
        # Rule ids get the rules folder as prefix ("opt.rules.python.eval..."): drop it.
        for rule in ((run_.get("tool") or {}).get("driver") or {}).get("rules") or []:
            if isinstance(rule.get("id"), str):
                rule["id"] = rule["id"].removeprefix(RULE_PREFIX)
        for result in run_.get("results") or []:
            if isinstance(result.get("ruleId"), str):
                result["ruleId"] = result["ruleId"].removeprefix(RULE_PREFIX)
            for location in result.get("locations") or []:
                artifact = (location.get("physicalLocation") or {}).get("artifactLocation") or {}
                uri = artifact.get("uri")
                if isinstance(uri, str):
                    artifact["uri"] = relative(uri, prefixes)
                    artifact.pop("uriBaseId", None)
    cleaned = json.dumps(report, separators=(",", ":"))
    return cleaned if len(cleaned) <= MAX_REPORT_CHARS else None


def relative(uri: str, prefixes: list[str]) -> str:
    for prefix in prefixes:
        if uri.startswith(prefix):
            uri = uri[len(prefix) :]
    return uri.lstrip("/")
