#!/usr/bin/env bash
# Prints the folder with the source of an extension of MediaWiki, as it is at one commit of its
# branch REL1_47: downloaded once, checked, and kept in the cache.
#   scribunto   Lua modules: the files of mediawiki4s-wikitext-lua (scripts/scribunto-files.sh)
#   cldr        the names of languages: its table of them (scripts/wikitext-truth.sh save-languages)
#   jsonconfig  tables of Commons, for modules
#   kartographer  maps, <mapframe> and <maplink>
#   geodata     coordinates, {{#coordinates:}}
#   wikibase    what pages take from Wikidata; it needs libraries too: scripts/wikibase-source.sh
# The wiki that mediawiki4s-wikitext-lua is compared with (scripts/wikitext-truth.sh) has the
# first three, Kartographer only for cases with maps, GeoData only for those with coordinates, and
# Wikibase only in its mode `wikidata`. To take another commit, change COMMIT and SHA256
# (of Wikibase, its lock file too: scripts/wikibase-source.sh lock).
# Exit status: 0 done, 1 a failure (nothing is kept), 2 a usage error.
set -euo pipefail

NAME="${1:-}"
case "$NAME" in
  scribunto)
    REPOSITORY=mediawiki-extensions-Scribunto
    COMMIT=dd9f03d3c410917c1c43b79efa830d8a4eb5135c
    SHA256=222a18bfc81749d49c1599cf0009067f5452a22af8e1ffef8907c1826e5e979d
    ;;
  cldr)
    REPOSITORY=mediawiki-extensions-cldr
    COMMIT=a9b93c49539bc09537040a0338c99643cb82c4b2
    SHA256=a7a7f3cbe136871469ae0488d0cc1067adf14531b2e860d2e2f6d312f0e6aac0
    ;;
  jsonconfig)
    REPOSITORY=mediawiki-extensions-JsonConfig
    COMMIT=b75e250423fefdf6b9a8201b0243368611b36d4a
    SHA256=207d48bc34e2dc169282368ea127a87f45cf440cf06d04e060c2255684897e36
    ;;
  kartographer)
    REPOSITORY=mediawiki-extensions-Kartographer
    COMMIT=f07cb83abaa84a4249204145085d597c3a790fa4
    SHA256=df7c316306e0918fc6cd56feac65f357f56c8d0b5dae1212a2fc34a8d2341478
    ;;
  geodata)
    REPOSITORY=mediawiki-extensions-GeoData
    COMMIT=f25cffb0661892a25a64a6ce0fca5c8f887a6a16
    SHA256=f9993ca3e6a6848d5f407998c7651d7966367cbcea9ea5a277d5259d84decc88
    ;;
  wikibase)
    REPOSITORY=mediawiki-extensions-Wikibase
    COMMIT=551f71f0ea5a44eb83663fe24cb13761ca9db330
    SHA256=d2ade739fbc28c81ca4fca1fc5b810dafb3dce5064b46d8d8cae7daa9f391946
    ;;
  *) NAME="" ;;
esac
if [ "$#" -ne 1 ] || [ -z "$NAME" ]; then
  echo "usage: scripts/extension-source.sh scribunto|cldr|jsonconfig|kartographer|geodata|wikibase" >&2
  exit 2
fi
SOURCE="https://github.com/wikimedia/$REPOSITORY"
AGENT="mediawiki4s (https://github.com/UkrainianWiki/mediawiki4s)"

KEPT="${XDG_CACHE_HOME:-$HOME/.cache}/mediawiki4s/$NAME"
OUT="$KEPT/$COMMIT"
if [ ! -d "$OUT" ]; then
  mkdir -p "$KEPT"
  WORK="$(mktemp -d "$KEPT/.part.XXXXXX")"
  trap 'rm -rf "$WORK"' EXIT
  curl -sSfL --max-time 120 -A "$AGENT" -o "$WORK/archive.tar.gz" "$SOURCE/archive/$COMMIT.tar.gz"
  echo "$SHA256  $WORK/archive.tar.gz" | sha256sum --check --status || {
    echo "extension-source: the archive is not the one that was pinned" >&2
    exit 1
  }
  mkdir "$WORK/source"
  tar -xzf "$WORK/archive.tar.gz" -C "$WORK/source" --strip-components=1
  # Another run may have been faster; its folder is the same.
  mv -T "$WORK/source" "$OUT" 2> /dev/null || [ -d "$OUT" ]
fi
printf '%s\n' "$OUT"
