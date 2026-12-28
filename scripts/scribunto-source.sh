#!/usr/bin/env bash
# Prints the folder with the source of Scribunto, MediaWiki's extension for Lua modules, as it is at
# one commit of its branch REL1_47: downloaded once, checked, and kept in the cache. The files of
# mediawiki4s-wikitext-lua (scripts/scribunto-files.sh) and the wiki that they are compared with
# (scripts/wikitext-truth.sh) are both of this commit. To take another, change COMMIT and SHA256.
# Exit status: 0 done, 1 a failure (nothing is kept), 2 a usage error.
set -euo pipefail

COMMIT=dd9f03d3c410917c1c43b79efa830d8a4eb5135c
SHA256=222a18bfc81749d49c1599cf0009067f5452a22af8e1ffef8907c1826e5e979d
SOURCE="https://github.com/wikimedia/mediawiki-extensions-Scribunto"
AGENT="mediawiki4s (https://github.com/UkrainianWiki/mediawiki4s)"

if [ "$#" -ne 0 ]; then
  echo "usage: scripts/scribunto-source.sh" >&2
  exit 2
fi

KEPT="${XDG_CACHE_HOME:-$HOME/.cache}/mediawiki4s/scribunto"
OUT="$KEPT/$COMMIT"
if [ ! -d "$OUT" ]; then
  mkdir -p "$KEPT"
  WORK="$(mktemp -d "$KEPT/.part.XXXXXX")"
  trap 'rm -rf "$WORK"' EXIT
  curl -sSfL --max-time 120 -A "$AGENT" -o "$WORK/archive.tar.gz" "$SOURCE/archive/$COMMIT.tar.gz"
  echo "$SHA256  $WORK/archive.tar.gz" | sha256sum --check --status || {
    echo "scribunto-source: the archive is not the one that was pinned" >&2
    exit 1
  }
  mkdir "$WORK/source"
  tar -xzf "$WORK/archive.tar.gz" -C "$WORK/source" --strip-components=1
  # Another run may have been faster; its folder is the same.
  mv -T "$WORK/source" "$OUT" 2> /dev/null || [ -d "$OUT" ]
fi
printf '%s\n' "$OUT"
