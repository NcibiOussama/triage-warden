# Scan worker

Runs the scanners on a client's code (roadmap B2). The code is untrusted, so
this container is the most locked-down part of the platform:

- no internet, no database, no other service: only the control plane, on
  the internal `scanning` network;
- no organisation key and no LLM key: one worker key that can only claim a
  job, then a one-time token for that job;
- read-only, not root, no Linux capabilities, limits on memory, CPU and
  processes, and an in-memory `/work` folder;
- one job per life: it exits when the job ends and Docker starts a clean one.

```
claim ──► download the zip ──► unpack it safely ──► Opengrep ──► Trivy ──► send the SARIF reports
             (job token)        archive.py            (heartbeat every 10 s; stop if told to)
```

## What is inside the image

Every download is pinned and checked against its SHA-256 (see `Dockerfile`):

| Tool | Licence | Finds |
|---|---|---|
| Opengrep 2.1.0 | LGPL-2.1 | weaknesses in the code |
| GitLab SAST rules 2.10.2 (MIT folders only) | MIT | the rules Opengrep uses |
| Trivy 0.77.0 and its vulnerability database | Apache-2.0 | vulnerable dependencies, risky configuration, secrets (masked) |

Semgrep's own rules are not used: their licence forbids offering them as a
hosted service. The database and the rules are as fresh as the image:
rebuild it to update them.

## Test it

The worker itself uses the Python standard library only. Run the tests in a
Linux container:

```bash
docker run --rm -v "$PWD:/w:ro" -w /w -e PYTHONDONTWRITEBYTECODE=1 python:3.12-slim sh -c "
  pip install --quiet --require-hashes -r requirements-dev.txt &&
  pytest -p no:cacheprovider && ruff check --no-cache . && ruff format --check --no-cache ."
```
