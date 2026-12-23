# Generated namespace setters Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every generated setter of a `namespace` parameter takes `title.Namespace`, so a caller writes `.namespace(Namespace.File)` and never `.namespace(6)` or `.namespace(ns.value)`.

**Architecture:** The generator's `ScalaParam` maps the snapshot kind `namespace` to `Namespace` (it maps it to `Int` today) and sends `.value`; the generated classes import `title.Namespace`. `Snippet.render` and the generated examples write `Namespace.{Constant}` for a core namespace and `Namespace(n)` for any other. The hand-written call sites change mechanically. One pull request: the owner's exception for step 2 (design, "Step 2").

**Tech Stack:** Scala 3.9, sbt, the generator (`codegen`), `apidocs`.

**Spec:** `docs/superpowers/specs/2026-12-22-opaque-ids-design.md` (Step 2, item 2a).

## Global Constraints

- One pull request holds the generator, the regenerated files and the hand-written call sites (the owner's exception, recorded by a line this PR adds to CLAUDE.md's "Pull requests").
- Hand-written changes are only the mechanical ones the new type forces (`.namespace(6)` → `.namespace(Namespace.File)`, `.value` dropped): no new logic.
- No `Int` overload stays beside a `Namespace` setter ("Typed literals only").
- `namespaceAll()` stays as it is; `ParamMeta`'s kind string stays `"namespace"`; the wire form is unchanged.
- `mwx` is not affected: its words are the wire's.
- The generator depends on no project of the build, so it writes the type's name and import as text (`ua.org.wikimedia.mediawiki4s.title.Namespace`).
- Regeneration on Temurin 21 (CI's `generated` job); `sbt generateModules` twice writes nothing the second time.
- Code style of CLAUDE.md (no default arguments, no magic numbers, column 100, fatal warnings).

## Review Focus

1. A negative namespace in an example or a snippet: `-1` → `Namespace.Special`, `-2` → `Namespace.Media` (Task 2).
2. A wiki's own namespace: `100` → `Namespace(100)`, never a constant (Task 2).
3. A multi-value: `cmnamespace=0|-1` → `.namespace(Namespace.Main, Namespace.Special)`; `*` still `namespaceAll()` (Task 2).
4. A namespace value that is not a whole number (`ns=x`, `ns=06`) still goes through `.param(…)` unchanged (Task 2).
5. A pack's generated class with a namespace parameter compiles with its import (Task 1).

---

### Task 1: The generator writes `Namespace`

**Files:**
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/ScalaParam.scala` (`valueType`, `single`, `multi`, `sampleValue`; a `usesNamespace` beside `usesInstant`)
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/Renderer.scala` (`imports`: `import ua.org.wikimedia.mediawiki4s.title.Namespace` when a parameter uses it)
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/Generator.scala` (the examples' imports: the same import when an example contains `ScalaParam.SampleNamespace`)
- Modify: `codegen/src/test/resources/golden/expected/SamplesParams.scala.txt`, `SampleRegistryExamples.scala.txt`
- Test: `codegen/src/test/scala/ua/org/wikimedia/mediawiki4s/codegen/RendererSpec.scala`, `GeneratorSpec.scala`
- Regenerated: `core/.../modules/generated/`, `ext-*/…/generated/`, their examples, `apidocs/.../docs.json` (if it changes)

**Interfaces:**
- Produces: a namespace setter `def namespace(values: Namespace*)` (multi) or `def namespace(value: Namespace)` (single); `ScalaParam.SampleNamespace: String = "Namespace.Main"`.

- [ ] **Step 1: Write the failing tests.** Golden `SamplesParams.scala.txt` gets `def namespace(values: Namespace*): SamplesParams =` with `ParamValue.Multi(values.map(_.value.toString))` and the import line `import ua.org.wikimedia.mediawiki4s.title.Namespace` after the `modules` import group; `SampleRegistryExamples.scala.txt` calls `.namespace(Namespace.Main)` and imports it. `RendererSpec` line 838's expectation `".namespace(0)"` becomes `".namespace(Namespace.Main)"`; add a case "write a single-valued namespace setter taking a Namespace" (a `namespace` parameter, not multi: `def x(value: Namespace)` and `ParamValue.Single(value.value.toString)`).
- [ ] **Step 2: Run** `sbt "codegen/testOnly *GeneratorSpec *RendererSpec"`. Expected: FAIL on the golden diff and the new case.
- [ ] **Step 3: Implement** in `ScalaParam`: `valueType` gives `"Namespace"` for `ParamKind.Namespace` (`Limit` stays `Int`); `single` `s"$x.value.toString"`; `multi` `s"$xs.map(_.value.toString)"`; `sampleValue` `Some(ScalaParam.SampleNamespace)`; `usesNamespace: Boolean = api.kind == ParamKind.Namespace`. `Renderer.imports` adds the import when `params.exists(_.usesNamespace)`; `Generator`'s examples when an example contains `SampleNamespace`.
- [ ] **Step 4: Run** `sbt "codegen/test"`. Expected: PASS.
- [ ] **Step 5: Regenerate** with `sbt "codegen/run generate"` (not `apidocsGen` yet: Task 2 changes the examples' writer). Expected: core and pack classes rewritten; `core/Test/compile` fails only at hand-written call sites (Task 3).
- [ ] **Step 6: Commit** `The generator writes Namespace for a namespace parameter` (generator, golden files, regenerated classes).

### Task 2: Snippets and the examples as code write `Namespace`

**Files:**
- Modify: `apidocs/src/main/scala/ua/org/wikimedia/mediawiki4s/apidocs/Snippet.scala` (`one`, `Value`, `valueImports`)
- Modify: `apidocs/gen/.../WriteExamples.scala` only if its import collapse needs the new import (it reads the snippets' `// import` lines)
- Test: `apidocs/src/test/scala/ua/org/wikimedia/mediawiki4s/apidocs/SnippetSpec.scala`, `TypedSnippetSpec.scala`, `TypedExamplesSpec.scala`
- Regenerated: `apidocs/src/test/scala/.../generated/CoreExamples.scala`, `CoreTypedExamples.scala` (and the packs' examples files)

**Interfaces:**
- Consumes: Task 1's setters.
- Produces: `Value(text: String, imports: Set[String])` in place of `Value(text, instant)`; the constant's name of a core namespace is its `Namespace.CanonicalNames` entry without spaces (`User talk` → `UserTalk`), `Main` for 0.

- [ ] **Step 1: Write the failing tests** in `SnippetSpec`: line 147/149 `AllPagesParams().namespace(Namespace.Main)`; line 265 `.namespace(Namespace.Main, Namespace.Special)`; new cases "write a wiki's own namespace as Namespace(100)" (`apnamespace=100` → `.namespace(Namespace(100))`), "write -2 as Namespace.Media", "keep a namespace that is not a whole number as a param" (`apnamespace=06` → `.param("apnamespace", ParamValue.Single("06"))`), and "import Namespace" (the header holds `// import ua.org.wikimedia.mediawiki4s.title.Namespace` exactly when a namespace is written). `TypedSnippetSpec` 142/164 and `TypedExamplesSpec` 318: `RecentChangesParams().namespace(Namespace.Main)`, `AllPagesParams().namespace(Namespace.Talk)`.
- [ ] **Step 2: Run** `sbt "apidocs/testOnly *SnippetSpec *TypedSnippetSpec"`. Expected: FAIL.
- [ ] **Step 3: Implement** `Snippet.one` for `ParamKind.Namespace` (the `toIntOption`/round-trip check kept), the constant table from `Namespace.CanonicalNames`, and the import through `Value.imports`.
- [ ] **Step 4: Regenerate the examples** with `sbt apidocsGen/run scalafmtAll`, then run `sbt apidocs/test apidocsGen/test`. Expected: PASS, `ExamplesSpec`, `ExplainSpec` and `TypedExamplesSpec` included.
- [ ] **Step 5: Commit** `Snippets and examples write Namespace`.

### Task 3: The hand-written call sites and documents

**Files:** every `.namespace(…)` call on a generated class outside `*/generated/*` (`git grep -n -E "\.namespace\(" -- ':!*/generated/*'`): bindings (`AllDeletedRevisions.ofPage`), the bots (`WikiSiteReader`, `WikiPageDirectory`, `OversightContainerSpec`), specs, scaladoc (`AllPages.scala:17`), `README.md` and `docs/migration-from-legacy.md` blocks (compiled by `examples`), `CLAUDE.md` (the flagship call's `.namespace(6)` → `.namespace(Namespace.File)`; layering 6's "`namespace` is `Int`" → "`namespace` is `title.Namespace`"; layering 10's "a generated setter still taking the number" dropped; the "Pull requests" exception line), `docs/compatibility.md` (drop "A generated setter still takes the number (`CategoryMembersParams().namespace(Namespace.File.value)`)"), the architecture design where it shows the flagship call.

- [ ] **Step 1:** `sbt Test/compile` lists every call site; change each mechanically (a literal to its constant, `ns.value` to `ns`). No other change.
- [ ] **Step 2: Run** `sbt -J-Xmx12g scalafmtAll scalafmtSbt scalafmtCheckAll scalafmtSbtCheck Test/compile "scalafixAll --check" test compatCheck`. Expected: success.
- [ ] **Step 3: Run** `sbt generateModules` and `git status --short`. Expected: nothing changed (CI's `generated` job). Then `git grep -n -E "namespace\((-?[0-9]|[a-z]+\.value)" -- ':!*/generated/*' ':!docs/superpowers/*'`. Expected: no hit.
- [ ] **Step 4: Commit** `Callers pass a Namespace to the generated setters`, push, open the pull request `Generated namespace setters take Namespace`.

### Task 4: The Namespace review's deferred minors

The owner asked for these in this pull request (the final review of PR #69).

**Files:**
- Modify: `core/src/test/resources/siteinfo/site.json` (or the fixture `SiteInfoSpec` reads): an alias of namespace 100
- Test: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/SiteInfoSpec.scala`
- Modify: `CLAUDE.md` (the `core` bullet's `json.IdCodecs` sentence names `title.Namespace` beside `model`'s ids)
- Modify: `core/src/main/scala/ua/org/wikimedia/mediawiki4s/modules/Compare.scala` (~339-342), `ext-wikibase/src/main/scala/ua/org/wikimedia/mediawiki4s/wikibase/WbGetEntities.scala` (~76-79): the field call scalafmt broke over three lines, rewritten so it fits (a local name or a shorter expression), formatting unchanged by `scalafmtAll`
- Modify: `SiteInfoSpec.scala` (the "name the well-known ids" case that duplicates `NamespaceSpec`'s: removed, or narrowed to what only `SiteInfo` reads)

- [ ] **Step 1: Write the failing test** in `SiteInfoSpec`: "read an alias of a wiki's own namespace": `SiteInfo.read` of the fixture gives `NamespaceAlias(Namespace(100), "{alias}")` among `namespaceAliases`, and the codec built from it parses `"{alias}:Example"` into `Namespace(100)`.
- [ ] **Step 2: Run** `sbt "core/testOnly *SiteInfoSpec"`. Expected: FAIL (the fixture has no such alias).
- [ ] **Step 3:** add the alias to the fixture; remove the duplicate case; reshape the two field calls; edit the CLAUDE.md sentence.
- [ ] **Step 4: Run** `sbt core/test extWikibase/test scalafmtCheckAll`. Expected: PASS.
- [ ] **Step 5: Commit** `The Namespace review's minors: a siteinfo alias of 100, one duplicate case, two field calls, CLAUDE.md`.
