# api

The client for MediaWiki's Action API: `api` is the unpublished aggregate of its modules, each in the folder of its name, and `sbt api/test` runs their tests. `model`, which every group uses, and `codegen` and `snapshots/`, which serve the dump tables too, stay in the root.

What holds for the bindings of every module, the packs' too, is in [core/CLAUDE.md](core/CLAUDE.md): how a new API action is added, the shape of the entry points, the rule for response types and the tests.

## testkit

Published test support, on `core` alone: `ScriptedBackend`, `VirtualTime`, `TestWiki`, `ParamInfoOracle` and `Fixtures`.

- `core`'s own tests compile its sources (`api/testkit/src/main/scala`) directly, because sbt rejects `core(test) -> testkit -> core` as a cycle.
- `cats`, `zio`, `pekko` and `ox` get the kit through `core % "test->test"`.

## The extension packs

`ext-wikibase`, `ext-wikimedia` and `ext-wikisource` (`mediawiki4s-ext-{name}`), each on `core` alone.

- **The request side** is generated: `{name}.generated`, with its registry (`WikibaseRegistry`, `WikimediaRegistry`, `WikisourceRegistry`) and its examples in the test sources. Only `sbt generateModules` writes it, from `snapshots/{name}/`. `ext-wikimedia` has a second set, `assessments`, in `wikimedia.assessments.generated` with `AssessmentsRegistry`.
- **The typed bindings** are beside it, in the package of the pack's name, and each pack's own `CLAUDE.md` lists them. They have the shape of `core`'s and are built on `BindingSupport`, never on copies of its helpers. Their fields are decided from the extension's PHP source on its master branch, or on the release that the binding's scaladoc names.
- **The tests** depend on `core`'s (`test->test`), so a pack's spec reuses `GeneratedSetBehaviours` and the kit. `{Name}BindingsSpec` runs the oracle against the pack's snapshot and the `BindingStyle` checks (the binding files, their tier lines, no default arguments, the limit `max`) as `BindingStyleSpec` does for `core`; `{Name}IntegrationSpec` is tagged `Integration`. A pack's fixtures are in its `src/test/resources/{package}/`.
- **A new binding of a pack** takes core's steps, but its lines go into `{Name}BindingsSpec` (`statedTiers`, the forms with a limit and those without, the oracle's `check`) and into the table of the pack's `CLAUDE.md`. `BindingsOracleSpec`, `BindingStyleSpec`, `OracleModules` and `apidocs`' `TypedBindings` and `RawOnly` are for `core` only. A module without a limit parameter goes without `BindingSupport.sized`, which would throw.
