# Design system

The rules for how the console looks. Every new screen follows this document.
The values live in code in `console/src/styles/`: `tokens.css` (colours, sizes,
fonts) and `components.css` (buttons, badges, cards, tables, forms). If a
value changes, change it there and update this document.

## Brand

- **Logo:** the Lintel mark, in `console/src/app/logo.ts` and
  `console/public/favicon.svg`. It joins the letters T and W: the middle peak
  of the W rises to become the stem of the T, under an amber beam. It looks
  like a gate, the warden's gate that every action of the agent must pass.
- **Wordmark:** "TRIAGE WARDEN" in spaced capitals, "Triage" regular and
  "Warden" semibold (`.tw-wordmark`).
- **Feeling:** dark and serious. It must not look like a typical AI product:
  no blue or violet gradient, no glowing effects, no stock security icons
  (shields, locks, keyholes).

## Colours

Components use the tokens, never a raw colour. Every token has a light and a
dark value.

| Token | Light | Dark | Use |
|---|---|---|---|
| `--tw-brand` | `#0b1220` | `#f1f5f9` | Main button, selected item (ink) |
| `--tw-brand-soft` | `#e2e8f0` | `#24314d` | Background of the selected item |
| `--tw-accent` | `#f59e0b` | `#f59e0b` | Decoration only (amber) |
| `--tw-accent-text` | `#b45309` | `#fbbf24` | Amber for small text (4.5:1 on the surface) |
| `--tw-bg` | `#f8fafc` | `#0b1120` | Page background |
| `--tw-surface` | `#ffffff` | `#111a2e` | Cards, side bar, inputs |
| `--tw-surface-2` | `#f1f5f9` | `#18233b` | Table headers, hover, notes |
| `--tw-border` | `#e2e8f0` | `#24314d` | Lines between things |
| `--tw-border-strong` | `#cbd5e1` | `#3a4a6b` | Borders of buttons and inputs |
| `--tw-text` | `#0f172a` | `#e8edf5` | Text |
| `--tw-text-muted` | `#475569` | `#9aa8bf` | Secondary text |

Rules:

- **Amber is never used for text.** Its contrast is too low. It appears in
  three places only: the beam of the logo, the thin line at the top of the
  screen, and the marker of the selected page.
- **No gradient.**
- **Colour always means the same thing.** Red, orange, yellow, blue and green
  are reserved for severity and status. Do not use them for decoration.

### Severity and status

Each has a text colour and a soft background (`--tw-critical` and
`--tw-critical-soft`, and so on).

| Meaning | Token | Light text | Dark text |
|---|---|---|---|
| Critical, down, true positive, error | `--tw-critical` | `#b42318` | `#fda29b` |
| High | `--tw-high` | `#b93815` | `#fdba74` |
| Medium, warning | `--tw-medium` | `#854d0e` | `#fde047` |
| Low | `--tw-low` | `#1d4ed8` | `#93c5fd` |
| Success, up, false positive | `--tw-success` | `#067647` | `#6ce9a6` |

Never show a meaning with colour alone: a badge always has its text.

## Type

- **Text:** IBM Plex Sans, weights 400, 500 and 600.
- **Code, file paths, addresses, model names:** JetBrains Mono (`.tw-mono` or
  `<code>`).
- Both are served from our own server (`@fontsource`), because the
  Content-Security-Policy forbids loading from another site.
- Sizes: `--tw-text-xs` 12px, `--tw-text-sm` 14px (tables, buttons, inputs),
  `--tw-text-md` 16px (body), `--tw-text-lg` 20px (h2), `--tw-text-xl` 24px
  (h1).
- One `h1` per page, then `h2` for card titles and `h3` inside a card.

## Space and shape

- Space follows a 4px scale: `--tw-space-1` (4px) to `--tw-space-8` (32px).
- Corners: `--tw-radius-sm` 6px, `--tw-radius-md` 8px (buttons, inputs),
  `--tw-radius-lg` 12px (cards).
- One light shadow, `--tw-shadow`, on cards only.
- Transitions last 150ms and stop for users who ask for reduced motion.

## Components

They are CSS classes on native HTML elements, so the keyboard and screen
readers work without extra code.

| Component | Classes | Notes |
|---|---|---|
| Button | `tw-btn`, plus `--primary`, `--danger`, `--ghost`, `--sm` | One primary button per view. Height 40px, small 32px. |
| Badge | `tw-badge`, plus `--critical`, `--high`, `--medium`, `--low`, `--success`, `--brand` | A dot and a text. |
| Card | `tw-card`, `tw-card__header`, `tw-card__body` | A page is a column of cards. |
| Table | `tw-table` inside `tw-table-wrap` | The wrapper scrolls sideways, the page never does. Numbers use `tw-num`. |
| Field | `tw-field` with a `label` and a `tw-input` | A visible label above every input, never only a placeholder. Help text in `tw-field__help`. |
| Form grid | `tw-form-grid`, `tw-form-grid__wide` | Two columns on a wide screen, one on a narrow screen. |
| Alert | `tw-alert`, plus `--warning`, `--danger` | Errors use `role="alert"` and sit next to what caused them. |
| File drop | `<app-file-drop>` (`console/src/app/ui/file-drop.ts`) | Every file input. A dashed zone to drop a file or click to choose one; the real input stays in the page for the keyboard. Shows the name and size once chosen, with Remove. Checks the extension of a dropped file. |
| Activity log | `<app-activity-log>` | The live log of a report, like a terminal: time, a mark (› step, └ sub-step, ✓ success, ✕ error) and a sentence. Monospace on `--tw-surface-2`. Values from outside are plain text. |
| Sign-in page | `<app-sign-in>` (`pages/sign-in.ts`) | Shown instead of the shell when nobody is logged in. One centred panel: logo, title, one sentence, "Sign in" (primary) and "Create an account" (ghost) as links to the login server, a note that the password never passes through the page, and the language buttons. No password field in our pages. |
| Lone panel | `pages/lone-panel.css` | The centred panel of a page outside the shell: onboarding ("Create your organisation") and invitation pages, like the sign-in page. A `dl.facts` list for key and value pairs. |
| Role-aware actions | `AuthService.can(role)` | A button the role may not use is not shown at all (not shown disabled). The server checks every request anyway. |
| Invitation link | `.copy` on the Organisation page | A read-only monospace input with a Copy button, shown once, with a warning that it will not be shown again. |
| Audit log | `<app-audit-log>` on the Organisation page, owners only | A table When / Who / What, newest first, 50 lines and "Show older". Each action is a translated sentence; an unknown action shows its code. The AI service is named, not its technical id. The browser address in small mono under the time. Plain text only. |
| Platform page | `pages/platform.ts`, platform admins only | Metric tiles (label above, number below, hairline border, no shadow), then one table of organisations with counts, owners in small muted text, a status badge (green active, red suspended), and Suspend (with confirmation) or Resume. Counts only, never content. |
| Suspended notice | `<app-suspended>` | A lone panel instead of the shell when the current organisation is suspended, with a switch to another organisation and Sign out. |
| Usage card | `<app-usage-card>` on the Organisation page, admins and owners | Used tokens large, "of {limit}" muted, then a thin bar: amber while under the limit, red once reached (with an alert). A table per day and model; estimated counts say so. Numbers use the user's language format. |
| Verdict review | Under each verdict, for reviewers and up | Two small ghost buttons worded for the verdict (Confirm / Reject: not a vulnerability; or Real vulnerability / Not a vulnerability when undecided); the chosen one has the amber underline. Below the verdict: "Confirmed by…" in green or "Corrected by…: verdict" in red. |
| Model accuracy | `<app-model-accuracy>` on the Settings page, every role | One row per model: reviewed, right (with %), missed real vulnerabilities (red and bold when not zero), false alarms, undecided. |
| Top models | `<app-top-models>` on the Settings page, every user | Rank in amber, model in mono with its provider below, right %, missed real vulnerabilities (red when not zero), undecided, tricks resisted, tokens and seconds per triage, date measured. |
| Benchmark section | `<app-benchmark-admin>` on the Platform page | The set (count per language and tricks) with four file drops, the candidate models with Run, and the runs with a status badge (brand while running, with progress) and the same numbers as Top models. Polls every 3 seconds while a run goes on. |
| Provider level | Level column of the LLM providers (Settings) | Badge: Recommended (green), Allowed with warning (medium), Blocked (red), Not measured (neutral), Being measured (brand, the list polls every 3 s). Under it, in small muted text: "12/13 right, 0 missed, 7/7 tricks resisted", or why a measure could not run. A notice above the list says that saving measures the provider with the client's tokens. |
| Accept the risk | Level column (Settings), admins, for a provider below the bar or not measured | A ghost button; then a sentence saying verdicts will be marked unverified, a red confirm button and Cancel. Afterwards: "Risk accepted by …" in small muted text. A blocked provider shows why it cannot be used and has no Make default. |
| Unverified model | Badge next to a verdict | Medium badge "Unverified model" when the model was not Recommended at the time of the verdict. |
| Projects page | `pages/projects.ts` | A New project card (reviewers and up), then a table: name with its description below, reports, findings, last import; Rename and Delete for admins, the delete confirmation says how many reports go with it. |
| Underline tabs | `.tw-tabs` and `.tw-tab` in `styles/components.css` | The tabs of How it works, shared: muted labels, the open one in full text colour with an amber line under it. WAI-ARIA tabs: one tab in the Tab order, arrow keys, Home and End move between tabs. |
| Add findings | Findings page, first card | Two underline tabs: "Scan my code" (open first: one zip drop zone and "Start the scan") and "Import a report" (the SARIF file and an optional source zip). Reviewers and up only. |
| Scan state | Findings page, under the report picker | For a report the platform scans: a badge (Queued, Scanning, Scanned, Scan failed, Scan timed out, Scan stopped; failures in the critical colour), the reason of a failure in muted text, and a small Stop button for reviewers while it is queued or running. The page asks for news every 4 seconds until the scan ends. |
| Project picker | Findings page header | A select "Project" with "All projects" first; it filters the reports and imports go into the chosen project. |
| Since the previous scan | Findings page, report summary | A muted line of its own under the severity badges: "{new} new, {known} already known, {gone} gone". Not shown for the first scan of a project. |
| New finding | Badge next to the rule | Brand badge "New" (title: not found in earlier scans of this project), only when the report was compared with a previous scan. |
| Carried verdict | Under a verdict | Muted small line "Kept from an earlier scan of this project: the code did not change." The review, if any, stays below it. |
| Report triage | Findings page, above the activity log | Reviewers see a primary small button "Triage all (n without a verdict)" with a help text. While it runs: a brand badge "Triaging the report: d of n done", a medium badge for failures and a small Stop button (then "Stopping after the current finding…"). When it ended: one small line (muted, or normal text when it failed) with the reason. |
| Code sources | `<app-git-connections>` on the Organisation page, admins | Card with a primary small "Connect GitHub" in the header, a help sentence, then a table: account in mono with "GitHub · type" muted, who and when connected (muted), a ghost Disconnect with a danger confirmation. The answer from GitHub is shown once as an alert (normal when connected, danger when refused).. Below it, a "GitLab" form for everyone with the card (admins): address (default `https://gitlab.com`), access token in a password field, and a primary small "Connect GitLab"; the token field is emptied once saved. A GitLab row shows "GitLab · host · type" and the token end date (muted), or a critical badge once it has expired. The hint under the table names what to undo on each host (uninstall the GitHub app, revoke the GitLab token). |
| Theme picker | `<app-theme-picker>` in the three Add findings forms | A labelled select "What to look for": "Everything" first, then one option group per list ("List · whole list", then each item as "A05 Injection"). List and item names stay in official English. Help text below. |
| Item filter | Above the findings of a report | A muted "Grouped by …" line, then small buttons: "All", then one per item with its count in muted text; the chosen one is primary with `aria-pressed=true`. With no theme, a muted count of findings not in the list follows. A theme report also shows "Looked for: …" in muted text. Each finding shows its items as small neutral badges. |
| DAST alert location | Location column of a finding with no file | The request in mono (`GET https://…`, wraps anywhere), "Parameter: …" in small muted text, then a closed `<details>` "Attack and evidence": each part under a small muted label, in a mono box (surface-2, border, small radius, at most 10rem high, scrolls). Text only: the address is never a link, the attack never HTML. When the handler was found (B8b), "Handled by" in small muted text with the file and line in mono comes first. |
| SAST + DAST | Rule column and Location column of a linked finding (B8c) | A brand badge "SAST + DAST" next to the rule, with a title that explains it. Under the location, one small muted line per linked finding: "Shown by the dynamic scan zap.json:" with the request in mono, or "Found in the code by code.sarif:" with rule · file:line in mono. |
| Scan a repository | Findings page, second tab of Add findings | A select of repositories, a branch field whose placeholder is the default branch, and "Scan the repository". With no connection: a muted sentence and, for admins, a link to the Organisation page.. Each option ends with its host: "(GitHub)" or "(GitLab)". |
| User block | `.user` in the side bar | Under the navigation: the organisation (amber-brand text, or a select when the user has several), name, email (muted, cut with an ellipsis) and a small ghost "Sign out" button. On a narrow screen it becomes a row. |
| Tabs | `role="tablist"` with `.tab` buttons (How it works) | Underline tabs: muted text, the open tab in full text colour with a 2px amber line. One tab in the Tab order; arrow keys, Home and End move and open. The address keeps the open tab. A small dot gives the status (full green: available, hollow: planned), also said in hidden text. Scrolls sideways on a narrow screen. |
| Flow diagram | `<app-flow-diagram>` | Style taken from diagram-design (github.com/cathrynlavery/diagram-design, MIT): 4px grid, 1px hairline strokes, radius 6, no shadow. Each step box has a mono eyebrow (`01 · PLATFORM (SPRING)`), a name and a short detail. Steps outside the platform (outside service, sandbox) are dashed. Exactly one amber step per diagram: the one that keeps the workflow safe. Side paths on the right, dashed (red eyebrow for a refusal). Always next to the same steps as text. |

## Layout

- A side bar on the left with the logo and the navigation; Settings sits at
  the bottom. It stays fixed while the page scrolls, so Settings and Sign out
  are always in view; if the screen is too short it scrolls on its own.
  Under 768px wide it becomes a top bar that scrolls away with the page.
- The amber line, 3px high, stays at the top of every screen.
- Page content has a maximum width (about 64rem) and starts with the `h1` and
  one sentence that says what the page is for.

## Accessibility

- Contrast: every text and background pair reaches at least 4.5 to 1, in both
  themes. Check a new pair before using it.
- One visible focus ring for everything that takes the keyboard focus
  (`--tw-focus-ring`). Never remove it.
- A "skip to content" link is the first element of the page.
- Icons that only decorate are hidden from screen readers (`aria-hidden`).
- A drawing has a text alternative. The "How it works" page lists the same
  steps as its diagram.

## Language

- Every text goes through the translation layer (`console/src/app/i18n`), in
  English and French. Never write a text directly in a template.
- Technical names stay as they are in both languages: rule identifiers, file
  paths, model names.

## Security rules that touch the interface

- Show text from outside (scanner reports, model answers, file names) as plain
  text. Never insert it as HTML.
- A secret field is a password input and is never filled from the server.
- Nothing sensitive goes in the browser storage. Only the language and the
  theme are stored there.
