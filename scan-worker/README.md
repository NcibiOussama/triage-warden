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
| Our own rules, in `rules/` | MIT | risks the GitLab rules miss: the OWASP Top 10 for LLM Applications (Python, JavaScript, TypeScript) |
| Trivy 0.77.0 and its vulnerability database | Apache-2.0 | vulnerable dependencies, risky configuration, secrets (masked) |

Semgrep's own rules are not used: their licence forbids offering them as a
hosted service. The database and the rules are as fresh as the image:
rebuild it to update them.

## Our own rules

Each rule file in `rules/<language>/` has a code file with the same name.
Lines after `# ruleid: <id>` must be found; lines after `# ok: <id>` must
not. The image build runs `opengrep test` on them and stops if one fails.
Every rule carries a `cwe` and an `owasp` tag such as `LLM01:2025-Prompt
Injection`: the control plane groups findings by those tags. The code files
hold planted flaws, so the project's own Semgrep scan skips `rules/`.

| Rule | Item | Finds |
|---|---|---|
| `llm01-user-input-in-system-prompt` | LLM01 | request text in the system prompt (taint) |
| `llm03-remote-model-code`, `llm03-unsafe-model-file` | LLM03 | `trust_remote_code=True` without a pinned revision; `torch.load` without `weights_only=True` |
| `llm05-model-output-executed` | LLM05 | model output reaching eval, a shell, SQL text or HTML (taint) |
| `llm06-agent-with-dangerous-tools` | LLM06 | agents with shell, Python or "dangerous" tools |
| `llm07-secret-in-system-prompt` | LLM07 | a password, key or token written in the system prompt |
| `llm10-no-output-limit` | LLM10 | model calls with no answer length limit |

LLM02, LLM04, LLM08 and LLM09 have no rule: they depend on data and design
more than on a line of code, so the agent's checklist covers them.

## Test it

The worker itself uses the Python standard library only. Run the tests in a
Linux container:

```bash
docker run --rm -v "$PWD:/w:ro" -w /w -e PYTHONDONTWRITEBYTECODE=1 python:3.12-slim sh -c "
  pip install --quiet --require-hashes -r requirements-dev.txt &&
  pytest -p no:cacheprovider && ruff check --no-cache . && ruff format --check --no-cache ."
```
