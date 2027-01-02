# Code-style tooling

What checks the rules of [CONTRIBUTING.md](../CONTRIBUTING.md#code-style) automatically, why these
tools and settings were chosen and what was tried and left out. Versions are those of the build: Scala 3.9.0, sbt 1.13.1, Scalafmt 3.11.5,
sbt-scalafix 0.14.10.

## What runs

| Check | Where | How |
|---|---|---|
| Scalafmt | every project | `sbt scalafmtCheckAll scalafmtSbtCheck` (CI's build job) |
| Scalafix, `.scalafix.conf` | main code of every project but core, the packs, the bots and `examples`, the generated code included | `sbt "scalafixAll --check"` (CI's build job) |
| Scalafix, `api/.scalafix.conf`: `.scalafix.conf` with `NoHandReadId` | `core`, `extWikibase`, `extWikimedia`, `extWikisource`, main code (`apiChecks` in `build.sbt`), the generated code included | `sbt "scalafixAll --check"` (CI's build job) |
| Scalafix, `bots/.scalafix.conf`: `.scalafix.conf` with `rawRequest` and `effectPolymorphism` | `botsCommon`, `botsOversight`, `botsUi`, `botsPopular`, `botsPopularUi`, `botsPopularCli`, `botsMetrics`, `botsMetricsUi`, `botsMetricsCli`, `botsTopics`, `botsTopicsCli`, main code | `sbt "scalafixAll --check"` (CI's build job) |
| Scalafix, `.scalafix-test.conf`: `DisableSyntax`, `NestedFlatMap` and `NoQualifiedName` of `.scalafix.conf` | tests of every project | `sbt "scalafixAll --check"` (CI's build job) |
| Compiler warnings, fatal | every project but the aggregates (`styleChecks` in `build.sbt`); the bots' main code also `-Wtostring-interpolated` (`botsChecks`) | on every compile |

`scalafixAll` on the root runs every aggregated project's main code and tests, each with its own
configuration (`smoke/` is a build of its own and not among them). `examples` is the code of the
README and the migration guide, word for word (`DocSnippetsSpec`): its main code takes the
compiler's checks but not Scalafix (`Compile / scalafix / unmanagedSources := Seq.empty`), which
would flag the `println`s and the numbers (`limit(5)`) the documents show; its spec is checked.

The rules of `.scalafix.conf`:

| Rule | Checks | Rule of CONTRIBUTING.md |
|---|---|---|
| `DisableSyntax` | no `var`, `null`, `return`, XML, pattern in a `val`, finalizer | (general) |
| `DisableSyntax` regex `tupleAccessor` | no `._1` … `._99` | named elements |
| `DisableSyntax` regex `println` | no `println(` outside the console's edge | printing at the edge |
| `DisableSyntax` regex `rawRequest` (bots only) | no `ApiRequest(`, `ApiCall(`, `PagedCall(`, `ListModule(`, `.request(`, `.param(`, `.copy(post` | bindings, not raw calls |
| `DisableSyntax` regex `effectPolymorphism` (bots only) | no `sttp.monad`, `MonadError` or `F[_]` | the bots in direct style (bots only: the library is effect-polymorphic, so the shared `.scalafix.conf` leaves this rule to `bots/.scalafix.conf`). A tripwire, not a proof: a regex over the text of the main sources, it misses another name for a type constructor (`G[_]`) and the effect libraries' own types (a cats `IO`, a ZIO `Task`), and it also matches a comment |
| `NestedFlatMap` (local) | a `flatMap` whose lambda ends in another `flatMap` | for-comprehensions |
| `NoMagicNumber` (local) | a number other than -1, 0, 1 not named by a `val`, a constant or an enum case | named constants |
| `NoQualifiedName` (local) | a name written from `java`, `javax`, `scala` or `ua` outside an import, export or package clause (`_root_.` allowed) | imports, not full names |
| `NoHandReadId` (local; core and the packs only) | an id, a namespace, a title or a user made from a JSON value in place (`PageId(row("pageid").num.toLong)`, `UserTarget.parse(row("user").str)`, `id.PageId(…)`, `PageId.apply(…)`, a `map` or a case over one), `requiredKey`, `optionalKey` or upickle's `read` of its type, a derived reader (`macroR`) beside `IdCodecs`; a `DeclaredKey` made elsewhere than in a `val` of an object | an answer's ids are read through a field or a `DeclaredKey`, which `IdKeyCheck` holds to `id-keys.tsv`. A tripwire: it does not see a value read into a name or by a helper first, a `for` of several generators, a summoned reader (`summon[Reader[PageId]]`), `transform(reader[PageId])`, or a declared key that a method places with `.at` |
| `RedundantSyntax` | `final` on an object, `new` on a case class, … (rewrites) | (general) |
| `OrganizeImports` | java and javax, scala, the rest, each a block of its own; one import a package, its names in braces (`groupedImports = Merge`), more than five as the package's wildcard (`coalesceToWildcardImportThreshold = 5`; givens and renames stay named); unused removed (rewrites) | imports, not full names |
| `ExplicitResultTypes` | a public member without a declared type, a bare reference included (rewrites) | (general) |

The compiler's options (`styleChecks`), all with `-Werror`: `-deprecation`, `-feature`,
`-unchecked`, `-Wunused:all`, `-Wvalue-discard`, `-Wnonunit-statement`, `-Wimplausible-patterns`,
`-Wsafe-init`, `-Wshadow:all`, `-Wrecurse-with-default`. Tests leave out `-Wvalue-discard`,
`-Wnonunit-statement` and `-Wsafe-init`. The bots' main code also takes `-Wtostring-interpolated`
(`botsChecks`).

A deliberate exception names its rule on its line, with the reason in a comment beside it:
`// scalafix:ok DisableSyntax.var` (the code-point scan of `Matcher`, a hot loop) or
`// scalafix:ok DisableSyntax.println` (the console's `Terminal` and `ConsoleOperator`, the
generator's `Main`) or
`// scalafix:ok DisableSyntax.rawRequest` (a read the bindings cannot make yet, with the binding it
waits for), `// scalafix:ok NoHandReadId` (a page set's own objects, which are no module's answer)
or `// scalafix:ok DisableSyntax.null` (reflection's read of a static field, a missing
console under test). A marker at the end of an expression that spans several lines covers the whole
expression. A file whose purpose is the exception says so once, at its top:
`// scalafix:off DisableSyntax.var` in the bot's `FakeSite`, an in-memory wiki whose state is
mutable by design.

`rawRequest` is a text pattern, so it does not see a raw read that uses none of its names: reading
`response.body` of a binding's answer, or `wiki.pager` of an `ApiRequest` built elsewhere. Review
catches those.

## Why these

- **Scalafix** is the one linter with full Scala 3 support that can be extended with a project's
  own rules. Its syntactic rules need nothing from the compiler; its semantic rules
  (`OrganizeImports` with `removeUnused`, `ExplicitResultTypes`) read SemanticDB, which
  `styleChecks` turns on (`semanticdbEnabled := true`) only for the projects it covers.
  sbt-scalafix caches its results by a configuration file's own text, not the files it
  `include`s: after a change to `.scalafix.conf`, the results of the bots, core and the packs (`bots/.scalafix.conf`, `api/.scalafix.conf`) are
  stale locally until `sbt 'set Global / scalafixCaching := false' scalafixAll` (CI starts
  without a cache).
- **The four local rules** live as source in `scalafix-rules/` and are loaded with
  `"file:scalafix-rules/{Rule}.scala"`: Scalafix compiles them itself (Scala 2.13 source against
  `scalafix-core`), so the build has no rules project. All four are syntactic. `NoQualifiedName`
  flags the root of a selection chain (`java` in `java.util.Locale`), so a name written in full
  counts once however long it is, and a string or a comment is never code; it cannot tell a
  package from a local value named `java` or `scala`, which nothing here has. `NoHandReadId` goes by the names of the id, title and user types and leaves alone what stands in a
  `using` clause, the reader of a field or a key. The other two cannot
  tell an effect `F` from a collection: `NestedFlatMap` flags a `flatMap` ending in a `flatMap` on either
  (three steps or more read better as a `for` on both), and leaves a `flatMap` that ends in a `map`
  alone (two steps). `NoMagicNumber` allows -1, 0 and 1, a literal that is the whole right-hand
  side of a `val`, any literal in the right-hand side of a capitalised `val` (the named constant
  itself: `val MaxAge: Long = 400L * 24 * 60 * 60`, `val Patience = 10.minutes`) and a literal
  among the arguments of an enum case's parent (`case Usage extends ExitCode(2)`, where the case
  names it).
- **The tuple-accessor check is a regex** of `DisableSyntax`, not a rule: `._N` has no other
  meaning in hand-written code. A semantic rule would be needed only to allow accessors on
  something that is not a tuple.
- **The compiler's checks are fatal** because a warning nobody must fix accumulates;
  `-Wunused:all` with `-Werror` makes Scalafix's `RemoveUnused` unnecessary.
- **`-Wtostring-interpolated`** is the bots' only. The oversight bot must not print a sensitive
  string: the flag makes every interpolation of a value that is not a `String` explicit
  (`${level.toString}`), so a case class does not reach a line of text by accident. In the library,
  `codegen` and `examples` it found one such slip (`Purge` printed an `Option` as `Some(…)`, now
  fixed); the rest were exceptions, paths, maps, enums, instants and labels that are already
  strings, where an explicit `.toString` only hid the warning and hid that slip too. It is off
  there, and review watches for an `Option` or a case class in a message.
- **Tests are held to less**: ScalaTest's assertions are values (`x shouldBe y` as a statement
  trips `-Wnonunit-statement` 3,382 times in the repository and `-Wvalue-discard` in every helper
  that ends in one), a spec's registrations trip `-Wsafe-init`, and tests interpolate endpoints and
  ids freely. `NoMagicNumber` would flag every expected count, and the semantic rules would rewrite
  specs for no reader's benefit, so tests take `.scalafix-test.conf` (`Test / scalafixConfig` in
  `styleChecks`): `DisableSyntax` with its regexes, `NestedFlatMap` and `NoQualifiedName`, which `scalafixAll` runs
  beside the main code's configuration.

## Left out

- **WartRemover** (3.6.3, works on Scala 3.9.0): its warts overlap the compiler's checks and
  `DisableSyntax` (`Var`, `Null`, `Return`, `AsInstanceOf`); worth adding only for a wart nothing
  else has (`Any`, `NonUnitStatements` with finer control), as a compiler plugin on the same
  projects.
- **Scapegoat**: on Scala 3 only 5 of its 123 inspections run.
- **Scalastyle**: unmaintained, Scala 2 only.
- **`-Wall`**: accepted by 3.9.0, but its set changes with the compiler's version; the explicit
  list says what is checked and changes only with this file.
- **`RemoveUnused`**: the compiler's `-Wunused:all` with `-Werror` already fails the build.
- **`-language:strictEquality`** (the owner's decision, 2026-12-23, on the `RevisionId` pull
  request): it would refuse a comparison of two kinds of id inside an `Option` or a collection
  (`Option(pageId) == Option(revId)`), which compiles without it, but every type the code compares
  then needs a `CanEqual`. A probe on the bots' main code (the option added to `botsChecks`, the
  errors `cannot be compared` counted) found 95 in the oversight bot and 26 in the popular bot, from
  about 30 types: the bots' own enums (two thirds of the errors are a match on an enum case, which
  Scala checks with `==`), `PageId`, a pack's enum, the JDK's `Instant`, `MonthDay` and
  `Character.UnicodeScript`, and a generated enum (`LogEventsParams.Type`), each to be fixed with a
  `derives CanEqual` or a hand-written given. Each id type has a `CanEqual` given in its companion
  instead, so a bare comparison of two kinds (`pageId == revId`), or of an id with a number, does
  not compile in any code; without it two opaque ids over `Long` compare. Reconsider when the work
  below makes strict equality cheaper, by running the probe again.

### Strict equality: Scala's work to watch

Status on 2026-12-23, from the pages linked; check them again before reconsidering.

| Work | What it would remove here | Status | Where to follow |
|---|---|---|---|
| SIP-67, strict equality in pattern matching | a `CanEqual` for matching an enum case or a case object (about two thirds of the probe's errors) | shipped in Scala 3.8 as an experimental opt-in (`-language:experimental.strictEqualityPatternMatching`, beside `-language:strictEquality`); plain `object`s merged for 3.9; its author hopes to make it stable in 3.10 (a forum post, not a release note) | [3.8 release notes](https://www.scala-lang.org/news/3.8/), [forum thread](https://contributors.scala-lang.org/t/strictequalitypatternmatching-does-it-work-for-you/7379), [SIP list](https://docs.scala-lang.org/sips/all.html) |
| Pre-SIP: relaxed `strictEquality` for `==` and `!=` | a `CanEqual` for `==` on an enum's values (the rest of the bots' own enums) | a pre-SIP discussion since 2026-01-28, supported by SIP-67's author; no SIP number, no implementation | [forum thread](https://contributors.scala-lang.org/t/pre-sip-relaxed-strictequality-for-and/7356) |
| `CanEqual` for JDK types in the standard library | the hand-written givens for `Instant`, `MonthDay` and the like | an intent stated by SIP-67's author (2026-02-02); no proposal | [the same thread](https://contributors.scala-lang.org/t/pre-sip-relaxed-strictequality-for-and/7356) |
| Generated enums that derive `CanEqual` | the given for `LogEventsParams.Type` and every other generated enum a caller compares | this project's own generator; not planned, a candidate for step 2 of the opaque ids ([the design](superpowers/specs/2026-12-22-opaque-ids-design.md)) | — |

## Pitfalls met

- `ExplicitResultTypes` skips "simple definitions" by default, and despite its description (which
  names literals and `new`) a bare reference is one: `def operator = inner.operator` stays untyped
  while `def size = inner.map(f).size` is typed. `.scalafix.conf` sets
  `ExplicitResultTypes.skipSimpleDefinitions = false`. The rule does work on Scala 3.9.0 (through
  the `scalafix-rules` build for the project's Scala version).

- sbt-scalafix caches its results per file and does not see a change to a file the configuration
  `include`s: after editing `.scalafix.conf`, `bots/scalafix --check` (whose configuration is
  `bots/.scalafix.conf`) passed on files the edited rule refuses. Check a configuration change with
  `set ThisBuild / scalafixCaching := false` first; CI starts without a cache.
- `Test / scalacOptions` extends `Compile`'s: a test-only exemption is written as
  `Test / scalacOptions --= Seq(...)`, not as a second list.
- Leaving sources out of Scalafix works per project (`examples` sets
  `Compile / scalafix / unmanagedSources := Seq.empty`; a filter of
  `(Compile / unmanagedSources).value` leaves out some): the same setting at `ThisBuild` scope has
  no effect. The generated code is not left out; it is checked as the rest is.
- An IDE whose project is imported from sbt compiles into the same `target/` directories: an sbt
  run at the same time can read half-written class files (`value UserAgent is not a member`, `error
  while loading …tasty`). Compile again once the IDE is idle.
- Scala's `Regex.findAllMatchIn(...).toVector` keeps each match's positions but not its group
  names: `m.group("name")` on a match taken from the vector fails with `No match found`. Read the
  named groups while iterating (`.map(m => …)` before `.toVector`).

## A new project

Add `styleChecks` to its settings (and `botsChecks` for a bot): its compile then fails on a warning,
and `scalafixAll --check` reaches it through the root's aggregation. Fix or knowingly mark its
findings first. A published project's rewrites (`ExplicitResultTypes` writes out inferred types) are
held to its API by `sbt compatCheck`.
