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

Open `.env` and replace the two `change-me` values, as the comments in the
file explain (`openssl rand -hex 24` for the database password and
`openssl rand -base64 32` for the encryption key).

Then start everything:

```bash
docker compose up --build --wait
```

Open http://localhost:4200. The first page shows whether the console, the
control plane and the agent runtime are up. Stop everything with
`docker compose down`.

## Settings

The **Settings** page of the console holds what can be changed:

- the language (English or French) and the theme, saved in the browser;
- the LLM providers the platform can call, each with its own API key. Any
  service with an OpenAI-compatible API works (Groq, OpenRouter, Gemini,
  Hugging Face, a local Ollama), and so does the Claude API.

API keys are encrypted in the database (AES-256-GCM) with the key from
`.env`. The console can replace a key but never read it back. A provider
address must be HTTPS and public: this stops the server from being used to
call its own internal network.

There is no login yet. Anyone who can open the console can change the
settings, so keep it on your own machine: it only listens on `127.0.0.1`.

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

## Roadmap

0. Repository and security pipeline
1. Skeleton of the three applications
2. Triage with a single prompt, first evaluation
3. Context builder
4. RAG over the code and a security knowledge base
5. Agent loop with read-only tools through the gateway
6. Agent that proposes and tests fixes, with human approval
7. Hardening: prompt-injection tests, threat model, budgets

## Security

To report a vulnerability, see [SECURITY.md](SECURITY.md).

## License

[MIT](LICENSE)
