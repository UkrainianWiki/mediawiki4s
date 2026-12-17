# Code-style tooling

What checks the rules of [CONTRIBUTING.md](../CONTRIBUTING.md#code-style) automatically, why these
tools and settings were chosen, what was tried and left out, and what remains before the library is
checked as the bots are. Versions are those of the build: Scala 3.9.0, sbt 1.13.1, Scalafmt 3.11.5,
sbt-scalafix 0.14.10.

## What runs

| Check | Where | How |
|---|---|---|
| Scalafmt | every project | `sbt scalafmtCheckAll scalafmtSbtCheck` (CI's build job) |
| Scalafix, `.scalafix.conf` | `codegen`, main code | `sbt "codegen/scalafixAll --check"` (CI's build job) |
| Scalafix, `bots/.scalafix.conf`: `.scalafix.conf` with `rawRequest` and `effectPolymorphism` | `botsCommon`, `botsOversight`, main code | `sbt "bots/scalafix --check"` (CI's build job) |
| Scalafix, `.scalafix-test.conf`: `DisableSyntax`, `NestedFlatMap` and `NoQualifiedName` of `.scalafix.conf` | `codegen`, tests | `sbt "codegen/scalafixAll --check"` (CI's build job) |
| Compiler warnings, fatal | `botsCommon`, `botsOversight`, `codegen` | `styleChecks` in `build.sbt`, on every compile |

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
| `RedundantSyntax` | `final` on an object, `new` on a case class, … (rewrites) | (general) |
| `OrganizeImports` | java and javax, scala, the rest, each a block of its own; unused removed (rewrites) | (general) |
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
waits for). A marker at the end of an expression that spans several lines covers the whole
expression.

`rawRequest` is a text pattern, so it does not see a raw read that uses none of its names: reading
`response.body` of a binding's answer, or `wiki.pager` of an `ApiRequest` built elsewhere. Review
catches those.

## Why these

- **Scalafix** is the one linter with full Scala 3 support that can be extended with a project's
  own rules. Its syntactic rules need nothing from the compiler; its semantic rules
  (`OrganizeImports` with `removeUnused`, `ExplicitResultTypes`) read SemanticDB, which
  `styleChecks` turns on (`semanticdbEnabled := true`) only for the projects it covers.
- **The three local rules** live as source in `scalafix-rules/` and are loaded with
  `"file:scalafix-rules/{Rule}.scala"`: Scalafix compiles them itself (Scala 2.13 source against
  `scalafix-core`), so the build has no rules project. All three are syntactic. `NoQualifiedName`
  flags the root of a selection chain (`java` in `java.util.Locale`), so a name written in full
  counts once however long it is, and a string or a comment is never code; it cannot tell a
  package from a local value named `java` or `scala`, which nothing here has. The other two cannot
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
  `codegen` and `examples` it found no such slip and asked for a `.toString` on exceptions, paths,
  maps, enums, instants and labels that are already strings, which only hid the warning; it is off
  there.
- **Tests are held to less**: ScalaTest's assertions are values (`x shouldBe y` as a statement
  trips `-Wnonunit-statement` 3,382 times in the repository and `-Wvalue-discard` in every helper
  that ends in one), a spec's registrations trip `-Wsafe-init`, and tests interpolate endpoints and
  ids freely. `NoMagicNumber` would flag every expected count, and the semantic rules would rewrite
  specs for no reader's benefit, so tests take `.scalafix-test.conf` (`Test / scalafixConfig` in
  `styleChecks`): `DisableSyntax` with its regexes, `NestedFlatMap` and `NoQualifiedName`, which `scalafixAll` runs
  beside the main code's configuration. The bots still run `scalafix` on main code only.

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
- Excluding the generated sources from Scalafix works per project
  (`Compile / scalafix / unmanagedSources := (Compile / unmanagedSources).value.filterNot(_.getPath.contains("/generated/"))`);
  the same setting at `ThisBuild` scope has no effect. Their warnings are silenced with
  `-Wconf:src=.*/generated/.*:s`.
- An IDE whose project is imported from sbt compiles into the same `target/` directories: an sbt
  run at the same time can read half-written class files (`value UserAgent is not a member`, `error
  while loading …tasty`). Compile again once the IDE is idle.
- Scala's `Regex.findAllMatchIn(...).toVector` keeps each match's positions but not its group
  names: `m.group("name")` on a match taken from the vector fails with `No match found`. Read the
  named groups while iterating (`.map(m => …)` before `.toVector`).

## Before the library is checked too

Measured on the branch that introduced the checks, with the bots' compiler options (without
`-Werror`) and the syntactic rules, main code only:

Scalafix findings (`DisableSyntax`, `NestedFlatMap`, `NoMagicNumber`; the semantic rules not run):

| Project | `._N` | nested `flatMap` | magic number | `var` | `null` | `return` | `println(` | `val` pattern |
|---|---|---|---|---|---|---|---|---|
| `model` | 5 | 0 | 5 | 2 | 0 | 0 | 0 | 0 |
| `core` | 21 | 15 | 25 | 7 | 1 | 0 | 0 | 0 |
| `core`, generated | 336 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| `testkit` | 2 | 0 | 4 | 0 | 1 | 0 | 0 | 0 |
| `cats`, `zio`, `pekko` | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| `ext-wikibase` | 1 | 0 | 2 | 0 | 0 | 0 | 0 | 0 |
| `ext-wikibase`, generated | 105 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| `ext-wikimedia` | 0 | 0 | 1 | 0 | 1 | 0 | 0 | 0 |
| `ext-wikimedia`, generated | 60 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| `codegen` | 34 | 0 | 11 | 9 | 4 | 1 | 4 | 2 |
| `examples` | 0 | 0 | 10 | 0 | 0 | 0 | 35 | 0 |

`NoQualifiedName`, added later, finds 13 full names in `core`'s main code and 62 in its tests, 2 in
`testkit` and 1 in `ox`'s tests; none in the generated code, whose template imports `Instant` and
`nowarn` since that rule.

Compiler warnings, main code:

| Project | interpolation (`-Wtostring-interpolated`) | value discarded or unused | unused symbol | initialisation (`-Wsafe-init`) | other |
|---|---|---|---|---|---|
| `model`, `cats`, `zio`, `pekko` | 0 | 0 | 0 | 0 | 0 |
| `core` | 23 | 2 | 2 | 2 | 0 |
| `testkit` | 5 | 1 | 0 | 0 | 0 |
| `ext-wikimedia` | 0 | 1 | 0 | 0 | 1 (generated: an unused `@nowarn`) |
| `ext-wikibase` | 0 | 0 | 0 | 0 | 1 (generated: an unused `@nowarn`) |
| `codegen` | 16 | 11 | 0 | 0 | 0 |
| `examples` | 1 | 2 | 0 | 0 | 0 |

Notes on them:

- The generated code's tuple accessors and its unused `@nowarn` belong to the generator: they are
  fixed in `codegen`'s templates (and the golden files), or the generated sources are excluded as
  above. Hand-edited generated files are never the fix.
- `core`'s nested `flatMap`s are over an abstract `F`: 10 in `SessionCore`, 2 in `Pipeline`, one
  each in `SiteOps`, `QueryRun` and `RevisionDelete`; each becomes a `for` with
  `sttp.monad.syntax.*`, under the session's concurrency tests.
- `core`'s two `-Wsafe-init` warnings are `Wiki` handing `this` to `SiteOps` and `PageOps` while
  it is constructed; a `lazy val` or passing the parts `SiteOps` needs removes them.
- `println(` in `examples` (the documentation's examples print by design) and in `codegen` (a
  command-line tool) is the program's edge: a `// scalafix:ok` per line, or the rule left off for
  those two projects.
- `NoMagicNumber` in `core` is default arguments of the configuration (`maxLag` 5, `writeInterval`
  10 s, the retry policy's times), HTTP status ranges (200 to 299, 429, 500 to 599) and the
  lengths error texts are cut to (40, 200): named constants beside their use, as the rule asks.
  The default arguments go with the rule against default arguments in the bindings.

To extend the checks to a project: fix or knowingly suppress its findings, add `styleChecks` to its
settings (with the generated-sources exclusion and `-Wconf` above for `core` and the packs), and
add it to CI's Scalafix step. The published projects take the compiler options without a change to
their API; a rule that rewrites public signatures (`ExplicitResultTypes`) is checked by
`sbt compatCheck` once a baseline release exists.
