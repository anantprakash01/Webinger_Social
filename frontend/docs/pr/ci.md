# CI: every pull request is checked automatically (GitHub Actions)

## Why
Until now, all checks ran by hand on one laptop before each merge. Nothing stopped a pull request from being merged with a failing test, a broken contract or a Dockerfile that no longer builds. This adds the first step of CI/CD: an automatic check on every pull request. Automatic deployment to UAT comes in a later PR.

## What changes
- **`.github/workflows/ci.yml`** runs on every pull request, every push to `main`, and by hand (Actions → CI → Run workflow). It has four jobs that run in parallel:

| Job | What it runs | About |
| --- | --- | --- |
| Backend tests | `./mvnw verify`: all JUnit + MockMvc tests on H2 | 5 min |
| Frontend checks | `npm ci`, lint, `check:contract`, `npm test`, `npm run build:http` (type check + the same build as the image) | 4 min |
| End-to-end journeys | the full Playwright journey in mock mode, then the API JAR with the h2 profile and the same journey against it | 10 min |
| Docker images build | `backend/Dockerfile` and `frontend/Dockerfile`, built but not pushed | 6 min (less once cached) |

- **When a newer push arrives,** the run still going on that branch is cancelled.
- **If a job fails,** CI keeps what's needed to find out why for 7 days: backend test reports, Playwright traces and the API log.
- **Caches:** Maven and npm downloads, and the Docker layers (GitHub Actions cache), are reused between runs.
- **Permissions:** the workflow can only read the repository. It pushes nothing and needs no secrets.

## Checks
- **Every command in the workflow was run locally, exactly as written:**
  - `./mvnw -B -ntp verify`: 296 tests pass;
  - lint, `check:contract`, 310 tests and `build:http` all pass;
  - the JAR with the h2 profile answers `/api/v1/actuator/health` after about 16 s.
- **The YAML parses:** 4 jobs.
- **The first real run happens on GitHub when this PR opens.** Its result shows on the PR page.

## After merging (on GitHub, once)
**Settings → Branches → Add branch ruleset** (or a "branch protection rule") for `main`:
- require a pull request before merging;
- require these status checks to pass: **Backend tests**, **Frontend checks**, **End-to-end journeys**, **Docker images build**;
- block force pushes.

The checks only appear in the list after they have run once, so add them after this PR's first run.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
