#!/usr/bin/env bash
# Prints the folder with the extension Wikibase (scripts/extension-source.sh wikibase) and the
# libraries it needs, which the image of MediaWiki lacks: those that
# docker/wikitext/wikibase/composer.lock names, put there once by Composer in its own image, without
# running anything of theirs, and kept in the cache. The lock file is Composer's own for that commit,
# without the people it names and without the libraries for tests.
# Exit status: 0 done, 1 a failure (nothing is kept), 2 a usage error.
set -euo pipefail

if [ "$#" -ne 0 ]; then
  echo "usage: scripts/wikibase-source.sh" >&2
  exit 2
fi
cd "$(dirname "$0")/.."

LOCK="$PWD/docker/wikitext/wikibase/composer.lock"
SOURCE="$(scripts/extension-source.sh wikibase)"
KEPT="$(dirname "$SOURCE")"
OUT="$KEPT/with-libraries-$(basename "$SOURCE" | cut -c1-12)-$(sha256sum < "$LOCK" | cut -c1-12)"
if [ ! -d "$OUT" ]; then
  WORK="$(mktemp -d "$KEPT/.part.XXXXXX")"
  trap 'rm -rf "$WORK"' EXIT
  trap 'exit 1' INT TERM HUP
  cp -r "$SOURCE" "$WORK/source"
  cp "$LOCK" "$WORK/source/composer.lock"
  docker run --rm -u "$(id -u):$(id -g)" -e COMPOSER_HOME=/tmp/composer -v "$WORK/source:/app" \
    composer:2 install --no-dev --no-scripts --no-plugins --ignore-platform-reqs \
    --no-interaction --no-progress --quiet >&2 || {
    echo "wikibase-source: the libraries could not be had" >&2
    exit 1
  }
  # Another run may have been faster; its folder is the same.
  mv -T "$WORK/source" "$OUT" 2> /dev/null || [ -d "$OUT" ]
fi
printf '%s\n' "$OUT"
