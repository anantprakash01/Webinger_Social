# UAT on a single VM

Everything runs with Docker Compose on one Linux VM. Caddy is in front, with automatic HTTPS and a site password. Behind it: the web app (server-rendered pages), the API in **demo mode**, MySQL, Mailpit and monitoring.

```
Internet ──443──▶ Caddy ─┬─ /api/*, /ws ─────────▶ backend  (Spring Boot, demo profile) ─▶ mysql
                         ├─ /mailpit/  (password) ▶ mailpit  (catches every email)
                         └─ everything else (password) ▶ frontend (react-router-serve) ─▶ backend
VM localhost only: Prometheus :9090 · Alertmanager :9093 · Grafana :3000  (open through an SSH tunnel)
```

**Demo mode** gives UAT:
- demo accounts (password `demo1234`), and simulated Razorpay (`success@razorpay`, card `4111 1111 1111 1111`), so no real money can move;
- the admin's **Simulate time**;
- the email outbox at `/api/v1/dev/outbox`.

The site never shows up in search engines: `robots.txt` disallows everything, and every response says `X-Robots-Tag: noindex`.

## 1. The VM
- **Size:** 2 vCPU, 4 GB RAM, 30 GB disk, Ubuntu 24.04 LTS. Memory limits in the compose file: API 1 GB, MySQL 768 MB, web 512 MB.
- **Firewall:** open 22 (SSH), 80 and 443 only.
- **DNS:** an A record (e.g. `uat.yourdomain.com`) pointing at the VM's public IP. Caddy needs it to get the certificate.
- **Docker:** install Docker Engine and the Compose plugin (https://docs.docker.com/engine/install/ubuntu/), then `sudo usermod -aG docker $USER` and log in again.

## 2. First setup on the VM (once)
```bash
git clone https://github.com/anantprakash01/Webinger_Social.git && cd Webinger_Social/deploy/uat
cp .env.example .env && nano .env     # fill in every value (see the comments)
```
- **Random values:** `openssl rand -base64 36`.
- **Site password hash:** `docker run --rm caddy:2.8 caddy hash-password --plaintext 'the-password'`. Keep the hash in single quotes in `.env`.

Then connect GitHub to the VM (§3). The first automatic deploy starts UAT.
- **First start:** Flyway creates the schema and the demo data loads.
- **Without CI:** `docker compose up -d --build` builds the images on the VM instead (about 10 minutes).
- **If the API stops with "Refusing to start with development settings":** a secret in `.env` is still a development value. Fix it and run `docker compose up -d` again.

To run the full end-to-end journey against UAT from a developer machine:
```bash
cd frontend
E2E_BASE_URL=https://uat.yourdomain.com E2E_BASIC_AUTH=tester:the-site-password npx playwright test
```

## 3. Automatic deploys (CI/CD)
Every merge into `main` goes through `.github/workflows/ci.yml`:
1. The four checks run.
2. The images are uploaded to GitHub's container registry: `ghcr.io/anantprakash01/collab-api` and `collab-web`, tagged with the commit.
3. When every check is green, **Deploy to UAT** connects to the VM over SSH. It moves the VM's copy of the repository to that commit, then runs `deploy.sh`, which:
   - downloads that commit's images;
   - restarts what changed (`docker compose up -d`);
   - reloads Caddy;
   - waits for the API and the web app;
   - records the commit in `deploy/uat/.deployed`.
4. The smoke checks run against the public address.

If anything fails, the job turns red and the previous version keeps running. A failed download stops before anything restarts.

**Connect GitHub to the VM (once).** On your laptop:
```bash
ssh-keygen -t ed25519 -f uat_deploy -N "" -C "github-actions-uat"   # a key only for deploys
ssh-copy-id -i uat_deploy.pub user@uat-vm                           # or add uat_deploy.pub to ~/.ssh/authorized_keys on the VM
ssh-keyscan -t ed25519 uat.yourdomain.com                           # the VM's identity, for UAT_SSH_KNOWN_HOSTS
```
In the GitHub repository, go to **Settings → Secrets and variables → Actions**.

Secrets (tab "Secrets"):

| Name | Value |
| --- | --- |
| `UAT_SSH_HOST` | `uat.yourdomain.com` (or the VM's IP) |
| `UAT_SSH_USER` | the VM user that owns the clone and is in the `docker` group |
| `UAT_SSH_KEY` | the whole content of the private key file `uat_deploy` |
| `UAT_SSH_KNOWN_HOSTS` | the line(s) printed by `ssh-keyscan` |
| `UAT_SITE_AUTH` | `tester:the-site-password`, for the smoke checks |

Variables (tab "Variables"):

| Name | Value |
| --- | --- |
| `UAT_URL` | `https://uat.yourdomain.com` |
| `UAT_DEPLOY` | `true`. Until it is set, the deploy job is skipped. Set it to `false` to pause deploys. |
| `UAT_APP_DIR` | optional; the clone's folder relative to the user's home (default `Webinger_Social`) |

Then delete `uat_deploy` and `uat_deploy.pub` from your laptop, or keep them in a password manager. To deploy without merging anything, open **Actions → CI → Run workflow** on `main`.

**Roll back.** Open an older run of CI on `main` in the Actions tab and choose **Re-run jobs → Deploy to UAT**: that commit's images go live again. Or, on the VM (`docker login ghcr.io` first if the packages are private):
```bash
cd Webinger_Social && git fetch && git checkout --detach <commit> && deploy/uat/deploy.sh <commit>
```
- **Which version is live:** `cat deploy/uat/.deployed`.
- **Database:** new Flyway migrations run when the API starts. A rollback doesn't undo a migration, so keep migrations backward compatible.
- **Downtime:** about 30–60 seconds while the API restarts.
- **Changed settings in `.env`:** run `docker compose up -d` in `deploy/uat`. Deploys never touch `.env`.

## 4. Testers
| What | Where |
| --- | --- |
| The app | `https://uat.yourdomain.com` (site password, then a demo account) |
| Emails sent by the app | `https://uat.yourdomain.com/mailpit/` (same site password) |
| API docs | `https://uat.yourdomain.com/api/v1/swagger-ui` |

Demo accounts: `brand@demo.test`, `creator@demo.test`, `admin@demo.test`, `newcreator@demo.test`, `unverified@demo.test`.

## 5. Monitoring (SSH tunnel)
```bash
ssh -L 3000:localhost:3000 -L 9090:localhost:9090 -L 9093:localhost:9093 user@uat-vm
```
Then open:
- **Grafana:** http://localhost:3000 (admin / `GRAFANA_ADMIN_PASSWORD`), dashboard "Webinger Collab — API";
- **Prometheus alerts:** http://localhost:9090/alerts;
- **Alertmanager:** http://localhost:9093.

To get alerts by email or Slack, add a receiver in `backend/monitoring/alertmanager.yml`.

## 6. Logs, backups, reset
```bash
docker compose logs -f backend        # JSON lines; each has the request's requestId (X-Request-Id header)
docker compose logs -f caddy frontend

# Database backup (e.g. a daily cron job):
docker compose exec -T mysql sh -c 'mysqldump -u root -p"$MYSQL_ROOT_PASSWORD" --single-transaction collab' | gzip > backup-$(date +%F).sql.gz
# Restore:
gunzip -c backup-YYYY-MM-DD.sql.gz | docker compose exec -T mysql sh -c 'mysql -u root -p"$MYSQL_ROOT_PASSWORD" collab'

# Start over with fresh demo data (deletes the UAT database and uploads):
docker compose down && docker volume rm collab-uat_mysql-data collab-uat_uploads && docker compose up -d
# Old images (deploy.sh already does this after each deploy):
docker image prune -f
```
Volumes that persist across restarts:
- `mysql-data` (database);
- `uploads` (pictures, deliverables);
- `caddy-data` (certificates; don't delete it, Let's Encrypt limits how often you can ask);
- `prometheus-data`, `grafana-data`.

## 7. Before using this for production
UAT is deliberately not production. Production needs:
- the `demo` profile turned off, and real Razorpay keys;
- S3 for uploads instead of the VM disk;
- SES or SendGrid for email instead of Mailpit;
- no site password, and `SITE_NOINDEX` removed;
- managed MySQL with backups;
- more than one API instance, which needs ShedLock and a Redis relay first.

See `frontend/CLAUDE.md` §17.
