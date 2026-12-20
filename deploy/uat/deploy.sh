#!/usr/bin/env bash
# Puts one commit's Docker images live on UAT. Runs on the VM; the repository must already be at that commit
# (CI does `git checkout --detach <sha>` first, so the compose file and Caddyfile match the images).
#
#   deploy/uat/deploy.sh <git-commit-sha>
#
# The images come from GitHub's container registry, built and tested by CI (.github/workflows/ci.yml).
# CI passes a short-lived GitHub token on stdin to download them; it is signed out again at the end, so no
# credentials stay on the VM. Run by hand (e.g. a rollback), sign in first if the packages are private:
#   docker login ghcr.io -u <github-user>     (password: a token with read:packages)
set -euo pipefail
cd "$(dirname "$0")"

SHA="${1:?usage: deploy/uat/deploy.sh <git commit sha>}"
REGISTRY="${IMAGE_REGISTRY:-ghcr.io/anantprakash01}"

# A token on stdin (CI over SSH): sign in to the registry for this deploy only.
if [ ! -t 0 ]; then
  TOKEN="$(cat)"
  if [ -n "$TOKEN" ]; then
    printf '%s' "$TOKEN" | docker login ghcr.io -u github-actions --password-stdin > /dev/null
    trap 'docker logout ghcr.io > /dev/null 2>&1 || true' EXIT
  fi
fi

echo "==> Downloading the images for $SHA"
for app in api web; do
  docker pull -q "$REGISTRY/collab-$app:$SHA"
  # The compose file runs collab-api:uat and collab-web:uat; the previous ones become unused and are pruned below.
  docker tag "$REGISTRY/collab-$app:$SHA" "collab-$app:uat"
  docker rmi -f "$REGISTRY/collab-$app:$SHA" > /dev/null
done

echo "==> Starting the new version (database migrations run as the API starts)"
docker compose up -d --remove-orphans
# The Caddyfile is mounted from the repository, so a changed one needs a reload (harmless when unchanged).
docker compose exec -T caddy caddy reload --config /etc/caddy/Caddyfile > /dev/null

echo "==> Waiting for the API and the web app"
healthy() {
  local health
  health="$(docker compose exec -T caddy wget -qO- http://backend:8080/api/v1/actuator/health 2> /dev/null || true)"
  [[ "$health" == *'"UP"'* ]] \
    && docker compose exec -T caddy wget -qO /dev/null http://frontend:3000/robots.txt 2> /dev/null
}
for _ in $(seq 1 60); do
  if healthy; then
    echo "$SHA" > .deployed
    docker image prune -f > /dev/null
    echo "==> UAT is running $SHA"
    exit 0
  fi
  sleep 3
done

echo "!! The new version did not become healthy within 3 minutes. Last API log lines:"
docker compose logs --tail 80 backend
exit 1
