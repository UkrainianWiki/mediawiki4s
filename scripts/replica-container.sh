#!/usr/bin/env bash
# Starts, stops and describes the two throw-away MariaDB servers that stand for Wikimedia's wiki
# replicas in the Container tests of mediawiki4s-replicas.
#   up     start both servers, fill them and wait until both answer
#   env    print export lines for eval: MEDIAWIKI4S_CONTAINER, the two ports, and the account with
#          the password made by up. Never print or save its output
#   down   remove the servers and all their data
# The servers listen on the loopback interface: main on MEDIAWIKI4S_REPLICA_MAIN_PORT (13306) and
# links, for Commons' links tables, on MEDIAWIKI4S_REPLICA_LINKS_PORT (13307).
# Exit status: 0 done; 2 a usage error; 3 up refused because the project has a container or cannot be
# listed (nothing was started); 1 any other failure (up may have started containers: run down).
set -euo pipefail
cd "$(dirname "$0")/.."

SELF=scripts/replica-container.sh
SERVERS=(main links)
WAIT_SECONDS=60
NOT_STARTED=3

usage() {
  echo "usage: $SELF up|env|down" >&2
  exit 2
}

# The project is named here, so an exported COMPOSE_PROJECT_NAME cannot point down at another one.
compose() { docker compose -p mediawiki4s-replicas -f docker/replicas/compose.yml "$@"; }

incomplete() {
  echo "replica-container: $1; run $SELF down, then up, to start clean" >&2
  exit 1
}

# Waits until a server takes connections over the network, which the image's first start, on a server
# for its own set-up, does not.
wait_for() {
  local waited=0
  until compose exec -T "$1" healthcheck.sh --connect --innodb_initialized > /dev/null 2>&1; do
    if [ "$waited" -ge "$WAIT_SECONDS" ]; then
      incomplete "the server $1 did not answer within $WAIT_SECONDS s"
    fi
    sleep 1
    waited=$((waited + 1))
  done
}

up() {
  local ids password server main links
  if ! ids="$(compose ps -a -q)"; then
    echo "replica-container: cannot list the containers" >&2
    exit "$NOT_STARTED"
  fi
  if [ -n "$ids" ]; then
    echo "replica-container: the servers are there already: run $SELF down first" >&2
    exit "$NOT_STARTED"
  fi
  if ! compose up -d "${SERVERS[@]}"; then incomplete "the servers did not start"; fi
  for server in "${SERVERS[@]}"; do wait_for "$server"; done
  password="$(od -An -N16 -tx1 /dev/urandom | tr -d ' \n')"
  # The password goes through the standard input, so no list of processes shows it.
  for server in "${SERVERS[@]}"; do
    if ! compose exec -T "$server" bash /replicas/setup.sh "$server" <<< "$password"; then
      incomplete "the set-up of $server failed"
    fi
  done
  if ! main="$(port main)" || ! links="$(port links)"; then
    incomplete "a server has no port on the loopback interface"
  fi
  echo "main: 127.0.0.1:$main"
  echo "links: 127.0.0.1:$links"
}

# The loopback port that a running server has; fails when it has none.
port() {
  local address found
  address="$(compose port "$1" 3306)" || return 1
  found="${address##*:}"
  [[ "$found" =~ ^[1-9][0-9]*$ ]] || return 1
  echo "$found"
}

env_lines() {
  local main links password server
  if ! main="$(port main 2> /dev/null)" || ! links="$(port links 2> /dev/null)"; then
    echo "replica-container: the servers are not running: run $SELF up" >&2
    exit 1
  fi
  # setup.sh writes the password last, so a server without it is not set up.
  for server in "${SERVERS[@]}"; do
    if ! password="$(compose exec -T "$server" cat /root/replica.password 2> /dev/null)" ||
      [ -z "$password" ]; then
      incomplete "the server $server is not set up"
    fi
  done
  echo "export MEDIAWIKI4S_CONTAINER=1"
  echo "export MEDIAWIKI4S_REPLICA_MAIN_PORT=$main"
  echo "export MEDIAWIKI4S_REPLICA_LINKS_PORT=$links"
  echo "export MEDIAWIKI4S_REPLICA_USER=replica"
  echo "export MEDIAWIKI4S_REPLICA_PASSWORD=$password"
}

if [ "$#" -ne 1 ]; then usage; fi
case "$1" in
  up) up ;;
  env) env_lines ;;
  down) compose down --volumes ;;
  *) usage ;;
esac
