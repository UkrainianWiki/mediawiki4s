# The bots' style checks on the library

## Intent

The bots are held to the code-style rules of [CONTRIBUTING.md](../../../CONTRIBUTING.md#code-style)
by tools ([docs/code-style-tooling.md](../../code-style-tooling.md)): Scalafix's rules of
`.scalafix.conf` and the compiler's warnings, fatal (`styleChecks` in `build.sbt`). The library is
not, and it shows: `record/FileSummary.scala` reads `dated.minBy(_._1)._2`, `core` has 21 tuple
accessors, 27 magic numbers and 21 nested `flatMap`s. Most of these rules make code easier to read
for anyone, not only in the bots. The goal is the library's modules held to the same rules, the
findings fixed, and the checks switched on in CI so that they stay fixed.

**Goals**
- Every project of the build but `smoke` compiles with `styleChecks` and its main code passes
  `scalafix --check`, both in CI's build job.
- The findings fixed in the code, not silenced.

**Non-goals**
- Tests are not held to more than the bots' tests are (the compiler's lighter set; no Scalafix).
- No change of behaviour and no change of a public signature: the full suite, `compatCheck` and
  the `generated` job stay green.

**Anti-goals**
- A marker (`// scalafix:ok …`, `@nowarn`) to make a finding go away. A marker is for a real
  exception, with its reason beside it, as the bots' `Matcher` (`var` in a hot loop) and console
  (`println`) have.

## What was measured (main, 2026-12-17)

Hand-written main code, findings of the rules that apply to the library (below):

| Project | files | `._N` | magic number | nested `flatMap` | `var` | `null` | other | compiler warnings |
|---|---|---|---|---|---|---|---|---|
| `model` | 4 | 5 | 5 | 0 | 2 | 0 | 0 | 0 |
| `core` | 27 | 21 | 27 | 21 | 7 | 2 | 0 | 29 |
| `testkit` | 4 | 2 | 4 | 0 | 0 | 1 | 0 | 6 |
| `cats`, `zio`, `pekko`, `ox` | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| `ext-wikibase` | 1 | 1 | 2 | 0 | 0 | 0 | 0 | 0 |
| `ext-wikimedia` | 4 | 0 | 4 | 0 | 0 | 1 | 0 | 1 |
| `codegen` | 13 | 34 | 11 | 0 | 9 | 4 | 7 (`println` 4, val pattern 2, `return` 1) | 27 |
| `examples` | 5 | 0 | 10 | 0 | 0 | 0 | 35 `println` | 3 |

The compiler's warnings are mostly `-Wtostring-interpolated` (45 of 68), then discarded values (about
10), `-Wsafe-init` (2) and an unused `@nowarn` in each pack's generated code (2). The semantic rules
(`OrganizeImports`, `ExplicitResultTypes`, `RedundantSyntax`) are rewrites Scalafix applies itself:
about 1,650 lines in 82 hand-written files, nearly all imports split one name a line.

The generated code adds 525 `._N`, every one the same line of the generator's template
(`underlying.find(_._1 == wireName).map(_._2)` in each class's `get`).

## Which rules where

- **The shared rules** (`.scalafix.conf`): everything the file holds today except the two below.
- **Bots only** (`bots/.scalafix.conf`, which `include`s the shared file and appends with
  `DisableSyntax.regex += {…}`; both were tried and work): `effectPolymorphism` (the library is
  effect-polymorphic by design: 38 hits in `core`, 8 in `testkit`, 2 in `cats`) and `rawRequest` (the
  raw tier is the library's, for its users: 42 hits in `core`). The bots' projects point
  `scalafixConfig` at it.
- **`examples`**: the compiler's checks only, no Scalafix. Its code is the README's and the
  migration guide's, word for word (`DocSnippetsSpec`): a reader expects `println` and `limit(55)`
  there, and imports inside the block; the quick start must stay within 20 lines.
- **Generated code**: under the compiler's checks with its project, out of Scalafix (the per-project
  exclusion of `docs/code-style-tooling.md`, "Pitfalls met"). The `generated` job already pins it to
  the generator, so a Scalafix run over it would only check the template's strings; the template is
  still fixed (its `._N` and the unused `@nowarn`), since its output is read.

## Approaches

- **One pull request per module** (six): each switches its module on as it is cleaned. Considered,
  and more ceremony than mechanical work needs.
- **One pull request per rule**: uniform diffs, but nothing enforced until the last.
- **Two pull requests (chosen by the owner):** the generated code must go in a pull request of its
  own (CLAUDE.md, "Pull requests"), and everything else fits one, with a commit per module.

## The two pull requests

1. **The generator.** The template's `get` without `._N` and without an unused `@nowarn`; `sbt
   generateModules` and the golden files of `GeneratorSpec` follow; `codegen`'s own findings fixed;
   `codegen` gets `styleChecks` and joins the CI's Scalafix run. The generated folders' exclusion
   from Scalafix lands here, for the projects that hold them. `codegen` is a command-line tool: its
   prints at the edge carry the `println` marker with a reason.
2. **The library.** `model`, `core`, `testkit`, the four integrations, the two packs and `examples`
   get `styleChecks`; all but `examples` join the Scalafix run; the config split above lands; one
   commit per module, and the semantic rules' rewrites in commits of their own, apart from the
   fixes by hand, so a reviewer reads the hand-made ones without 1,650 lines of imports around
   them. The docs follow: `docs/code-style-tooling.md` ("What runs"; the section "Before the library
   is checked too" goes), CONTRIBUTING.md and CLAUDE.md where they say only the bots are checked.

CI's build job runs one Scalafix check over every covered project (in place of `bots/scalafix
--check`) and compiles them all, as it does today.

## Left to the builder

- Each finding's fix: a pattern or a case class for `._N`, a named constant for a number (its name
  says what it is, as the bots' do), a `for` for a nested `flatMap`, `.toString` made explicit or a
  `Show`-like rendering for an interpolation. A `var` or a `null` that is a real exception (a hot
  loop, a Java API) keeps a marker with its reason.
- How `examples` and the generated folders are left out of Scalafix (a setting per project), and
  how CI names the projects.
- The commit order inside the second pull request.
