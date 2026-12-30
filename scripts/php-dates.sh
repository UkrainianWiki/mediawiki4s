#!/usr/bin/env bash
# Asks the PHP of MediaWiki 1.47 how it reads dates, in a throw-away container without network whose
# clock stands at 2026-01-02 03:04:05 UTC. See wikitext/CONTRIBUTING.md, "The wikitext parser".
#   read {in.jsonl} {out.jsonl}   from lines with a text each, as JSON, to lines {"text","seconds"}:
#                                 the seconds since 1970, or null for what is no date
#   save {seed}                   writes the file of PhpDateSpec: the dates of cases.jsonl beside it
#                                 and 2,000 random ones of RandomDates (through sbt)
#   zones                         writes the short names of zones that PhpZones reads
# Exit status: 0 done, 1 a failure, 2 a usage error.
set -euo pipefail
HERE="$PWD"
cd "$(dirname "$0")/.."

IMAGE=mediawiki:1.47
STOPPED_AT=1767323045
DATES=wikitext/expand/src/test/resources/dates
ZONES=wikitext/expand/src/main/resources/ua/org/wikimedia/mediawiki4s/wikitext/expand/zones.tsv

usage() {
  echo "usage: scripts/php-dates.sh read {in.jsonl} {out.jsonl} | save {seed} | zones" >&2
  exit 2
}

# absolute {file}: as seen from the folder in which the script was started.
absolute() {
  case "$1" in
    /*) printf '%s\n' "$1" ;;
    *) printf '%s\n' "$HERE/$1" ;;
  esac
}

# php {arguments of dates.php}: the clock is made in the container, whose image has a compiler.
php() {
  docker run --rm -i --network none -e "STOPPED_AT=$STOPPED_AT" \
    -v "$PWD/docker/wikitext:/dates:ro" "$IMAGE" bash -c \
    'gcc -shared -fPIC -o /tmp/clock.so /dates/clock.c &&
      LD_PRELOAD=/tmp/clock.so exec php /dates/dates.php "$@"' dates "$@" || {
    echo "php-dates: PHP gave no answer" >&2
    return 1
  }
}

WORK="$(mktemp -d)"
STAGED=""
trap 'rm -rf "$WORK" ${STAGED:+"$STAGED"}' EXIT

# asked {in} {out}: PHP's answers to the dates of {in}, one for each, which come to {out} whole.
asked() {
  php < "$1" > "$WORK/out"
  # Counted by awk, since the last line may have no end.
  if [ "$(awk 'END { print NR }' "$1")" -ne "$(wc -l < "$WORK/out")" ]; then
    echo "php-dates: PHP did not answer to every date" >&2
    exit 1
  fi
  publish "$2"
}

# publish {file}: a copy that is cut leaves what was there.
publish() {
  STAGED="$(mktemp "$1.XXXXXX")"
  cp "$WORK/out" "$STAGED"
  # mktemp makes a file that only its owner can read.
  chmod "$(printf '%o' $((0666 & ~$(umask))))" "$STAGED"
  mv -f "$STAGED" "$1"
  STAGED=""
}

case "${1:-}" in
  read)
    if [ "$#" -ne 3 ]; then usage; fi
    asked "$(absolute "$2")" "$(absolute "$3")"
    ;;
  save)
    if [ "$#" -ne 2 ] || ! [[ "$2" =~ ^[0-9]{1,18}$ ]]; then usage; fi
    main=ua.org.wikimedia.mediawiki4s.wikitext.expand.WriteDates
    sbt -batch "wikitextExpand/Test/runMain $main $2 2000 $WORK/random" > "$WORK/sbt.log" 2>&1 || {
      cat "$WORK/sbt.log" >&2
      exit 1
    }
    cat "$DATES/cases.jsonl" "$WORK/random" > "$WORK/in"
    asked "$WORK/in" "$DATES/php-8.3.jsonl"
    ;;
  zones)
    if [ "$#" -ne 1 ]; then usage; fi
    php --zones < /dev/null > "$WORK/out"
    mkdir -p "$(dirname "$ZONES")"
    publish "$ZONES"
    ;;
  *) usage ;;
esac
