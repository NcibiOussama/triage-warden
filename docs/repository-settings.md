# GitHub repository settings

The pipeline is only half of the protection. These settings are the other
half. A repository admin sets them once in the GitHub web interface.

The repository is private and the account is on the GitHub Free plan. Some
protections are not available in that case. They are listed at the end, with
what replaces them.

## Settings > Advanced Security

- [ ] Dependency graph: on
- [ ] Dependabot alerts: on
- [ ] Dependabot security updates: on

## Settings > Actions > General

- [ ] Actions permissions: "Allow NcibiOussama, and select non-NcibiOussama,
      actions and reusable workflows", with "Allow actions created by GitHub"
      ticked
- [ ] "Require actions to be pinned to a full-length commit SHA": on
- [ ] Workflow permissions: "Read repository contents and packages permissions"
- [ ] "Allow GitHub Actions to create and approve pull requests": off

## Settings > Collaborators

- [ ] Invite only people who need access, with the lowest role that works

## Account settings (not the repository)

- [ ] Two-factor authentication: on, with a passkey or an authenticator app
- [ ] Settings > Emails > "Keep my email addresses private": on
- [ ] Settings > Emails > "Block command line pushes that expose my email": on

## Secrets

- [ ] Store every secret in Settings > Secrets and variables > Actions, never
      in a file
- [ ] The current pipeline needs no secret at all. Keep it that way as long as
      possible.

## Not available on a private repository with GitHub Free

| Protection | Replaced by |
|---|---|
| Branch rulesets on `main` | A team rule: always use a branch and a pull request, and merge only when the pipeline is green |
| GitHub secret scanning and push protection | The `secrets` job (Gitleaks) in the pipeline |
| Code scanning in the Security tab | Findings in the job log, and the `semgrep-sarif` artifact |
| Private vulnerability reporting | Not needed while only invited people can see the code |

All four come back, free, on the day the repository becomes public. GitHub Pro
also enables rulesets on private repositories.

## Actions minutes

A private repository on GitHub Free has 2,000 Actions minutes per month. One
pipeline run uses about 5 minutes, so this is enough for now.
