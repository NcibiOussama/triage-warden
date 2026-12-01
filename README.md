# Triage Warden

An open-source platform where an AI agent checks security scanner findings.
For each finding, the agent reads the code, decides whether the vulnerability
is real, and explains why. Every action of the agent goes through a gateway
that checks permissions and keeps an audit record.

## Status

Step 1: the skeleton. The three applications exist, start together, and talk
to each other. There is no AI yet.

## Run it

You need Docker.

```bash
docker compose up --build --wait
```

Then open http://localhost:4200. The page shows whether the console, the
control plane and the agent runtime are up. Stop everything with
`docker compose down`.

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
| `dependencies` | Trivy | Libraries with known CVEs, bad configuration files |
| `dockerfiles` | Hadolint | Bad Dockerfile practices |
| `sbom` | Trivy (CycloneDX) | Produces the list of all components |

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
