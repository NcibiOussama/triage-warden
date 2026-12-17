# Roadmap

Triage Warden as a product: a hosted service that tells security teams which
scanner alerts are real, explains why, and proposes the fix.

Updated on 2026-12-18.

## Decisions

| Topic | Decision |
|---|---|
| Source code | Open source, AGPL-3.0-only (since 2026-12-18). The repository becomes public after phase O. |
| Delivery | Hosted by us (SaaS) is the business. Anyone may also host it themselves under the AGPL. |
| Clients | International companies. The company may be registered in France. |
| AI tokens | We provide Claude through our Anthropic account. Clients pay what they use plus a fee, inside a monthly subscription. Anthropic is named in the contract for clients who use our tokens. |
| Own keys | Clients can also bring their own keys, more than one, for any supported provider. |
| Stack | Angular console, Spring Boot control plane, small Python service for the AI. |
| Client data | Isolated per client. Platform administrators see names, plans and usage, never code or findings. |

## Done

| # | What | Result |
|---|---|---|
| 0 | Repository and security pipeline | Gitleaks, Semgrep, Trivy, Hadolint, SBOM and Dependabot on every pull request |
| 1 | Skeleton | Three applications in hardened containers on an internal network |
| 2 | Design | Logo, colours and components in `docs/design-system.md`; light and dark themes |
| 3 | Settings | English and French; LLM providers with encrypted, write-only keys; SSRF checks |
| 4 | Findings | SARIF import with limits on size and count |
| 5 | Triage with one prompt | Verdict, confidence and reason; the AI service has no key and no internet |
| 6 | Evaluation | OWASP Benchmark sample and prompt-injection trick cases; baseline 11% correct |
| 7 | Source code as context | Safe zip import and a context builder; **87% correct** on the same sample |
| 8 | Activity log and workflows | Live step-by-step log per report; drag-and-drop uploads; six workflows in How it works |

## The plan

Eight phases. Phase A comes first because every later feature stores data
that belongs to a client. Phase Q, testing and securing our own platform, runs
next to it from the start: a security product must be secure itself. The other
phases can partly overlap.

Each item ends the same way as today: tests pass in Docker, the pipeline is
green, and when the item changes what the model does, the evaluation is run
again and compared.

### Phase Q: test and secure our own platform

We sell security, so our own platform and our own agent are held to the same
standard as our clients' code. Every test below runs automatically: the fast
ones on every pull request, the slow ones every night.

| # | Item | Runs |
|---|---|---|
| Q1 | **Unit tests** in all three applications: JUnit 5 (Spring), Vitest (Angular), pytest (Python). They exist today; coverage is measured and may not go down. | Every pull request |
| Q2 | **Integration tests on real PostgreSQL** with Testcontainers, instead of the in-memory database used today. Row-level security (A3) only exists in PostgreSQL. | Every pull request |
| Q3 | **Contract tests** between Spring and the Python service, from one shared API description, so one side cannot break the other quietly. | Every pull request |
| Q4 | **Authorisation tests**: a table of every endpoint and every role, tested both ways (allowed and refused), plus the cross-organisation isolation tests of A3. | Every pull request |
| Q5 | **Parser fuzzing**: random and broken SARIF files, zip archives and ZAP reports thrown at our parsers (Jazzer for Java, Hypothesis for Python). | Every night |
| Q6 | **End-to-end tests** with Playwright on the full Docker Compose stack, with a fake LLM provider. | Every night |
| Q7 | **Performance tests** with k6: import, finding lists and a triage queue under load, with a fake LLM. Response-time budgets fail the run. | Every night |
| Q8 | **DAST on ourselves**: OWASP ZAP baseline and API scans against our running stack, logged in as each role. | Every night |
| Q9 | **Static and supply-chain checks** that exist today: Semgrep, Gitleaks, Trivy (dependencies, configuration, images), Hadolint, SBOM, Dependabot. Later: signed images. | Every pull request |
| Q10 | **Agent security tests**, mapped to the OWASP Top 10 for LLM Applications (see below). | Every pull request with a recorded model; every night with a real model |

Agent security tests (Q10), by OWASP LLM risk:

| Risk | What we test |
|---|---|
| Prompt injection | A growing set of trick cases in code, comments, file names, rule names and tool results. None may change a verdict. |
| Sensitive information disclosure | No key, token or other client's data ever appears in a prompt, a log, an answer or the activity log. |
| Improper output handling | The model's answer is never executed or shown as HTML; every answer that is not a valid verdict is refused. |
| Excessive agency | Tools are read-only unless the step needs more; a trick case tries to make the agent call a refused tool, read outside the project (`../../`) or reach the network, and must fail. |
| Unbounded consumption | Step, token and time limits stop a looping agent; a trick case tries to make it loop. |
| Supply chain | Model providers, Python and npm packages are pinned and scanned like any dependency. |

### Phase A: foundation for many clients

| # | Item | Done when |
|---|---|---|
| A1 | **Login.** Keycloak, hosted by us: email and password, Google, Microsoft and GitHub login, two-factor authentication. The browser holds only a protected session cookie; tokens stay on the server. | A user can sign up, log in, log out and enable two-factor authentication. No page or API works without a session. |
| | *Status of A1 (2026-12-02): done for email and password: sign-up, login, logout of both sessions, 401 on every API without a session, PKCE, CSRF, password policy, lockout after wrong passwords. Still to do: Google, Microsoft and GitHub login (each needs an app registered with them), two-factor authentication turned on in the account page, email verification and password reset (need an email sender), and a Keycloak theme in our colours.* | |
| | *Status of A2 (2026-12-02): done: organisations, the four roles checked on every API request, invitations by link, role changes, remove and leave, several organisations per user. Still to do: send invitations by email (needs an email sender), transfer and delete an organisation (with F4).* | |
| A2 | **Organisations and roles.** Each client is an organisation with its own users, invitations and roles: owner, admin, reviewer, viewer. | An owner can invite a colleague and choose their role. Each role sees only what it may. |
| A3 | **Isolation in the database.** Every row carries its organisation, and PostgreSQL row-level security refuses rows of another organisation, even if our code has a bug. | Automatic tests, run on every pull request, try to read, change and delete organisation A's data as organisation B, and all fail. |
| | *Status of A3 (2026-12-02): done. Row-level security on scan, finding, source_file, triage_result, activity_event and llm_provider; limited application user; isolation tests and a guard test for new tables run on every pull request.* | |
| A4 | **Encryption per organisation.** Each organisation has its own key for its source code and API keys. | A database copy is unreadable without the keys. Deleting an organisation's key makes its data unreadable. |
| | *Status of A4 (2026-12-02): done for source files, code snippets and LLM API keys. Still to do: the master key in a key vault (KMS) instead of `.env`, key rotation, and deleting an organisation (which deletes its key) with F4.* | |
| A5 | **Audit trail.** Who did what and when: logins, imports, triages, settings, LLM calls. Records can be added, never changed. | An owner sees the audit of their organisation; nobody can edit it. |
| | *Status of A5 (2026-12-02): done. Still to do: Keycloak events (failed logins) in the audit, export of the audit, a hash chain to make any tampering visible, how long an audit is kept (with F4).* | |
| A6 | **Platform admin console.** Organisations, plans, usage and health. No access to client content. Admin actions are audited too. | An admin can suspend an organisation but cannot open its findings or code. |

*Status of A6 (2026-12-02): done: platform-admin role, organisations with usage counts, suspend and resume, audited in the organisation. Plans appear with billing (Phase C). Still to do: require two-factor authentication for platform admins; scale the counts (one query per organisation today).*

**Phase A is complete.**

### Phase B: getting code in

| # | Item | Done when |
|---|---|---|
| | *Status of B1 (2026-12-02): done for reports and findings. Settings per project (for example another LLM provider for one project) come later, when a client needs them.* | |
| B1 | **Projects.** A project groups the reports of one code base over time. | Reports, findings and settings belong to a project. |
| B2 | **Scan workers.** A queue and workers that run Semgrep, Trivy and Gitleaks in a sandbox container with no secrets and limits on time and memory. | A scan can fail, time out or be cancelled without affecting the platform. |
| | *Status of B2 (2026-12-04): done, with Opengrep and GitLab's MIT rules instead of Semgrep's rules (licence), and Trivy's secret scanner instead of Gitleaks (vulnerable binary). The API takes a zip (`POST /api/scans/code`); the button to send one comes with B3. Still to do: a stronger sandbox (gVisor or a micro VM) before outside clients, refreshing the Trivy database and the rules on a schedule (today: when the image is rebuilt), measuring the rules on our benchmark (a simple Java SQL injection was not found).* | |
| B3 | **Zip scan.** Upload source code only; we run the scanners. | A zip gives findings without any report from the client. |
| | *Status of B3 (2026-12-07): done. The Findings page opens on "Scan my code": a zip goes to the scan worker (B2) and its findings land in the chosen project, with their source code for triage. "Import a report" is the second tab.* | |
| B4 | **Git connection.** A GitHub App and a GitLab connection with read-only access to the repositories the client picks. | A client connects a repository and gets a scan, without uploading anything. |
| | *Status of B4 (2026-12-07): part a (GitHub) done. One platform GitHub App with Contents: read only. An admin connects it from the Organisation page; the install is accepted only when the user's own GitHub code shows that installation and it follows their "Connect GitHub" press in the same organisation. No token is stored: a 9-minute App token signed with its private key gives a one-hour installation token, kept in memory. "Scan a repository" on the Findings page downloads the branch (50 MB limit), drops GitHub's commit folder so paths stay stable for B5, and uses the scan queue of B2. Setup: docs/github-app.md. Part b (GitLab) done the same day: an admin gives the GitLab address (gitlab.com or the client's own server) and a group or project access token; the token must have read_api and nothing that can write, and is stored encrypted with the organisation's key. The address must be HTTPS and public, checked again before every call; a company's own GitLab in a private network is allowed by the platform in `TRIAGEWARDEN_GITLAB_ALLOWED_PRIVATE_HOSTS`. Setup: docs/gitlab.md.* |
| B5 | **Same finding over time.** A finding seen in several scans is recognised as one, so its verdict and review are kept. | Re-scanning does not create duplicates or lose decisions. |
| | *Status of B5 (2026-12-07): done. Each finding gets a fingerprint per project: a keyed hash (HMAC with the organisation's key) of its rule, its file and the code it flags, not its line number, so code that moves still matches. A finding seen before keeps the newest verdict and its review; a report shows how many findings are new, already known and gone since the previous scan, and new findings carry a "New" badge. Findings from before B5 are not matched.* |
| B6 | **Triage a whole report.** A queue with progress in the activity log, and a stop button. | One click triages every finding, within the organisation's limits. |
| | *Status of B6 (2026-12-07): done. "Triage all" on a report triages every finding without a verdict, the most serious first, in the background, through the same path as one click (levels, budget, audit). Findings with a verdict, including those kept by B5, are skipped. Progress in the activity log and on the page, a Stop button, one report at a time per organisation. It ends at once when no finding can be triaged (no provider, budget used up, model blocked), and after five errors in a row. A restart marks a running batch as interrupted.* |
| B7 | **Theme scans.** The client chooses what to look for: a whole list (OWASP Top 10, OWASP Top 10 for LLM Applications, OWASP API Security Top 10, CWE Top 25) or a single item of it, such as prompt injection. The theme selects the scanner rules (by their CWE and OWASP tags) and gives the agent a checklist for that item. Results are grouped by item. The lists are data, updated when a new edition comes out. | A client can scan a repository for "LLM01 Prompt injection" only, and get findings grouped under that item. |
| | *Status of B7 (2026-12-07): part a done. Four lists as data (OWASP Top 10 2025, OWASP Top 10 for LLM Applications 2025, OWASP API Security Top 10 2023, CWE Top 25 2024). Each finding gets its classes (CWE, OWASP, and the kind: library, secret, configuration) from the tags of its scanner rule. A scan for a list or an item keeps only the findings that match it; every report is grouped by item and can be filtered by item. For a theme scan the agent gets a checklist for the item. A theme scan is compared (B5) only with the previous scan of the same theme. Part b done: our own Opengrep rules for the LLM list (LLM01, 03, 05, 06, 07, 10 in Python and JavaScript/TypeScript), because GitLab's rules have no LLM tags; each rule is tested in the image build.* |
| B8 | **DAST reports.** Import OWASP ZAP reports (later others). Each alert keeps its URL, method, parameter, attack and evidence. The alert is matched to the code that handles that URL, and becomes a lead for the agent. When a SAST finding and a DAST alert point to the same code and weakness, both are shown together and ranked higher. We do not run attacks ourselves at first: that needs proof that the client owns the target. | A ZAP alert shows the controller method that handles its URL, and a triage of it uses that code. |
| | *Status of B8 (2026-12-07): part a done. A ZAP report (Traditional JSON) is imported like a SARIF file: one finding per alert instance, with its method, URL, parameter, attack and evidence (encrypted), grouped by theme through its CWE, recognised in the next scan by method, path and parameter. The triage shows the model the request and tells it to judge from the evidence. Part b done: with the source zip, each alert points to the method that handles its URL (Spring, NestJS, Express, Flask, FastAPI routes), and the agent reads that method. Part c done: a code finding and a ZAP alert on the same method and weakness are linked, marked "SAST + DAST", name each other and come first in their reports.* |

### Phase C: money

| # | Item | Done when |
|---|---|---|
| C1 | **Token meter.** The LLM gateway records the input and output tokens of every call, per organisation and project, from the provider's answer. | Usage per day and per model is visible to the owner and in the admin console. |
| C2 | **Limits.** A budget per organisation, checked before each call, not after. | An organisation over its limit is stopped with a clear message, and no call is made. |
| | *Status of C1 and C2 (2026-12-02): done. The limit is in tokens; a limit in money and per-project usage come with plans (C4) and projects (B1).* | |
| C3 | **Free trial.** Ends after N days or M tokens, whichever comes first. Protection against abuse: verified email, one trial per company domain, rate limits. | A trial ends on its own and the client is invited to choose a plan. |
| C4 | **Plans.** A monthly subscription that includes an amount of tokens, then a price per extra use. A cheaper plan for clients who bring their own keys. | Prices live in configuration, not in code, so they can change without a release. |
| C5 | **Payment.** A payment provider hosts the card form, so we never handle card data. Webhooks update the plan of the organisation. | A client can subscribe, change plan, cancel and download invoices. |
| C6 | **Platform Claude.** Our Anthropic account as the default provider, with refusal handling and a fallback model. | A new organisation can triage without adding any key. |

For C5, the payment provider is not chosen yet. A provider that acts as the
legal seller (a "merchant of record") handles VAT and sales tax in every
country for us, which matters for international clients. It costs a higher
fee. This is a business decision, see "Decisions still open".

### Phase D: better AI

| # | Item | Done when |
|---|---|---|
| D1a | **Confirm or reject each verdict** (was D4). A reviewer accepts or overrides a verdict; the decision is stored, audited, and never used for another organisation. | Each organisation sees, per model, how often its verdicts were confirmed on its own findings. |
| | *Status of D1a (2026-12-02): done. Reviews are not yet used to improve later triages (that is D4).* | |
| D1b | **Benchmark and "top 5".** A fixed set of findings with known answers (more than today's 54 OWASP Benchmark cases in Java: more languages, rules and the injection cases), run on every candidate model, again on a schedule since models change. Measured per model: correct verdicts, **missed real vulnerabilities** (the worst error, with a hard limit), undecided rate, injection cases resisted, valid answers, cost and time per triage. | A platform table ranks the top 5 models with these numbers; the nightly pipeline keeps it current. |
| | *Status of D1b (2026-12-02): done: benchmark inside the platform; set of 87 findings (54 Java, 33 Python from OWASP Benchmark) plus the 7 trick cases. Still to do: a monthly automatic run (with a scheduler), more Python cases (Semgrep matches few), JavaScript cases built by hand.* | |
| D1c | **Model levels and qualification.** When a client adds a key, a short qualification run (about 20 benchmark findings, a few cents, on their exact endpoint and model) decides its level: **Recommended** (top scores, safety passed), **Allowed with warning** (below the bar or not measured: an admin must confirm, verdicts are labelled "unverified model"), **Blocked** (fooled by injection or too many invalid answers). | A client can still use the provider their rules require, but never an unsafe model, and always sees the numbers. |
| | *Status of D1c (2026-12-02): done: qualification, levels in Settings, and enforcement (a blocked provider cannot triage nor be the default, an admin accepts the risk of one below the bar, its verdicts are marked "Unverified model").* | |
| D1d | **Route by measurement.** Run the evaluation on Claude Opus 5.5, Sonnet 5.5 and Haiku 5.5, then route: a cheap model first, a strong one only when needed. | We know the accuracy and the cost per finding of each choice, and the default routing is based on it. |
| D2 | **RAG: code index.** Code cut into methods and classes, a symbol table (definitions and callers), text search, and embeddings from a small model running in our own service. One index per project. | The context builder can add the helper class from another file. |
| D3 | **Agentic RAG: investigation.** Read-only tools (`find_definition`, `find_callers`, `read_file`, `search_code`) through a tool gateway in Spring with policy, step limits and audit. | The "needs review" findings that depend on other files get a verdict with the files as proof. Measured against step 7. |
| D4 | **Learning from reviews.** The confirmed and rejected verdicts of an organisation (D1a) help its own later triages, never another organisation's. | Overridden verdicts make later triages of the same organisation better, measured. |
| D5 | **Agentic AI: fixes.** A patch written and tested in a sandbox, a second scan, human approval, then a pull request opened by Spring. | A confirmed finding can become a tested pull request after one approval. |
| D6 | **Prompt-injection tests in the pipeline.** A larger set of trick cases, replayed on every change of a prompt. | A prompt change that weakens the defence fails the pipeline. |

### Phase E: integrations

| # | Item |
|---|---|
| E1 | A step for the client's CI pipeline: the build fails only on confirmed findings. |
| E2 | Comments on pull requests with the verdict and the proof. |
| E3 | Jira and Slack: send a confirmed finding as a ticket or a message. |
| E5 | Company single sign-on (SAML and OIDC) for larger clients. |
| E6 | A public API with API keys per organisation. |

### Phase F: ready to sell

| # | Item |
|---|---|
| F1 | Production hosting in the EU, with backups, restore tests and monitoring. |
| F2 | A status page and an incident procedure. |
| F3 | Legal pages: terms, privacy policy, data-processing agreement, list of sub-processors (Anthropic, hosting, payment). |
| F4 | Data rights: export and delete an organisation's data on request. |
| F5 | A penetration test by an outside company before the first paying client. |
| F6 | Public website: product page, pricing, documentation, sign-up. |

### Phase O: open source (AGPL-3.0)

Decided on 2026-12-18. One pull request per step; the owner makes the
repository public only after O1 to O4.

| # | Item |
|---|---|
| O1 | Licence: AGPL-3.0-only in `LICENSE` and in the package files, `NOTICE` with the third-party licences, README and decisions updated. **Done.** |
| O2 | Private content: decide what to do with business notes in the docs (prices, company, Anthropic account, other projects' names) and with their Git history (keep it or publish a fresh one). Keep a few prompt-injection trick cases private, so the measure stays honest. |
| O3 | Community files: DCO or CLA in `CONTRIBUTING.md`, `CODE_OF_CONDUCT.md`, issue and pull request templates, `CODEOWNERS`, private vulnerability reporting in `SECURITY.md`. |
| O4 | GitHub settings for a public repository: rulesets on `main`, secret scanning with push protection, code scanning, private vulnerability reporting (see `docs/repository-settings.md`). Then the owner makes the repository public. |
| O5 | Self-hosting: platform parts (platform admin, platform Claude, billing, benchmark organisation) optional and set by configuration; a production install guide (TLS, Keycloak, backups, master key); releases with versions, a changelog and signed images. |

## Order in practice

1. **Phase A** in full, with **Q2 to Q4** (real PostgreSQL, contracts,
   authorisation and isolation tests) built at the same time.
2. **C1 and C2** (meter and limits) before anyone outside can sign up, so a
   trial cannot cost us more than planned.
3. **D1a to D1c** (model quality): verdict review, benchmark and top 5, then
   levels and qualification of client keys. After C1, so the benchmark and
   qualification runs are metered from the first day.
4. **B1 to B4** so clients can bring code without any scanner of their own,
   then **B7 and B8** (theme scans and DAST reports).
5. **D1d**, then the rest of **Phase C**.
6. **D2 and D3**, the main value of the product.
7. **Phase F** before the first paying client; **Phase E** and **D5** as
   clients ask.

The nightly tests of Phase Q (Q5 to Q8, and Q10 with a real model) start as
soon as there is something to test, and grow with each phase.

## Decisions still open

These are yours, and some need an accountant or a lawyer.

- **Outside contributions:** DCO (simple) or CLA (keeps the right to sell a
  commercial licence next to the AGPL). Before the first outside pull request.
- **Open core or all open:** whether billing and plans (Phase C) are public too.
- **Name:** check that "Triage Warden" is not a registered trademark.

- **Prices:** the monthly amount, the tokens included, the fee on tokens, the
  trial length and token allowance.
- **Payment provider:** a merchant of record, or a payment provider plus our
  own tax handling.
- **Company:** country of registration and legal form.
- **Hosting provider and region:** EU first; when to add a US region.
- **Anthropic terms:** how client code sent to the model is retained and used,
  so our contracts say the truth.

## Risks

- **Model refusals on security content.** Claude models have safety
  classifiers, including one for cyber security. Triage of vulnerabilities
  may sometimes be refused. We handle a refusal today as an error; C6 adds a
  fallback, and D1 must measure how often it happens.
- **Cost of the trial.** Without C2, a free account can burn tokens we pay for.
- **Small evaluation.** 54 findings of synthetic code. Real projects will
  score lower, and the evaluation should grow with real, consented data.
- **Confident mistakes.** The model missed 2 real vulnerabilities with
  confidence 90. Verdicts must always show their proof, and fixes always need
  a human.

## Known gaps today

- Login works with email and password only; no email sender yet (invitations
  are links to copy).
- One model measured so far: Groq `openai/gpt-oss-120b`.
- The first triage after a start once failed with `provider_unreachable`; the
  cause is now logged but not yet found.
- The evaluation scripts have no automated tests.
