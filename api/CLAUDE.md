# api

`api` (`api/`): the unpublished aggregate of the API client's modules, each in the folder of its name: `core`, `testkit`, `cache`, `cli`, `apidocs` (with `gen`), `integrations` and the packs `ext-wikibase`, `ext-wikimedia` and `ext-wikisource`. `sbt api/test` runs their tests. `model`, which every group uses, and `codegen` and `snapshots/`, which serve the dump tables too, stay in the root.

`testkit`: published test support, depending only on `core`: `ScriptedBackend`, `VirtualTime`, `TestWiki`, `ParamInfoOracle` and `Fixtures`. `core`'s own tests compile its source directory (`api/testkit/src/main/scala`) directly, because sbt rejects `core(test) -> testkit -> core` as a cycle; `cats`, `zio`, `pekko` and `ox` get the kit through `core % "test->test"`.

`ext-wikibase`, `ext-wikimedia` and `ext-wikisource` (`mediawiki4s-ext-wikibase`, `mediawiki4s-ext-wikimedia`, `mediawiki4s-ext-wikisource`): the extension packs: their generated request sides, written by `sbt generateModules` from `snapshots/wikibase/`, `snapshots/wikimedia/` and `snapshots/wikisource/`: `wikibase.generated` (35 classes, `WikibaseRegistry`), `wikimedia.generated` (28 classes, `WikimediaRegistry`) and `wikisource.generated` (4 classes, `WikisourceRegistry`), with their examples in the test sources. Each has typed bindings beside them, in `wikibase`, `wikimedia` and `wikisource` (each pack's own `CLAUDE.md`). Each depends only on `core`, and its tests on `core`'s (`test->test`), so a pack's spec reuses `GeneratedSetBehaviours` and the kit.

What holds for the bindings of every module, the packs' too, is in [core/CLAUDE.md](core/CLAUDE.md): how a new API action is added, the shape of the entry points, the rule for response types and the tests. A pack's own `CLAUDE.md` has its bindings.
