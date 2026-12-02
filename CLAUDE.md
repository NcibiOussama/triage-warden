# Notes for Claude Code

Read these files before working on this project:

1. [docs/project-context.md](docs/project-context.md): the product, every
   decision and why, the architecture, the security design, the results, the
   environment, and how the owner wants to work.
2. [docs/roadmap.md](docs/roadmap.md): what is done and what comes next.
3. [docs/design-system.md](docs/design-system.md): before changing any screen.

Rules that matter most:

- Explain in simple English; use diagrams for flows. The owner also reads
  French.
- One branch and one pull request per step. The pipeline must be green.
  Merge only when the owner says so.
- Run tests in Docker (commands in project-context.md, section 9).
- Never commit a secret; never commit `evals/data/` or `evals/results/`.
- Every user-facing text goes through `console/src/app/i18n/en.ts` and `fr.ts`.
- When a decision is made, add it to the decision log in
  `docs/project-context.md` and push it with the change.
