# wikitext/language-names

`wikitextLanguageNames` (`mediawiki4s-wikitext-language-names`, package `wikitext.languagenames`, on `wikitextExpand` alone, for its port `LanguageNames`): what the extension `cldr` calls languages in each of 287 languages, a file each, which `scripts/wikitext-truth.sh save-languages` alone writes.

`LuaModules().naming(AllLanguageNames)` gives them to `{{#language:}}` and `mw.language.fetchLanguageName(s)`. The fallbacks are in `LanguageNaming` of `wikitextLua`, and what happens without this module (Java's names, else the problem `NoLanguageNames`) is in [lua/DECISIONS.md](../lua/DECISIONS.md#mwlanguage-and-mwmessage).
