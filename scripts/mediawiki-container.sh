#!/usr/bin/env bash
# Starts, stops and describes the throw-away MediaWikis of the Container tests.
#   up        start the containers, install each wiki once, print the API endpoints
#   down      remove the containers and all their data
#   url       print the first wiki's API endpoint
#   env       print export lines for eval: the endpoints, and the bot and account passwords
#             generated at install (for wiki n of 2 or more, every variable name ends in _n)
#   findings  print what the first wiki's install recorded as missing from its version
#             ({kind}\t{detail} lines), nothing when it recorded nothing
# Options, before or after the command:
#   --scan         the version scan's wiki instead: the compose project mediawiki4s-version-scan,
#                  one wiki (ExampleWiki) on the loopback port MEDIAWIKI4S_SCAN_PORT (8090); up
#                  refuses to start while that project has a container left from an earlier run
#                  (exit status 3: nothing was started) or cannot be listed (exit status 1)
#   --version {v}  (up only) the MediaWiki version, 1.27 to 1.48: the image mediawiki:{v}, or for
#                  1.48 the local mediawiki4s-scan/mediawiki:1.48 (scripts/version-scan.sh image);
#                  without it the image is MEDIAWIKI4S_CONTAINER_IMAGE, else mediawiki:1.43
# MEDIAWIKI4S_CONTAINER_WIKIS (1 to 3, default 1) is how many wikis up starts: wiki n is the service
# mediawiki (n = 1) or mediawiki{n}, named ExampleWiki, ExampleWiki2, ExampleWiki3, on the loopback
# port MEDIAWIKI4S_CONTAINER_PORT (8080), MEDIAWIKI4S_CONTAINER_PORT2 (8081) or
# MEDIAWIKI4S_CONTAINER_PORT3 (8082).
# With MEDIAWIKI4S_CONTAINER_TRACE=1 the script runs no docker, curl or sleep: each goes through run
# or fetch, which print it as `run {command…}` on a descriptor of their own (the commands' own
# redirections and the script's captures would swallow stdout), and a command whose output the
# script reads gets a stub answer: `compose ps` the services asked, `compose ps -a -q` nothing (an
# id with MEDIAWIKI4S_CONTAINER_TRACE_LEFTOVER=1), the environment file
# `export MEDIAWIKI4S_CONTAINER=1`, and the siteinfo check the sitename it looks for. A traced
# command that contains the text of MEDIAWIKI4S_CONTAINER_TRACE_FAIL fails.
set -euo pipefail
cd "$(dirname "$0")/.."
TRACE="${MEDIAWIKI4S_CONTAINER_TRACE:-}"
# The status of a scan's up refused over a leftover project.
LEFTOVER=3
if [ -n "$TRACE" ]; then exec 3>&1; fi

usage() {
  echo "usage: scripts/mediawiki-container.sh [--scan] up [--version {1.27 to 1.48}]|down|url|env|findings" >&2
  exit 2
}

COMMAND="" SCAN="" VERSION=""
while [ "$#" -gt 0 ]; do
  case "$1" in
    --scan) SCAN=1 ;;
    --version)
      if [ "$#" -lt 2 ]; then usage; fi
      VERSION="$2"
      if ! [[ "$VERSION" =~ ^1\.(2[7-9]|3[0-9]|4[0-8])$ ]]; then
        echo "mediawiki-container: version $VERSION is not in 1.27 to 1.48" >&2
        exit 2
      fi
      shift
      ;;
    up | down | url | env | findings)
      if [ -n "$COMMAND" ]; then usage; fi
      COMMAND="$1"
      ;;
    *) usage ;;
  esac
  shift
done
if [ -n "$VERSION" ] && [ "$COMMAND" != up ]; then usage; fi

# The project, the first wiki's port, the command that names this setup in messages, and the
# variables compose's up reads besides the environment (the image and, for the scan, the port).
PROJECT=mediawiki4s-mediawiki
PORT1="${MEDIAWIKI4S_CONTAINER_PORT:-8080}"
SELF=scripts/mediawiki-container.sh
UP_ENV=()
if [ -n "$VERSION" ]; then
  if [ "$VERSION" = 1.48 ]; then IMAGE=mediawiki4s-scan/mediawiki:1.48; else IMAGE="mediawiki:$VERSION"; fi
  UP_ENV+=("MEDIAWIKI4S_CONTAINER_IMAGE=$IMAGE")
fi
if [ -n "$SCAN" ]; then
  case "${MEDIAWIKI4S_CONTAINER_WIKIS:-1}" in
    1) ;;
    *)
      echo "mediawiki-container: --scan starts one wiki; MEDIAWIKI4S_CONTAINER_WIKIS must be unset or 1" >&2
      exit 2
      ;;
  esac
  PROJECT=mediawiki4s-version-scan
  PORT1="${MEDIAWIKI4S_SCAN_PORT:-8090}"
  SELF="scripts/mediawiki-container.sh --scan"
  # compose.yml publishes the first wiki on MEDIAWIKI4S_CONTAINER_PORT only.
  UP_ENV+=("MEDIAWIKI4S_CONTAINER_PORT=$PORT1")
  WIKIS=1
else
  WIKIS="${MEDIAWIKI4S_CONTAINER_WIKIS:-1}"
fi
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
    1) echo "$PORT1" ;;
    2) echo "${MEDIAWIKI4S_CONTAINER_PORT2:-8081}" ;;
    3) echo "${MEDIAWIKI4S_CONTAINER_PORT3:-8082}" ;;
  esac
}
sitename() { if [ "$1" -eq 1 ]; then echo ExampleWiki; else echo "ExampleWiki$1"; fi; }
suffix() { if [ "$1" -eq 1 ]; then echo ""; else echo "_$1"; fi; }
url() { echo "http://localhost:$(port "$1")/api.php"; }

# run {command…}: runs a command, or prints it and gives the answer the script reads of it.
run() {
  if [ -z "$TRACE" ]; then "$@"; return; fi
  echo "run $*" >&3
  local fail="${MEDIAWIKI4S_CONTAINER_TRACE_FAIL:-}"
  if [ -n "$fail" ] && [[ "$*" == *"$fail"* ]]; then return 1; fi
  case "$*" in
    *" ps -a -q") if [ -n "${MEDIAWIKI4S_CONTAINER_TRACE_LEFTOVER:-}" ]; then echo 0123456789ab; fi ;;
    *" ps --services "*) for n in $(seq 1 "$WIKIS"); do service "$n"; done ;;
    *" exec "*" cat /var/www/data/mediawiki4s.env") echo "export MEDIAWIKI4S_CONTAINER=1" ;;
  esac
}

# fetch {n}: wiki n's answer to a siteinfo query, or, traced, the sitename the check looks for.
fetch() {
  local endpoint
  endpoint="$(url "$1")?action=query&meta=siteinfo&format=json"
  if [ -z "$TRACE" ]; then curl -fsS "$endpoint"; return; fi
  echo "run curl -fsS $endpoint" >&3
  echo "\"sitename\":\"$(sitename "$1")\""
}

# The project name is given explicitly (the file's name: or the scan's), so an exported
# COMPOSE_PROJECT_NAME cannot point up, env or down --volumes at another project. The profile
# `more` makes the services of wikis 2 and 3 known to every command, so down removes them too.
compose() {
  run docker compose -p "$PROJECT" -f docker/mediawiki/compose.yml --profile more "$@"
}

# compose_up {service…}: starts the services, with the image and port chosen by the options.
compose_up() {
  if [ "${#UP_ENV[@]}" -eq 0 ]; then compose up -d "$@"; return; fi
  run env "${UP_ENV[@]}" docker compose -p "$PROJECT" -f docker/mediawiki/compose.yml \
    --profile more up -d "$@"
}

# A failed up leaves a half-installed wiki that the next up cannot repair; say how to start clean.
incomplete() {
  local again="up"
  if [ -n "$SCAN" ]; then again="--scan up"; fi
  echo "mediawiki-container: $1; the install is incomplete: run $SELF down, then $again, to start clean" >&2
  exit 1
}

# Waits for wiki n's web server, installs the wiki once and checks that its API answers.
install() {
  local n="$1" svc waited=0 body
  svc="$(service "$n")"
  until compose exec -T "$svc" curl -sS -o /dev/null http://localhost/ 2>/dev/null; do
    if [ "$waited" -ge 60 ]; then
      incomplete "the web server of $svc did not answer within 60 s"
    fi
    run sleep 1
    waited=$((waited + 1))
  done
  if ! compose exec -T -e "MEDIAWIKI4S_SERVER=http://localhost:$(port "$n")" \
    -e "MEDIAWIKI4S_SITENAME=$(sitename "$n")" -e "MEDIAWIKI4S_VARIABLE_SUFFIX=$(suffix "$n")" \
    "$svc" bash /setup.sh; then
    incomplete "the setup of $svc failed"
  fi
  # Read the whole answer first: grep -q in a pipeline may exit early and fail curl under pipefail.
  body="$(fetch "$n")" || body=""
  if ! grep -q "\"sitename\":\"$(sitename "$n")\"" <<<"$body"; then
    incomplete "$(url "$n") does not answer a siteinfo query as $(sitename "$n")"
  fi
}

# A scan's up starts only on an empty project: a container left by an earlier run (perhaps kept
# for inspection, perhaps of another version) is never removed or reused here. A project that
# cannot be listed is refused too, and a leftover gets a status of its own, LEFTOVER, so a caller
# knows that nothing was started.
refuse_leftover() {
  local ids
  if ! ids="$(compose ps -a -q)"; then
    echo "mediawiki-container: cannot list the containers of the scan project $PROJECT" >&2
    exit 1
  fi
  if [ -n "$ids" ]; then
    echo "mediawiki-container: a scan container is left from an earlier run: run $SELF down" >&2
    exit "$LEFTOVER"
  fi
}

# The local 1.48 image is built, never pulled.
require_image() {
  if [ "${IMAGE:-}" = mediawiki4s-scan/mediawiki:1.48 ] &&
    ! run docker image inspect "$IMAGE" > /dev/null 2>&1; then
    echo "mediawiki-container: the image $IMAGE is not present: build it with scripts/version-scan.sh image" >&2
    exit 1
  fi
}

up() {
  local services=() n
  if [ -n "$SCAN" ]; then refuse_leftover; fi
  require_image
  for n in $(seq 1 "$WIKIS"); do services+=("$(service "$n")"); done
  compose_up "${services[@]}"
  for n in $(seq 1 "$WIKIS"); do install "$n"; done
  for n in $(seq 1 "$WIKIS"); do url "$n"; done
}

# The environment file of every running wiki, the first one's first.
env_lines() {
  local running n
  running="$(compose ps --services --status running)"
  if ! grep -qx mediawiki <<<"$running"; then
    echo "mediawiki-container: no wiki is running: run $SELF up" >&2
    exit 1
  fi
  for n in 1 2 3; do
    if grep -qx "$(service "$n")" <<<"$running"; then
      compose exec -T "$(service "$n")" cat /var/www/data/mediawiki4s.env
    fi
  done
}

# The first wiki's findings file; a missing file is no finding, but a wiki that is not running
# (or an exec that fails) is an error.
findings() {
  if ! grep -qx mediawiki <<<"$(compose ps --services --status running)"; then
    echo "mediawiki-container: no wiki is running: run $SELF up" >&2
    exit 1
  fi
  # shellcheck disable=SC2016 # $1 belongs to the container's shell
  compose exec -T mediawiki sh -c '[ ! -e "$1" ] || cat "$1"' findings \
    /var/www/data/mediawiki4s.findings
}

case "$COMMAND" in
  up) up ;;
  down) compose down --volumes ;;
  url) url 1 ;;
  env) env_lines ;;
  findings) findings ;;
  *) usage ;;
esac
