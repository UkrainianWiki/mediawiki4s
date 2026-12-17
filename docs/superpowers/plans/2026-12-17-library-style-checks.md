# The bots' style checks on the library — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Hold every project of the build to the bots' code-style checks (compiler warnings, fatal;
Scalafix on main code, generated code and tests), with the findings fixed and CI enforcing them.

**Architecture:** Two pull requests. PR 1 (branch `style-checks-generator`) changes the generator's
template and regenerates, cleans `codegen`, splits the Scalafix configuration and switches `codegen`
on. PR 2 (branch `style-checks-library`, from `main` once PR 1 has landed) cleans and switches on
every other project, one commit per module, and moves CI to one Scalafix run over the build.

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, sbt-scalafix 0.14.10, Scalafmt 3.11.5, scalatest.

**Spec:** [docs/superpowers/specs/2026-12-17-library-style-checks-design.md](../specs/2026-12-17-library-style-checks-design.md)

## Global Constraints

- No change of behaviour: `sbt test` passes after every task; the `generated` check
  (`sbt generateModules` then `git status --porcelain` empty) passes after every task of PR 2 and
  after Task 1.
- No change of a public signature: the public API dump (Task 3, step 1) is identical before and
  after every task of PR 2, and `compatCheck` against the `0.0.0-BEFORE` baseline passes (TASTy-MiMa
  sees the named tuples' field names that class files erase; `ExplicitResultTypes` writes the types
  the compiler infers).
- A marker (`// scalafix:ok {Rule}`, `@nowarn`) only for a real exception, with its reason on the
  line: a `var` in a hot loop, a `null` a Java API needs, a print at a command line's edge.
- A number named for `NoMagicNumber` is a `private val` (or `private[pkg]`) with a capitalised name
  that says what it is; never a new public member.
- After every Scalafix rewrite run `sbt scalafmtAll scalafmtSbt`: CI checks the formatting.
- The bots-only rules (`effectPolymorphism`, `rawRequest`) live only in `bots/.scalafix.conf`.
- No personal names or local paths in any file or commit (CLAUDE.md, "Privacy rules").
- Commits end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Review Focus

- A `._N` rewritten into a pattern or a `collectFirst`: the same element is chosen (`minBy`/`maxBy`
  ties keep the first, as before) — the module's own spec must cover it, else add a case.
- A `-Wsafe-init` fix that reorders the members of an object: no value read before it is set.
- An explicit `.toString` added for `-Wtostring-interpolated` in an error message or a
  `toString`: the text is unchanged (the specs that pin messages stay green).
- The registry's `@nowarn("cat=deprecation")`: kept where a set has a deprecated module (`core`),
  dropped where none has (the packs); `-Werror` then holds both ways.
- The README and the migration guide still match `examples` word for word (`DocSnippetsSpec`), the
  quick start within 20 lines.

---

## PR 1: the generator (branch `style-checks-generator`)

### Task 1: the template writes code that passes the rules

**Files:**
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/Renderer.scala` (`get` at
  line ~190, `contains` at ~198, `imports` at ~123)
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/Generator.scala` (`NoWarn`,
  line 15, and its use in the registry file)
- Modify: `codegen/src/test/resources/golden/expected/*.scala.txt`
- Regenerated: `core/src/{main,test}/scala/.../modules/generated/`,
  `ext-wikibase/.../wikibase/generated/`, `ext-wikimedia/.../wikimedia/generated/`

- [ ] **Step 1: Change the golden files first.** In each expected file: `get` reads
  `underlying.collectFirst { case (name, value) if name == wireName => value }`; `contains` reads
  `underlying.exists((name, _) => name == wireName)`; each import names one member
  (`import ua.org.wikimedia.mediawiki4s.api.ApiRequest`, one line each, in the order of today's
  braces); `SampleRegistry.scala.txt` carries `@scala.annotation.nowarn("cat=deprecation")` only
  if the sample set has a deprecated module (keep it if it has one today).
- [ ] **Step 2: Run** `sbt "codegen/testOnly *GeneratorSpec"`. Expected: FAIL, the rendered text
  differs from the golden files at `get`, `contains` and the imports.
- [ ] **Step 3: Implement** in `Renderer`: the two lines; `imports` renders one `import pkg.Name` per
  name (the `group` helper and its brace and wrap cases go). In `Generator`: the registry gets
  `NoWarn` only when one of its classes is deprecated (the same test the class files use).
- [ ] **Step 4: Run** `sbt "codegen/testOnly *GeneratorSpec"`. Expected: PASS.
- [ ] **Step 5: Regenerate and check:** `sbt generateModules`, then
  `sbt "core/testOnly *GeneratedParamsSpec *BindingsOracleSpec" "extWikibase/test" "extWikimedia/test"`.
  Expected: PASS; `git status` shows only generated files, the golden files and the two codegen
  sources. Check that no `._1`/`._2` remains: `grep -rlE '\._[12]\b' --include=*.scala core/src ext-*/src | grep generated` prints nothing.
- [ ] **Step 6: Commit** "Codegen: the template without tuple accessors, one import a line, the
  registry's nowarn only for a deprecated module; regenerated".

### Task 2: the configuration split, `codegen` clean and switched on

**Files:**
- Modify: `.scalafix.conf` (drop the regexes `effectPolymorphism` and `rawRequest`; its header
  comment says it is the build's shared file)
- Create: `bots/.scalafix.conf` — `include` of the shared file (relative path, tried: `include` and
  `DisableSyntax.regex += {…}` work) and the two regexes appended, as they read today
- Create: `.scalafix-test.conf` — `include` of the shared file, then
  `rules = [DisableSyntax, "file:scalafix-rules/NestedFlatMap.scala"]` (`NoQualifiedName`, a later
  rule, was added to both lists by the pull request that introduced it)
- Modify: `build.sbt` — `styleChecks` gains `Test / scalafixConfig := Some(file(".scalafix-test.conf"))`
  (if sbt-scalafix does not honour the setting per configuration, CI passes
  `--config=.scalafix-test.conf` to `Test/scalafix` instead; record the ruling); `botsCommon` and
  `botsOversight` set `Compile / scalafixConfig := Some(file("bots/.scalafix.conf"))`; `codegen` gets
  `styleChecks`; the comment above `styleChecks` names the projects it covers
- Modify: `codegen/src/main/scala/...` (13 files) and `codegen/src/test/scala/...` (5 files)
- Modify: `.github/workflows/build.yml` line 46: `sbt "bots/scalafix --check" "codegen/scalafixAll --check"`
  (the bots' tests join in Task 7)
- Modify: `docs/code-style-tooling.md` ("What runs": the three configs and `codegen`), CLAUDE.md
  (the sentence "The bots are checked further" names `codegen` and the test config)

- [ ] **Step 1: Split the config and switch `codegen` on; see it fail.**
  `sbt "bots/scalafix --check" "codegen/compile"`. Expected: the bots pass (their rules are
  unchanged: check that a `.request(` in a bot is still refused by adding one, then removing it);
  `codegen/compile` fails with its warnings as errors (27).
- [ ] **Step 2: The semantic rewrites, in a commit of their own:**
  `sbt "codegen/scalafix OrganizeImports ExplicitResultTypes RedundantSyntax" scalafmtAll`, then
  `sbt "codegen/test"`. Expected: PASS. Commit "Codegen: imports and result types by Scalafix".
- [ ] **Step 3: The compiler's findings by hand** until `sbt codegen/compile codegen/Test/compile`
  passes (interpolations made explicit, discarded values handled).
- [ ] **Step 4: Scalafix's findings by hand** until `sbt "codegen/scalafixAll --check"` passes:
  34 `._N`, 11 numbers, 9 `var`, 4 `null`, 2 `val` patterns, 1 `return`, in main code; the prints
  of `Main` (lines ~38, 49, 53, 120) keep `// scalafix:ok DisableSyntax.println` with the reason
  "the command line's edge"; the tests' 5 files.
- [ ] **Step 5: Run** `sbt codegen/test "bots/scalafix --check" "codegen/scalafixAll --check" scalafmtCheckAll scalafmtSbtCheck`, then `sbt generateModules` and `git status --porcelain`: no generated file listed (the edits of
  Steps 3 and 4 are still uncommitted, so the status is not empty). Expected: all pass.
- [ ] **Step 6: Commit** "Codegen: held to the style checks; the Scalafix configuration split" with
  the docs and the workflow.

PR 1 opens here (title "Codegen under the style checks; the generated code without tuple
accessors"), its body naming the spec and plan.

---

## PR 2: the library (branch `style-checks-library`, from `main` after PR 1)

Each task: switch the module on (`.settings(styleChecks)`), see the compile or the check fail, the
semantic rewrites in their own commit, the fixes by hand in the next, the module's tests green.

### Task 3: the public API dump, then `model`

**Files:** `build.sbt`; `model/src/main/scala/...` (4 files: `record/FileSummary.scala`,
`title/SiteInfo.scala`, `title/TitleCodec.scala`, `title/Namespace.scala`); `model`'s tests.

- [ ] **Step 1: Dump the public API before any change**, for comparison at the end of every task:
  `sbt "model/compile" "core/compile" "testkit/compile" "cats/compile" "zio/compile" "pekko/compile" "ox/compile" "extWikibase/compile" "extWikimedia/compile"`, then
  `find model core testkit integrations ext-* -path '*target/scala-3.9.0/classes/*' -name '*.class' | sort | xargs javap -public > "$SCRATCH/api-before.txt"`
  (`$SCRATCH` the session's scratch folder, never the repository). `javap` does not see what
  class files erase (a named tuple's field names, so a selection's row shape), so the same state is
  also published as a baseline for TASTy-MiMa: `sbt 'set ThisBuild / version := "0.0.0-BEFORE"'
  publishLocal` (removed from `~/.ivy2/local/ua.org.wikimedia` after Task 7).
- [ ] **Step 2: Switch `model` on; see it fail:** `sbt model/compile "model/scalafixAll --check"`.
  Expected: Scalafix reports 5 `._N`, 5 numbers, 2 `var`, and the semantic diffs.
- [ ] **Step 3: Semantic rewrites; commit.** As Task 2 step 2, for `model` (the 18 `Namespace`
  constants get `: Int`).
- [ ] **Step 4: By hand:** `FileSummary`'s `dated.minBy(_._1)._2` and `maxBy` as a pattern
  (`dated.minByOption((at, _) => at).map((_, v) => v)` or equivalent, same element on ties); the
  rest. `TitleCodec`'s two `var` are rewritten or kept with a marker and its reason.
- [ ] **Step 5: Run** `sbt model/test core/test "model/scalafixAll --check"` and the API dump again
  (`api-after.txt`); `diff` the two; and `sbt -Dmediawiki4s.compat.baseline=0.0.0-BEFORE
  compatCheck`. Expected: PASS; the diff is empty and neither MiMa nor TASTy-MiMa reports a problem. Commit
  "Model: held to the style checks".

### Task 4: `core`

**Files:** `build.sbt`; `core/src/main/scala/...` (27 hand-written files), generated (already clean
after PR 1), `core/src/test/scala/...` (28 files).

- [ ] **Step 1: Switch on; see it fail:** `sbt core/compile "core/scalafixAll --check"`. Expected:
  29 warnings as errors; Scalafix: 21 `._N`, 27 numbers, 21 nested `flatMap`, 7 `var`, 2 `null`,
  13 full names (`NoQualifiedName`); tests: their `._N`, `var`, `null`, `val` patterns and 62 full
  names. No `effectPolymorphism` or `rawRequest`
  finding (the shared config has neither).
- [ ] **Step 2: Semantic rewrites; commit** ("Core: imports and result types by Scalafix"). The 7
  `Fields` selections get their full types (the owner's choice).
- [ ] **Step 3: Compiler findings; commit** ("Core: interpolations and discarded values explicit,
  initialisation order").
- [ ] **Step 4: Scalafix findings in main code; commit** ("Core: no tuple accessors, named numbers,
  for-comprehensions, imports instead of full names"). A full name is imported, under an alias
  where it clashes (`_root_.` only where a local name shadows a root package). A nested `flatMap` over an abstract `F` becomes a `for` with
  `sttp.monad.syntax.*` (CONTRIBUTING.md).
- [ ] **Step 5: Tests' findings; commit** ("Core's tests: the shared rules").
- [ ] **Step 6: Run** `sbt core/test extWikibase/test extWikimedia/test "core/scalafixAll --check"`,
  the `generated` check, the API dump diff. Expected: PASS, empty diff.

### Task 5: `testkit`, the integrations, the packs

**Files:** `build.sbt`; `testkit` (4 main files, 2 test files), `ext-wikibase` (1 + 1), `ext-wikimedia`
(4 + 1); `cats`, `zio`, `pekko`, `ox` (semantic rewrites only).

- [ ] **Step 1: Switch on; see it fail**, per project as Task 4 step 1 (full names: 2 in
  `testkit`, 1 in `ox`'s tests).
- [ ] **Step 2: Semantic rewrites; commit.** Then the hand fixes; commit per project with findings.
- [ ] **Step 3: Run** `sbt test "testkit/scalafixAll --check" "cats/scalafixAll --check" "zio/scalafixAll --check" "pekko/scalafixAll --check" "ox/scalafixAll --check" "extWikibase/scalafixAll --check" "extWikimedia/scalafixAll --check"`, the `generated` check (the packs' generated code), the API dump diff. Expected: PASS, empty diff.

### Task 6: `examples`

**Files:** `build.sbt` (`styleChecks`; `Compile / scalafix / unmanagedSources := Seq.empty` so main
code is not checked, its tests are); `examples/src/main/scala/.../LoginAndEdit.scala`, `Migration.scala`,
`QuickStart.scala`; `README.md`; `docs/migration-from-legacy.md`; `examples`' 1 test file.

- [ ] **Step 1: Switch on; see it fail:** `sbt examples/compile`. Expected: the 3 warnings as errors.
- [ ] **Step 2: Fix in the code and the document together:** each `wiki.session.login(…)` keeps its
  answer and uses it (`val me = wiki.session.login(credentials)`, then `me` where the example
  already shows the account, or in one added line); the quick start's timestamp interpolation gets
  `.toString`; the quick start stays within 20 lines.
- [ ] **Step 3: Run** `sbt examples/test "examples/scalafixAll --check"`. Expected: PASS
  (`DocSnippetsSpec` included). Commit "Examples: held to the compiler's checks, the documents
  with them".

### Task 7: the bots' tests, CI over the build, the docs

**Files:** `bots/common/src/test/...` (1 file), `bots/oversight/src/test/...` (7 files);
`.github/workflows/build.yml`; `build.sbt` (the `styleChecks` comment);
`docs/code-style-tooling.md`; `CONTRIBUTING.md`; `CLAUDE.md`.

- [ ] **Step 1: See the bots' tests fail:** `sbt "bots/scalafixAll --check"` now runs their tests
  under `.scalafix-test.conf`. Expected: the 8 files' findings. Fix them.
- [ ] **Step 2: CI:** the build job's Scalafix step becomes `sbt -Dsbt.color=false "scalafixAll --check"`
  (the root aggregates every project; `smoke` is not one). Run it locally. Expected: PASS.
- [ ] **Step 3: Docs:** `docs/code-style-tooling.md` — "What runs" covers every project and the
  three configs, the tests' rules and why (the spec's "Tests"), `examples`' exception; the section
  "Before the library is checked too" goes; "Why these" keeps its reasons. CONTRIBUTING.md and
  CLAUDE.md say the whole build is checked, not only the bots.
- [ ] **Step 4: Run everything CI runs:** `sbt scalafmtCheckAll scalafmtSbtCheck Test/compile "scalafixAll --check" test compatCheck`, the `generated` check, the API dump diff. Expected: all pass, empty diff.
- [ ] **Step 5: Commit** "The whole build under the style checks in CI; the docs".

PR 2 opens here (title "The library under the style checks").
