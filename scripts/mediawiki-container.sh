#!/usr/bin/env bash
# Starts, stops and describes the throw-away MediaWikis of the Container tests.
#   up    start the containers, install each wiki once, print the API endpoints
#   down  remove the containers and all their data
#   url   print the first wiki's API endpoint
#   env   print export lines for eval: the endpoints, and the bot and account passwords generated at
#         install (for wiki n of 2 or more, every variable name ends in _n)
# MEDIAWIKI4S_CONTAINER_WIKIS (1 to 3, default 1) is how many wikis up starts: wiki n is the service
# mediawiki (n = 1) or mediawiki{n}, named ExampleWiki, ExampleWiki2, ExampleWiki3, on the loopback
# port MEDIAWIKI4S_CONTAINER_PORT (8080), MEDIAWIKI4S_CONTAINER_PORT2 (8081) or
# MEDIAWIKI4S_CONTAINER_PORT3 (8082).
set -euo pipefail
cd "$(dirname "$0")/.."

WIKIS="${MEDIAWIKI4S_CONTAINER_WIKIS:-1}"
case "$WIKIS" in
  1 | 2 | 3) ;;
  *)
    echo "mediawiki-container: MEDIAWIKI4S_CONTAINER_WIKIS must be 1, 2 or 3" >&2
    exit 2
    ;;
esac

# Wiki n's service, port, sitename and variable suffix.
service() { if [ "$1" -eq 1 ]; then echo mediawiki; else echo "mediawiki$1"; fi; }
port() {
  case "$1" in
    1) echo "${MEDIAWIKI4S_CONTAINER_PORT:-8080}" ;;
    2) echo "${MEDIAWIKI4S_CONTAINER_PORT2:-8081}" ;;
    3) echo "${MEDIAWIKI4S_CONTAINER_PORT3:-8082}" ;;
  esac
}
sitename() { if [ "$1" -eq 1 ]; then echo ExampleWiki; else echo "ExampleWiki$1"; fi; }
suffix() { if [ "$1" -eq 1 ]; then echo ""; else echo "_$1"; fi; }
url() { echo "http://localhost:$(port "$1")/api.php"; }

# The project name is given explicitly (equal to the file's name:), so an exported
# COMPOSE_PROJECT_NAME cannot point up, env or down --volumes at another project. The profile
# `more` makes the services of wikis 2 and 3 known to every command, so down removes them too.
compose() {
  docker compose -p mediawiki4s-mediawiki -f docker/mediawiki/compose.yml --profile more "$@"
}

# A failed up leaves a half-installed wiki that the next up cannot repair; say how to start clean.
incomplete() {
  echo "mediawiki-container: $1; the install is incomplete: run scripts/mediawiki-container.sh down, then up, to start clean" >&2
  exit 1
}

# Waits for wiki n's web server, installs the wiki once and checks that its API answers.
install() {
  local n="$1" svc endpoint waited=0 body
  svc="$(service "$n")"
  endpoint="$(url "$n")"
  until compose exec -T "$svc" curl -sS -o /dev/null http://localhost/ 2>/dev/null; do
    if [ "$waited" -ge 60 ]; then
      incomplete "the web server of $svc did not answer within 60 s"
    fi
    sleep 1
    waited=$((waited + 1))
  done
  if ! compose exec -T -e "MEDIAWIKI4S_SERVER=http://localhost:$(port "$n")" \
    -e "MEDIAWIKI4S_SITENAME=$(sitename "$n")" -e "MEDIAWIKI4S_VARIABLE_SUFFIX=$(suffix "$n")" \
    "$svc" bash /setup.sh; then
    incomplete "the setup of $svc failed"
  fi
  # Read the whole answer first: grep -q in a pipeline may exit early and fail curl under pipefail.
  body="$(curl -fsS "${endpoint}?action=query&meta=siteinfo&format=json")" || body=""
  if ! grep -q "\"sitename\":\"$(sitename "$n")\"" <<<"$body"; then
    incomplete "${endpoint} does not answer a siteinfo query as $(sitename "$n")"
  fi
}

up() {
  local services=() n
  for n in $(seq 1 "$WIKIS"); do services+=("$(service "$n")"); done
  compose up -d "${services[@]}"
  for n in $(seq 1 "$WIKIS"); do install "$n"; done
  for n in $(seq 1 "$WIKIS"); do url "$n"; done
}

# The environment file of every running wiki, the first one's first.
env_lines() {
  local running n
  running="$(compose ps --services --status running)"
  if ! grep -qx mediawiki <<<"$running"; then
    echo "mediawiki-container: no wiki is running: run scripts/mediawiki-container.sh up" >&2
    exit 1
  fi
  for n in 1 2 3; do
    if grep -qx "$(service "$n")" <<<"$running"; then
      compose exec -T "$(service "$n")" cat /var/www/data/mediawiki4s.env
    fi
  done
}

case "${1:-}" in
  up) up ;;
  down) compose down --volumes ;;
  url) url 1 ;;
  env) env_lines ;;
  *)
    echo "usage: scripts/mediawiki-container.sh up|down|url|env" >&2
    exit 2
    ;;
esac
