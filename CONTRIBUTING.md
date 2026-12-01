# Contributing

## How to propose a change

1. Fork the repository and create a branch from `main`.
2. Make your change. Add or update tests when you change behaviour.
3. Open a pull request and describe what the change does and why.
4. Wait for the `security` pipeline to pass and for a review.

Nobody pushes directly to `main`.

## Rules

- Never commit a secret (password, token, key). Use environment variables and
  an `.env` file, which Git ignores. If you commit one by mistake, tell a
  maintainer: the secret must be revoked, not only deleted.
- In workflows, pin every GitHub Action to a full commit hash, with the version
  in a comment.
- Give each workflow job only the permissions it needs.
- Do not hide a scanner finding without a comment that explains why it is a
  false positive.

## Security problems

Do not open a public issue. Follow [SECURITY.md](SECURITY.md).
