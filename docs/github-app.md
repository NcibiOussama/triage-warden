# Set up the GitHub App (roadmap B4a)

Triage Warden reads a client's repositories through **one GitHub App that
the platform owns**. Each client installs it on their GitHub account and picks
the repositories. The App can only **read** code.

```
Platform owner (once)                 Client admin (each organisation)
──────────────────────                ─────────────────────────────────
1. Create the App on GitHub           4. Organisation page → "Connect GitHub"
2. Download its private key           5. GitHub: install, pick repositories
3. Put 5 values in .env               6. Back in Triage Warden: connected
                                      7. Findings → "Scan a repository"
```

## 1. Create the App

On GitHub: **Settings → Developer settings → GitHub Apps → New GitHub App**.
For a company, create it under the organisation instead (Organisation
settings → Developer settings).

| Field | Value |
|---|---|
| GitHub App name | `Triage Warden` (or `Triage Warden dev` for local tests; names are unique on GitHub) |
| Homepage URL | your public address, for example `http://localhost:4200` |
| Callback URL | `<public address>/api/git/github/callback` |
| Request user authorization (OAuth) during installation | **checked**: this is how we check that the installation belongs to the person who clicked |
| Setup URL | leave empty (with the option above, GitHub uses the Callback URL) |
| Redirect on update | checked |
| Webhook → Active | **unchecked**: we do not use webhooks yet |
| Repository permissions → **Contents** | **Read-only** |
| Repository permissions → Metadata | Read-only (GitHub sets it) |
| Every other permission | No access |
| Where can this GitHub App be installed? | "Any account" for clients; "Only on this account" while you test |

Press **Create GitHub App**.

## 2. Get the five values

On the App's page:

| `.env` name | Where |
|---|---|
| `TRIAGEWARDEN_GITHUB_APP_ID` | "App ID" (a number) |
| `TRIAGEWARDEN_GITHUB_APP_SLUG` | the end of the public link, `github.com/apps/<slug>` |
| `TRIAGEWARDEN_GITHUB_CLIENT_ID` | "Client ID" |
| `TRIAGEWARDEN_GITHUB_CLIENT_SECRET` | "Generate a new client secret" |
| `TRIAGEWARDEN_GITHUB_PRIVATE_KEY` | "Generate a private key": GitHub downloads a `.pem` file |

The private key goes on one line, with `\n` for each line break. In
PowerShell, from the folder of the downloaded file:

```powershell
(Get-Content .\triage-warden.private-key.pem) -join '\n' | Set-Clipboard
```

Then paste it after `TRIAGEWARDEN_GITHUB_PRIVATE_KEY=` in `.env`.

**Security:**

- `.env` is ignored by Git. Never put these values anywhere else.
- After copying the key into `.env`, delete the `.pem` file.
- If the key or the secret leaks, generate new ones on the App page and delete the old ones.

## 3. Restart and try it

```powershell
docker compose up -d control-plane
```

1. Sign in as an admin. On the **Organisation** page, the **Code sources** card shows **Connect GitHub**.
2. GitHub asks where to install the App and which repositories it can read. Choose, then confirm.
3. You are sent back to the Organisation page: "GitHub is connected".
4. On **Findings**, open **Scan a repository**, pick one and press **Scan the repository**. The report appears as **Queued**, then **Scanning**, then **Scanned**, like a zip scan.

## How it is protected

- **Short-lived tokens:** no GitHub token is stored. Each time, the platform signs a 9-minute token with the App's key and exchanges it for a one-hour installation token, limited to `contents: read`. It is kept in memory only.
- **Proof of installation:** an installation id in the callback address proves nothing on its own, because anyone can type one. The platform also asks GitHub, with the user's one-time code, which installations that user can see. The connection is saved only if the id is in that list.
- **Tied to the click:** the callback must also follow a "Connect GitHub" press by the same user in the same organisation, less than 10 minutes earlier, and each press counts once. GitHub does not send our `state` value back when it asks for the user's authorization during the install, so the newest press is used; when a `state` does come back, it must match.
- **Approval needed:** when a member of a GitHub organisation asks its owners to approve the install, the page says so. The admin connects again after the approval.
- **Download:** the zip is fetched from GitHub's download host only, without our token. It is read while it downloads: images, documents and binaries are left out, the download stops past 1 GB and the code kept past 300 MB. The scan worker then unpacks it with the B2 checks (paths, links, sizes).
- **Disconnecting:** "Disconnect" removes the link in Triage Warden. To remove our access completely, the client also uninstalls the App on GitHub.
