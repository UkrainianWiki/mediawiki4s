#!/usr/bin/env bash
# Writes the two Lua files of Wikibase that mediawiki4s-wikitext-wikidata runs, as they are at one
# commit of its branch REL1_47, with their licence and a NOTICE.md, to the module's resources.
# Nothing else writes there. The commit is that of scripts/extension-source.sh.
# Exit status: 0 done, 1 a failure, 2 a usage error. The files are gathered first; a failure while the
# old ones are replaced leaves a part of them: restore the folder from git.
set -euo pipefail
cd "$(dirname "$0")/.."

SOURCE="https://github.com/wikimedia/mediawiki-extensions-Wikibase"
OUT=wikitext/wikidata/src/main/resources/ua/org/wikimedia/mediawiki4s/wikitext/wikidata/lua

if [ "$#" -ne 0 ]; then
  echo "usage: scripts/wikibase-files.sh" >&2
  exit 2
fi

ARCHIVE="$(scripts/extension-source.sh wikibase)"
COMMIT="$(basename "$ARCHIVE")"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
mkdir "$WORK/out"
for file in mw.wikibase.lua mw.wikibase.entity.lua; do
  cp "$ARCHIVE/client/includes/DataAccess/Scribunto/$file" "$WORK/out/$file"
done
cp "$ARCHIVE/COPYING" "$WORK/out/COPYING"
cat > "$WORK/out/NOTICE.md" << END
Two Lua files of [Wikibase]($SOURCE), the extension of MediaWiki behind Wikidata, unchanged, at the
commit \`$COMMIT\` of its branch \`REL1_47\`. They are under the GNU General Public License, version 2
or later (\`COPYING\`), and name their authors.

Written by \`scripts/wikibase-files.sh\` alone.
END
mkdir -p "$(dirname "$OUT")"
rm -rf "$OUT"
cp -R "$WORK/out" "$OUT"
