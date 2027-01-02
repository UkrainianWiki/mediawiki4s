#!/usr/bin/env bash
# Prints the folder with the source of an extension of MediaWiki, as it is at one commit of its
# branch REL1_47: downloaded once, checked, and kept in the cache.
#   scribunto   Lua modules: the files of mediawiki4s-wikitext-lua (scripts/scribunto-files.sh)
#   cldr        the names of languages: its table of them (scripts/wikitext-truth.sh save-languages)
#   jsonconfig  tables of Commons, for modules
#   kartographer  maps, <mapframe> and <maplink>
#   geodata     coordinates, {{#coordinates:}}
#   geocrumbs, insider, relatedarticles, wikidatapagebanner, pageassessments
#               functions that a page calls and that write nothing in it, as {{#isin:}}
#   disambiguator  a switch of an extension, __DISAMBIG__
#   labeledsectiontransclusion  parts of pages: {{#lst:}}, {{#lstx:}}, {{#lsth:}} and <section>
#   math        formulas: the table of commands and its tests (scripts/math-files.sh); the wiki that the
#               tests are compared with has the extension of the image itself, the same but for
#               translations
#   templatestyles  the Lua library of styles of templates (scripts/scribunto-files.sh); the wiki that
#               the tests are compared with has the extension of the image itself
#   wikibase    what pages take from Wikidata; it needs libraries too: scripts/wikibase-source.sh
# The wiki that mediawiki4s-wikitext-lua is compared with (scripts/wikitext-truth.sh) has the
# first three, Kartographer only for cases with maps, GeoData only for those with coordinates,
# the six after it only for those with silent functions, LabeledSectionTransclusion only for those
# with sections, ProofreadPage only for those with scans, and Wikibase for these and in its mode
# `wikidata`. To take another commit, change COMMIT and SHA256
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
  geocrumbs)
    REPOSITORY=mediawiki-extensions-GeoCrumbs
    COMMIT=98dd9861135ad56760d784e46ec315bce13368a2
    SHA256=386754e36dc5e02dbe7226344d14d0d4e0bdbb922ec545c5bb0545505dca24e3
    ;;
  insider)
    REPOSITORY=mediawiki-extensions-Insider
    COMMIT=037108457e0aa9ef390fdd635b14cae5c1e42cd1
    SHA256=d419e8cf785f7efd1ba5f88808b84874bdf1bd028274fd94a4d18df1b31918bb
    ;;
  relatedarticles)
    REPOSITORY=mediawiki-extensions-RelatedArticles
    COMMIT=a559afcf946070115f0281bcccb3077a601c8577
    SHA256=2e6cdbe4f355531b8311685a058922f5f10c2d620a2cb096cda5446a8265ce04
    ;;
  wikidatapagebanner)
    REPOSITORY=mediawiki-extensions-WikidataPageBanner
    COMMIT=96cb88f34c52eb63fc4bcc9611eb73ecba249414
    SHA256=c54ffac8930dd3c3de2b15786724af5c8d1cb744387cf6420da5663f5547041c
    ;;
  pageassessments)
    REPOSITORY=mediawiki-extensions-PageAssessments
    COMMIT=ab5421edffb9762c92656a5b02f2c9010732daf6
    SHA256=474303ba22a4544a1da3bd246af0d8dff7a7aca0746841031f508ce9546c13d4
    ;;
  disambiguator)
    REPOSITORY=mediawiki-extensions-Disambiguator
    COMMIT=b5b25b1611be34238906ff085206f17e2c97fd07
    SHA256=cdd4f861eb0a7b45b0652ce9674048adc3bc9c8d0a3111814f4d46ae7664ad1f
    ;;
  labeledsectiontransclusion)
    REPOSITORY=mediawiki-extensions-LabeledSectionTransclusion
    COMMIT=4343d886b1d9c3cc80c894e9a4fafca379612b14
    SHA256=7db0e9961fac9197d74c17885b0f4e5836420826940f052383402285e15e4629
    ;;
  proofreadpage)
    REPOSITORY=mediawiki-extensions-ProofreadPage
    COMMIT=806cb9b3f6e0080f6618108e420c79f7c5b52990
    SHA256=5d83acb9ff1e5e4ded0d4996a50791b9787a6327d4c6dbeb41952dc2c95a4c6b
    ;;
  math)
    REPOSITORY=mediawiki-extensions-Math
    COMMIT=f2a0a12962950c1e1978239006b6690fbb8da1e7
    SHA256=e388f358a1e0f50f97166b80a3aca6e87895736efd689213ffcb704d5e2d83a9
    ;;
  templatestyles)
    REPOSITORY=mediawiki-extensions-TemplateStyles
    COMMIT=a2dafa101708785838ab1654110816ec138546ec
    SHA256=b453af1c2b0951bcf0d43563d3ea70d2707243e4e92172fa8fa9599b17d8db6d
    ;;
  wikibase)
    REPOSITORY=mediawiki-extensions-Wikibase
    COMMIT=551f71f0ea5a44eb83663fe24cb13761ca9db330
    SHA256=d2ade739fbc28c81ca4fca1fc5b810dafb3dce5064b46d8d8cae7daa9f391946
    ;;
  *) NAME="" ;;
esac
if [ "$#" -ne 1 ] || [ -z "$NAME" ]; then
  echo "usage: scripts/extension-source.sh scribunto|cldr|jsonconfig|kartographer|geodata|geocrumbs|insider|relatedarticles|wikidatapagebanner|pageassessments|disambiguator|labeledsectiontransclusion|proofreadpage|math|templatestyles|wikibase" >&2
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
