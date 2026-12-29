#!/usr/bin/env bash
# Prints the folder with the extension Wikibase (scripts/extension-source.sh wikibase) and the
# libraries it needs, which the image of MediaWiki lacks: those that
# docker/wikitext/wikibase/composer.lock names, put there once by Composer in its own image, without
# running anything of theirs, and kept in the cache. The lock file is Composer's own for that commit,
# without the people it names and without the libraries for tests. Each library is of the commit that
# the lock file names; Composer has no checksum of them to compare.
#   scripts/wikibase-source.sh        prints the folder
#   scripts/wikibase-source.sh lock   writes the lock file anew, for another commit of the extension: of
#                                     each library only what is needed to have it, so nobody's name
# Exit status: 0 done, 1 a failure (nothing is kept), 2 a usage error.
set -euo pipefail

if [ "$#" -gt 1 ] || [ "${1-lock}" != lock ]; then
  echo "usage: scripts/wikibase-source.sh [lock]" >&2
  exit 2
fi
cd "$(dirname "$0")/.."

LOCK="$PWD/docker/wikitext/wikibase/composer.lock"
SOURCE="$(scripts/extension-source.sh wikibase)"
KEPT="$(dirname "$SOURCE")"

composer() { # {folder} {command and options}…
  local folder="$1"
  shift
  docker run --rm -u "$(id -u):$(id -g)" -e COMPOSER_HOME=/tmp/composer -v "$folder:/app" composer:2 \
    "$@" --no-scripts --no-plugins --ignore-platform-reqs --no-interaction --no-progress --quiet >&2
}

if [ "$#" -eq 1 ]; then
  WORK="$(mktemp -d)"
  STAGED="$(mktemp "$LOCK.XXXXXX")"
  trap 'rm -rf "$WORK" "$STAGED"' EXIT
  trap 'exit 1' INT TERM HUP
  cp "$SOURCE/composer.json" "$WORK/"
  composer "$WORK" update --no-install || {
    echo "wikibase-source: Composer made no lock file" >&2
    exit 1
  }
  python3 -I - "$WORK/composer.lock" > "$STAGED" << 'END'
import json, sys
KEPT = {"name", "version", "source", "dist", "require", "require-dev", "replace", "provide", "suggest",
        "type", "extra", "autoload", "license", "published-time"}
lock = json.load(open(sys.argv[1], encoding="utf-8"))
lock["packages-dev"] = []
lock["packages"] = [{k: v for k, v in one.items() if k in KEPT} for one in lock["packages"]]
print(json.dumps(lock, indent=4, ensure_ascii=False))
END
  # Whole or not at all; mktemp makes a file that only its owner can read.
  chmod "$(printf '%o' $((0666 & ~$(umask))))" "$STAGED"
  mv -f "$STAGED" "$LOCK"
  printf '%s\n' "$LOCK"
  exit 0
fi

OUT="$KEPT/with-libraries-$(basename "$SOURCE" | cut -c1-12)-$(sha256sum < "$LOCK" | cut -c1-12)"
if [ ! -d "$OUT" ]; then
  WORK="$(mktemp -d "$KEPT/.part.XXXXXX")"
  trap 'rm -rf "$WORK"' EXIT
  trap 'exit 1' INT TERM HUP
  cp -r "$SOURCE" "$WORK/source"
  cp "$LOCK" "$WORK/source/composer.lock"
  composer "$WORK/source" install --no-dev || {
    echo "wikibase-source: the libraries could not be had" >&2
    exit 1
  }
  # Another run may have been faster; its folder is the same.
  mv -T "$WORK/source" "$OUT" 2> /dev/null || [ -d "$OUT" ]
fi
printf '%s\n' "$OUT"
