#!/usr/bin/env bash
# Asks the Lua of MediaWiki 1.47, its LuaSandbox, what chunks of Lua give, in a throw-away container
# without network. See wikitext/CONTRIBUTING.md, "The wikitext parser".
#   run {in.jsonl} {out.jsonl}   from lines {"id","lua"} to the same lines with "results", each
#                                 `{type}:{text}`, or "error" or "stopped"
#   save {seed}                   writes the file of the specs: the chunks of cases.jsonl beside it
#                                 and 1,000 random ones of RandomLua (through sbt)
# The chunks are shared among 4 processes.
# Exit status: 0 done, 1 a failure, 2 a usage error.
set -euo pipefail
HERE="$PWD"
cd "$(dirname "$0")/.."

IMAGE=mediawiki:1.47
PARTS=4
CHUNKS=wikitext/lua/src/test/resources/lua

usage() {
  echo "usage: scripts/lua-truth.sh run {in.jsonl} {out.jsonl} | save {seed}" >&2
  exit 2
}

# absolute {file}: as seen from the folder in which the script was started.
absolute() {
  case "$1" in
    /*) printf '%s\n' "$1" ;;
    *) printf '%s\n' "$HERE/$1" ;;
  esac
}

WORK="$(mktemp -d)"
STAGED=""
trap 'rm -rf "$WORK" ${STAGED:+"$STAGED"}' EXIT

# lines {file}: counted by awk, since the last line may have no end.
lines() { awk 'END { print NR }' "$1"; }

# asked {in} {out}: Lua's answers to the chunks of {in}, in their order, which come to {out} whole.
asked() {
  local part pid pids=() parts=()
  for ((part = 0; part < PARTS; part++)); do
    awk -v part="$part" -v of="$PARTS" 'NR % of == (part + 1) % of' "$1" |
      docker run --rm -i --network none -v "$PWD/docker/wikitext:/lua:ro" "$IMAGE" \
        php -d display_errors=stderr /lua/lua.php > "$WORK/part$part" &
    pids+=("$!")
    parts+=("$WORK/part$part")
  done
  for pid in "${pids[@]}"; do
    wait "$pid" || {
      echo "lua-truth: Lua gave no answer" >&2
      exit 1
    }
  done
  paste -d '\n' "${parts[@]}" | sed '/^$/d' > "$WORK/out"
  if [ "$(lines "$1")" -ne "$(lines "$WORK/out")" ]; then
    echo "lua-truth: Lua did not answer to every chunk" >&2
    exit 1
  fi
  # A copy that is cut leaves what was there.
  STAGED="$(mktemp "$2.XXXXXX")"
  cp "$WORK/out" "$STAGED"
  # mktemp makes a file that only its owner can read.
  chmod "$(printf '%o' $((0666 & ~$(umask))))" "$STAGED"
  mv -f "$STAGED" "$2"
  STAGED=""
}

case "${1:-}" in
  run)
    if [ "$#" -ne 3 ]; then usage; fi
    asked "$(absolute "$2")" "$(absolute "$3")"
    ;;
  save)
    if [ "$#" -ne 2 ] || ! [[ "$2" =~ ^[0-9]{1,18}$ ]]; then usage; fi
    main=ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.WriteLua
    sbt -batch "wikitextLua/Test/runMain $main $2 1000 $WORK/random" > "$WORK/sbt.log" 2>&1 || {
      cat "$WORK/sbt.log" >&2
      exit 1
    }
    cat "$CHUNKS/cases.jsonl" "$WORK/random" > "$WORK/in"
    asked "$WORK/in" "$CHUNKS/lua-5.1.jsonl"
    ;;
  *) usage ;;
esac
