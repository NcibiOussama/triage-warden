import json
import sys
import threading
import time
from pathlib import Path

import pytest

from worker import scanners


def sarif(uri: str) -> str:
    return json.dumps(
        {
            "runs": [
                {
                    "tool": {"driver": {"name": "fake"}},
                    "results": [
                        {
                            "locations": [
                                {
                                    "physicalLocation": {
                                        "artifactLocation": {"uri": uri, "uriBaseId": "ROOT"}
                                    }
                                }
                            ]
                        }
                    ],
                }
            ]
        }
    )


@pytest.mark.parametrize(
    "uri",
    [
        "file:///work/source/src/App.java",
        "/work/source/src/App.java",
        "./src/App.java",
        "src/App.java",
    ],
)
def test_makes_paths_relative_to_the_code(uri):
    cleaned = scanners.clean_report(sarif(uri), Path("/work/source"))

    location = json.loads(cleaned)["runs"][0]["results"][0]["locations"][0]
    artifact = location["physicalLocation"]["artifactLocation"]
    assert artifact == {"uri": "src/App.java"}


def test_drops_the_rules_folder_from_rule_ids():
    report = json.loads(sarif("a.py"))
    report["runs"][0]["results"][0]["ruleId"] = "opt.rules.python.eval.rule-eval"
    report["runs"][0]["tool"]["driver"]["rules"] = [{"id": "opt.rules.python.eval.rule-eval"}]

    cleaned = json.loads(scanners.clean_report(json.dumps(report), Path("/w")))["runs"][0]

    assert cleaned["results"][0]["ruleId"] == "python.eval.rule-eval"
    assert cleaned["tool"]["driver"]["rules"][0]["id"] == "python.eval.rule-eval"


@pytest.mark.parametrize("text", ["not json", "[]", '{"version": "2.1.0"}'])
def test_refuses_a_report_that_is_not_sarif(text):
    assert scanners.clean_report(text, Path("/work/source")) is None


def test_refuses_a_report_too_large(monkeypatch):
    monkeypatch.setattr(scanners, "MAX_REPORT_CHARS", 10)
    assert scanners.clean_report(sarif("a"), Path("/w")) is None


def sleeper(seconds: float) -> list[str]:
    return [sys.executable, "-c", f"import time; time.sleep({seconds})"]


def test_runs_a_command_and_gives_its_exit_code(tmp_path):
    code = scanners.run(
        [sys.executable, "-c", "raise SystemExit(3)"],
        time.monotonic() + 10,
        threading.Event(),
        tmp_path,
    )
    assert code == 3


def test_kills_a_scanner_that_runs_past_the_deadline(tmp_path):
    started = time.monotonic()
    with pytest.raises(scanners.Stopped) as stopped:
        scanners.run(sleeper(30), time.monotonic() + 1, threading.Event(), tmp_path)
    assert stopped.value.reason == "timed_out"
    assert time.monotonic() - started < 10


def test_kills_a_scanner_when_the_job_is_stopped(tmp_path):
    stop = threading.Event()
    threading.Timer(0.5, stop.set).start()
    with pytest.raises(scanners.Stopped) as stopped:
        scanners.run(sleeper(30), time.monotonic() + 60, stop, tmp_path)
    assert stopped.value.reason == "cancelled"


def test_trivy_looks_for_secrets_too():
    command = scanners.trivy(Path("/s"), Path("/r"))
    assert command[command.index("--scanners") + 1] == "vuln,misconfig,secret"
