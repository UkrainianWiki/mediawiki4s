#!/usr/bin/env bash
# Asks MediaWiki 1.47 how it reads wikitext, in a throw-away wiki of its own without network, which
# is removed at the end. See wikitext/CONTRIBUTING.md, "The wikitext parser".
#   trees {in.jsonl} {out.jsonl}  from lines {"id","text"} to lines {"id","text","tree"}: the
#                                 preprocessor's tree of each text, in the form of TreeJson
#   transcluded {in.jsonl} {out.jsonl}
#                                 the same with "transcluded":true in each line: the trees of the
#                                 texts as the pages get them that call them as templates
#   links {in.jsonl} {out.jsonl}  from the same lines to lines {"id","text","links"}: the text with
#                                 each template call as `x`, and the links, files and categories
#                                 that MediaWiki records for it; the first line {"site"} tells the
#                                 wiki's namespaces, interwiki prefixes and protocols
#   elements {in.jsonl} {out.jsonl} [en]
#                                 from the lines of parser-features/cases/trees.jsonl to the same with
#                                 "tree" and "transcluded", as the modes of these names give them, and
#                                 "links", the titles that `links` finds by their types; the first line
#                                 tells what the wiki of `expand` tells of itself
#   tidy {in.jsonl} {out.jsonl}   from lines {"id","html"} to lines {"id","html","tidied"}: the HTML
#                                 with its badly nested tags repaired, as the last step of a page
#   filter {in.jsonl} {out.jsonl} from lines {"id","text"} to lines {"id","text","filtered"}: the text
#                                 without the tags and attributes that a page may not have
#   passes {in.jsonl} {out.jsonl} from lines {"id","pass","text"} to the same with "given", what one step
#                                 of the parser makes of the text: tables, rules, switches, quotes,
#                                 headings or blocks
#   html {in.jsonl} {out.jsonl} [{language}]  from lines {"id","title","text","pages"} to the same with "html",
#                                 the page as it is viewed, without contents box and edit links, its
#                                 headings, the links, languages, categories and addresses that
#                                 it has, and the files that it shows ("shown"); "files" of a line
#                                 has the wiki's files (Truth.php);
#                                 "magicLinks":true in a line has RFC, PMID and ISBN link,
#                                 and "wikimedia":true Wikimedia's settings of Cite
#                                 and of TemplateStyles
#                                 With "maps":true in every line, which html and wikidata take, the
#                                 wiki has maps too (Kartographer), and each line gets "maps", what a
#                                 browser is told beside its HTML; "revision" of a line is the number
#                                 of its saved text; with "groups":true too the wiki has groups of maps
#                                 and coloured numbers, as Wikivoyage has
#                                 With "coordinates":true in every line, which expand takes too, it has
#                                 GeoData, and each line gets "coordinates" and "allCoordinates"
#                                 With "silent":true in every line, which expand takes too, it has the
#                                 functions that write nothing in a page, as {{#isin:}} and
#                                 {{SHORTDESC:}}, for which it has Wikibase too
#                                 "messages" of a line, which expand takes too, has texts of the
#                                 interface by their keys, null for one that the wiki lacks
#                                 With "math":true in every line, which html and wikidata take, it has
#                                 formulas (Math), in Wikimedia's mode unless a line has "mathMode"
#                                 With "imagemap":true in every line, which html and wikidata take, it
#                                 has the image's own ImageMap
#                                 With "poem":true in every line, which html and wikidata take, it has
#                                 the image's own Poem
#                                 With "lst":true in every line, which expand and boxes take too, it
#                                 has LabeledSectionTransclusion: {{#lst:}}, {{#lstx:}}, {{#lsth:}} and <section>
#                                 With "scans":true in every line, which html alone takes, it has
#                                 ProofreadPage: <pages>, <pagelist> and <pagequality>, and the functions of
#                                 "lst" too. A book is a file with "pages", its index page one of "pages",
#                                 and each line gets "works", what the wiki's API tells of the index pages
#                                 With "extracts":true in every line it has the image's own TextExtracts
#                                 with what Wikimedia's wikis add to its settings, and each line gets the
#                                 page's text: "extract" with headings as in wikitext, "plain" with
#                                 plain ones, and "intro", what stands before the first heading
#   extracts {in.jsonl} {out.jsonl}  from lines {"id","html"} to the same with these three, of HTML
#                                 as the mode html gives it
#   boxes {in.jsonl} {out.jsonl} [{language}] from the same lines to the same with "sections", as action=parse
#                                 tells them, and "views": the page's HTML with its contents box
#                                 ("box"), with only the box's place ("place") and with neither
#                                 ("none"), each also with its links for editing ("box-links");
#                                 "wrapper" of a line is the class of a <div> around it
#   wikidata {in.jsonl} {out.jsonl} [en]  from the same lines, after a first line {"entities":[…]} with
#                                 items and properties as wbgetentities writes them (formatversion=2),
#                                 a redirect as {"id":"Q5","redirect":"Q6"}, to the same with "html" and
#                                 its kin, and "usage", what the page took from which item
#                                 ("Q2#L.uk"). A page belongs to the item that has its title as the link to
#                                 ukwiki (with `en`, enwiki). The wiki's line tells the
#                                 values that it could not have, by type ("leftOut"). Without items the
#                                 first line is {"entities":[]}. Every property that a statement names
#                                 has to be there: a page shows an error for one that is not, and
#                                 stderr tells which are not. "usage" has every property of an item that
#                                 a page read, where Wikimedia's tables have at most ten and then `C`
#   formulas {in.jsonl} {out.jsonl}
#                                 from lines {"id","tex","attributes"} to the same with "html", the
#                                 formula as the extension Math writes it in an English wiki, and
#                                 "categories": Truth.php. About 1,000 formulas a second
#   names {in.jsonl} {out.jsonl} [{language}]
#                                 from lines {"id","kind","name","as","title","text","pages"}, cases of
#                                 parser-features/, to the same with "judged", whether this wiki has
#                                 the name, and, when it has, "given": the page expanded ("as":"text"),
#                                 its HTML ("html") or that with all that a skin adds, the title
#                                 above it and its switches ("view"). The wiki has the extensions of
#                                 the image that bring names, and the content language given, `uk`
#                                 without one; the first line tells of the wiki, with its
#                                 "extensions" and "judged", the names that it has
#   parsers {in.jsonl} {out.jsonl} [{language}]
#                                 from the same lines to the same with "judged" and, for a name that the
#                                 wiki has, "classic" and "parsoid", the HTML of the page by each parser.
#                                 A line without "kind" and "name", a probe of parser-features/, has
#                                 no "judged", and with "as":"text" also "expanded"
#   api {in.jsonl} {out.jsonl} [en]
#                                 from lines {"id","query"} to the same with "answer", what the
#                                 wiki's API answers to that query string, and "error", the code in
#                                 its header; a line {"saved":[{"title","text"}]} has the pages that
#                                 are saved first, and gets their ids; with "math":true in every request
#                                 the wiki has formulas, in Wikimedia's mode
#   official {in.jsonl} {out.jsonl}
#                                 from the cases of parser-features/official.py, pages of the wikis of
#                                 parser-features/official/site.json, to a line {"site",…} for each of
#                                 these wikis, what it tells of itself, and for each case two lines
#                                 {"id","expanded"}, what two processes gave for it, with "html" for a
#                                 case that has it
#   save {seed} {out.jsonl} [{more.jsonl}]
#                                 writes the saved trees of SavedTreesSpec: a first line with
#                                 MediaWiki's version and the seed, then the trees of 3,000 texts of
#                                 Generated (through sbt) and of the texts of more.jsonl, in that
#                                 order, as many as fit in 2 MB
#   save-transcluded {seed} {out.jsonl} [{more.jsonl}]
#                                 the same for transcluded texts: 1,000 of Generated's texts full of
#                                 <noinclude> and its kin, as many as fit in 1 MB
#   expand {in.jsonl} {out.jsonl} [{language}]
#                                 from lines {"id","title","text","pages"}, a page and the texts of
#                                 the wiki's other pages by their titles, to the same lines with
#                                 "expanded", "defaultSort" and "displayTitle": the page with its
#                                 templates expanded, in an Ukrainian wiki with ParserFunctions and
#                                 Scribunto, or in one of the language given; the first line tells what the wiki
#                                 tells of itself
#   languages {in.jsonl} {out.jsonl}
#                                 from lines {"id","calls","pages"} to the same after a line of what the
#                                 wiki tells of itself, and behind them lines {"id","code","given"}: what
#                                 each call gives in each language that MediaWiki knows; `$code` in a call
#                                 is the language's code, "numerals":false writes the digits 0 to 9 alone.
#                                 "codes" names the languages to ask in, not all; "numbers" as for expand
#                                 (Truth.php). The file that it wrote may be given again
#   save-expansions {seed} {out.jsonl} [en]
#                                 writes the file of SavedExpansionsSpec: the wiki's line, the cases
#                                 of cases.jsonl beside it and as many of 1,000 random pages of
#                                 Pages (through sbt) as fit in 1 MB; with `en` the cases of
#                                 cases-en.jsonl alone, in an English wiki
#   save-modules {out.jsonl}      writes the file of SavedModulesSpec: the same for the pages with Lua
#                                 modules of the cases.jsonl beside it
#   save-wikidata {out.jsonl} [{language}]  writes the file of SavedWikidataSpec: the pages of cases.jsonl beside
#                                 it expanded, with "usage", what each took from the items that the
#                                 file begins with; a page may read 20 of them there. "order" beside
#                                 "entities" is the text of the wiki's page with the order of properties.
#                                 With a language, that of WikidataLanguagesSpec: the pages of
#                                 cases-languages.jsonl on a wiki in it
#   save-languages {out.tsv} {folder}  writes the table of languages of mediawiki4s-wikitext-lua: what
#                                 MediaWiki, with the extension cldr, knows of each (Languages.php),
#                                 beside it names/en.tsv and names/uk.tsv, what cldr calls the
#                                 languages in these two, and in the folder {language}.tsv for each
#                                 language in which it has names (mediawiki4s-wikitext-language-names)
#   css {in.jsonl} {out.jsonl}    from lines {"id","css"} to the same with "filtered", the style sheet
#                                 as TemplateStyles lets it through, null for one refused whole, and
#                                 "errors", the keys of what it finds wrong, with their places
#   save-style-grammar {out.tsv}  writes the table of what a style sheet may have, for
#                                 mediawiki4s-wikitext-html (StyleGrammar.php)
#   save-numbers {out.tsv}        writes the table of digits of mediawiki4s-wikitext-html: those of each
#                                 language that does not number as English (Numbers.php)
#   save-language-rules {out.tsv}  writes the rules of numbers, words and dates of each language, for
#                                 mediawiki4s-wikitext-expand (LanguageRules.php)
#   save-link-rules {out.jsonl}   writes the file of LinkRulesSpec: what each of MediaWiki's own languages takes
#                                 into a link of the text beside it (LinkRules.php)
# The texts are shared among 4 processes of the one container.
# Exit status: 0 done; 2 a usage error; 3 refused before anything was started (an input that cannot
# be read, no folder for the output, no docker); 1 any other failure. The output is written only
# when the status is 0.
set -euo pipefail
HERE="$PWD"
cd "$(dirname "$0")/.."

IMAGE=mediawiki:1.47
NAME="mediawiki4s-wikitext-truth-$$"
PARTS=4
NOT_STARTED=3

usage() {
  echo "usage: scripts/wikitext-truth.sh trees|transcluded|links|tidy|filter|passes|css|extracts {in.jsonl} {out.jsonl}" >&2
  echo "       scripts/wikitext-truth.sh expand|html|boxes {in.jsonl} {out.jsonl} [{language}]" >&2
  echo "       scripts/wikitext-truth.sh elements|api|wikidata {in.jsonl} {out.jsonl} [en]" >&2
  echo "       scripts/wikitext-truth.sh languages|formulas {in.jsonl} {out.jsonl}" >&2
  echo "       scripts/wikitext-truth.sh names {in.jsonl} {out.jsonl} [{language}]" >&2
  echo "       scripts/wikitext-truth.sh parsers {in.jsonl} {out.jsonl} [{language}]" >&2
  echo "       scripts/wikitext-truth.sh official {in.jsonl} {out.jsonl}" >&2
  echo "       scripts/wikitext-truth.sh save|save-transcluded {seed} {out.jsonl} [{more.jsonl}]" >&2
  echo "       scripts/wikitext-truth.sh save-expansions {seed} {out.jsonl} [en]" >&2
  echo "       scripts/wikitext-truth.sh save-modules {out.jsonl}" >&2
  echo "       scripts/wikitext-truth.sh save-wikidata {out.jsonl} [{language}]" >&2
  echo "       scripts/wikitext-truth.sh save-languages {out.tsv} {folder}" >&2
  echo "       scripts/wikitext-truth.sh save-numbers {out.tsv}" >&2
  echo "       scripts/wikitext-truth.sh save-language-rules {out.tsv}" >&2
  echo "       scripts/wikitext-truth.sh save-link-rules {out.jsonl}" >&2
  exit 2
}

fail() {
  echo "wikitext-truth: $1" >&2
  exit "${2:-1}"
}

# A path as the caller wrote it, seen from the repository's root.
absolute() {
  case "$1" in
    /*) printf '%s\n' "$1" ;;
    *) printf '%s\n' "$HERE/$1" ;;
  esac
}

readable() {
  if [ ! -r "$1" ] || [ -d "$1" ]; then fail "cannot read $1" "$NOT_STARTED"; fi
}

COMMAND="${1:-}" SEED="" IN="" MORE="" WIKI=uk BY_BOTH="" MAPS="" GROUPS_OF_MAPS="" COORDINATES="" SILENT="" IMAGE_MAPS="" POEMS="" EXTRACTS="" FORMULAS="" SECTIONS="" SCANS=""
# The wiki of the mode names, where each page is shown by both parsers.
if [ "$COMMAND" = parsers ]; then
  COMMAND=names BY_BOTH=1
fi
case "$COMMAND" in
  elements | api | wikidata | save-expansions)
    if [ "$#" -eq 4 ] && [ "$4" = en ]; then
      WIKI=en
      set -- "$1" "$2" "$3"
    fi
    ;;
  names | expand | html | boxes)
    if [ "$#" -eq 4 ]; then
      if ! [[ "$4" =~ ^[a-z]{2,3}(-[a-z]+)*$ ]]; then usage; fi
      WIKI="$4"
      set -- "$1" "$2" "$3"
    fi
    ;;
esac
case "$COMMAND" in
  trees | transcluded | links | elements | tidy | filter | passes | expand | html | boxes | names | api | css | extracts | formulas | wikidata | languages | official)
    if [ "$#" -ne 3 ]; then usage; fi
    IN="$(absolute "$2")"
    OUT="$(absolute "$3")"
    readable "$IN"
    ;;
  save | save-transcluded)
    if [ "$#" -lt 3 ] || [ "$#" -gt 4 ]; then usage; fi
    SEED="$2"
    if ! [[ "$SEED" =~ ^(0|[1-9][0-9]{0,17})$ ]]; then usage; fi
    OUT="$(absolute "$3")"
    if [ "$#" -eq 4 ]; then
      MORE="$(absolute "$4")"
      readable "$MORE"
    fi
    ;;
  save-expansions)
    if [ "$#" -ne 3 ]; then usage; fi
    SEED="$2"
    if ! [[ "$SEED" =~ ^(0|[1-9][0-9]{0,17})$ ]]; then usage; fi
    OUT="$(absolute "$3")"
    SUFFIX=""
    if [ "$WIKI" = en ]; then SUFFIX=-en; fi
    MORE="$PWD/wikitext/expand/src/test/resources/expansions/cases$SUFFIX.jsonl"
    readable "$MORE"
    ;;
  save-modules)
    if [ "$#" -ne 2 ]; then usage; fi
    OUT="$(absolute "$2")"
    MORE="$PWD/wikitext/lua/src/test/resources/modules/cases.jsonl"
    readable "$MORE"
    ;;
  save-wikidata)
    if [ "$#" -lt 2 ] || [ "$#" -gt 3 ]; then usage; fi
    OUT="$(absolute "$2")"
    MORE="$PWD/wikitext/wikidata/src/test/resources/wikidata/cases.jsonl"
    # Values of items are written in the language of the wiki.
    if [ "$#" -eq 3 ]; then
      if ! [[ "$3" =~ ^[a-z]{2,3}(-[a-z]+)*$ ]]; then usage; fi
      WIKI="$3"
      MORE="$PWD/wikitext/wikidata/src/test/resources/wikidata/cases-languages.jsonl"
    fi
    readable "$MORE"
    ;;
  save-languages)
    if [ "$#" -ne 3 ]; then usage; fi
    OUT="$(absolute "$2")"
    NAMES="$(absolute "$3")"
    if [ ! -d "$NAMES" ]; then fail "no folder $NAMES" "$NOT_STARTED"; fi
    ;;
  save-numbers | save-language-rules | save-link-rules | save-style-grammar)
    if [ "$#" -ne 2 ]; then usage; fi
    OUT="$(absolute "$2")"
    ;;
  *) usage ;;
esac
if [ "$COMMAND" = wikidata ] &&
  ! awk '/^{"query":\{/ || !NF { next } { found = /^{"entities":/; exit } END { exit !found }' "$IN"; then
  fail "the first line of $IN has no items: {\"entities\":[…]}" "$NOT_STARTED"
fi
# Whether the cases have "{name}":true, all or none; there may be spaces around the colon. An answer
# has "maps" and "coordinates" in the place of these.
all_with() {
  local setting="\"$1\"[[:space:]]*:[[:space:]]*\(true\|{\"modules\"\|\[\)"
  if ! grep -q "$setting" "$IN"; then return 1; fi
  # Not `grep -q`, which ends at the first find: the commands before it would fail by the closed pipe.
  if grep -v '^{"query":{\|^{"entities":\|^{"saved":' "$IN" | grep '[^[:space:]]' | grep -v "$setting" > /dev/null; then
    fail "some lines of $IN have \"$1\":true and others do not" "$NOT_STARTED"
  fi
}
if [ "$COMMAND" = formulas ]; then WIKI=en FORMULAS=1; fi
# Cases with maps, coordinates, image maps, poems, formulas, silent functions, sections, scans or extracts
# have a wiki of their own, so that the answers to all others stay as they are.
case "$COMMAND" in
  html | wikidata)
    if all_with maps; then MAPS=1; fi
    if all_with groups; then GROUPS_OF_MAPS=1; fi
    if all_with coordinates; then COORDINATES=1; fi
    if all_with imagemap; then IMAGE_MAPS=1; fi
    if all_with math; then FORMULAS=1; fi
    if all_with poem; then POEMS=1; fi
    ;;
  expand) if all_with coordinates; then COORDINATES=1; fi ;;
  api) if all_with math; then FORMULAS=1; fi ;;
esac
case "$COMMAND" in
  html)
    if all_with extracts; then EXTRACTS=1; fi
    if all_with scans; then SCANS=1; fi
    ;;
  extracts) EXTRACTS=1 ;;
esac
case "$COMMAND" in
  html | expand) if all_with silent; then SILENT=1; fi ;;
esac
case "$COMMAND" in
  html | expand | boxes) if all_with lst; then SECTIONS=1; fi ;;
esac
# A part of a scan is put in by {{#lst:}}.
if [ -n "$SCANS" ]; then SECTIONS=1; fi
if [ ! -d "$(dirname "$OUT")" ]; then fail "no folder $(dirname "$OUT")" "$NOT_STARTED"; fi
if ! docker version > /dev/null 2>&1; then fail "docker does not answer" "$NOT_STARTED"; fi

WORK="$(mktemp -d)" || fail "no temporary folder could be made"
STARTED=""
STAGED=""
cleanup() {
  if [ -n "$STAGED" ]; then rm -f "$STAGED"; fi
  if [ -n "$STARTED" ]; then docker rm -f "$NAME" > /dev/null 2>&1 || true; fi
  rm -rf "$WORK"
}
trap cleanup EXIT
trap 'exit 1' INT TERM HUP

# Starts the container and installs the wiki. Its administrator's password is made in the container
# and is never printed or kept.
start() {
  local mounts=()
  case "$COMMAND" in
    expand | elements | html | boxes | names | api | wikidata | languages | official | save-expansions | save-modules | save-wikidata | save-languages)
      # The image has a Scribunto of its own, which is older than the files of wikitext/lua.
      SCRIBUNTO="$(scripts/extension-source.sh scribunto)" || fail "Scribunto could not be had"
      CLDR="$(scripts/extension-source.sh cldr)" || fail "cldr could not be had"
      JSONCONFIG="$(scripts/extension-source.sh jsonconfig)" || fail "JsonConfig could not be had"
      mounts=(
        -v "$SCRIBUNTO:/var/www/html/extensions/Scribunto:ro"
        -v "$CLDR:/var/www/html/extensions/cldr:ro"
        -v "$JSONCONFIG:/var/www/html/extensions/JsonConfig:ro"
      )
      ;;
  esac
  if [ "$COMMAND" = wikidata ] || [ "$COMMAND" = save-wikidata ] || [ "$COMMAND" = official ] ||
    [ -n "$SILENT" ]; then
    WIKIBASE="$(scripts/wikibase-source.sh)" || fail "Wikibase could not be had"
    mounts+=(-v "$WIKIBASE:/var/www/html/extensions/Wikibase:ro")
  fi
  if [ -n "$MAPS" ]; then
    KARTOGRAPHER="$(scripts/extension-source.sh kartographer)" || fail "Kartographer could not be had"
    mounts+=(-v "$KARTOGRAPHER:/var/www/html/extensions/Kartographer:ro")
  fi
  if [ -n "$COORDINATES" ]; then
    GEODATA="$(scripts/extension-source.sh geodata)" || fail "GeoData could not be had"
    mounts+=(-v "$GEODATA:/var/www/html/extensions/GeoData:ro")
  fi
  if [ -n "$SECTIONS" ]; then
    LABELED="$(scripts/extension-source.sh labeledsectiontransclusion)" ||
      fail "LabeledSectionTransclusion could not be had"
    mounts+=(-v "$LABELED:/var/www/html/extensions/LabeledSectionTransclusion:ro")
  fi
  if [ -n "$SCANS" ]; then
    PROOFREAD="$(scripts/extension-source.sh proofreadpage)" || fail "ProofreadPage could not be had"
    mounts+=(-v "$PROOFREAD:/var/www/html/extensions/ProofreadPage:ro")
  fi
  if [ -n "$SILENT" ]; then
    local one source
    for one in GeoCrumbs Insider RelatedArticles WikidataPageBanner PageAssessments Disambiguator; do
      source="$(scripts/extension-source.sh "${one,,}")" || fail "$one could not be had"
      mounts+=(-v "$source:/var/www/html/extensions/$one:ro")
    done
  fi
  STARTED=1
  docker run -d --rm --name "$NAME" --network none "${mounts[@]}" "$IMAGE" sleep infinity > /dev/null ||
    fail "the container could not be started"
  docker exec "$NAME" bash -c 'mkdir -p /tmp/db && cd /var/www/html &&
    php maintenance/run.php install --dbtype sqlite --dbpath /tmp/db --lang '"$WIKI"' \
      --pass "$(head -c 18 /dev/urandom | base64)" --server http://localhost Zz Admin > /dev/null &&
    echo "\$wgMaxArticleSize = 8000;" >> LocalSettings.php' ||
    fail "the wiki could not be installed"
  case "$COMMAND" in
    names) with_functions && with_names ;;
    wikidata | save-wikidata) with_functions && with_wikidata ;;
    official) with_functions && with_wikidata && with_official ;;
    expand | elements | html | boxes | api | languages | save-expansions | save-modules | save-languages) with_functions ;;
  esac
  if [ -n "$MAPS" ]; then with_maps; fi
  if [ -n "$GROUPS_OF_MAPS" ]; then
    docker exec "$NAME" sh -c 'echo "\$wgKartographerWikivoyageMode = \$wgKartographerUseMarkerStyle = true;" >> LocalSettings.php' ||
      fail "the wiki could not be set up"
  fi
  if [ -n "$SILENT" ]; then with_silent; fi
  if [ -n "$COORDINATES" ]; then
    # So many as Wikimedia's wikis have.
    docker exec "$NAME" sh -c "echo \"wfLoadExtension('GeoData'); \\\$wgMaxCoordinatesPerPage = 2000;\" >> LocalSettings.php" ||
      fail "the wiki could not be set up"
  fi
  if [ -n "$IMAGE_MAPS" ]; then
    docker exec "$NAME" sh -c "echo \"wfLoadExtension('ImageMap');\" >> LocalSettings.php" ||
      fail "the wiki could not be set up"
  fi
  if [ -n "$FORMULAS" ]; then
    docker exec "$NAME" sh -c "echo \"wfLoadExtension('Math');\" >> LocalSettings.php" ||
      fail "the wiki could not be set up"
    # The other modes tell the parser themselves. The mode is Wikimedia's.
    if [ "$COMMAND" = api ]; then
      docker exec "$NAME" sh -c "echo \"\\\$wgDefaultUserOptions['math'] = 'mathjax';\" >> LocalSettings.php" ||
        fail "the wiki could not be set up"
    fi
  fi
  if [ -n "$POEMS" ]; then
    docker exec "$NAME" sh -c "echo \"wfLoadExtension('Poem');\" >> LocalSettings.php" ||
      fail "the wiki could not be set up"
  fi
  if [ -n "$SECTIONS" ]; then
    docker exec "$NAME" sh -c "echo \"wfLoadExtension('LabeledSectionTransclusion');\" >> LocalSettings.php" ||
      fail "the wiki could not be set up"
  fi
  if [ -n "$SCANS" ]; then
    docker exec "$NAME" sh -c "echo \"wfLoadExtension('ProofreadPage');\" >> LocalSettings.php" ||
      fail "the wiki could not be set up"
  fi
  if [ -n "$EXTRACTS" ]; then with_extracts; fi
  case "$COMMAND" in
    css | save-style-grammar)
      docker exec "$NAME" sh -c "echo \"wfLoadExtension('TemplateStyles');\" >> LocalSettings.php" ||
        fail "the wiki could not be set up"
      ;;
  esac
  docker cp -q docker/wikitext/Truth.php "$NAME:/tmp/Truth.php" ||
    fail "Truth.php could not be copied into the container"
}

# Sets the wiki up for the mode expand.
with_functions() {
  docker exec -i -w /var/www/html "$NAME" sh -c 'cat >> LocalSettings.php' << 'END' ||
wfLoadExtension('ParserFunctions');
wfLoadExtension('TemplateStyles');
wfLoadExtension('SyntaxHighlight_GeSHi');
wfLoadExtension('Scribunto');
wfLoadExtension('cldr');
wfLoadExtension('Cite');
// Tables of another wiki, which is not there: Truth.php gives those of a case.
wfLoadExtension('JsonConfig');
$wgJsonConfigEnableLuaSupport = true;
$wgJsonConfigModels['Tabular.JsonConfig'] = 'MediaWiki\\Extension\\JsonConfig\\JCTabularContent';
$wgJsonConfigs['Tabular.JsonConfig'] = [ 'namespace' => 486, 'nsName' => 'Data', 'isLocal' => false,
	'pattern' => '/.\.tab$/', 'license' => 'CC0-1.0',
	'remote' => [ 'url' => 'http://127.0.0.1:9/api.php' ] ];
$wgScribuntoDefaultEngine = 'luasandbox';
$wgSitename = 'ExampleWiki';
$wgMetaNamespace = 'ExampleWiki';
$wgServer = $wgCanonicalServer = 'https://wiki.example.org';
$wgScriptPath = '/w';
$wgArticlePath = '/wiki/$1';
$wgLocaltimezone = 'Europe/Kyiv';
$wgNamespacesWithSubpages = array_fill(0, 16, true);
// Files, which no program scales here: a thumbnail has an address before it is made.
$wgEnableUploads = true;
$wgUploadPath = 'https://upload.example.org/local';
$wgGenerateThumbnailOnParse = false;
$wgSVGNativeRendering = false;
// Labels of footnotes, as wikis write them for groups.
$wgHooks['MessagesPreLoad'][] = static function ( $title, &$message ) {
	$labels = [ 'lower-alpha' => 'a b c', 'upper-alpha' => 'A B C', 'decimal' => '1 2 3',
		'lower-roman' => 'i ii iii', 'upper-roman' => 'I II III', 'lower-greek' => 'α β γ' ];
	$group = preg_replace( '/^Cite[ _]link[ _]label[ _]group-|\/.*$/', '', $title );
	if ( $group !== $title && isset( $labels[$group] ) ) {
		$message = $labels[$group];
	}
	$mul = [ 'Interlanguage-link-mul' => 'Many', 'Interlanguage-link-sitename-mul' => 'A wiki of many' ];
	$message = $mul[strtr( $title, ' ', '_' )] ?? $message;
};
END
    fail "the wiki could not be set up"
  if [ "$COMMAND" = api ] || [ "$COMMAND" = names ]; then
    # The classic parser answers, where 1.47 by itself has Parsoid: Truth.php calls it in every
    # mode, but it converts no language variants while the options say Parsoid.
    docker exec "$NAME" sh -c 'echo "\$wgUseParsoidParser = false;" >> LocalSettings.php' ||
      fail "the wiki could not be set up"
  fi
  # Wikis that links lead to: this one by another name, some languages, and one more of its group.
  docker exec -i -w /var/www/html "$NAME" sh -c 'cat >> LocalSettings.php' << 'END' ||
$wgLocalInterwikis = [ 'here' ];
$wgExtraInterlanguageLinkPrefixes = [ 'mul' ];
END
    fail "the wiki could not be set up"
  docker exec -i -w /var/www/html "$NAME" php maintenance/run.php eval > /dev/null << 'END' ||
foreach ( [ 'here' => 1, 'de' => 1, 'fr' => 0, 'pl' => 1, 'mul' => 1, 'near' => 1, 'far' => 0, 'rel' => 0, 'trans' => 1 ] as $prefix => $local ) { MediaWiki\MediaWikiServices::getInstance()->getConnectionProvider()->getPrimaryDatabase()->newInsertQueryBuilder()->insertInto( 'interwiki' )->row( [ 'iw_prefix' => $prefix, 'iw_url' => ( $prefix === 'rel' ? '' : 'https:' ) . "//$prefix.example.org/wiki/\$1", 'iw_api' => '', 'iw_wikiid' => '', 'iw_local' => $local, 'iw_trans' => (int)( $prefix === 'trans' ) ] )->execute(); }
END
    fail "the other wikis could not be made"
  # What asks PHP for the time gets that at which Truth.php expands, 20260102030405.
  docker cp -q docker/wikitext/clock.c "$NAME:/tmp/clock.c" &&
    docker exec "$NAME" gcc -shared -fPIC -o /tmp/clock.so /tmp/clock.c ||
    fail "the clock could not be made"
  CLOCK="LD_PRELOAD=/tmp/clock.so"
  # Two accounts that have told their gender, for {{gender:}}.
  docker exec -i -w /var/www/html "$NAME" php maintenance/run.php eval > /dev/null << 'END' ||
foreach ( [ 'ExampleWoman' => 'female', 'Example man' => 'male' ] as $name => $gender ) { $user = MediaWiki\User\User::createNew( $name ); MediaWiki\MediaWikiServices::getInstance()->getUserOptionsManager()->setOption( $user, 'gender', $gender ); $user->saveSettings(); }
END
    fail "the accounts could not be made"
}

# Loads the other extensions of the image that bring a name. Only for the mode names, so that the
# saved answers of the others stay as they are. Not MultimediaViewer and DiscussionTools: they bring
# three switches, but the one puts attributes on every picture of a page, and the other needs
# VisualEditor and tables of its own.
with_names() {
  docker exec -i -w /var/www/html "$NAME" sh -c 'cat >> LocalSettings.php' << 'END' ||
foreach ( [ 'CategoryTree', 'ImageMap', 'InputBox', 'Math', 'Poem', 'TemplateData' ] as $one ) {
	wfLoadExtension( $one );
}
END
    fail "the wiki could not be set up"
}

# Loads the extension of maps. No server of maps is there, and none is asked while a page is read.
with_maps() {
  docker exec -i -w /var/www/html "$NAME" sh -c 'cat >> LocalSettings.php' << 'END' ||
wfLoadExtension( 'Kartographer' );
$wgKartographerMapServer = 'https://maps.example.org';
$wgJsonConfigModels['Map.JsonConfig'] = 'MediaWiki\\Extension\\JsonConfig\\JCMapDataContent';
$wgJsonConfigs['Map.JsonConfig'] = [ 'pattern' => '/.\.map$/' ] + $wgJsonConfigs['Tabular.JsonConfig'];
END
    fail "the wiki could not be set up"
}

# Loads the extension of plain text, with what Wikimedia's wikis leave out of it beside its own list
# (https://noc.wikimedia.org/conf/InitialiseSettings.php.txt).
with_extracts() {
  docker exec -i -w /var/www/html "$NAME" sh -c 'cat >> LocalSettings.php' << 'END' ||
wfLoadExtension( 'TextExtracts' );
$wgExtractsRemoveClasses = [ '.metadata', 'span.coordinates', 'span.geo-multi-punct', 'span.geo-nondefault',
	'#coordinates' ];
END
    fail "the wiki could not be set up"
}

# Gives the wiki the functions that write nothing in a page. {{SHORTDESC:}} is Wikibase's, which a
# wiki has to be told to have, as the English Wikipedia is.
with_silent() {
  docker exec -i -w /var/www/html "$NAME" sh -c 'cat >> LocalSettings.php' << 'END' ||
foreach ( [ 'GeoCrumbs', 'Insider', 'RelatedArticles', 'WikidataPageBanner', 'PageAssessments',
	'Disambiguator' ] as $one ) {
	wfLoadExtension( $one );
}
END
    fail "the wiki could not be set up"
  with_wikidata
  docker exec "$NAME" sh -c \
    "echo \"\\\$wgWBClientSettings['allowLocalShortDesc'] = true;\" >> LocalSettings.php" ||
    fail "the wiki could not be set up"
}

# Makes the wiki one that has items and one that takes from them, with the settings of Wikimedia's wikis
# that change what a page gets (https://noc.wikimedia.org/conf/InitialiseSettings.php.txt).
with_wikidata() {
  # Among the wikis of the official tests some have no items.
  if [ "$COMMAND" = official ]; then
    docker exec "$NAME" sh -c "echo \"if ( getenv( 'WITH_ITEMS' ) ) {\" >> LocalSettings.php" ||
      fail "the wiki could not be set up"
  fi
  docker exec -i -w /var/www/html "$NAME" sh -c 'cat >> LocalSettings.php' << 'END' ||
foreach ( [ 'ITEM', 'ITEM_TALK', 'PROPERTY', 'PROPERTY_TALK' ] as $n => $one ) {
	define( "WB_NS_$one", 120 + $n );
}
wfLoadExtension( 'WikibaseRepository', "$IP/extensions/Wikibase/extension-repo.json" );
wfLoadExtension( 'WikibaseClient', "$IP/extensions/Wikibase/extension-client.json" );
$wgWBRepoSettings['entitySources'] = [ 'local' => [
	'entityNamespaces' => [ 'item' => WB_NS_ITEM, 'property' => WB_NS_PROPERTY ],
	'repoDatabase' => false,
	// Units and calendars are named so in the values.
	'baseUri' => 'http://www.wikidata.org/entity/',
	'rdfNodeNamespacePrefix' => 'wd', 'rdfPredicateNamespacePrefix' => '', 'interwikiPrefix' => '',
] ];
$wgWBRepoSettings['enableMulLanguageCode'] = $wgWBClientSettings['enableMulLanguageCode'] = true;
$wgWBRepoSettings['siteLinkGroups'] = [ 'wikipedia' ];
$wgWBRepoSettings['formatterUrlProperty'] = 'P1630';
$wgWBClientSettings['siteGlobalID'] = "{$wgLanguageCode}wiki";
$wgWBClientSettings['siteGroup'] = 'wikipedia';
$wgWBClientSettings['entityAccessLimit'] = 500;
END
    fail "the wiki could not be set up"
  if [ "$COMMAND" = official ]; then
    docker exec "$NAME" sh -c 'echo "}" >> LocalSettings.php' || fail "the wiki could not be set up"
  fi
  # Wikimedia's PHP has it, by which the margins of quantities are exact: 0.1 and not 0.09999999999.
  docker exec "$NAME" docker-php-ext-install -j4 bcmath > /dev/null 2>&1 ||
    fail "PHP could not be given bcmath"
  docker exec -e WITH_ITEMS=1 -w /var/www/html "$NAME" php maintenance/run.php update --quick \
    --skip-external-dependencies > /dev/null || fail "the tables for items could not be made"
  docker cp -q docker/wikitext/Items.php "$NAME:/tmp/Items.php" ||
    fail "Items.php could not be copied into the container"
  # The signs of a formula are linked by the address that the table of wikis has for this one.
  if [ -n "$FORMULAS" ]; then
    docker exec -w /var/www/html "$NAME" php maintenance/run.php addSite "${WIKI}wiki" wikipedia \
      --language "$WIKI" --pagepath 'https://wiki.example.org/wiki/$1' > /dev/null ||
      fail "the wiki could not be put into the table of wikis"
  fi
  if [ "$COMMAND" = save-wikidata ]; then
    docker exec "$NAME" sh -c \
      "echo \"\\\$wgWBClientSettings['entityAccessLimit'] = 20;\" >> LocalSettings.php" ||
      fail "the wiki could not be set up"
  fi
}

# Lets each process be of the wiki that SITE names.
with_official() {
  docker exec "$NAME" mkdir /tmp/official &&
    docker cp -q docker/wikitext/OfficialSettings.php "$NAME:/tmp/official/OfficialSettings.php" &&
    docker cp -q parser-features/official/site.json "$NAME:/tmp/official/site.json" &&
    docker exec "$NAME" sh -c \
      "echo \"if ( getenv( 'SITE' ) ) { require '/tmp/official/OfficialSettings.php'; }\" >> LocalSettings.php" ||
    fail "the wiki could not be set up"
}

# What a process is told of its wiki, for the official tests.
OF_SITE=()

# save_items {in}: saves the items of its first line.
save_items() {
  { grep '^{"entities":' "$1" || true; } | docker exec -i "${OF_SITE[@]}" -w /var/www/html "$NAME" \
    php -d memory_limit=4G maintenance/run.php /tmp/Items.php >&2 ||
    fail "the items could not be saved"
}

# truth {mode} {part} {parts}: Truth.php on the texts of stdin.
truth() {
  docker exec -i -e STOPPED_AT=1767323045 -e "${CLOCK:-NO_CLOCK=1}" -e "MODE=$1" -e "PART=$2" -e "OF=$3" \
    -e "COMMITS=${COMMITS:-}" -e "BY_BOTH=$BY_BOTH" "${OF_SITE[@]}" -w /var/www/html "$NAME" \
    php -d memory_limit=4G -d display_errors=stderr maintenance/run.php /tmp/Truth.php
}

# in_parts {mode} {in} {out}: one line for each text of {in}, in its order.
in_parts() {
  local mode="$1" in="$2" out="$3" part pid pids=() parts=()
  for ((part = 0; part < PARTS; part++)); do
    truth "$mode" "$part" "$PARTS" < "$in" > "$WORK/part$part" &
    pids+=("$!")
    parts+=("$WORK/part$part")
  done
  for pid in "${pids[@]}"; do
    wait "$pid" || fail "MediaWiki could not read every text"
  done
  # The parts take the texts in turn, so their lines are put back in turn.
  paste -d '\n' "${parts[@]}" | sed '/^$/d' >> "$out" || fail "the parts could not be joined"
}

texts() { grep -c '[^[:space:]]' "$1" || true; }

check_count() {
  if [ "$(texts "$1")" -ne "$2" ]; then fail "MediaWiki answered $(texts "$1") lines, not $2"; fi
}

# Puts the result in its place whole: a copy that fails leaves what was there.
publish() {
  STAGED="$(mktemp "$OUT.XXXXXX")" || fail "cannot write $OUT"
  # mktemp makes a file that only its owner can read.
  { cp "$WORK/out" "$STAGED" && chmod "$(printf '%o' $((0666 & ~$(umask))))" "$STAGED" &&
    mv -f "$STAGED" "$OUT"; } || fail "cannot write $OUT"
  STAGED=""
}

trees_or_links() {
  local expected
  if [ "$COMMAND" = expand ] || [ "$COMMAND" = elements ] || [ "$COMMAND" = html ] || [ "$COMMAND" = boxes ] ||
    [ "$COMMAND" = names ] || [ "$COMMAND" = api ] || [ "$COMMAND" = wikidata ]; then
    # The first line of a file of answers is the site, which is asked for anew.
    { grep -v '^{"query":{' "$IN" || true; } > "$WORK/pages"
    IN="$WORK/pages"
  fi
  expected="$(texts "$IN")"
  start
  : > "$WORK/out"
  if [ "$COMMAND" = links ]; then
    truth site 0 1 < /dev/null > "$WORK/out" || fail "MediaWiki did not describe its site"
    expected=$((expected + 1))
  elif [ "$COMMAND" = names ]; then
    COMMITS="$(printf '{"Scribunto":"%s","cldr":"%s","JsonConfig":"%s"}' \
      "$(basename "$SCRIBUNTO")" "$(basename "$CLDR")" "$(basename "$JSONCONFIG")")"
    truth names-site 0 1 < /dev/null > "$WORK/out" || fail "MediaWiki did not describe its site"
    expected=$((expected + 1))
  elif [ "$COMMAND" = expand ] || [ "$COMMAND" = elements ] || [ "$COMMAND" = html ] || [ "$COMMAND" = boxes ] ||
    [ "$COMMAND" = api ] || [ "$COMMAND" = wikidata ]; then
    if [ "$COMMAND" = wikidata ]; then
      save_items "$IN"
      { grep -v '^{"entities":' "$IN" || true; } > "$WORK/asked"
    fi
    truth expand-site 0 1 < /dev/null > "$WORK/out" || fail "MediaWiki did not describe its site"
    expected=$((expected + 1))
    if [ "$COMMAND" = wikidata ]; then
      # The items stay in the file, so that it can be asked about again.
      grep '^{"entities":' "$IN" >> "$WORK/out" || fail "the items could not be written"
      IN="$WORK/asked"
    fi
  fi
  if [ "$COMMAND" = api ]; then
    { grep '^{"saved":' "$IN" || true; } | truth save 0 1 > "$WORK/asked" ||
      fail "the pages could not be saved"
    { grep -v '^{"saved":' "$IN" || true; } >> "$WORK/asked"
    IN="$WORK/asked"
  fi
  in_parts "$COMMAND" "$IN" "$WORK/out"
  check_count "$WORK/out" "$expected"
  publish
}

# The official tests: each wiki gets a database with its pages, in their order from the number 1 on, and
# its items, and answers its cases twice.
official() {
  local site sites items=parser-features/official/wikibase-items.json turn
  sites="$(grep -o '^{"site": "[a-z0-9-]*"' "$IN" | cut -d '"' -f 4 | sort -u)"
  if [ -z "$sites" ]; then fail "$IN names no wiki" "$NOT_STARTED"; fi
  start
  : > "$WORK/out"
  for site in $sites; do
    grep "^{\"site\": \"$site\"" "$IN" > "$WORK/asked"
    OF_SITE=(-e "SITE=$site")
    if [[ "$site" == wikibase* ]]; then OF_SITE+=(-e WITH_ITEMS=1); fi
    docker exec "$NAME" cp -r /tmp/db "/tmp/db-$site" || fail "the database could not be copied"
    truth official-pages 0 1 < /dev/null || fail "the pages of $site could not be saved"
    if [[ "$site" == wikibase* ]]; then
      tr -d '\n' < "$items" | sed 's/^{ *"entities": /{"entities":/' > "$WORK/items"
      echo >> "$WORK/items"
      save_items "$WORK/items"
    fi
    truth official-site 0 1 < /dev/null >> "$WORK/out" || fail "MediaWiki did not describe $site"
    for turn in first second; do
      : > "$WORK/$turn"
      in_parts official "$WORK/asked" "$WORK/$turn"
      check_count "$WORK/$turn" "$(texts "$WORK/asked")"
    done
    paste -d '\n' "$WORK/first" "$WORK/second" >> "$WORK/out" || fail "the answers could not be joined"
  done
  publish
}

# save {mode} {count} {most bytes} [marked]: {count} texts, of the kind that WriteGenerated is told.
save() {
  local mode="$1" count="$2" most="$3" kind="${4:+ $4}"
  local main=ua.org.wikimedia.mediawiki4s.wikitext.WriteGenerated version
  sbt -batch "wikitextCore/Test/runMain $main $SEED $count $WORK/in$kind" > "$WORK/sbt.log" 2>&1 || {
    cat "$WORK/sbt.log" >&2
    fail "the texts could not be made"
  }
  if [ -n "$MORE" ]; then cat "$MORE" >> "$WORK/in" || fail "cannot add $MORE"; fi
  start
  version="$(truth version 0 1 < /dev/null)" || fail "MediaWiki did not tell its version"
  : > "$WORK/trees"
  in_parts "$mode" "$WORK/in" "$WORK/trees"
  check_count "$WORK/trees" "$(texts "$WORK/in")"
  printf '{"mediawiki":"%s","seed":%s}\n' "$version" "$SEED" > "$WORK/out" ||
    fail "the saved trees could not be put together"
  LC_ALL=C awk -v size="$(wc -c < "$WORK/out")" -v most="$most" \
    '{ size += length($0) + 1; if (size > most) exit; print }' "$WORK/trees" >> "$WORK/out" ||
    fail "the saved trees could not be put together"
  publish
  echo "wikitext-truth: saved $(($(texts "$OUT") - 1)) of $(texts "$WORK/trees") trees to $OUT" >&2
}

save_expansions() {
  local main=ua.org.wikimedia.mediawiki4s.wikitext.expand.WritePages
  : > "$WORK/random"
  if [ "$WIKI" = uk ] && [ "$COMMAND" = save-expansions ]; then
    sbt -batch "wikitextExpand/Test/runMain $main $SEED 1000 $WORK/random" > "$WORK/sbt.log" 2>&1 || {
      cat "$WORK/sbt.log" >&2
      fail "the pages could not be made"
    }
  fi
  cat "$MORE" "$WORK/random" > "$WORK/in" || fail "the pages could not be put together"
  start
  if [ "$COMMAND" = save-wikidata ]; then save_items "$WORK/in"; fi
  truth expand-site 0 1 < /dev/null > "$WORK/out" || fail "MediaWiki did not describe its site"
  if [ "$COMMAND" = save-wikidata ]; then
    grep '^{"entities":' "$WORK/in" >> "$WORK/out" || fail "the items could not be written"
    { grep -v '^{"entities":' "$WORK/in" || true; } > "$WORK/asked"
    mv "$WORK/asked" "$WORK/in" || fail "the pages could not be put together"
  fi
  : > "$WORK/expanded"
  in_parts expand "$WORK/in" "$WORK/expanded"
  check_count "$WORK/expanded" "$(texts "$WORK/in")"
  LC_ALL=C awk -v size="$(wc -c < "$WORK/out")" -v most=1000000 \
    '{ size += length($0) + 1; if (size > most) exit; print }' "$WORK/expanded" >> "$WORK/out" ||
    fail "the saved expansions could not be put together"
  # Random pages may be fewer, those of a file by hand may not
  if [ "$COMMAND" = save-wikidata ] && ! tail -n 1 "$WORK/expanded" | cmp -s - <(tail -n 1 "$WORK/out"); then
    fail "the answers are more than a file of saved answers may hold"
  fi
  publish
  echo "wikitext-truth: saved $(($(texts "$OUT") - 1)) of $(texts "$WORK/expanded") pages to $OUT" >&2
}

in_languages() {
  # The answers of an earlier time are made anew.
  { grep '"calls":' "$IN" || true; } > "$WORK/asked"
  if [ ! -s "$WORK/asked" ]; then fail "$IN has no calls" "$NOT_STARTED"; fi
  start
  truth expand-site 0 1 < /dev/null > "$WORK/out" || fail "MediaWiki did not describe its site"
  cat "$WORK/asked" >> "$WORK/out" || fail "the calls could not be written"
  : > "$WORK/given"
  in_parts languages "$WORK/asked" "$WORK/given"
  # Calls that name their languages have fewer answers than the others.
  if [ "$(sed 's/","code":.*//' "$WORK/given" | LC_ALL=C sort -u | wc -l)" -ne "$(texts "$WORK/asked")" ]; then
    fail "MediaWiki did not answer all calls"
  fi
  cat "$WORK/given" >> "$WORK/out" || fail "the answers could not be written"
  publish
}

save_languages() {
  start
  docker cp -q docker/wikitext/Languages.php "$NAME:/tmp/Languages.php" ||
    fail "Languages.php could not be copied into the container"
  docker exec -w /var/www/html "$NAME" php maintenance/run.php /tmp/Languages.php > "$WORK/all" ||
    fail "MediaWiki did not tell of its languages"
  mkdir "$WORK/names" || fail "the names could not be put apart"
  : > "$WORK/out"
  awk -F '\t' -v table="$WORK/out" -v names="$WORK/names/" '
    !NF { isNames = 1; next }
    !isNames { print > table; next }
    $1 != last { if (last != "") close(file); last = $1; file = names $1 ".tsv" }
    { print $2 "\t" $3 > file }' "$WORK/all" || fail "the names could not be put apart"
  publish
  local names
  names="$(dirname "$OUT")/names"
  mkdir -p "$names" && cp "$WORK/names/en.tsv" "$WORK/names/uk.tsv" "$names/" || fail "cannot write $names"
  find "$NAMES" -maxdepth 1 -name '*.tsv' -delete && cp "$WORK/names/"*.tsv "$NAMES/" ||
    fail "cannot write $NAMES"
  echo "wikitext-truth: saved $(($(texts "$OUT") - 1)) languages to $OUT, and the names in $(find "$NAMES" -name '*.tsv' | wc -l) of them to $NAMES" >&2
}

save_numbers() {
  start
  docker cp -q docker/wikitext/Numbers.php "$NAME:/tmp/Numbers.php" ||
    fail "Numbers.php could not be copied into the container"
  docker exec -w /var/www/html "$NAME" php maintenance/run.php /tmp/Numbers.php > "$WORK/out" ||
    fail "MediaWiki did not tell of its digits"
  publish
  echo "wikitext-truth: saved the digits of $(($(texts "$OUT") - 1)) languages to $OUT" >&2
}

save_language_rules() {
  start
  docker cp -q docker/wikitext/LanguageRules.php "$NAME:/tmp/LanguageRules.php" ||
    fail "LanguageRules.php could not be copied into the container"
  docker exec -w /var/www/html "$NAME" php maintenance/run.php /tmp/LanguageRules.php > "$WORK/out" ||
    fail "MediaWiki did not tell of the rules of its languages"
  publish
  echo "wikitext-truth: saved the rules of $(($(texts "$OUT") - 2)) languages to $OUT" >&2
}

save_style_grammar() {
  start
  docker cp -q docker/wikitext/StyleGrammar.php "$NAME:/tmp/StyleGrammar.php" ||
    fail "StyleGrammar.php could not be copied into the container"
  docker exec -w /var/www/html "$NAME" php maintenance/run.php /tmp/StyleGrammar.php > "$WORK/out" || {
    cat "$WORK/out" >&2
    fail "MediaWiki did not tell of its styles"
  }
  publish
  echo "wikitext-truth: saved $(texts "$OUT") lines of the grammar of styles to $OUT" >&2
}

save_link_rules() {
  start
  docker cp -q docker/wikitext/LinkRules.php "$NAME:/tmp/LinkRules.php" ||
    fail "LinkRules.php could not be copied into the container"
  docker exec -w /var/www/html "$NAME" php maintenance/run.php /tmp/LinkRules.php > "$WORK/out" ||
    fail "MediaWiki did not tell of its rules of links"
  publish
  echo "wikitext-truth: saved $(texts "$OUT") rules of links to $OUT" >&2
}

case "$COMMAND" in
  official) official ;;
  save-link-rules) save_link_rules ;;
  save-style-grammar) save_style_grammar ;;
  save-expansions | save-modules | save-wikidata) save_expansions ;;
  save-languages) save_languages ;;
  save-numbers) save_numbers ;;
  save-language-rules) save_language_rules ;;
  languages) in_languages ;;
  save) save trees 3000 2000000 ;;
  save-transcluded) save transcluded 1000 1000000 marked ;;
  *) trees_or_links ;;
esac
