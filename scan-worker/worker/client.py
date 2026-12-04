"""Talks to the control plane, the only service the worker can reach."""

import http.client
import json
from dataclasses import dataclass
from urllib.parse import urlsplit

# The control plane takes zips of 50 MB at most.
MAX_INPUT_BYTES = 51 * 1024 * 1024
TIMEOUT = 30


@dataclass(frozen=True)
class Job:
    job_id: str
    token: str
    max_seconds: int


class ControlPlaneError(Exception):
    """An answer we did not expect. ``status`` is the HTTP status, or 0 without one."""

    def __init__(self, status: int, detail: str) -> None:
        super().__init__(f"{status}: {detail}")
        self.status = status


class ControlPlane:
    def __init__(self, base_url: str, worker_key: str) -> None:
        # http.client speaks HTTP only: no "file://" or other scheme can sneak in.
        parts = urlsplit(base_url)
        if parts.scheme not in ("http", "https") or not parts.hostname:
            raise ValueError("CONTROL_PLANE_URL must be an http:// or https:// address")
        self.scheme = parts.scheme
        self.host = parts.hostname
        self.port = parts.port
        self.prefix = parts.path.rstrip("/")
        self.worker_key = worker_key

    def claim(self) -> Job | None:
        status, body = self._call("POST", "/internal/scan-jobs/claim", self.worker_key, b"")
        if status == 204:
            return None
        answer = json.loads(body)
        return Job(str(answer["jobId"]), str(answer["token"]), int(answer["maxSeconds"]))

    def input(self, job: Job) -> bytes:
        return self._call("GET", f"/internal/scan-jobs/{job.job_id}/input", job.token, None)[1]

    def heartbeat(self, job: Job) -> bool:
        """True: go on. False: stop (cancelled, timed out or the job is gone)."""
        try:
            path = f"/internal/scan-jobs/{job.job_id}/heartbeat"
            _, body = self._call("POST", path, job.token, b"")
        except ControlPlaneError as error:
            # 401 or 409: the job is no longer ours. Anything else: try again later.
            return error.status not in (401, 404, 409)
        return bool(json.loads(body).get("keepGoing"))

    def result(self, job: Job, reports: list[dict]) -> None:
        body = json.dumps({"reports": reports}).encode()
        self._call("POST", f"/internal/scan-jobs/{job.job_id}/result", job.token, body)

    def failed(self, job: Job, reason: str) -> None:
        body = json.dumps({"reason": reason}).encode()
        self._call("POST", f"/internal/scan-jobs/{job.job_id}/failed", job.token, body)

    def _call(self, method: str, path: str, token: str, body: bytes | None) -> tuple[int, bytes]:
        connection_type = (
            http.client.HTTPSConnection if self.scheme == "https" else http.client.HTTPConnection
        )
        connection = connection_type(self.host, self.port, timeout=TIMEOUT)
        headers = {"Authorization": f"Bearer {token}"}
        if body is not None:
            headers["Content-Type"] = "application/json"
        try:
            connection.request(method, self.prefix + path, body=body, headers=headers)
            response = connection.getresponse()
            data = response.read(MAX_INPUT_BYTES + 1)
        except (OSError, http.client.HTTPException) as error:
            raise ControlPlaneError(0, str(error)) from error
        finally:
            connection.close()
        if len(data) > MAX_INPUT_BYTES:
            raise ControlPlaneError(response.status, "answer too large")
        if response.status >= 400:
            raise ControlPlaneError(response.status, response.reason)
        return response.status, data
