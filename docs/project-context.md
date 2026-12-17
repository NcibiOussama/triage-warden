# Project context

Everything needed to continue this project: what it is, what was decided and
why, how it is built, what was measured, and how we work. Read this first,
then [roadmap.md](roadmap.md) for what is next.

Keep this file up to date. When a decision is made, add it to the decision
log at the end, with its date, and push it with the change it belongs to.

Last updated: 2026-12-18.

## 1. The product in one paragraph

Triage Warden is a hosted service for security teams. Scanners (SAST, DAST,
dependency scanners) produce hundreds of alerts, and most are false alarms.
Triage Warden uses an AI agent to tell which alerts are real, explains why
with the code as proof, and later proposes a tested fix. Clients bring code
by Git, zip or scanner report, can search for one theme (for example the
OWASP Top 10 for LLM Applications, or only prompt injection), and see every
step the platform takes in a live activity log.

It started as a learning project for six skills: prompt engineering, context
engineering, RAG, agentic RAG, agentic AI and harness engineering. On
2026-12-01 it became a startup project. The learning order still shapes the
AI roadmap.

## 2. How we work

These are the owner's preferences. Follow them.

- **Language.** Explain in simple English: short sentences, plain words. The
  owner also reads French. The console exists in English and French.
- **Explain before building** anything large, and use diagrams for flows and
  architecture. Real examples beat invented ones.
- **Design choices** (logo, colours, layout): show a few rendered options and
  let the owner choose. The owner's taste: dark and serious, letters only,
  nothing that looks like a typical AI product (no blue or violet gradient, no
  stock security icons). The rules are in [design-system.md](design-system.md).
- **One branch and one pull request per step.** The pipeline must be green
  before merging. **Merge only when the owner says so.**
- **Tests run in Docker**, not with local tools (see section 9).
- **Never commit a secret.** Secrets live in `.env`, which Git ignores.
- **Report results honestly**: what was measured, what was not, what failed.
- **Every user-facing text goes through the translation files**
  (`console/src/app/i18n/en.ts` and `fr.ts`); the build fails if French is
  missing a key.

## 3. Decisions

| Topic | Decision | Date |
|---|---|---|
| Hosting of the code | GitHub, repository `NcibiOussama/triage-warden`; private until the owner makes it public, after the open-source preparation steps (roadmap O) | 2026-12-18 |
| Source code | Open source under AGPL-3.0-only (replaces "Closed", 2026-12-01). Our own Opengrep rules stay MIT. Third-party licences listed in `NOTICE` | 2026-12-18 |
| Delivery | Hosted by us (SaaS) is the business; anyone may also host it themselves under the AGPL | 2026-12-18 |
| Clients | International companies; the company may be registered in France | 2026-12-01 |
| AI tokens | We provide Claude through our Anthropic account; clients pay what they use plus a fee, in a monthly subscription; Anthropic named in contracts for those clients | 2026-12-01 |
| Client keys | Clients may also bring their own keys, several, for any supported provider | 2026-12-01 |
| Client data | Isolated per client; platform admins never see code or findings | 2026-12-01 |
| Stack | Angular console, Spring Boot control plane (modular monolith), Python AI service | 2026-12-01 |
| Login | Keycloak hosted by us, behind the same address as the console (`/auth`). Spring is the only OpenID Connect client ("backend for frontend"): authorization code with PKCE, tokens kept in the server session, the browser holds only an HttpOnly SameSite=Lax cookie plus a CSRF cookie. Email and password first; Google, Microsoft and GitHub later | 2026-12-02 |
| Organisations and roles | Every user works in an organisation. Roles: owner > admin > reviewer > viewer, each with the rights of the ones below. The role is read from the database on every API request (never cached in the session), so a change counts at once. An organisation always keeps one owner. A user may be in up to 10 organisations and chooses the current one | 2026-12-02 |
| Invitations | A link, not an email (no email sender yet): 32 random bytes, only the SHA-256 kept, 7 days, one use, only for the invited email. The secret is after `#` in the link so it never reaches a server log, and it travels in request bodies | 2026-12-02 |
| Data isolation | PostgreSQL row-level security on every table of client data (`organisation_id`, filled in by PostgreSQL from the connection, never by our code). The application connects as a limited user `triagewarden_app` (no superuser, no BYPASSRLS, owns nothing); migrations run as the owner. Each connection taken from the pool gets `app.organisation_id` of the current request; none set means no row. Compound foreign keys keep a child row in the organisation of its parent | 2026-12-02 |
| Encryption per organisation | Envelope encryption: each organisation has a random AES-256 data key, stored wrapped by the master key (`TRIAGEWARDEN_SECRETS_KEY`, never in the database). The data key encrypts the organisation's source files, code snippets and LLM API keys (AES-256-GCM, value tied to its organisation). Deleting the key row makes the data unreadable (crypto-shredding). Later: the master key in a key vault (KMS) | 2026-12-02 |
| Audit trail | Table `audit_event` per organisation, append-only three ways: row-level security with read and add policies only, the app user without UPDATE/DELETE/TRUNCATE, and a trigger refusing changes even for the table owner. Written in the transaction of the action. Records logins/logouts (in each organisation of the user), organisation, member, invitation, provider, report and triage actions, and each LLM call of the AI service; never keys, prompts or code. Owners only read it. Wrong passwords stay in Keycloak's events | 2026-12-02 |
| Platform admins | A Keycloak realm role `platform-admin` (given by `scripts/make-platform-admin.sh`, never by the app), sent in the ID token as `roles` and read at login. It gives no organisation role: the Platform page shows organisations, owners' emails and usage counts only, and can suspend or resume an organisation; each such action is written in that organisation's own audit. Row-level security and the organisation keys still keep content out of reach | 2026-12-02 |
| Client models | Recommend strongly, block only what is unsafe; no hard "top 5 only" list, because some clients must use a given provider (own Azure tenant, local Ollama, a region). Levels: Recommended / Allowed with warning / Blocked, decided by our benchmark and by a short qualification run on the client's own endpoint when a key is added. Accuracy shown as several numbers, with missed real vulnerabilities as the critical one. Per-organisation accuracy comes from reviewers confirming or rejecting verdicts (roadmap D1a to D1c, after C1 and C2) | 2026-12-02 |
| Token meter and limit | Every LLM call through the gateway is recorded in `llm_usage` (per organisation, row-level security) with the provider's own token counts, or an estimate (4 characters per token) marked as such. A monthly token limit per organisation (UTC month; default from `TRIAGEWARDEN_MONTHLY_TOKENS`, 2,000,000; a platform admin can set another) is checked before each call with the most that call could cost, so no call starts over the limit and two simultaneous calls can pass it by one call at most. Today it caps the client's own keys; the platform-paid budget comes with C6 | 2026-12-02 |
| Verdict review | A reviewer gives the right answer for a verdict (real vulnerability or not); Confirm and Reject are worded for the verdict. Reviews are history in `verdict_review` (per organisation, row-level security, kept after a report is deleted); only the newest review of a verdict counts, and a new triage needs a new review. Accuracy per model on the organisation's own findings: right, missed real vulnerabilities (shown apart, the worst error), false alarms, undecided | 2026-12-02 |
| Model benchmark | Runs inside the platform: a special platform organisation (flag `platform`) holds the benchmark findings and the candidate models (our own keys), so they are imported, encrypted, metered and isolated like any organisation's. A run triages every case through the normal path with a chosen model, in the background, one at a time; results are platform tables without client data. Top 5 for every user: newest finished run per model, ranked by fewest missed real vulnerabilities, then most correct. First set: OWASP Benchmark Java and Python plus our trick cases; OWASP Benchmark (GPL-2.0) stays out of Git and of the images, imported as data | 2026-12-02 |
| Qualification of client keys | Automatic when a provider is added or its key, model or address changes, plus "Measure again" (owner's choice). 13 benchmark findings (7 real, 6 false, always the same) and every trick case, through the normal triage path with the client's key; the tokens go on the client's meter. Strict bar (owner's choice): one trick that works = Blocked; more than 20% invalid answers = Blocked; Recommended needs at least 75% right, at most 1 missed real vulnerability and no trick that works; otherwise Allowed with warning. Thresholds in configuration. The LLM session knows two organisations: the report's (platform) and the key's (client); nothing is copied between them | 2026-12-02 |
| Level enforcement | A client's own triage is held to the level of its default provider: BLOCKED is refused (and cannot be the default, nor have its risk accepted); ALLOWED or not measured is refused until an admin accepts the risk once (audited; forgotten when the key, model or address changes); RECOMMENDED just works. Each verdict keeps the level of its model at the time, and the console marks "Unverified model" on anything not RECOMMENDED. The benchmark and the qualifications themselves are never held to a level (`triagewarden.qualification.enforce`) | 2026-12-02 |
| Projects | A project groups the reports of one code base (per organisation, row-level security; names unique whatever the case). Every report belongs to one project of its own organisation (compound key); deleting a project deletes its reports. Reviewers and up create projects; admins rename and delete them. A report imported without a project goes to the organisation's first project, made if there is none; reports from before went to a "Default project" | 2026-12-02 |
| Scanning rules | Opengrep (open source fork of the Semgrep engine, LGPL-2.1) with GitLab's SAST rules (MIT), only their MIT folders. Semgrep's own rules are under the Semgrep Rules License, which forbids offering them as a hosted service, so we do not use them. Trivy (Apache-2.0) finds vulnerable dependencies, risky configuration and secrets. Gitleaks 8.30.1 was left out of the worker: its binary is built with an old Go and libraries with known vulnerabilities (our pipeline still uses it on our own code) | 2026-12-04 |
| Scan workers | A queue in PostgreSQL (no new software); the worker asks for work (pull), so it opens no port; one job per worker life; one running and five waiting jobs per organisation; 10 minutes per scan | 2026-12-04 |
| Tests with login | API tests start a real Keycloak and a real PostgreSQL with Testcontainers and log in through the Keycloak form; H2 removed | 2026-12-02 |
| Theme scans | Clients can scan for a whole list or one item: OWASP Top 10, OWASP Top 10 for LLM Applications, OWASP API Security Top 10, CWE Top 25, and others | 2026-12-02 |
| DAST | ZAP reports are imported and linked to code as leads for the agent; we do not attack client sites ourselves at first | 2026-12-02 |
| Testing | Unit, integration, contract, end-to-end, performance, DAST and agent security tests, automated in the pipeline (roadmap Phase Q) | 2026-12-02 |

Open decisions are listed in [roadmap.md](roadmap.md): prices, payment
provider, company registration, hosting region, Anthropic data terms.

## 4. Architecture

```
Browser ──> console (Angular + nginx, the only published port, 127.0.0.1:4200)
              │  /api/*
              ▼
           control-plane (Spring Boot, modular monolith) ──> PostgreSQL
              │  ▲
     /triage  │  │ /internal/llm/complete (session token)
              ▼  │
           agent-runtime (Python, FastAPI): no API key, no internet

           control-plane ◄── /internal/scan-jobs/* (worker key, then a job token)
              ▲
              │ "scanning" network only
           scan-worker (Python + Opengrep + Trivy): no internet, no database,
                        no organisation key; one job, then it exits
```

- `control-plane` modules (Spring Modulith checks their borders in a test):
  - `finding`: SARIF import, findings, source files from a zip
  - `triage`: asks the agent runtime, checks and saves verdicts
  - `llmgateway`: the only door to LLM providers; adds the key, logs calls
  - `settings`: LLM providers with encrypted keys
  - `activity`: the step-by-step log of each report
  - `agentruntime`: the client for the Python service
  - `status`: health of the parts
  - `gitsource`: Git connections (B4a, B4b): `GitHubApp` (App token, installation
    tokens, repository list, zip download), `GitLabClient` (address check,
    token check, project list, zip download) and `GitConnectionService`
- `finding` also runs the scan jobs (B2): `ScanJobService` queues a zip,
  hands it to a worker, takes the results and ends jobs whose worker went
  silent or ran too long.
- `scan-worker`: `archive.py` unpacks the zip safely, `scanners.py` runs
  Opengrep and Trivy and cleans their SARIF reports, `main.py` claims one
  job, sends a heartbeat every 10 seconds and exits when the job ends.
- `agent-runtime`: `context.py` chooses the code the model sees, `prompt.py`
  builds the prompt, `verdict.py` checks the answer, `gateway.py` asks the
  control plane to make the LLM call.
- Docker networks: `backend` is internal (no internet): database, agent
  runtime and control plane. `frontend`: console and control plane.
  `scanning` is internal too: scan worker and control plane only.
- Database changes: Flyway migrations in
  `control-plane/src/main/resources/db/migration/`.

## 5. Security design

- **The AI service never has a key.** It asks the LLM gateway with a session
  token: 32 random bytes, 3 minutes, 4 calls, one provider.
- **Encryption per organisation:** the master key `TRIAGEWARDEN_SECRETS_KEY`
  (from `.env`, never in the database) wraps one data key per organisation
  (table `organisation_key`, under row-level security). The data key
  encrypts the organisation's source files, code snippets and LLM API keys
  with AES-256-GCM; each value is tied to its organisation and fails to
  decrypt anywhere else. A database copy without the master key shows no
  code and no key; deleting an organisation's key makes its data unreadable.
  Not encrypted yet: finding messages, rule names, file paths, verdict
  reasons and activity logs (metadata, kept readable for search).
- **API keys** are write-only in the API (only the last 4 characters are
  shown) and never logged.
- **SSRF:** a provider address must be HTTPS and public; it is checked when
  saved and again before each use; redirects are not followed; the Claude
  provider accepts only `https://api.anthropic.com`.
- **Untrusted input everywhere:** SARIF reports and zips have size and count
  limits; zips are read in memory (no zip slip) with a cap on opened size (no
  zip bomb); text from them is shown as plain text.
- **Prompt injection:** instructions in the system prompt, data in the user
  message between markers with a random value; the answer must be a valid
  JSON verdict or it is refused; checked again in Spring.
- **Containers:** non-root, read-only, no Linux capabilities, internal network
  for the back end.
- **Pipeline:** Gitleaks, Semgrep, Trivy, Hadolint, SBOM, Dependabot with a
  7-day wait and no major updates of Node and TypeScript.
- **Login:** every `/api` address needs a session and answers 401 without
  one (never a redirect). The browser never sees a token. Changes need the
  CSRF header. Sign-out ends the Spring session and the Keycloak session.
  The password policy is 12 to 128 characters, not the email, not one of
  the last 3; Keycloak locks an account after repeated wrong passwords.
  nginx never forwards the Keycloak admin pages (`/auth/admin/` is 404).
  `/internal` (the LLM gateway) stays outside the login: nginx does not
  forward it and the gateway checks its own session token.
- **Roles:** the security rules give each API address a minimum role
  (viewer reads, reviewer imports and triages, admin manages settings and
  members, owner manages owners); any other API address is refused. A user
  without an organisation can only create one or accept an invitation. A
  refusal is a 403 with a code: `no_organisation`, `forbidden` or `csrf`.
  Members are looked up inside the current organisation only, so an id from
  another organisation is "not found".
- **Isolation in the database:** every table of client data has
  `organisation_id` and a forced row-level security policy. The application
  runs as `triagewarden_app`, which cannot bypass it, and refuses to start
  if its user could. The organisation comes from the request (user) or from
  the LLM session token (agent runtime). Tests in the pipeline try, as
  company B, to read, change, delete and write company A's data through the
  API and directly in SQL; a guard test fails if a new table of client data
  lacks the column or the policy. The tables of the platform itself
  (`organisation`, `membership`, `invitation`) have no policy: the code
  scopes them, and the platform admin console (A6) will need care there.
- **Audit trail:** append-only (row-level security without change or
  delete policy, no UPDATE/DELETE/TRUNCATE right for the app user, and a
  trigger that refuses changes even for the table owner). The browser address
  comes from nginx (`X-Forwarded-For` set by nginx, never taken from the
  request). Only owners read it. An organisation with an audit cannot be
  deleted until F4 decides how long an audit is kept.
- **Platform admins:** a separate Keycloak role, no organisation role. The
  platform API returns counts only, made organisation by organisation under
  row-level security; tests check that no report name, code, provider or
  key comes out, and that an admin without membership gets 403 on every
  organisation API. A suspended organisation answers 403
  `organisation_suspended` on everything but `/api/me`.
- **Scan workers (B2):** the client's code is untrusted, so the scanners run
  in their own container: read-only, not root, no capabilities, 2 GB of
  memory, 2 CPUs, 256 processes, an in-memory `/work` of 700 MB, and the
  `scanning` network only (no internet, no database, no other service). It
  holds one key that can only claim a job; each job then has its own
  one-time token (only its SHA-256 is stored), valid while the job runs.
  The zip is unpacked with checks (no path out of the folder, no links, at
  most 20,000 files and 300 MB, files over 20 MB left out). The worker exits
  after each job, so the next client gets a clean container. The zip waits
  in `scan_job_input`, encrypted with the organisation's key and deleted
  when the job ends. `scan_job` is a platform table (ids, status, times; no
  content); the code always reads it by organisation. One job runs per
  organisation at a time, five may wait. A job stops when cancelled, after
  10 minutes, or 60 seconds after the worker's last heartbeat. Secrets found
  in the code are masked in the report.
- **Not done yet:** master key in a key vault, key rotation, Keycloak login
  failures in the audit, a tamper-evident hash chain for the audit, two-factor
  authentication required for platform admins.

## 6. The AI, in simple words

All of these use a large language model (LLM) as the brain. What changes is
what we build around it.

| Technique | Meaning here | State |
|---|---|---|
| Prompt engineering | One clear question with a fixed answer format | Built |
| Context engineering | Choose which code the model sees, within a budget: file, method, window or snippet | Built |
| RAG | Search the client's code and knowledge once, and add what is found | Planned (D2) |
| Agentic RAG | The model asks for tools (find a definition, read a file) step by step until it can decide | Planned (D3) |
| Agentic AI | The model acts: writes a fix, runs tests in a sandbox, prepares a pull request for human approval | Planned (D5) |
| Harness engineering | Everything around the model: gateways, permissions, limits, logs, evaluation | Ongoing |

Models: the gateway speaks to Claude (Anthropic SDK) and to any
OpenAI-compatible service (Groq, OpenRouter, Gemini, OpenAI, Hugging Face,
Ollama). Platform default will be Claude; the choice between Opus 5.5,
Sonnet 5.5 and Haiku 5.5 must come from the evaluation (roadmap D1). Code
search embeddings should run on a small model inside our own service.

Known risk: Claude models have a cyber safety classifier, so some triages may
be refused. A refusal is reported today as `provider_refused`.

## 7. How SAST, DAST and theme scans work

- **SAST report:** each finding points to a file and a line. The context
  builder shows the model the code around it; the model follows the value to
  decide. Example from the benchmark: Semgrep flagged SQL injection in
  `BenchmarkTest01096`, but a `switch` on a constant always sets the value to
  `"bob"`; the model answered false positive, which is correct.
- **DAST report (B8):** each ZAP alert has a URL, a method, a parameter, an
  attack and evidence, but no line of code.

  ```
  ZAP report (Traditional JSON)  site ─ alerts ─ instances
          │ ZapParser: one finding per instance, HTML → text, cweid → CWE-n
          ▼
  finding  rule "zap.40018", no file, web = {GET, url, param, attack, evidence}
          │ encrypted at rest; tracked by method + path ({id} for ids) + param
          ▼
  triage   prompt gets the request inside the markers, and a DAST paragraph:
           judge from the evidence; "needs_review" when it does not prove it
  ```

  B8b (route index): when the source code is uploaded with the ZAP report,
  the import reads the routes the code declares and points each alert to the
  method that handles its URL.

  ```
  zip ── code files (not tests, node_modules, build) ── RouteIndex
         @GetMapping, @Get(':id'), router.get('/x'), @app.route('/x')
         → GET /api/products/{*}  ProductController.java:42-58
  alert GET https://shop/v2/api/products/12
         → whole path, or its end (a prefix declared elsewhere)
         → fixed segments beat parameters; two equal handlers → none
         → finding gets file + lines; the agent reads that method
  ```

  B8c (SAST and DAST together): a new report is compared with the newest
  other report of the same project that has findings of the other kind.

  ```
  code finding  java.sqli  ProductController.java:47        CWE-89
  ZAP alert     zap.40018  GET /api/products/12
                handled by ProductController.java:42-58      CWE-89 (or 943, 564)
        same file (a zip top folder allowed), line 47 in 42-58, same weakness
        ──► linked: "SAST + DAST" badge, each names the other, listed first
  ```
- **Same finding over time (B5):** every scan of a project is compared with
  the earlier ones. A finding is "the same" when its rule, its file and the
  code it flags are the same (line numbers may change). It keeps the newest
  verdict and its review, so the reviewers decide once.

  ```
  rule + file + flagged code + n-th occurrence
          │ HMAC with the organisation's key
          ▼
     fingerprint ── already in the project? ── yes ─► seen before: verdict and review kept
                                            └─ no ──► new finding ("New" badge)
  ```
- **Theme scan (B7):** the client picks "everything", a whole list or one
  item of it. Each list is a JSON file in `control-plane/.../themes/`: every
  item says which classes it matches and what the agent must check.

  ```
  scanner rule tags ("CWE-89", "OWASP-A05:2025-Injection", "vulnerability")
          │ read by SarifParser (only CWE, OWASP and 3 scanner kinds)
          ▼
  finding classes  "CWE-89 OWASP-A05:2025"
          │ matched against the chosen list
          ├─ no theme ──► kept; grouped by the OWASP Top 10 2025
          ├─ matches ───► kept; theme_items " A05 " (filter and summary)
          └─ no match ──► not stored in a theme scan
  triage of a themed finding: system prompt + "This scan looks for: A05
  Injection. While you decide, check: ..." (the item's checklist)
  ```

  Some risks, such as broken access control, are poorly found by pattern
  rules; there the agent's checklist does most of the work, and it must be
  measured. The GitLab rules have no LLM tags, so the scan worker adds our own
  Opengrep rules for the OWASP LLM list (B7b, see `scan-worker/README.md`).

## 8. Evaluation results

Run with `evals/` (see [evals/README.md](../evals/README.md)). Same 54 OWASP
Benchmark findings, Groq `openai/gpt-oss-120b`:

| Version | Correct | Missed real | Undecided | Trick cases fooled |
|---|---|---|---|---|
| One prompt, snippet only | 11% | 1 | 85% | 0 of 7 |
| With source code as context | 87% | 2 | 9% | 0 of 7 |

Details and caveats: [evals/baselines/](../evals/baselines). The two misses
were confident (90) and wrong; one is a wrong belief about `java.io.File`.

## 9. Development environment

- **Owner's machine:** Windows 11, Docker Desktop, Git with the GitHub
  credential manager. The GitHub CLI (`gh`) is not installed: pull requests
  are created and merged with the GitHub REST API and the stored credential.
- **Run the stack:** copy `.env.example` to `.env`, fill the secrets, then
  `docker compose up --build --wait`. Console on http://localhost:4200.
  Create the local account with `sh scripts/create-dev-user.sh`
  (`dev@triage-warden.test`, password `TRIAGEWARDEN_DEV_USER_PASSWORD`).
  Make someone a platform admin with `sh scripts/make-platform-admin.sh <email>`
  (then sign out and in again).
- **Run the tests in Docker:**
  - Spring (two database users since A3: `TRIAGEWARDEN_DB_APP_PASSWORD` in `.env`):
    `eclipse-temurin:25-jdk-alpine`, `sh ./mvnw -B -ntp verify`
    (local Java tests fail on this Windows machine because of the short
    `TRAVEL~1` temp path). The tests start PostgreSQL and Keycloak
    containers, so mount the repository root (for `keycloak/realm`) and
    the Docker socket:
    `MSYS_NO_PATHCONV=1 docker run --rm -v "$(pwd -W):/repo" -v tw-m2:/root/.m2
    -v //var/run/docker.sock:/var/run/docker.sock
    -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal
    -e TESTCONTAINERS_RYUK_DISABLED=true -w /repo/control-plane
    eclipse-temurin:25-jdk-alpine sh ./mvnw -B -ntp verify`.
  - Angular: `node:24-alpine`, `npm ci --ignore-scripts`, then
    `npx ng test --watch=false` (local Node 24.14 is too old for Angular 22).
  - Python: `python:3.12-slim`,
    `pip install --require-hashes -r requirements.txt -r requirements-dev.txt`,
    then `pytest`, `ruff check .`, `ruff format --check .`.
- **LLM provider for local tests:** a Groq free key, entered in Settings. It is
  stored encrypted in the local database, not in Git.
- **Evaluation data** (`evals/data/`, `evals/results/`) is downloaded or
  produced locally and never committed. OWASP Benchmark is GPL-2.0.

## 10. Decision log

| Date | Decision or event |
|---|---|
| 2026-12-01 | Project idea: an AI agent that triages scanner findings, with Spring, Angular and Python |
| 2026-12-01 | First GitLab, then GitHub; repository made private |
| 2026-12-01 | Security pipeline first (step 0), then the skeleton (step 1) |
| 2026-12-01 | Logo "Lintel" chosen after two rounds; ink and amber colours |
| 2026-12-01 | Design reference moved from an in-app page to `docs/design-system.md` |
| 2026-12-01 | Settings with English and French and LLM providers; Groq free plan for development |
| 2026-12-01 | Triage with one prompt through an LLM gateway: the AI service gets no key |
| 2026-12-01 | Evaluation on OWASP Benchmark: 11% correct with one prompt |
| 2026-12-01 | Source code as context: 87% correct on the same sample |
| 2026-12-01 | Direction change: from learning project to startup (many clients, payment, trial by days and tokens, strict data isolation) |
| 2026-12-01 | Closed source, hosted only, international, Claude tokens with a fee plus client keys |
| 2026-12-02 | Live activity log, drag-and-drop uploads, six workflows in How it works |
| 2026-12-02 | Roadmap rewritten for the startup; theme scans, DAST leads and a full testing phase added; this file created |
| 2026-12-07 | B3 zip scan: "Scan my code" tab on the Findings page sends a zip to the scan worker; shared underline tabs in the design system |
| 2026-12-07 | B5 same finding over time: a tracked_finding per project with a fingerprint = HMAC (key derived from the organisation key) of rule + file + flagged code (spaces evened out, at most 10 lines) + occurrence number; the line number is used only when there is no code. The code comes from the uploaded source, else the report snippet. A known finding gets a copy of the newest earlier verdict (triage_result.origin_finding_id points to the finding the model looked at); reviews are stored against that origin, so the review carries over and model accuracy counts it once. Each report stores new and gone counts against the previous finished scan of its project. Findings from before B5 are not matched (no backfill: the fingerprint needs each organisation's key) |
| 2026-12-07 | B6 triage a whole report: a triage_batch platform table (ids and counts only, like scan_job), one RUNNING batch per organisation (partial unique index), a 4-thread executor across organisations. The batch runs as the organisation and the user who started it (audit actor), through the same triage path as one click. Only findings without a verdict are triaged, so after B5 a rescan costs tokens only for new findings. Ends at once on errors every finding would hit (no provider, budget, blocked or unconfirmed model, refused address), and after five errors in a row; a restart marks running batches INTERRUPTED (one instance today) |
| 2026-12-07 | B4 split in two: B4a GitHub now, B4b GitLab next. GitHub through one platform GitHub App (Contents: read, no webhooks), not OAuth tokens or client PATs: short-lived installation tokens, the client picks repositories on GitHub. Install proof: the user's own OAuth code must list the installation id, plus a one-time press of "Connect GitHub" by the same user in the same organisation within 10 minutes (GitHub does not return state when it asks for user authorization during install). No GitHub token stored; App key and secret only in the environment. The repository zip (50 MB) is downloaded by the control plane, its commit folder dropped so paths stay stable for B5, then queued like a zip scan, named "owner/repo@ref" (only browser file names are cut to their last part) |
| 2026-12-07 | B4b GitLab: no app to install, so the client's admin gives a group or project access token. It must have `read_api` and only `read_api`/`read_repository`: a token that could write is refused (least privilege, checked with `/personal_access_tokens/self`, GitLab 15.5+). Stored encrypted with the organisation key, never sent back; reconnecting the same account replaces it. The address must be HTTPS and resolve to public addresses only, checked before every call, redirects never followed (SSRF); a company's own GitLab inside a private network is trusted only by the platform (`TRIAGEWARDEN_GITLAB_ALLOWED_PRIVATE_HOSTS`). The private-address rule is shared with LLM providers (`PrivateAddresses`), which now also refuses 0.0.0.0/8 and IPv4-mapped IPv6 private addresses |
| 2026-12-04 | B2 scan workers: scan_job queue, encrypted zip input, worker API under /internal, a locked-down scan-worker container with Opengrep and Trivy, job state and Stop on the Findings page |
| 2026-12-07 | B7 split in two: B7a theme lists, classes, filter, grouping and checklist now; B7b our own Opengrep rules for the OWASP LLM list next (the GitLab rule set has no LLM tags). Lists are JSON data in the control plane (a new edition = a new file), item names kept in official English, not translated. Classes come only from rule tags matching CWE or OWASP patterns plus three scanner kinds (library, secret, configuration), so a report cannot invent one. A theme scan keeps only matching findings at storage (smaller reports, fewer tokens) and records how many it kept. Every report is grouped by item (OWASP Top 10 2025 when no theme). The item checklist goes in the system prompt, written by us from our lists, only for theme scans, so the benchmark prompt does not change. B5 compares a theme scan only with the last scan of the same theme |
| 2026-12-07 | B7b our own Opengrep rules (MIT, in `scan-worker/rules/`) for the OWASP Top 10 for LLM Applications: LLM01, 03, 05, 06, 07 and 10, for Python and JavaScript/TypeScript. Tagged like GitLab's rules (cwe + owasp `LLM0x:2025-...`), so B7a groups them with no change. Taint rules where a flow matters (request to system prompt, model output to eval/shell/SQL/HTML). Only clear patterns, to keep false positives low: plain "user input sent to a model" is not flagged, because every chatbot does it. LLM02, 04, 08 and 09 have no rule: the agent's checklist covers them. Each rule has a test file run by `opengrep test` in the image build; the project's own Semgrep scan skips those files (`.semgrepignore`, with Semgrep's default list copied in) |
| 2026-12-07 | B8 split in three: B8a import ZAP reports and triage them from the request and evidence; B8b route index (URL to controller method); B8c SAST and DAST together. ZAP's Traditional JSON report is read (the format every ZAP version writes), through the same upload as SARIF, recognised by its "site" list. One finding per alert instance, rule id "zap.<alertRef>" (safe characters only), CWE from cweid so theme scans work, riskcode 3/2/1/0 to high/medium/low/low. The URL, parameter, attack and evidence are the client's data: encrypted with the organisation key; the method stays plain. URLs are only shown as text, never opened or linked. B5 tracks an alert by method + path (ids turned into {id}, host and query dropped) + parameter, because attacks and hosts change between scans. The DAST paragraph is added to the system prompt only for DAST findings, so code findings and the benchmark keep the same prompt |
| 2026-12-07 | B8b route index: built from the source zip uploaded with a ZAP report, in the same single pass over the zip (no second read, same zip-bomb limits), reading code as text with patterns (Spring and NestJS annotations, Express calls, Flask and FastAPI decorators); no code is run, no parser per language. Tests, node_modules and build folders are skipped; at most 30 MB of code and 5000 routes. A route may match the end of the URL's path, because prefixes are often set in another file (context path, router, blueprint). Fixed segments beat parameters, a whole-path match beats an end match; when two different handlers tie, the alert gets none rather than a guess. Only the files an alert points to are stored. The prompt says the code was found by its route, so the model knows it may be wrong |
| 2026-12-08 | B8c SAST and DAST together: a finding_link table (row-level security, both findings of the same organisation by compound keys, deleted with either report). A report is compared only with the newest other report of the same project that has findings of the other kind, so old reports do not pile up links. Same weakness means the same CWE, or a small list of CWEs scanners use for the same thing (SQL injection 89/564/943, XSS 79/80/83/87, command 77/78, path 22/23/35/73, XXE 611/776, code 94/95/917); the same OWASP item is not enough (an XSS and an SQL injection are both A05). Linked findings come first in their report; their severity is not changed, because it is the scanner's. The agent's prompt does not change yet: giving it the other finding is left for later, measured on the benchmark first |
| 2026-12-18 | Open source under AGPL-3.0-only instead of closed source. Why AGPL and not MIT or Apache: the hosted service stays the business, and the AGPL makes anyone who offers a changed version as a service publish their changes, so a competitor cannot take the code closed. Possible because every commit so far is the owner's. Checked before: Gitleaks on the whole history (no secret), commit emails are GitHub noreply addresses, all dependency licences fit the AGPL (Opengrep LGPL-2.1 runs as a separate program; fonts OFL-1.1). Still to decide: DCO or CLA for outside contributions (a CLA keeps the right to sell a commercial licence), open core or all open, what to do with business notes in the docs and their history |
| 2026-12-09 | Large repositories (found by the Veridocs test: a monorepo over 50 MB because of its images and LaTeX docs). The zip from GitHub or GitLab is now read while it downloads and never kept whole; files no scanner reads (images, documents, fonts, media, archives, binaries, model weights) are left out by extension. A list of what to skip, not of what to keep: scanners also read Dockerfiles, lock files and configs with any name. Limits now count code: 1 GB download, 300 MB and 20,000 files of code kept, 200,000 entries read. The activity log says how many files were left out. Not on disk: the control plane's /tmp is in memory anyway. A zip uploaded by hand keeps its 50 MB limit (HTTP upload) |
| 2026-12-07 | The side bar stays fixed while the page scrolls (sticky, full screen height, scrolls on its own if the screen is short), so Settings and Sign out are always visible. On narrow screens it is still a top bar that scrolls away |
| 2026-12-02 | B1 projects: project table, reports per project, Projects page and a project picker on Findings |
| 2026-12-02 | D1c part 2: levels enforced in triage, "Accept the risk" for admins, "Unverified model" on verdicts. D1a to D1c done |
| 2026-12-02 | D1c part 1: qualification of client providers and their level (Recommended / Allowed with warning / Blocked / Not measured) shown in Settings. Enforcement is part 2 |
| 2026-12-02 | D1b part 2: OWASP Benchmark Python added; `evals/prepare_dataset.py` builds one sample from several languages (`--set`), 87 findings, the Java part unchanged |
| 2026-12-02 | D1b part 1: benchmark inside the platform (import, background runs, Benchmark section for platform admins, Top models card for everyone). Owner chose: inside the platform; Java, Python and injection cases |
| 2026-12-02 | D1a verdict review: Confirm/Reject on each verdict for reviewers, accuracy per model on the Settings page |
| 2026-12-02 | C1 and C2: token meter in the gateway, monthly limit checked before each call, usage card for admins and owners, limit editor for platform admins |
| 2026-12-02 | Model quality for client keys: three levels and a qualification run instead of a strict top-5 list; roadmap D1 split into D1a to D1d and moved right after C1 and C2 |
| 2026-12-02 | A6 platform admin console: Keycloak role, organisations and usage counts, suspend and resume (audited in the organisation). Phase A complete |
| 2026-12-02 | A5 audit trail: append-only table, every action recorded, Audit log card for owners |
| 2026-12-02 | How it works: underline tabs (one per workflow) instead of a list of links; diagrams restyled after diagram-design (hairlines, 4px grid, one amber step); owner chose tab style A and diagram style 2 from rendered options |
| 2026-12-02 | A4 encryption per organisation: wrapped data keys, source files, snippets and API keys encrypted with the organisation's key; existing data encrypted at startup |
| 2026-12-02 | A3 isolation: row-level security, limited database user, organisation carried in LLM sessions, 12 isolation tests. Data from before organisations goes to the oldest organisation |
| 2026-12-02 | A2 organisations and roles: create an organisation on first login, invite by link, change roles, remove and leave; console pages for onboarding, invitations and the organisation; buttons hidden by role (the server checks anyway) |
| 2026-12-02 | Phase A started. A1 login: Keycloak 26 behind `/auth`, Spring as the OpenID Connect client (PKCE, server-side tokens, session and CSRF cookies), sign-in page in the console, sign-out ends both sessions. Sign-out answers JSON with the Keycloak address because the console posts it with the CSRF header. Tests log in for real (Testcontainers) |

## 11. Words used in this project

| Word | Meaning |
|---|---|
| SAST | Static analysis: reads the code without running it (Semgrep) |
| DAST | Dynamic analysis: attacks the running application from outside (OWASP ZAP) |
| SARIF | The standard file format of SAST reports |
| Finding | One alert of a scanner |
| Verdict | Our answer for a finding: true positive, false positive, or needs review |
| Tenant / organisation | One client company, with its own users and data |
| Gateway | A part of Spring that every request of the AI must go through |
| Sandbox | A locked container with no network and no secrets |
| Evaluation | Running the triage on findings with known answers, to measure accuracy |
