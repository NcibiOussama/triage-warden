import json
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import pytest

from worker.client import ControlPlane, ControlPlaneError, Job


class FakeHandler(BaseHTTPRequestHandler):
    answers: dict[str, tuple[int, bytes]] = {}
    seen: list[tuple[str, str, str | None]] = []

    def _answer(self) -> None:
        length = int(self.headers.get("Content-Length") or 0)
        if length:
            self.rfile.read(length)
        self.seen.append((self.command, self.path, self.headers.get("Authorization")))
        status, body = self.answers.get(self.path, (404, b""))
        self.send_response(status)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    do_GET = _answer
    do_POST = _answer

    def log_message(self, *args) -> None:
        pass


@pytest.fixture
def server():
    FakeHandler.answers = {}
    FakeHandler.seen = []
    httpd = ThreadingHTTPServer(("127.0.0.1", 0), FakeHandler)
    thread = threading.Thread(target=httpd.serve_forever, daemon=True)
    thread.start()
    yield f"http://127.0.0.1:{httpd.server_address[1]}"
    httpd.shutdown()


def test_claims_a_job_with_the_worker_key(server):
    claim = {"jobId": "j1", "token": "t1", "maxSeconds": 600}
    FakeHandler.answers["/internal/scan-jobs/claim"] = (200, json.dumps(claim).encode())

    job = ControlPlane(server, "worker-key").claim()

    assert job == Job("j1", "t1", 600)
    assert FakeHandler.seen == [("POST", "/internal/scan-jobs/claim", "Bearer worker-key")]


def test_no_job_is_none(server):
    FakeHandler.answers["/internal/scan-jobs/claim"] = (204, b"")

    assert ControlPlane(server, "k").claim() is None


def test_uses_the_job_token_for_the_job(server):
    FakeHandler.answers["/internal/scan-jobs/j1/input"] = (200, b"PK\x03\x04zip")

    data = ControlPlane(server, "k").input(Job("j1", "t1", 60))

    assert data == b"PK\x03\x04zip"
    assert FakeHandler.seen[0][2] == "Bearer t1"


def test_a_job_that_is_no_longer_ours_stops_the_heartbeat(server):
    FakeHandler.answers["/internal/scan-jobs/j1/heartbeat"] = (409, b"")

    assert ControlPlane(server, "k").heartbeat(Job("j1", "t1", 60)) is False


def test_a_refusal_is_an_error_with_its_status(server):
    FakeHandler.answers["/internal/scan-jobs/claim"] = (401, b"")

    with pytest.raises(ControlPlaneError) as refused:
        ControlPlane(server, "wrong").claim()

    assert refused.value.status == 401


@pytest.mark.parametrize("url", ["file:///etc/passwd", "ftp://host", "control-plane:8080"])
def test_refuses_an_address_that_is_not_http(url):
    with pytest.raises(ValueError):
        ControlPlane(url, "k")
