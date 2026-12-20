# CD: every merge into main deploys to UAT automatically

> Builds on `ci` (#33, merged). Runbook: `deploy/uat/README.md` §3.

## Why
UAT was updated by hand: connect to the VM, `git pull`, rebuild the images there (about 10 minutes, on the same small VM that serves testers), then run the smoke checks. That also meant the VM ran images nobody had tested. Now the images CI has already tested go live by themselves, and a broken merge never reaches UAT.

## What changes
### `.github/workflows/ci.yml`
- **Docker images build:** on `main` only (a merge, or "Run workflow" on main), the two images are also uploaded to GitHub's container registry as `ghcr.io/anantprakash01/collab-api:<commit>` and `collab-web:<commit>`. Pull requests still only build them.
- **New job "Deploy to UAT":**
  - **When it runs:** after all four checks are green, and only on `main`. It is skipped until the repository variable `UAT_DEPLOY` is `true`, so `main` doesn't go red before the VM exists.
  - **What it does:** connects to the VM over SSH with a key used only for deploys, checking the VM's identity against `UAT_SSH_KNOWN_HOSTS`. It moves the VM's copy of the repository to that commit, runs `deploy.sh`, then runs `smoke.mjs` against the public address.
  - **One deploy at a time:** a newer merge waits for the running deploy instead of interrupting it.
  - **GitHub environment `uat`:** each deploy is listed with its link.
- **Registry access:** the VM downloads the images with the job's short-lived GitHub token. The token is sent over SSH, never written to disk, and signed out at the end, so no credentials stay on the VM.
- **Cancelling:** on `main`, a newer run no longer cancels one that is still going. Pull requests still cancel.
- **Action versions updated** to the Node 24 releases: checkout v7, setup-node v7, setup-java v6, upload-artifact v7, buildx v4, build-push v7, login v4. This ends the Node 20 deprecation warnings.

### `deploy/uat/deploy.sh <commit>` (runs on the VM)
1. Downloads that commit's images and tags them `collab-api:uat` / `collab-web:uat`, the names the compose file already uses, so the compose file barely changes and `--build` still works without CI.
2. Runs `docker compose up -d`, which restarts only what changed.
3. Reloads Caddy, so a changed Caddyfile takes effect.
4. Waits up to 3 minutes for the API's health check and the web app.
5. Records the commit in `.deployed` and removes old images.

If something fails, the API log is printed and the job turns red. A download that fails stops before anything restarts, so the previous version keeps running.

### Other files
- **`.gitattributes`:** `*.sh` and `mvnw` keep Linux line endings, even when checked out on Windows.
- **`.gitignore`:** `deploy/*/.deployed`.
- **README §2–§3:**
  - first setup;
  - how to connect GitHub to the VM: deploy key, `ssh-keyscan`, 5 secrets and 2 variables;
  - rollback: re-run the deploy job of an older run, or `deploy.sh <commit>` on the VM;
  - migrations must stay backward compatible, because a rollback doesn't undo them.

## Checks
- **`deploy.sh` against the local UAT stack,** with a local registry standing in for GHCR. The script runs as CI calls it: no terminal, empty token.
  - **First deploy:** the images download, the stack starts, Caddy reloads, both apps are healthy, `.deployed` is written. `smoke.mjs`: 8/8.
  - **Update to a different image:** the API and web containers are recreated in 24 s, the old images are removed, the smoke checks pass.
  - **A commit with no images:** stops at the download, and UAT keeps running the previous version (smoke checks still pass).
- **actionlint** (workflow) and **shellcheck** (`deploy.sh`): clean.
- **On GitHub:** the image upload and the deploy can only run on `main`. The first real deploy happens after the VM is set up and `UAT_DEPLOY=true`. Until then, the job shows as skipped.

## After merging
1. Set up the VM (README §1–§2) and connect GitHub to it (§3).
2. Run **Actions → CI → Run workflow** on `main`. This first deploy starts UAT.

The uploaded packages are private and linked to this repository. The deploy job reads them with its own token, so they need no extra settings.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
