#!/usr/bin/env bash
# What a list module of MediaWiki answers, from made-up rows that go through MediaWiki's own code.
#   facts {module}…                     write target/binding-rows/query+{module}.json: which prop values
#                                       bring each key, its types, when it is missing, its columns
#   check [--files {folder}] {module}…  ask for each field and group of query+{module}.tsv with its own
#                                       prop values only, and print what it then reads otherwise than
#                                       from a request for everything, as {group}.{key}: {state} as {state};
#                                       a key of the file that is in no row is a failure; where nothing
#                                       is wrong or left out, it writes `# checked: {fingerprint}` into
#                                       the file, for the generator, and else takes an old one out
#   self-test                           both, with known answers; takes about seven minutes
# The modules are those of docker/mediawiki/rows/modules/. Each call has a container of its own: no
# network, no port, six CPUs; it is removed at the end, and ends by itself when this script is killed.
# No value of an answer is written or printed: key names, types, states, counts and column names only.
# Exit status: 0 done; 2 a usage error; 1 a failure or, of check, a difference.
set -euo pipefail
FROM="$PWD"
cd "$(dirname "$0")/.."

SELF=scripts/binding-rows.sh
IMAGE=mediawiki:1.47
TOOL=docker/mediawiki/rows
OUT=target/binding-rows
FILES=codegen/src/main/resources/bindings/core
READERS=(anonymous sysop suppressor)
LONGEST_SECONDS=7200
NAME="mediawiki4s-binding-rows-$$-$RANDOM$RANDOM"

usage() {
  echo "usage: $SELF facts {module}… | check [--files {folder}] {module}… | self-test" >&2
  exit 2
}

fail() {
  echo "binding-rows: $1" >&2
  exit 1
}

# Every module has to be there before anything is started.
known() {
  local module
  for module in "$@"; do
    if ! [[ "$module" =~ ^[a-z]+$ ]] || [ ! -f "$TOOL/modules/$module.php" ]; then
      echo "binding-rows: no file $TOOL/modules/$module.php" >&2
      exit 2
    fi
  done
}

# Docker writes the container's id to a file once it has made it. So a signal at any time finds it, and a
# container of this name that another run made is never removed.
remove() {
  if [ -s "$MADE/id" ]; then docker rm -f "$(cat "$MADE/id")" > /dev/null 2>&1 || true; fi
  rm -rf "$MADE"
}

inside() { docker exec "$NAME" "$@"; }

start() {
  MADE="$(mktemp -d)"
  trap remove EXIT
  trap 'exit 130' INT
  trap 'exit 143' TERM
  docker run -d --rm --name "$NAME" --cidfile "$MADE/id" --network none --cpus 6 --memory 8g --shm-size 1g \
    -v "$PWD/$TOOL:/rows:ro" --entrypoint sleep "$IMAGE" "$LONGEST_SECONDS" > /dev/null
  local before=$SECONDS
  inside bash /rows/install.sh
  echo "installed in $((SECONDS - before)) s"
}

# run_all {facts|check} {module}: both ways and all readers side by side.
run_all() {
  local way reader failed=0 pids=() pid ways
  # The variable is PHP's.
  # shellcheck disable=SC2016
  ways="$(inside php -r 'require "/rows/load.php";
    echo givenFor( $argv[1] )["rowMethod"] === null ? "requests" : "method requests";' "$2")" ||
    fail "the file of the module $2 can't be read"
  for way in $ways; do
    for reader in "${READERS[@]}"; do
      # The requests change a database, so each run has a copy of its own, in memory.
      # shellcheck disable=SC2016
      inside sh -c 'export ROWS_DATABASE="/dev/shm/$2-$4"
        cp -r /var/www/data "$ROWS_DATABASE"
        php /var/www/html/maintenance/run.php /rows/run.php "$1" "$2" "$3" "$4"
        status=$?
        rm -rf "$ROWS_DATABASE"
        exit "$status"' run "$1" "$way" "$2" "$reader" &
      pids+=("$!")
    done
  done
  for pid in "${pids[@]}"; do wait "$pid" || failed=1; done
  [ "$failed" = 0 ] || fail "a run of query+$2 failed"
}

facts() {
  local module part before status=0
  mkdir -p "$OUT"
  for module in "$@"; do
    before=$SECONDS
    echo "query+$module"
    rm -f "$OUT/query+$module.json"
    inside php /rows/count.php "$module"
    run_all facts "$module"
    if inside php /rows/merge.php facts "$module"; then
      # Under another name until it is whole: a run that is cut off leaves nothing that looks like facts.
      # The name is this run's own, as another may write the same module.
      part="$OUT/query+$module.json.$NAME.part"
      docker cp -q "$NAME:/tmp/out/query+$module.json" "$part"
      sync "$part"
      mv "$part" "$OUT/query+$module.json"
    else
      status=1
    fi
    echo "  $((SECONDS - before)) s"
  done
  return "$status"
}

# check {folder} {module}…
check() {
  local folder="$1" module before file part status=0
  shift
  for module in "$@"; do
    before=$SECONDS
    echo "query+$module"
    inside mkdir -p /tmp/files
    file="$folder/query+$module.tsv"
    cp "$file" "$MADE/given.tsv"
    docker cp -q "$MADE/given.tsv" "$NAME:/tmp/files/query+$module.tsv"
    inside php /rows/read.php "$module" || { status=1; continue; }
    run_all check "$module"
    inside php /rows/merge.php check "$module" || status=1
    docker cp -q "$NAME:/tmp/files/query+$module.tsv" "$MADE/noted.tsv"
    if ! cmp -s "$file" "$MADE/given.tsv"; then
      echo "binding-rows: $file was changed during the check, so nothing is noted in it" >&2
      status=1
    elif ! cmp -s "$file" "$MADE/noted.tsv"; then
      part="$file.$NAME.part"
      cp "$MADE/noted.tsv" "$part"
      mv "$part" "$file"
    fi
    echo "  $((SECONDS - before)) s"
  done
  return "$status"
}

self_test() {
  local modules=(logevents recentchanges usercontribs allusers) printed folder expected files
  inside mkdir -p /tmp/files
  docker cp -q codegen/src/test/resources/bindings/example.tsv "$NAME:/tmp/files/example.tsv"
  inside php /rows/self-test.php parts
  facts "${modules[@]}"
  inside php /rows/self-test.php facts
  # The check writes into the files.
  files="$MADE/self-test"
  cp -r "$TOOL/self-test" "$files"
  # The second has `patrolled`, for which an anonymous reader may not ask.
  check "$files/right" logevents usercontribs || fail "the check finds a fault in a right file"
  for folder in logevents usercontribs; do
    [ "$(grep -cE '^# checked: [0-9a-f]{16}$' "$files/right/query+$folder.tsv")" = 1 ] ||
      fail "the check does not note that query+$folder is right"
  done
  if printed="$(check "$files/misleading" logevents)"; then
    fail "the check finds nothing in a file whose group misleads"
  fi
  ! grep -q "^# checked" "$files/misleading/query+logevents.tsv" || fail "a file whose group misleads is noted as right"
  echo "$printed"
  grep -qx 'hidden.userhidden: true as absent' <<< "$printed" ||
    fail "the check does not report hidden.userhidden"
  while IFS='|' read -r folder expected; do
    if printed="$(check "$files/$folder" logevents 2>&1)"; then
      fail "the check finds nothing in the file of $folder"
    fi
    grep -qF "query+logevents$expected" <<< "$printed" || fail "the check of $folder prints: $printed"
  done <<'FILES'
misspelt|: titel is in no row, so it is not checked
no-group|.tsv: the head `default` names `titel`, which is no group
no-parent|.tsv: params.example: there is no line of params
twice|.tsv: the key title twice
opaque|.tsv: params.nosuchkey: nothing inside params is checked
FILES
  echo "self-test passed"
}

COMMAND="${1:-}"
[ "$#" -gt 0 ] && shift
case "$COMMAND" in
  facts)
    [ "$#" -gt 0 ] || usage
    known "$@"
    start
    facts "$@"
    ;;
  check)
    if [ "${1:-}" = --files ]; then
      [ "$#" -gt 1 ] || usage
      # A folder is named as the caller sees it.
      case "$2" in /*) FILES="$2" ;; *) FILES="$FROM/$2" ;; esac
      shift 2
    fi
    [ "$#" -gt 0 ] || usage
    known "$@"
    for module in "$@"; do
      [ -f "$FILES/query+$module.tsv" ] || { echo "binding-rows: no file $FILES/query+$module.tsv" >&2; exit 2; }
    done
    start
    check "$FILES" "$@"
    ;;
  self-test)
    [ "$#" = 0 ] || usage
    start
    self_test
    ;;
  *) usage ;;
esac
