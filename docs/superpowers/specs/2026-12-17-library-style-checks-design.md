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
- Every project of the build but `smoke` compiles with `styleChecks`; its main code (generated code
  included) and its tests pass `scalafix --check` with the rules that apply to them (below), all in
  CI's build job. The bots' tests join too.
- The findings fixed in the code, not silenced.

**Non-goals**
- No magic-number rule and no lighter compiler set changed for tests (see "Tests").
- No change of behaviour and no change of a public signature: the full suite, `compatCheck` and
  the `generated` job stay green. The 37 public members whose type `ExplicitResultTypes` writes
  keep the type the compiler infers today (below).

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
(`underlying.find(_._1 == wireName).map(_._2)` in each class's `get`), and its imports are grouped
in braces where `OrganizeImports` wants one name a line. Nothing else: with the template fixed, all
177 generated files pass the shared rules.

Tests (every project, the bots' included), the syntactic rules: 68 `._N`, 52 `var`, 16 `val`
patterns, 8 `null`, 1 nested `flatMap`, 1 `println`, in 46 files (28 in `core`, 7 in the oversight
bot, 5 in `codegen`, 2 in `testkit`, one each in the packs, `examples` and `botsCommon`); and 2,477
magic numbers (expected values), which are not checked.

The public members whose type `ExplicitResultTypes` writes (37): the 18 `Namespace` constants
(`val Media: Int = -2`), 7 constant strings of `core` and `testkit`, 3 of `codegen`, and 7 field
selections (`LogEvents.default` and `visibility`, `Search.default`, `RecentChanges.default` and
`visibility`, `UserContribs.default`, `ImageInfo.all`, `AbuseLog.default`, `SiteMatrix.default`).
The selections' types are long (`LogEvents.default` names 13 fields with their types); they are
written out all the same, by the owner's choice: they are the row shape a caller reads, and a
change to a selection then shows in a diff as a change of type.

## Which rules where

- **The shared rules** (`.scalafix.conf`): everything the file holds today except the two below.
- **Bots only** (`bots/.scalafix.conf`, which `include`s the shared file and appends with
  `DisableSyntax.regex += {…}`; both were tried and work): `effectPolymorphism` (the library is
  effect-polymorphic by design: 38 hits in `core`, 8 in `testkit`, 2 in `cats`) and `rawRequest` (the
  raw tier is the library's, for its users: 42 hits in `core`). The bots' projects point
  `scalafixConfig` at it.
- **`examples`**: the compiler's checks only, no Scalafix on its main code. Its code is the
  README's and the migration guide's, word for word (`DocSnippetsSpec`): Scalafix would flag 35
  `println` and 10 numbers (`limit(5)`), which is how the documents show a call and its result. The
  compiler flags three lines, fixed in `examples` and in the document together: the two logins whose
  answer is thrown away (`wiki.session.login(credentials)` in `LoginAndEdit`, and in `Migration`)
  keep it and use it (`val me = …`). The third, the quick start's
  `${row.revisions.head.timestamp}`, is `-Wtostring-interpolated`, which is now the bots' only (see
  "Interpolation" below), so the line stays as it was.
- **Generated code**: under Scalafix's shared rules and the compiler's checks like the code beside
  it. The template stops writing `._N`, writes one import a line and no unused `@nowarn`; a later
  template change that breaks a rule then fails CI.
- **Tests** (every project, the bots' too): Scalafix with `.scalafix-test.conf`, which `include`s the
  shared file and sets `rules` to `DisableSyntax`, `NestedFlatMap` and `NoQualifiedName` (the last a
  later rule). Left out there: the magic
  numbers (2,477 expected values), the two bots-only regexes (tests script raw requests and drive the
  library's effects on purpose), and the semantic rules (not measured on tests; a later change may
  add them). The compiler's set for tests stays as it is: ScalaTest's assertions are values
  (`x shouldBe y` as a statement trips `-Wnonunit-statement` 3,382 times, `-Wvalue-discard` in every
  helper that ends in one), a spec's registrations trip `-Wsafe-init`, and tests build ids and
  endpoints into strings (`-Wtostring-interpolated`).
- **Interpolation** (decided while PR 2 was built): `-Wtostring-interpolated` is the bots' only
  (`botsChecks`), not part of `styleChecks`. Of the library's 25 warnings one was a slip it exists
  for: `Purge` printed an `Option` (`Some(…)`) in a message, which a first pass hid with `.toString`
  and an audit of every `.toString` found. The rest were values whose own text was wanted, where
  `.toString` only hid the warning. Seven messages were worth fixing in another way: six printed a
  whole JSON value, now cut by `ApiResponse.shown` (`Purge`'s among them, now unwrapping its
  `Option`), and the test kit's oracle printed Scala's form of a parameter value instead of the value
  as sent.

## Approaches

- **One pull request per module** (six): each switches its module on as it is cleaned. Considered,
  and more ceremony than mechanical work needs.
- **One pull request per rule**: uniform diffs, but nothing enforced until the last.
- **Two pull requests (chosen by the owner):** the generated code must go in a pull request of its
  own (CLAUDE.md, "Pull requests"), and everything else fits one, with a commit per module.

## The two pull requests

1. **The generator.** The template's `get` without `._N`, one import a line, no unused `@nowarn`;
   `sbt generateModules` and the golden files of `GeneratorSpec` follow; `codegen`'s own findings
   fixed, its tests' too; `codegen` gets `styleChecks` and joins CI's Scalafix run, main and test.
   `codegen` is a command-line tool: its prints at the edge carry the `println` marker with a
   reason. The config split (`bots/.scalafix.conf`, `.scalafix-test.conf`) lands here, since
   `codegen` is the first project under the shared file without the bots' rules (its snapshot
   crawler is a raw-API tool) and its tests need the test config.
2. **The library.** `model`, `core`, `testkit`, the four integrations, the two packs and `examples`
   get `styleChecks`; all of them join the Scalafix run (main code but `examples`'s, and tests), and
   the bots' tests too; the generated code joins the run with its project. One commit per module,
   and the semantic rules' rewrites in commits of their own, apart from the fixes by hand, so a
   reviewer reads the hand-made ones without 1,650 lines of imports around them. The docs follow: `docs/code-style-tooling.md` ("What runs"; the section "Before the library
   is checked too" goes), CONTRIBUTING.md and CLAUDE.md where they say only the bots are checked.

CI's build job runs one Scalafix check over every covered project (in place of `bots/scalafix
--check`) and compiles them all, as it does today.

## Left to the builder

- Each finding's fix: a pattern or a case class for `._N`, a named constant for a number (its name
  says what it is, as the bots' do), a `for` for a nested `flatMap`. A `var` or a `null` that is a real exception (a hot
  loop, a Java API) keeps a marker with its reason.
- How `examples`'s main code is left out of Scalafix (a setting of the project), and how CI names
  the projects and runs main and test (`scalafixAll --check`, or the two configurations by name).
- The commit order inside the second pull request.
