# Roadmap

What is built, what is in progress, and what is left. Updated on 2026-12-01.

The project has two goals at the same time:

- a useful tool: an AI agent that triages security scanner findings;
- a way to learn six skills in order: prompt engineering, context
  engineering, RAG, agentic RAG, agentic AI and harness engineering.

Every step ends the same way: tests pass in Docker, the pipeline is green, and
when the step changes what the model does, the evaluation is run again and
compared with the previous number.

## Done

| # | Step | What exists |
|---|---|---|
| 0 | Repository and pipeline | Private GitHub repository. Pipeline with Gitleaks, Semgrep, Trivy (dependencies, configuration, images), Hadolint and an SBOM. Dependabot with a 7-day wait. |
| 1 | Skeleton | Angular console, Spring Boot control plane (modular monolith), Python agent runtime. Docker Compose with read-only, non-root containers and an internal network. |
| 2 | Design | Logo, colours, type and components, written in `docs/design-system.md`. Light and dark themes. |
| 3 | Settings | English and French. LLM providers with API keys encrypted in the database, never readable again, and an address check against SSRF. |
| 4 | Findings | Import of a SARIF report, list of findings by severity, limits on size and count. |
| 5 | Triage with one prompt (**prompt engineering**) | A verdict, a confidence and a reason per finding. LLM gateway: the agent runtime has no key and no internet. Clients for OpenAI-compatible services and for Claude. |
| 6 | Evaluation | A sample of OWASP Benchmark with known answers, seven prompt-injection trick cases, and a first baseline: 11% correct, 85% undecided. |
| 7 | Source code as context (**context engineering**) | Zip upload of the source code, read safely. A context builder that sends the file, the method or a window within a token budget. Result on the same sample: 87% correct, 9% undecided, 2 missed. |

## Left to do

The order matters. Login and audit come before the agent gets tools, because
an agent that can act must act in someone's name and leave a trace.

### 8. Identity and access

- Login, with roles: administrator (settings, providers), reviewer (import,
  triage, decide), viewer (read only).
- Sessions and CSRF protection in Spring Security; the console sends no
  request without a session.
- Remove the "no login" warnings from the console and the documentation.

Why now: today anyone who can open the console can change the providers,
import reports and spend the API quota.

### 9. Audit trail

- One record for every action that matters: import, triage, change of a
  provider, change of a key, LLM call (who, what, when, model, tokens, result).
- Records can be added, never changed.
- An "Audit" page in the console, with filters.
- Token and call counts per day, to see the cost.

This is harness engineering: nothing the AI does should be invisible.

### 10. Projects and human review

- A project groups the reports of one code base over time.
- The same finding in two reports is recognised as one.
- A reviewer accepts or overrides a verdict, with a comment. These human
  decisions are the best data the tool will ever have.
- Triage of a whole report in one click, with a queue and a progress bar.
- Filters and search on findings.

### 11. Knowledge base and code search (**RAG**)

- PostgreSQL with pgvector.
- Index the source code in chunks that follow the code (one method, one
  class), and a knowledge base: CWE descriptions, OWASP guidance, and the
  past human decisions of the project.
- For each finding, retrieve the most relevant chunks (callers, helper
  classes, validation code) and add them to the context, within the budget.
- Embeddings computed inside the agent runtime, with a local model, so no
  code leaves the machine for indexing.
- Evaluation: compare with step 7 (87% correct, 2 missed, 9% undecided). The
  findings that step 7 cannot decide depend on code in other files, which is
  what retrieval should bring.

### 12. An agent that searches by itself (**agentic RAG**)

- The model decides what to look at: read a file, search the code, find who
  calls a method. Read-only tools.
- A tool gateway in the control plane, like the LLM gateway: every tool
  request is checked against a policy, limited, and recorded in the audit.
- Limits per job: number of steps, tokens, time.
- A trace page: every step of the agent, what it asked, what it got. The
  "How it works" diagram becomes a live view.
- Evaluation: compare with step 11, and add trick cases where the injected
  text tries to make the agent call a tool.

### 13. An agent that acts (**agentic AI**)

- The agent proposes a fix as a patch.
- The patch is applied and the tests run in a sandbox: a separate container
  with no network and no secrets.
- A human approval queue: nothing leaves the sandbox without a reviewer.
- After approval, a pull request is opened on the repository of the project.
- Evaluation: does the fix remove the finding, and do the tests still pass?

### 14. Hardening (**harness engineering**)

- Policies as files: which tools, which paths, which actions need approval.
- Budgets per day and per project, and a rate limit on triage.
- A larger prompt-injection test set, run in the pipeline against a recorded
  model, so a prompt change cannot quietly weaken the defence.
- A written threat model of the whole system.
- Rotation of the key that encrypts the API keys.
- Metrics and traces (OpenTelemetry).

### 15. Release as open source

- Decide when the repository becomes public, and turn on what GitHub then
  offers for free: branch rules, secret scanning, code scanning.
- Signed container images and an SBOM attached to each release.
- A demo data set that is not under another licence.
- Documentation for users and for contributors.

## Known gaps today

These are not steps; they are things to keep in mind.

- **No login.** See step 8.
- **Small evaluation.** 54 findings and 7 trick cases. The free plan of the
  provider limits how many can be run per day.
- **One model measured.** Groq `openai/gpt-oss-120b`. Not yet run with Claude.
- **Synthetic test data.** OWASP Benchmark is made for scanners and is
  public; real code will behave differently.
- **Claude refusals** are reported as an error, with no fallback model.
- **The address of a provider** is checked when saved and when used, but a
  host name could still change between the check and the call.
- **The evaluation scripts have no automated tests.**
- **Local development on Windows** needs Docker for the Java tests and for
  Angular; the notes are in each application's README.
