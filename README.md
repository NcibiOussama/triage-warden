# Triage Warden

An open-source platform where an AI agent checks security scanner findings.
For each finding, the agent reads the code, decides whether the vulnerability
is real, and explains why. Every action of the agent goes through a gateway
that checks permissions and keeps an audit record.

## Status

The three applications exist, start together, and talk to each other. The
console can import a scanner report (SARIF) and list its findings, and its
Settings page holds the languages and the LLM providers. A finding can be
triaged with one prompt: the model answers true positive, false positive or
needs review, with a confidence and a reason.

To try the import, use the sample report in
`control-plane/src/test/resources/sarif/semgrep-sample.sarif`.

The look of the console follows [docs/design-system.md](docs/design-system.md).

## Run it

You need Docker.

The first time, create the local secrets file. Git ignores it.

```bash
cp .env.example .env
```

Open `.env` and replace every `change-me` value, as the comments in the
file explain (`openssl rand -hex 24` for passwords and the login client
secret, `openssl rand -base64 32` for the encryption key).

Then start everything:

```bash
docker compose up --build --wait
```

Create a local account (email `dev@triage-warden.test`, password
`TRIAGEWARDEN_DEV_USER_PASSWORD` from `.env`):

```bash
sh scripts/create-dev-user.sh
```

To see the Platform page (organisations and usage, suspend), make your
account a platform admin, then sign out and in again:

```bash
sh scripts/make-platform-admin.sh you@example.com
```

Open http://localhost:4200 and sign in, or create another account with
"Create an account". The login pages come from Keycloak, served under
`/auth` on the same address. Stop everything with `docker compose down`.

## Settings

The **Settings** page of the console holds what can be changed:

- the language (English or French) and the theme, saved in the browser;
- the LLM providers the platform can call, each with its own API key. Any
  service with an OpenAI-compatible API works (Groq, OpenRouter, Gemini,
  Hugging Face, a local Ollama), and so does the Claude API.

Each organisation has its own encryption key, itself protected by the
master key in `.env`. It encrypts the organisation's source code, code
snippets and API keys (AES-256-GCM). The console can replace an API key but
never read it back. Keep a copy of `TRIAGEWARDEN_SECRETS_KEY`: without it,
all of that is unreadable. A provider
address must be HTTPS and public: this stops the server from being used to
call its own internal network.

Every page and API needs a login. On the first login you create an
organisation and become its owner; you invite colleagues from the
**Organisation** page with a link and choose their role (owner, admin,
reviewer, viewer). Each organisation sees only its own reports, findings
and providers: PostgreSQL enforces it with row-level security. The stack
only listens on `127.0.0.1`.

## Triage

On the **Findings** page, the **Triage** button asks the default LLM provider
whether a finding is real. How a triage runs:

1. The console asks the control plane.
2. The control plane opens a short session on its LLM gateway and sends the
   finding, with the token of that session, to the agent runtime.
3. The agent runtime writes the prompt
   ([agent-runtime/app/prompt.py](agent-runtime/app/prompt.py)) and asks the
   gateway to send it.
4. The gateway adds the API key and calls the provider.
5. The agent runtime checks that the answer is a valid verdict, and the
   control plane checks it again and saves it.

The agent runtime never has an API key and cannot reach the internet. Its
session token expires after three minutes and allows four calls to one
provider.

The code in a report is untrusted and may contain text that tries to instruct
the model (prompt injection). The prompt keeps instructions and data apart,
and wraps the data in markers that contain a random value. This lowers the
risk; it does not remove it. For now the model sees only the short snippet
stored in the report, so treat a verdict as an opinion to check.

Each application folder has its own notes: [console](console),
[control-plane](control-plane), [agent-runtime](agent-runtime/README.md).

## Architecture

Three applications:

| Application | Technology | Job |
|---|---|---|
| Console | Angular | Findings, agent traces, human approvals |
| Control plane | Spring Boot (modular monolith) | Users, projects, tool gateway, policy, audit |
| Agent runtime | Python, FastAPI | Agent loop, RAG, evaluations |

The agent never touches a file or a repository directly. It asks the gateway,
and the gateway decides.

## Security pipeline

Every pull request and every push to `main` runs
[.github/workflows/security.yml](.github/workflows/security.yml):

| Job | Tool | What it catches |
|---|---|---|
| `secrets` | Gitleaks | Passwords and keys in the Git history |
| `sast` | Semgrep | Vulnerabilities in our own code |
| `dependencies` | Trivy | Libraries with known CVEs, bad configuration files. It also produces the SBOM, the list of all components (CycloneDX) |
| `dockerfiles` | Hadolint | Bad Dockerfile practices |

The pipeline also runs every Monday, because new CVEs appear in old code.

A second workflow, [.github/workflows/build.yml](.github/workflows/build.yml),
runs the tests of the three applications, builds their Docker images, and
scans the images with Trivy.

The GitHub settings that complete the pipeline are listed in
[docs/repository-settings.md](docs/repository-settings.md).

## Project documents

- [docs/project-context.md](docs/project-context.md): everything needed to
  continue the project. Every decision and why, the architecture, the security
  design, the results, the environment, and how we work. Start here.
- [docs/roadmap.md](docs/roadmap.md): what is done and what comes next.
- [docs/design-system.md](docs/design-system.md): how the console looks.
- [CLAUDE.md](CLAUDE.md): the short version, read automatically by Claude Code.

## Security

To report a vulnerability, see [SECURITY.md](SECURITY.md).

## License

Triage Warden is free software under the
[GNU Affero General Public License v3.0 only](LICENSE) (AGPL-3.0-only).
You may use, change and share it. If you change it and let people use it
over a network (for example as a hosted service), you must give those
people the source code of your changed version, under the same licence.

The Opengrep rules in `scan-worker/rules/` are under the MIT License, so
they can be reused in any scanner. Third-party software in the images keeps
its own licence: see [NOTICE](NOTICE).
