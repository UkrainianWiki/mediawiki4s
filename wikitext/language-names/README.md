# mediawiki4s-wikitext-language-names

[How to depend on it](../../README.md#install).

## Names of languages

`mediawiki4s-wikitext-language-names` has what languages are called in other languages, as the extension `cldr` has it on Wikimedia's wikis. Give it to the `LuaModules` of [Running Lua modules](../lua/README.md#running-lua-modules), and `{{#language:de|fr}}` and `mw.language.fetchLanguageName` go by it:

```scala
import ua.org.wikimedia.mediawiki4s.wikitext.languagenames.AllLanguageNames

val named = LuaModules().naming(AllLanguageNames)
```

Without it there are the names in English, in Ukrainian and of each language in itself; in others a language has the name that Java has for it, which may differ from the wiki's and from one version of Java to another. What Java lacks, and a list of all names, is the problem `NoLanguageNames`.
