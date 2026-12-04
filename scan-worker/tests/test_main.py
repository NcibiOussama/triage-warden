import json
import sys
import zipfile
from io import BytesIO
from pathlib import Path

from worker import main, scanners
from worker.client import Job

JOB = Job("job-1", "token-1", 60)

SARIF = json.dumps(
    {
        "runs": [
            {
                "tool": {"driver": {"name": "fake"}},
                "results": [
                    {
                        "locations": [
                            {"physicalLocation": {"artifactLocation": {"uri": "./src/App.java"}}}
                        ]
                    }
                ],
            }
        ]
    }
)


def code_zip(entries: dict[str, str]) -> bytes:
    buffer = BytesIO()
    with zipfile.ZipFile(buffer, "w") as zf:
        for name, content in entries.items():
            zf.writestr(name, content)
    return buffer.getvalue()


class FakeControlPlane:
    def __init__(self, zip_bytes: bytes, keep_going: bool = True) -> None:
        self.zip_bytes = zip_bytes
        self.keep_going = keep_going
        self.results: list[list[dict]] = []
        self.failures: list[str] = []
        self.heartbeats = 0

    def input(self, job):
        return self.zip_bytes

    def heartbeat(self, job):
        self.heartbeats += 1
        return self.keep_going

    def result(self, job, reports):
        self.results.append(reports)

    def failed(self, job, reason):
        self.failures.append(reason)


def writes_report(text: str, exit_code: int = 0) -> scanners.Scanner:
    script = (
        "import sys, pathlib; pathlib.Path(sys.argv[1]).write_text(sys.argv[2]); "
        f"raise SystemExit({exit_code})"
    )
    return scanners.Scanner(
        "fake",
        lambda source, report: [sys.executable, "-c", script, str(report), text],
    )


def sleeps(seconds: float) -> scanners.Scanner:
    return scanners.Scanner(
        "slow", lambda source, report: [sys.executable, "-c", f"import time; time.sleep({seconds})"]
    )


def test_sends_the_cleaned_reports(tmp_path: Path):
    client = FakeControlPlane(code_zip({"src/App.java": "class App {}"}))

    outcome = main.scan(client, JOB, tmp_path, tools=[writes_report(SARIF)])

    assert outcome == "done"
    [reports] = client.results
    assert reports[0]["tool"] == "fake"
    assert '"uri":"src/App.java"' in reports[0]["sarif"]


def test_a_refused_archive_is_reported(tmp_path: Path):
    client = FakeControlPlane(code_zip({"../evil": "x"}))

    outcome = main.scan(client, JOB, tmp_path, tools=[writes_report(SARIF)])

    assert outcome == "archive_invalid"
    assert client.failures == ["archive_invalid"]
    assert client.results == []


def test_keeps_the_reports_of_the_scanners_that_worked(tmp_path: Path):
    client = FakeControlPlane(code_zip({"a.py": "x = 1"}))
    broken = scanners.Scanner("broken", lambda s, r: [sys.executable, "-c", "raise SystemExit(5)"])

    outcome = main.scan(client, JOB, tmp_path, tools=[broken, writes_report(SARIF)])

    assert outcome == "done"
    assert [r["tool"] for r in client.results[0]] == ["fake"]


def test_fails_when_no_scanner_worked(tmp_path: Path):
    client = FakeControlPlane(code_zip({"a.py": "x = 1"}))

    outcome = main.scan(client, JOB, tmp_path, tools=[writes_report("not sarif")])

    assert outcome == "scanner_failed"
    assert client.failures == ["scanner_failed"]


def test_stops_when_the_control_plane_says_so(tmp_path: Path):
    client = FakeControlPlane(code_zip({"a.py": "x = 1"}), keep_going=False)

    outcome = main.scan(client, JOB, tmp_path, tools=[sleeps(30)], heartbeat_seconds=0.2)

    assert outcome == "cancelled"
    assert client.results == []
    # A cancelled job is already ended on the control plane: nothing to report.
    assert client.failures == []


def test_reports_a_scan_that_runs_out_of_time(tmp_path: Path):
    client = FakeControlPlane(code_zip({"a.py": "x = 1"}))

    outcome = main.scan(client, Job("job-1", "token-1", 1), tmp_path, tools=[sleeps(30)])

    assert outcome == "timed_out"
    assert client.failures == ["timed_out"]


def test_empties_the_work_folder(tmp_path: Path):
    (tmp_path / "left").mkdir()
    (tmp_path / "left" / "file").write_text("x")
    (tmp_path / "other").write_text("x")

    main.empty(tmp_path)

    assert list(tmp_path.iterdir()) == []
