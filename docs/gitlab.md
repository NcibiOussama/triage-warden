# Connect GitLab (roadmap B4b)

Triage Warden reads a client's GitLab projects with an **access token the
client creates on GitLab**. GitLab has no app we could install everywhere
(as on GitHub), so the client gives us a token, and the token can only
**read**.

```
Client admin on GitLab                    Client admin in Triage Warden
──────────────────────                    ─────────────────────────────
1. Create an access token                 3. Organisation → Code sources → GitLab
   role Reporter, scope read_api only     4. Address + token → "Connect GitLab"
2. Copy it (GitLab shows it once)         5. Findings → "Scan a repository"
```

Nothing is needed in `.env` for gitlab.com or any public GitLab.

## 1. Create the token

Choose the narrowest kind your GitLab allows:

| Kind | Where on GitLab | What it can read | Note |
|---|---|---|---|
| **Project access token** | Project → Settings → Access tokens | that project only | Best. On gitlab.com it needs a paid plan; on your own GitLab, any plan. You must be Maintainer. |
| **Group access token** | Group → Settings → Access tokens | the projects of the group | Same plan rule. |
| **Personal access token** | Your avatar → Edit profile → Access tokens | every project **you** can see | Works on the free gitlab.com plan. Prefer a separate GitLab user with access to only the right projects. |

Fill the form:

| Field | Value |
|---|---|
| Token name | `triage-warden` |
| Expiration date | the shortest that suits you (GitLab allows at most one year) |
| Role (project and group tokens) | **Reporter** (enough to read code) |
| Scopes | **read_api** only. `read_repository` may be added. Nothing else. |

Press **Create**, then copy the token (it starts with `glpat-`). GitLab
shows it only once.

## 2. Connect it

1. Sign in to Triage Warden as an **admin** and open **Organisation**.
2. In **Code sources → GitLab**, keep `https://gitlab.com` or type the
   address of your own GitLab.
3. Paste the token and press **Connect GitLab**. Triage Warden asks GitLab
   about the token before saving anything.
4. The account appears in the table with the token's end date.
5. On **Findings**, open **Scan a repository**, pick a project marked
   "(GitLab)" and press **Scan the repository**.

**Never** send the token by chat or email, and do not put it in a file.
Paste it only in the form.

## 3. A GitLab inside your company network

By default Triage Warden refuses addresses in private networks (see below).
For a company's own GitLab that is only reachable inside its network, the
**platform owner** allows its host name in `.env`, then restarts:

```
TRIAGEWARDEN_GITLAB_ALLOWED_PRIVATE_HOSTS=gitlab.internal.example
```

That host may then also use `http://`, though HTTPS is still better.

## How it is protected

- **Read only, enforced:** the token must have `read_api`. A token with any
  other scope (`api`, `write_repository`, `sudo`, …) is refused, because
  Triage Warden must never be able to change your code.
- **Checked before saving:** GitLab must say the token is active and not
  revoked (this needs GitLab 15.5 or newer).
- **Encrypted:** the token is stored encrypted with the organisation's own
  key, never sent back to the browser, never written to logs. The form
  empties the field once it is saved.
- **No calls into private networks (SSRF):** the address must be HTTPS and
  every IP address of its host must be public: no `localhost`, `10.x`,
  `192.168.x`, `169.254.x` (cloud metadata) and so on. This is checked again
  before **every** call, and GitLab's redirects are never followed, so the
  token cannot be sent somewhere else.
- **Limits:** the zip is read while it downloads and never kept whole.
  Images, documents, fonts, media, archives and binaries are left out (no
  scanner reads them); the download stops past 1 GB and the code kept past
  300 MB or 20,000 files. The scan worker then unpacks it with the B2 checks
  (paths, links, sizes). GitLab's top folder
  (`project-branch-commit/`) is dropped so paths stay the same from one scan
  to the next (B5).
- **Revoked or expired token:** its projects disappear from the list and a
  scan says GitLab refused the token. Connect again with a new token: the
  same row is updated.
- **Disconnecting:** "Disconnect" deletes the token from Triage Warden. To
  remove our access completely, also **revoke the token on GitLab**.
