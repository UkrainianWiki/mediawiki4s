# mediawiki4s-wikitext-lua

[How to depend on it](../../README.md#install).

## Running Lua modules

`mediawiki4s-wikitext-lua` runs the Lua modules that templates call by `{{#invoke:…}}`, as MediaWiki 1.47 does with Scribunto: Lua 5.1, written in Scala, and Scribunto's own libraries (`mw.title`, `mw.ustring`, `mw.html` and so on). Give a `LuaModules` to the `Expander`; the modules come from the same `PageSource`, as templates do. With the `live`, `title` and `text` of [Expanding templates](../expand/README.md#expanding-templates):

```scala
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Expander, Limits}
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules

val withLua = Expander(live.site, live.source, Limits.Default, LuaModules())
val whole = withLua.expand(title, text, Instant.now())
println(whole.problems.map(_.kind)) // as NoLuaLibrary(mw.wikibase)
```

A module gets the pages of the `PageSource` and the time of the expansion, and nothing else: no files, no network, no clock. `LuaLimits` says how much work and memory the modules of one page may use, by default as much as on Wikimedia's wikis; work is counted and not timed, so a page gives the same on a slow computer. A module that asks for a table of Commons (`mw.ext.data.get`), as the one of citations does, gets it when the `PageSource` tells it (`data`, the page's JSON), and the prefixes of other wikis are those of `ExpansionSite`. A module that asks for Wikidata, for the size of a file or for the number of pages in a category leaves its call as it is written, with a problem that names what is missing. So does one that asks for a page's number (`mw.title.new(…).id`), unless the `PageSource` tells it (`ids`), or about a file, unless the `PageSource` tells that there is none (`filesExist`). A page of data whose title does not end in `.json` is read by its content model (`models`; `mw.loadJsonData`). For a wiki that has no Wikidata either, `LuaModules().without(Set("mw.wikibase"))` lets the modules see that. An error in a module is the notice that MediaWiki shows in its place, and no problem. What the module does otherwise is in [its list of decisions](DECISIONS.md).

What languages are called in other languages (`{{#language:de|fr}}`, `mw.language.fetchLanguageName`) is in [a module of its own](../language-names/README.md).

Modules take labels, statements and links of Wikidata's items when `mediawiki4s-wikitext-wikidata` tells them where the items are:

```scala
import ua.org.wikimedia.mediawiki4s.wikitext.wikidata.{EntityTexts, Wikidata, WikidataSettings}

val items = EntityTexts.of(entities, "enwiki") // each as wbgetentities writes it in JSON
val wikidata = Wikidata(items, WikidataSettings.wikimedia("enwiki"))
val lua = LuaModules().having(wikidata)
val described = Expander(live.site, live.source, Limits.Default, lua).expand(title, text, at)
println(described.used.entities) // the items that the page took, and what of each
```

`EntityTexts.of` is for items that you have; `live.entities` asks Wikidata for them; [a store](../../dumps/wikidata/README.md#wikidatas-items) has them on the disk; implement `EntitySource` to take them from elsewhere. An item that the source does not know leaves the call as it is written, with the problem `ItemNotKnown`; one that it tells is missing is `nil` to the module. The items that only the `qid` of a formula names are not in `used.entities`, as MediaWiki does not record them: a page kept by that list is not made anew when one of them changes. `{{#property:…}}` and `mw.wikibase.renderSnak` write values as text, `{{#statements:…}}` and `mw.wikibase.formatValue` with links and pictures. More is in [its list of decisions](../wikidata/DECISIONS.md).
