# Security policy

## Reporting a vulnerability

While this repository is private, open an issue with the label `security`.
Only invited people can see it.

When the repository becomes public, do not open a public issue. Use GitHub
private vulnerability reporting instead: open the **Security** tab and click
**Report a vulnerability**. Only the maintainers can see the report.

Please include:

- what you found and where (file, endpoint, or workflow),
- the steps to reproduce it,
- what an attacker could do with it.

We aim to answer within 7 days.

## Scope

This project runs an AI agent on code it does not trust. Reports about the
following are especially welcome:

- prompt injection that makes the agent ignore its policy,
- a tool call that escapes the sandbox or the repository folder,
- a way to skip the gateway, the policy check, or the audit record,
- secrets exposed to the model, the logs, or the console,
- weaknesses in the CI pipeline or its permissions.

## Supported versions

Only the `main` branch is supported until the first release.
