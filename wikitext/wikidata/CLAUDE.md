# wikitext/wikidata

`wikitextWikidata` (`mediawiki4s-wikitext-wikidata`, package `wikitext.wikidata`, on `wikitextLua` and ujson): what a page takes from Wikidata, by `mw.wikibase` of its modules, `{{#property:}}` and `{{#statements:}}` ([the design](../../docs/superpowers/specs/2026-12-29-wikitext-wikidata-design.md); [decisions and gaps](DECISIONS.md)).

- `Wikidata(source, settings)` is the `LuaExtension` for `LuaModules.having`. **Wikibase's own two Lua files run as they are**; `EntityFunctions` answers what they ask of PHP.
- The entities come from an `item.EntitySource` of `model`, which has names and pages apart from the whole entity; `KeptEntities` asks for each thing once a page. One that the source does not know about leaves the call as it is written, with the problem `ItemNotKnown`.
- `SignsOfItems` tells where the signs of `<math qid>` lead, for the renderer (`Scripts.signs`).
- What the page took of which entity is `Used.entities` (`EntityUse`, by Wikibase's aspects).
- A value of a type that is not known here is the problem `NoValueType`.

`SavedWikidataSpec` compares text and usage with MediaWiki's saved answers, `WikidataLanguagesSpec` those of wikis in seven other languages; `WikibaseSuiteSpec` runs Wikibase's own Lua tests.
