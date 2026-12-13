#!/usr/bin/env bash
# Starts, stops and describes the throw-away MediaWiki of the Container tests.
#   up    start the container, install the wiki once, print the API endpoint
#   down  remove the container and all its data
#   url   print the API endpoint
#   env   print export lines for eval: the endpoint, and the bot and account passwords generated at install
set -euo pipefail
cd "$(dirname "$0")/.."

PORT="${MEDIAWIKI4S_CONTAINER_PORT:-8080}"
URL="http://localhost:${PORT}/api.php"

# The project name is given explicitly (equal to the file's name:), so an exported
# COMPOSE_PROJECT_NAME cannot point up, env or down --volumes at another project.
compose() { docker compose -p mediawiki4s-mediawiki -f docker/mediawiki/compose.yml "$@"; }

# A failed up leaves a half-installed wiki that the next up cannot repair; say how to start clean.
incomplete() {
  echo "mediawiki-container: $1; the install is incomplete: run scripts/mediawiki-container.sh down, then up, to start clean" >&2
  exit 1
}

up() {
  compose up -d
  local waited=0
  until compose exec -T mediawiki curl -sS -o /dev/null http://localhost/ 2>/dev/null; do
    if [ "$waited" -ge 60 ]; then
      incomplete "the web server did not answer within 60 s"
    fi
    sleep 1
    waited=$((waited + 1))
  done
  if ! compose exec -T -e "MEDIAWIKI4S_SERVER=http://localhost:${PORT}" mediawiki bash /setup.sh; then
    incomplete "the wiki setup failed"
  fi
  # Read the whole answer first: grep -q in a pipeline may exit early and fail curl under pipefail.
  local body
  body="$(curl -fsS "${URL}?action=query&meta=siteinfo&format=json")" || body=""
  if ! grep -q '"sitename"' <<<"$body"; then
    incomplete "${URL} does not answer a siteinfo query"
  fi
  echo "$URL"
}

case "${1:-}" in
  up) up ;;
  down) compose down --volumes ;;
  url) echo "$URL" ;;
  env) compose exec -T mediawiki cat /var/www/data/mediawiki4s.env ;;
  *)
    echo "usage: scripts/mediawiki-container.sh up|down|url|env" >&2
    exit 2
    ;;
esac
