# wikitext/lua

`wikitextLua` (`mediawiki4s-wikitext-lua`, package `wikitext.lua`, on `wikitextExpand` alone): the Lua modules of a page, run by a Lua 5.1 of our own that is as MediaWiki's LuaSandbox ([the plan](../../docs/superpowers/plans/2026-12-27-wikitext-lua.md); [decisions and gaps](DECISIONS.md)). `LuaModules` is the `Scripting` to give an `Expander`.

Its packages are private, and each uses only those before it:

1. `lua.value`: values, texts, numbers, errors.
2. `lua.parser`: `SyntaxReader` makes a tree of a chunk.
3. `lua.vm`: `Compiler` makes objects of it that run themselves, `Machine` runs them; `LuaTable` has the layout of Lua's C source and so its order; `Meter` counts work and memory (`LuaLimits`). **A passed limit is not caught by `pcall`.**
4. `lua.lib`: Lua's own libraries.
5. `lua.scribunto`: what Scribunto's libraries ask of PHP (`Host`, `Frames`); `ScriptRun` runs a page's modules on one machine.

- **Scribunto's own Lua files run as they are**: a function of `mw.…` is mended in `lua.scribunto`, never in a file of the resources' folder `scribunto`.
- **What is not here is not `nil` in silence**: a library (`mw.wikibase` without its `LuaExtension`) leaves the call as it is written with the problem `NoLuaLibrary`, a function with `NoLuaFunction`. For a wiki that lacks the library too, `LuaModules.without` makes it `nil`. Of what extensions add to a title only `isDisambiguationPage` is here ([gaps](DECISIONS.md#mwtitle-and-mwsite)).
- `mw.ustring` matches as PCRE 10.42 does, with its mistakes (`UstringPattern`, `UstringMatcher`).
- An image of `mw.svg` is a mark in the page without a `Tag`.
- **What modules ask of the wiki** comes from `PageSource` and `ExpansionSite` through `ScriptPage`: the tables of Commons for `mw.ext.data` (`data`), the facts of a file (`files`, once a page, together with the pictures), the prefixes of `mw.site.interwikiMap` (`interwiki`) and others. A question that MediaWiki calls expensive counts towards `Limits.expensive`, apart from the work.
- The names of languages in themselves, in English and in Ukrainian are tables here; those in others come by `LuaModules.naming`, else from Java (`JavaNames`).

`SavedModulesSpec` and `ModuleLanguagesSpec` compare pages with MediaWiki's saved answers, `SavedChunksSpec` chunks with LuaSandbox's; `LuaSuiteSpec` and `ScribuntoSuiteSpec` run the tests of Lua and of Scribunto. That a function's work and memory are counted, so that no program runs without end, is held by `WorkSpec` (Lua's libraries) and `HostLimitsSpec` (Scribunto's): a new one that takes long texts or tables goes there. Pages that differ from MediaWiki have their reason in `SavedModulesSpec`.
