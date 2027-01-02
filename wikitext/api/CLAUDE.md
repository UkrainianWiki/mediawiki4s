# wikitext/api

`wikitextApi` (`mediawiki4s-wikitext-api`, package `wikitext.api`, on the other published wikitext modules, the client's `core`, `ext-wikibase`, `ext-wikisource` and `apidocs`): `action=parse` and `action=expandtemplates` answered as MediaWiki 1.47's API does, without HTTP ([the plan](../../docs/superpowers/plans/2026-12-29-wikitext-api.md); [decisions and gaps](DECISIONS.md)).

`WikitextApi.answer(params)` gives an `ApiAnswer`, errors too:

1. `Question.read` reads the parameters by `ApiDocs`' recorded facts (`SentValues`), in the order of MediaWiki's checks; `Unsupported` lists what is refused.
2. `ParseAnswer` or `ExpandAnswer` makes the fields as `Told`.
3. `AnswerJson` writes them in either version of the format.

`LiveWiki` is the `ServedWiki` over a wiki's API:

- Its `scripting` is the `LuaModules` to use, with the items of its `entities` where the wiki shows Wikidata's.
- `LiveEntities` asks Wikidata at once for what the saved page takes (`expect`), for the rest when it is needed, one question at a time. No failure of Wikidata is thrown, and nothing is asked for 10 s after a question without an answer.
- `LiveTimelines` looks for the pictures of `<timeline>`s at `upload.wikimedia.org`, only when `LiveWiki` is given a backend for it.
- What was told is kept for 5 minutes (`Kept`), Wikidata's properties for a day, what the wiki counts for an hour, its description of itself for good. That there is no such property is kept for 5 minutes only. A page that a request names is asked for anew. Whole items have a room of 64 MB, whole properties another.

`ParseAnswerSpec`, `ExpandAnswerSpec` and `FormulaAnswerSpec` compare with MediaWiki's saved answers (`api/answers.jsonl`, `api/formulas.jsonl`); a part that differs for good has its line and reason in `api/differs.tsv`.
