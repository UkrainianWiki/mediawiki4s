#!/usr/bin/env bash
# Writes the tables of the extension Math that mediawiki4s-wikitext-math reads, as they are at one
# commit of its branch REL1_47, with their licences and a NOTICE.md, to the module's resources: two
# are its own files, the state machines of chemistry are written out by docker/wikitext/ChemMachines.php
# in a container of MediaWiki's image without a network. Nothing else writes there. The commit is that of scripts/extension-source.sh.
#   math-files.sh           writes the files
#   math-files.sh --check   compares what the module follows (the grammar, the tables, the state
#                           machines of chemistry and what is made of them) at that commit with the head of the branch and
#                           names the files that differ: for a person to run at a release, since it
#                           asks the network and the head changes by itself
# Exit status: 0 done, 1 a failure or a file that differs, 2 a usage error. The files are gathered
# first; a failure while the old ones are replaced leaves a part of them: restore the folder from git.
set -euo pipefail
cd "$(dirname "$0")/.."

SOURCE="https://github.com/wikimedia/mediawiki-extensions-Math"
BRANCH=REL1_47
AGENT="mediawiki4s (https://github.com/UkrainianWiki/mediawiki4s)"
OUT=wikitext/math/src/main/resources/ua/org/wikimedia/mediawiki4s/wikitext/math/tables
CODE=src/WikiTexVC
TABLES=("$CODE/texutil.json" "$CODE/MMLmappings/mathvariant.json")
FOLLOWED=("${TABLES[@]}" "$CODE/parser.pegjs" "$CODE/Mhchem/MhchemStateMachines.php"
  "$CODE/Mhchem/MhchemPatterns.php" "$CODE/Mhchem/MhchemParser.php" "$CODE/Mhchem/MhchemTexify.php"
  "$CODE/Mhchem/MhchemUtil.php")
IMAGE=mediawiki:1.47

usage() {
  echo "usage: scripts/math-files.sh [--check]" >&2
  exit 2
}
if [ "$#" -gt 1 ] || { [ "$#" -eq 1 ] && [ "$1" != "--check" ]; }; then usage; fi

ARCHIVE="$(scripts/extension-source.sh math)"
COMMIT="$(basename "$ARCHIVE")"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

if [ "${1:-}" = "--check" ]; then
  mkdir "$WORK/head"
  curl -sSfL --max-time 120 -A "$AGENT" -o "$WORK/head.tar.gz" \
    "$SOURCE/archive/refs/heads/$BRANCH.tar.gz"
  tar -xzf "$WORK/head.tar.gz" -C "$WORK/head" --strip-components=1
  CHANGED=0
  for file in "${FOLLOWED[@]}"; do
    if ! cmp -s "$ARCHIVE/$file" "$WORK/head/$file"; then
      echo "$file differs between $COMMIT and the head of $BRANCH"
      CHANGED=1
    fi
  done
  exit "$CHANGED"
fi

mkdir "$WORK/out"
for file in "${TABLES[@]}"; do
  cp "$ARCHIVE/$file" "$WORK/out/"
done
docker run --rm --network none -v "$ARCHIVE:/math:ro" \
  -v "$PWD/docker/wikitext/ChemMachines.php:/ChemMachines.php:ro" "$IMAGE" \
  php /ChemMachines.php /math > "$WORK/out/chemistry.tsv"
cp "$ARCHIVE/$CODE/Mhchem/LICENSE.mhchemParser-ts.txt" "$WORK/out/"
cp "$ARCHIVE/COPYING" "$WORK/out/COPYING"
cat > "$WORK/out/NOTICE.md" << END
Tables of [Math]($SOURCE), MediaWiki's extension for formulas, at the commit
\`$COMMIT\` of its branch \`$BRANCH\`. They are under the GNU General Public
License, version 2 or later (\`COPYING\`).

- \`texutil.json\`, unchanged: the commands of TeX that it knows and what it makes of each.
- \`mathvariant.json\`, unchanged: the letters of each font.
- \`chemistry.tsv\`: the state machines by which it reads chemistry (\`MhchemStateMachines.php\`), a line for each
  transition: machine, state, pattern, actions, next state, flags. The extension has them from
  [mhchemParser](https://github.com/mhchem/mhchemParser) 4.2.2, which is under the Apache License 2.0
  (\`LICENSE.mhchemParser-ts.txt\`). The package \`wikitext.math.chem\` does in Scala what its other files do.

Written by \`scripts/math-files.sh\` alone.
END
mkdir -p "$(dirname "$OUT")"
rm -rf "$OUT"
cp -R "$WORK/out" "$OUT"
