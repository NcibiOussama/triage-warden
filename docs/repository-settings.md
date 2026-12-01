# GitHub repository settings

The pipeline is only half of the protection. These settings are the other
half. A repository admin sets them once in the GitHub web interface.

The repository must be public: on a private repository, the Security tab and
secret scanning need a paid plan.

## Settings > Advanced Security

- [ ] Private vulnerability reporting: on
- [ ] Dependency graph: on
- [ ] Dependabot alerts: on
- [ ] Dependabot security updates: on
- [ ] Secret scanning: on
- [ ] Push protection: on (GitHub refuses a push that contains a secret)

## Settings > Rules > Rulesets: one ruleset for `main`

- [ ] Require a pull request before merging, with at least 1 approval
- [ ] Require status checks to pass, and select the five `security` jobs
- [ ] Require branches to be up to date before merging
- [ ] Block force pushes
- [ ] Restrict deletions
- [ ] Require signed commits (optional, each contributor needs a signing key)

With one maintainer only, "1 approval" blocks your own pull requests. Until a
second maintainer joins, set approvals to 0 and keep the required status
checks.

## Settings > Actions > General

- [ ] Workflow permissions: "Read repository contents and packages permissions"
- [ ] "Allow GitHub Actions to create and approve pull requests": off
- [ ] Fork pull request workflows: require approval for all outside
      collaborators

## Secrets

- [ ] Store every secret in Settings > Secrets and variables > Actions, never
      in a file
- [ ] The current pipeline needs no secret at all. Keep it that way as long as
      possible.
