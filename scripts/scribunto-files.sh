#!/usr/bin/env bash
# Writes the Lua files of Scribunto and that of TemplateStyles that mediawiki4s-wikitext-lua runs, as
# they are at one commit of their branches REL1_47, with their licence and a NOTICE.md, to the
# module's resources. Nothing else writes there. The commits are those of
# scripts/extension-source.sh.
# Exit status: 0 done, 1 a failure, 2 a usage error. The files are gathered first; a failure while the
# old ones are replaced leaves a part of them: restore the folder from git.
set -euo pipefail
cd "$(dirname "$0")/.."

SOURCE="https://github.com/wikimedia/mediawiki-extensions-Scribunto"
STYLES_SOURCE="https://github.com/wikimedia/mediawiki-extensions-TemplateStyles"
OUT=wikitext/lua/src/main/resources/ua/org/wikimedia/mediawiki4s/wikitext/lua/scribunto
# Not ustring/, a copy in Lua of what mw.ustring asks PHP for: here that is done in Scala.
FILES=(
  mwInit.lua mw.lua package.lua libraryUtil.lua strict.lua bit32.lua luabit/bit.lua luabit/hex.lua
  mw.hash.lua mw.html.lua mw.language.lua mw.message.lua mw.site.lua mw.svg.lua mw.text.lua
  mw.title.lua mw.uri.lua mw.ustring.lua
)

if [ "$#" -ne 0 ]; then
  echo "usage: scripts/scribunto-files.sh" >&2
  exit 2
fi

ARCHIVE="$(scripts/extension-source.sh scribunto)"
COMMIT="$(basename "$ARCHIVE")"
STYLES="$(scripts/extension-source.sh templatestyles)"
STYLES_COMMIT="$(basename "$STYLES")"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
mkdir "$WORK/out" "$WORK/out/luabit"
for file in "${FILES[@]}"; do
  cp "$ARCHIVE/includes/Engines/LuaCommon/lualib/$file" "$WORK/out/$file"
done
cp "$ARCHIVE/includes/Engines/LuaCommon/lualib/luabit/readme.txt" "$WORK/out/luabit/readme.txt"
cp "$STYLES/includes/mw.ext.TemplateStyles.lua" "$WORK/out/mw.ext.TemplateStyles.lua"
cp "$ARCHIVE/COPYING" "$WORK/out/COPYING"
cat > "$WORK/out/NOTICE.md" << END
The Lua files of [Scribunto]($SOURCE), MediaWiki's extension for Lua modules, unchanged, at the
commit \`$COMMIT\` of its branch \`REL1_47\`. They are under the GNU General Public License, version 2
or later (\`COPYING\`), but for \`package.lua\` and \`luabit/\`, which are under the MIT licence: it
stands in \`package.lua\` and in \`luabit/readme.txt\`.

\`mw.ext.TemplateStyles.lua\` is of the extension [TemplateStyles]($STYLES_SOURCE), unchanged, at the
commit \`$STYLES_COMMIT\` of its branch \`REL1_47\`, under the GNU General Public License, version 2 or
later, too.

Written by \`scripts/scribunto-files.sh\` alone.
END
mkdir -p "$(dirname "$OUT")"
rm -rf "$OUT"
cp -R "$WORK/out" "$OUT"
