"""The scan worker: claims one job, scans the code, sends the results, exits.

It runs one job per life on purpose: Docker starts it again with an empty
/work folder, so nothing a client's code left behind reaches the next client.
It holds no database access, no LLM key and no key of any organisation:
only the worker key, which can do nothing but claim a job.
"""

import logging
import os
import shutil
import sys
import threading
import time
from collections.abc import Sequence
from pathlib import Path

from worker import archive, scanners
from worker.client import ControlPlane, ControlPlaneError, Job

LOG = logging.getLogger("scan-worker")
HEARTBEAT_SECONDS = 10


def scan(
    client: ControlPlane,
    job: Job,
    work: Path,
    tools: Sequence[scanners.Scanner] = scanners.SCANNERS,
    heartbeat_seconds: float = HEARTBEAT_SECONDS,
) -> str:
    """Runs one job to its end; returns how it ended (for the log)."""
    deadline = time.monotonic() + job.max_seconds
    stop = threading.Event()
    beating = threading.Thread(
        target=keep_alive, args=(client, job, stop, heartbeat_seconds), daemon=True
    )
    beating.start()
    try:
        return run_job(client, job, work, tools, deadline, stop)
    except scanners.Stopped as stopped:
        if stopped.reason == "timed_out":
            report_failure(client, job, "timed_out")
        return stopped.reason
    except (OSError, ValueError) as error:
        LOG.exception("the scan failed")
        report_failure(client, job, "scanner_failed")
        return f"failed: {error}"
    finally:
        stop.set()
        beating.join(timeout=5)


def run_job(
    client: ControlPlane,
    job: Job,
    work: Path,
    tools: Sequence[scanners.Scanner],
    deadline: float,
    stop: threading.Event,
) -> str:
    zip_path = work / "code.zip"
    source = work / "source"
    reports_dir = work / "reports"
    source.mkdir()
    reports_dir.mkdir()
    zip_path.write_bytes(client.input(job))
    try:
        unpacked = archive.unpack(zip_path, source)
    except archive.ArchiveError as refused:
        LOG.info("archive refused: %s", refused)
        report_failure(client, job, refused.code)
        return refused.code
    zip_path.unlink()
    LOG.info("unpacked %d files (%d skipped)", unpacked.files, unpacked.skipped)

    reports = []
    for tool in tools:
        if stop.is_set():
            raise scanners.Stopped("cancelled")
        output = reports_dir / f"{tool.name}.sarif"
        code = scanners.run(tool.command(source, output), deadline, stop, cwd=source)
        if code not in tool.ok_codes or not output.is_file():
            LOG.warning("%s ended with code %d", tool.name, code)
            continue
        text = output.read_text(encoding="utf-8", errors="replace")
        cleaned = scanners.clean_report(text, source)
        if cleaned is None:
            LOG.warning("%s gave a report we cannot use", tool.name)
            continue
        reports.append({"tool": tool.name, "sarif": cleaned})
    if not reports:
        report_failure(client, job, "scanner_failed")
        return "scanner_failed"
    if stop.is_set():
        raise scanners.Stopped("cancelled")
    client.result(job, reports)
    return "done"


def keep_alive(client: ControlPlane, job: Job, stop: threading.Event, every: float) -> None:
    """Tells the control plane we are alive; sets ``stop`` when it says to stop."""
    while not stop.wait(every):
        try:
            if not client.heartbeat(job):
                LOG.info("the control plane stopped the job")
                stop.set()
        except (ControlPlaneError, ValueError):
            LOG.warning("heartbeat failed; trying again")


def report_failure(client: ControlPlane, job: Job, reason: str) -> None:
    try:
        client.failed(job, reason)
    except ControlPlaneError as error:
        LOG.warning("could not report the failure: %s", error)


def empty(folder: Path) -> None:
    for child in folder.iterdir():
        if child.is_dir() and not child.is_symlink():
            shutil.rmtree(child, ignore_errors=True)
        else:
            child.unlink(missing_ok=True)


def main() -> int:
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
    key = os.environ.get("SCAN_WORKER_KEY", "")
    if not key:
        LOG.error("SCAN_WORKER_KEY is not set: scanning is off")
        # Wait instead of exiting: Docker would start us again at once.
        while True:
            time.sleep(3600)
    client = ControlPlane(os.environ.get("CONTROL_PLANE_URL", "http://control-plane:8080"), key)
    work = Path(os.environ.get("WORK_DIR", "/work"))
    poll = float(os.environ.get("POLL_SECONDS", "3"))
    while True:
        try:
            job = client.claim()
        except (ControlPlaneError, ValueError, KeyError) as error:
            LOG.warning("cannot claim a job: %s", error)
            time.sleep(poll * 5)
            continue
        if job is None:
            time.sleep(poll)
            continue
        LOG.info("job %s claimed", job.job_id)
        empty(work)
        try:
            outcome = scan(client, job, work)
        except ControlPlaneError as error:
            outcome = f"control plane error {error}"
        LOG.info("job %s ended: %s", job.job_id, outcome)
        empty(work)
        # One job per life: Docker starts a clean worker for the next one.
        return 0


if __name__ == "__main__":
    sys.exit(main())
