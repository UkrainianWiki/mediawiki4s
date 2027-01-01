# wikitext/tools

`wikitextTools` (package `wikitext.tools`, unpublished, on the client's `core`, `dumpsPages`, `wikitextLanguageNames` and the tests of `wikitextHtml`, `wikitextLua` and `wikitextWikidata`) does for `parser-features/`, a folder outside sbt, what needs our modules. [Its README](../../parser-features/README.md) has the files, the scripts and the commands. `Main` has three:

- `answers`: our answers to its cases. `OurAnswersSpec` fails when a change of a module changes one.
- `official`: our answers to MediaWiki's own tests. `OfficialAnswersSpec` fails in the same way.
- `count`: how many pages of a wiki's dumps use each name (`MarkupCount`, `ModuleUse`), by which `use.py` there ranks our gaps.
