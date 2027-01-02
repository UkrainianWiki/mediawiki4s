# Contributing

## Setup

Enable the repository's git hooks once per clone (worktrees share the setting):

```bash
git config core.hooksPath .githooks
```

The hooks need `python3` (or `python`) 3.8+ on the `PATH`; see [Private strings](#private-strings).

The build needs a JDK 21 or newer (CI uses Temurin 21); the published class files target Java 21. Only the
metrics bot's jar (`sbt botsMetricsCli/assembly`) and `sbt botsMetricsCli/run` also need Node 26 and npm,
which build [its page](bots/metrics/web/README.md).

The default `sbt test` runs the container scripts in their trace mode (`ContainerScriptSpec`, `SetupTraceSpec`), which need bash 4.4 or newer on the `PATH`; with an older bash (macOS ships 3.2) those specs cancel, so install a newer one (`brew install bash`) to run them.

## CI

Six jobs run on every pull request and on every push to `main`:

- `private-strings` refuses personal data and local paths; see [Private strings](#private-strings).
- `build` passes when these four have passed, which run the commands a contributor runs locally:
  `compile` (`sbt Test/compile`) compiles everything once and hands the classes to the three after
  it, which run side by side; `style` runs `sbt scalafmtCheckAll scalafmtSbtCheck` (sources and build
  files) and `sbt "scalafixAll --check"`; `test` is `sbt test` in three parts on three machines,
  `sbt bots/test`, `sbt wikitext/test` and `sbt testOthers` (every other project); `jars` makes the bots' and the wikitext
  server's jars and starts them. They use no secrets, so they also run for a pull request from a fork.
  A newer push to a pull request replaces its run; every push to `main` is verified.
- `web` runs the checks and tests of [the metrics bot's page](bots/metrics/web/README.md)
  (`npm ci --ignore-scripts`, `npm run check`, `npm test`) and of the monument lists editor
  (`apps/monument-lists`, the same commands, and the build of its files for a wiki's page). It needs
  no Scala, so it runs beside `build`.
- `generated` regenerates the request classes with `sbt generateModules` and fails on any modified,
  added or deleted file; see [Generated code](codegen/CONTRIBUTING.md#generated-code). It needs no container and no secret.
- `smoke` publishes the artifacts locally and builds and runs `smoke/`, a consumer, on the build's
  Scala version and on the newest Scala 3, so a release that breaks a consumer is seen before it is
  tagged. On the build's Scala it also runs `smoke/scala-cli/values.scala` with Scala CLI, and publishes `mediawiki4s-wikitext-java` and the two artifacts under it
  to `smoke/java/target/repository` and runs `gradle run runKotlin` in `smoke/java`: a program in Java and one in Kotlin. `mvn verify` there does the same by `pom.xml`, the example for Maven, which CI does not build: run it before a release.
- `compat` runs `sbt compatCheck` against the last release; see [Compatibility](#compatibility).

The workflow `Native` builds the popular bot's native executable for five targets and checks each
against the bot's jar, on a pull request that touches the bot, what it is built of or the build, and on
every push to `main` (macOS only for a release's tag and when a maintainer starts it: start it on the branch of a change that may matter there); see [the bot's README](bots/popular/README.md#the-native-executable). Its
`app` jobs, which run only for a release's tag and when a maintainer starts the workflow, then make the
installers of [the desktop app](apps/popular-desktop/README.md) with those executables, install one on
each system and check that it runs; start it on the branch of a pull request that changes the app. It uses no secret and asks no wiki.

The workflow `Snapshot refresh` runs only when a maintainer starts it; see
[Generated code](codegen/CONTRIBUTING.md#generated-code). The workflow `Release` runs from a `v{version}` tag; see
[Releasing](#releasing).

Tests that call a live wiki are tagged `Integration` and run only with `MEDIAWIKI4S_INTEGRATION=1`.
No workflow sets it, so they never run in CI.

## Pull requests

Every change reaches `main` through a pull request; the `main` ruleset refuses a direct push, a
force push and a merge while a required check fails. It also requires every review thread to be
resolved: each thread, CodeRabbit's or a person's, gets a reply (the commit that fixes the point,
where a point not fixed is recorded as a follow-up, or why it does not apply) and is then resolved.
A point left in an open thread would be lost at the squash.

A branch has to be up to date with `main` to land, so each merge makes the checks of every other
branch run again once it is updated. `scripts/merge-queue.sh {number}…` keeps that to one run for
each: it lands approved pull requests one after another, in one queue for all worktrees of a
computer, and updates a branch only when its turn has come. Its log is
`~/.cache/mediawiki4s/merge-queue/log`.

A pull request lands with **Squash and merge**, the only merge method the ruleset allows, as one
commit on `main`; its title and description say what changed and why. A change that touches the
generated code is split in two pull requests:

1. the generator's inputs (a snapshot, a name file in `codegen/src/main/resources`, or the
   generator) with the files `sbt generateModules` writes from them and the hand-kept tables that
   follow them (a set's `WriteActions`). The `generated` job requires the inputs and the output in
   the same pull request; nothing hand-written uses the new classes yet;
2. once the first has landed, the hand-written code that uses them: bindings, bots, their specs and
   `docs/coverage.md`. A branch stacked on the first takes it with `git merge origin/main` after
   the squash.

The generated folders are marked `linguist-generated` in `.gitattributes`, so GitHub collapses their
diffs in a review; the snapshots are not, because their diff is read for names.

## Code style

Scalafmt decides the layout. Beyond it, hand-written code (the library, the bots and the tests)
follows these rules:

- **A for-comprehension, not nested `flatMap`.** Two or more dependent steps in an effect are a
  `for … yield`. Code over an abstract `F[_]` imports `sttp.monad.syntax.*`, which gives `map` and
  `flatMap` to any `F` with a `MonadError[F]` in scope; a lone `m.map` or a fold over a collection
  may stay as it is.
- **Named elements, not tuple accessors.** No `_1`, `_2`, `._1`, `._2`: destructure in the lambda
  (`(id, outcome) => …`, `{ case (page, edits) => … }`); a tuple that travels between methods or
  lives in a field becomes a small case class. A lambda that keeps one element and drops the rest
  (`(name, _) => name`) is the same sign: name the pair (`cases.map(_.name)`), or use what needs
  no pair (`SortedMap.from(map)` to sort by key, `groupMap`, `keys`).
- **Imports, not full names.** A type or an object from another package is imported and used by
  its name (`AtomicInteger(0)`, `@nowarn`, `NonFatal(e)`), not written in full in the code
  (`java.util.concurrent.atomic.AtomicInteger(0)`); two names that clash are imported under an
  alias (`import java.lang.StringBuilder as JStringBuilder`). A name from `_root_` stays for a local
  name that shadows a root package, as the generated enums need. The names of one package go in
  one import, in braces (`import sttp.client4.{Request, Response}`), and more than five as the
  package's wildcard (`import zio.*`); `sbt scalafixAll` writes them so in main code (tests keep
  their layout: they take no semantic rule). A Scala 3 wildcard does not bring givens (`{*, given}`
  does), and it can make a name ambiguous with another wildcard's (`zio.Duration` beside
  `scala.concurrent.duration.*`): import that package's names one by one.
- **Named constants, not magic literals.** A number or a code with a meaning has a name: namespace
  ids from `title.Namespace` (`Namespace.User`, `Namespace.UserTalk`), the multi-value limit from
  `session.UserInfo.multiValueLimit` (never a literal 50 or 500), a protocol word (a log type, a
  right, a group) from one constant beside the code that reads it, and a process's exit code from
  one enumeration at the program's edge. `0` and `1` as plain arithmetic are fine.
- **Common code where it belongs.** A helper about MediaWiki itself (titles and their namespace
  prefixes, user names and their underscores, API limits) belongs in `model` or `core`; one any bot
  needs, in `botsCommon`; a bot keeps only what is about its own job.
- **Bindings, not raw calls, in our own code.** The raw tier (`wiki.request`, `wiki.pager` of an
  `ApiRequest`, a hand-built `ApiRequest`, `ApiCall`, `PagedCall` or `ListModule`, `param(…)` on a
  request, reading `response.body`) is there for the library's users, to reach what is not typed
  yet. A bot of this repository that needs a module, a parameter or a field the bindings lack
  extends the binding in `core` or the pack (`ext-wikimedia`, `ext-wikibase`, `ext-wikisource`),
  with its fixtures, spec and oracle line, and uses it, so every caller gets it. Exceptions are tools whose job is
  the raw API itself, such as an API explorer that shows everything a wiki exposes, or the
  snapshot crawler. A raw call a bot cannot avoid yet carries
  `// scalafix:ok DisableSyntax.rawRequest` and a comment naming the binding it waits for, and
  the bot's known gaps list it.
- **Typed results, printing at the edge.** An engine returns values (a result, an outcome, an
  error type), never an `Int` status or a line it printed. Only the front end (a console, later a
  web application) turns them into text and exit codes.

Tools check what they can, on the whole build;
[docs/code-style-tooling.md](docs/code-style-tooling.md) gives the reasons and the tools left out:

- **Scalafix** (`.scalafix.conf`, and for the bots `bots/.scalafix.conf`, which adds the raw-request
  and `F[_]` rules, and for core and the packs `api/.scalafix.conf`, which adds `NoHandReadId`): `DisableSyntax` (no `var`, `null`, `return`, XML or pattern in a `val`, no
  tuple accessor `._N`, no `println(` outside the console's edge, for the bots no raw request:
  `ApiRequest(`, `ApiCall(`, `PagedCall(`, `ListModule(`, `.request(`, `.param(`, `.copy(post`, no
  `sttp.monad`, `MonadError` or `F[_]`: the bots are plain blocking code),
  `RedundantSyntax`,
  `OrganizeImports` (java and javax, scala, the rest, each a block of its own; one import a
  package, more than five names as its wildcard),
  `ExplicitResultTypes`, and four
  rules of this repository in `scalafix-rules/`, loaded from source: `NestedFlatMap` (a `flatMap`
  whose lambda ends in another `flatMap`), `NoMagicNumber` (a number other than -1, 0 and 1
  that is not the whole right-hand side of a `val`, in the expression of a capitalised `val` or an
  argument of an enum case's parent), `NoQualifiedName` (a name written from `java`, `javax`,
  `scala` or `ua` outside an import, export or package clause) and, for core and the packs,
  `NoHandReadId` (an id, namespace, title or user read from an answer without a field or a `DeclaredKey`). Run `sbt "scalafixAll --check"`,
  which CI's build job runs: every project's main code (`examples`' is the documents' code and
  left out) and, with the lighter `.scalafix-test.conf` (`DisableSyntax`, `NestedFlatMap` and
  `NoQualifiedName`), its tests; `sbt {project}/scalafix` applies what a rule can rewrite (imports,
  result types, redundant syntax). A deliberate exception carries a reason and
  `// scalafix:ok {Rule}` on its line.
- **The compiler** (`styleChecks` in `build.sbt`): `-Wunused:all`, `-Wvalue-discard`,
  `-Wnonunit-statement`, `-Wimplausible-patterns`, `-Wsafe-init`, `-Wshadow:all` and
  `-Wrecurse-with-default` with `-Werror`; tests leave out the three that ScalaTest's matchers and
  DSL trip (`-Wvalue-discard`, `-Wnonunit-statement`, `-Wsafe-init`). Rather than discard a value, use
  the value or what returns none (Scala's builders: `out ++= text` returns `this.type`, which
  passes); a value dropped on purpose is ascribed, `Files.write(file, bytes): Unit` (the
  compiler's own hint), never `val _ = …`. The bots' main code also takes
  `-Wtostring-interpolated` (`botsChecks`): there a value that is not a `String` is interpolated as
  `${value.toString}`, so nothing reaches a line of text unseen.

## Generated code

In [codegen/CONTRIBUTING.md](codegen/CONTRIBUTING.md); the views of the wiki replicas are in [database/CONTRIBUTING.md](database/CONTRIBUTING.md).

## Extension packs

In [codegen/CONTRIBUTING.md](codegen/CONTRIBUTING.md).

## A new module

A published module is a project in the folder of its group, and these name it too:

- `build.sbt`: the project with `compatSettings` and `styleChecks`, its `name` and `description`, in
  its group's aggregate (or the root's), and in `examples`' `dependsOn` when its README has Scala code.
  One that is not published has `compatNotPublished` and `publish / skip := true` instead. One with a
  spec tagged `Integration`, `Container` or `Replica` has `integrationSettings` too, **without which
  those specs run in every `sbt test`**, and a bot's project `botsChecks`.
- Its folder: a `README.md` (how it is used), a `CLAUDE.md` (what the code does not say) and a
  `DECISIONS.md` once there is a decision or a gap. The group's `README.md` and `CLAUDE.md` name it.
- The root `README.md` (the table, and the number of artifacts, whose word must be in
  `DocSnippetsSpec`'s `Words`) and `CLAUDE.md` (the map, which `DocumentsSpec` checks, and the number
  at `compatCheck`).
- [docs/compatibility.md](docs/compatibility.md): the list of artifacts, how many the group
  has, and what the module does not promise.
- [docs/releasing.md](docs/releasing.md): the number of artifacts, twice, and how many the
  group has.
- `smoke/`: the artifact in `smoke/build.sbt`, and a use of it in `Smoke.scala`.

One written in Java adds `javaArtifact` after `compatSettings`, as `wikitextJava` does: its name has no Scala
version, MiMa looks for it so, and `javac` and `javadoc` take no warning, in the tests either. Its tests of
what a user sees are in Java, with JUnit: `jupiter-interface` and `junit-jupiter` in `TestOnly`, which keeps
them out of the POM, in the versions that the sbt plugin gives. `sbt test` runs them beside the ScalaTest
specs.

A module that reads a new kind of dump file takes its place on the site from `SiteLayout`
(`dumps/core`), so that a mirror and a mounted copy work too.

## Compatibility

The policy for the published artifacts, and what a snapshot refresh may change, is in
[docs/compatibility.md](docs/compatibility.md). `sbt compatCheck` enforces the binary and TASTy
part against the last release.

## The mwx command line

In [api/cli/CONTRIBUTING.md](api/cli/CONTRIBUTING.md).

## Releasing

A release is made from a `v{version}` tag through the protected `release` environment, the only
place release secrets exist; the owner's steps are in [docs/releasing.md](docs/releasing.md). No
task or script publishes anything.

## Tests that write

No test contains credentials for a real wiki, and no test logs in to or writes to a real wiki. A test that needs a session is scripted (`TestSession`) or tagged `Container`.

`Container` specs log in to and write to a disposable MediaWiki that runs in Docker on the loopback interface. They run only with `MEDIAWIKI4S_CONTAINER=1`, and CI's `build` job does not start the container, so they never run there. Locally:

```bash
scripts/mediawiki-container.sh up                # start the container and install the wiki once
eval "$(scripts/mediawiki-container.sh env)"     # export the variables below
sbt test
scripts/mediawiki-container.sh down              # remove the container and its data
```

The output of `env` contains a generated password: do not print or save it. The container's passwords are generated when it starts and are never written to the repository. With the container down, `eval "$(scripts/mediawiki-container.sh env)"` sets nothing, and `sbt test` then passes with the container specs silently excluded: check that they ran.

- `MEDIAWIKI4S_CONTAINER`: `1` runs the `Container` specs.
- `MEDIAWIKI4S_CONTAINER_URL`: the API endpoint, by default `http://localhost:8080/api.php`; a host that is not a loopback host is refused. `MEDIAWIKI4S_CONTAINER_PORT` sets the port the script uses.
- `MEDIAWIKI4S_CONTAINER_BOT_USER` and `MEDIAWIKI4S_CONTAINER_BOT_PASSWORD`: the bot password generated at install, which the container specs log in with.
- `MEDIAWIKI4S_CONTAINER_ADMIN_USER` and `MEDIAWIKI4S_CONTAINER_ADMIN_PASSWORD`: the main account and its password generated at install, which `ClientLoginContainerSpec` logs in with through `clientlogin`.
- `MEDIAWIKI4S_CONTAINER_VANDAL_USER` and `MEDIAWIKI4S_CONTAINER_VANDAL_PASSWORD`, `MEDIAWIKI4S_CONTAINER_PATROLLER_USER` and `MEDIAWIKI4S_CONTAINER_PATROLLER_PASSWORD`: the bot passwords of `ExampleVandal` and `ExamplePatroller`, which stage edits for `RevisionDeleteContainerSpec` and the oversight bot's run.
- `MEDIAWIKI4S_CONTAINER_WIKIS`: how many wikis `up` starts (1 to 3, default 1), on the ports `MEDIAWIKI4S_CONTAINER_PORT`, `MEDIAWIKI4S_CONTAINER_PORT2` and `MEDIAWIKI4S_CONTAINER_PORT3` (8080 to 8082). `env` gives wiki 2 and 3 the same variables with the suffix `_2` or `_3`. The oversight bot's `OversightContainerSpec` needs all three and cancels otherwise: `MEDIAWIKI4S_CONTAINER_WIKIS=3 scripts/mediawiki-container.sh up`, then `sbt "botsOversight/testOnly *OversightContainerSpec"` with the variables set.
- `MEDIAWIKI4S_CONTAINER_ORACLE_USER`, `MEDIAWIKI4S_CONTAINER_ORACLE_BLOCKED_USER`, `MEDIAWIKI4S_CONTAINER_ORACLE_HIDDEN_USER` and `MEDIAWIKI4S_CONTAINER_ORACLE_PARTIAL_USER`, each with its `_PASSWORD`: the bot passwords of the response oracle's accounts, which seed its states.
- `MEDIAWIKI4S_BOT_USER`, `MEDIAWIKI4S_BOT_PASSWORD`, `MEDIAWIKI4S_OAUTH2_TOKEN`, `MEDIAWIKI4S_ACCOUNT_USER` and `MEDIAWIKI4S_ACCOUNT_PASSWORD` (the last two pair the account's own login with `clientlogin`): what `Credentials.fromEnv` reads for a program that uses the library, in that order of preference. No test reads them from the environment.

The specs of `mediawiki4s-replicas` that need a database run on two MariaDB servers of their own, also on the loopback interface and with made-up rows:

```bash
scripts/replica-container.sh up                  # start both servers and fill them
eval "$(scripts/replica-container.sh env)"       # export the variables below
sbt "replicas/testOnly *ContainerSpec"
scripts/replica-container.sh down                # remove the servers and their data
```

The output of this `env` contains a generated password too: do not print or save it. `docker/replicas/setup.sh` fills each server inside its container from the recorded tables, `views.sql` and `rows.sql`. The server `main` lacks Commons' links tables and the server `links` has only these with `page` and `redirect`, so that a query on the wrong host fails as it does at Wikimedia; `main` also has one database of a tool's own. When the split of the tables changes, change `LINKS_TABLES` of `setup.sh` and `Host.LinksTables` together.

- `MEDIAWIKI4S_CONTAINER`: `1`, as above. The specs of the replicas cancel when the variables below are not set, so the MediaWiki container alone does not fail them.
- `MEDIAWIKI4S_REPLICA_MAIN_PORT` and `MEDIAWIKI4S_REPLICA_LINKS_PORT`: the servers' ports (13306 and 13307), also read by `up`.
- `MEDIAWIKI4S_REPLICA_USER` and `MEDIAWIKI4S_REPLICA_PASSWORD`: the account of the tests, which may read the views and write only in its own database.

When `env` fails, because a server is not running or its set-up did not finish, `eval` sets nothing and `sbt` passes with these specs silently excluded: check that they ran.

None of these asks Wikimedia's replicas: only the specs tagged `Replica` do, by hand with `MEDIAWIKI4S_REPLICA=1`, a tunnel and one's own account ([README](database/README.md#the-wiki-replicas)).

A pull request that changes a typed core read binding, its model, `snapshots/core/` or `docker/mediawiki/` runs the response oracle locally, with the container up and its variables set (`sbt "core/testOnly *oracle.ResponseOracleSpec"`), and says so in its description: a new difference is fixed in the binding or entered in `OracleTable` with its reason, and a new refusal of the server in `OracleRefusals` with its reason.

## The version scan

In [docs/version-scan/README.md](docs/version-scan/README.md).

## The wikitext parser

In [wikitext/CONTRIBUTING.md](wikitext/CONTRIBUTING.md).

## Benchmarks

`benchmarks` (`benchmarks/`, packages `pageviews` and `dumps`): unpublished JMH benchmarks (sbt-jmh) of the page views' hot paths, a dump row's parsing (against the `split` it replaced, `DumpRows.splitParse`), the tally's table (`PageTable`: built, merged, ranked) and the counting collector's map (`MapBenchmark`: views summed by page id and title in Scala's, Java's, Eclipse Collections', fastutil's and HPPC's maps and a hand-written one, over rows that repeat a page as a real month does, `KeyedRows`; the three libraries are the benchmarks' only), on rows made up from a fixed seed (`DumpRows`), and of reading a dump table (`dumps.TableBenchmark`: `foreach` and `fold` over made-up `categorylinks` rows, `CategoryLinksText`); `sbt "benchmarks/Jmh/run"` runs them, at least 16 s each. The root aggregates it, so it compiles and is checked with the build; nothing depends on it.

`benchmarks/` holds JMH benchmarks (sbt-jmh) of the page views' hot paths: a dump row's parsing,
against the `split` parser it replaced, and the tally's `PageTable` built, merged and ranked; and of
reading a dump table by its columns (`TableBenchmark`). They run on rows made up from a fixed seed,
so they need no cache and no network. They are local and on demand: CI's `build` job compiles and
checks their sources with the rest of the build, but no job runs them, since a shared runner's
timings are not steady enough to judge a change by.

```bash
sbt "benchmarks/Jmh/run"                           # every benchmark, at least 16 s each
sbt "benchmarks/Jmh/run -i 10 RowParseBenchmark"   # one class, with more measured iterations
```

Run them on an otherwise idle machine, one run at a time, and compare a change with the commit
before it on the same machine. Quote a score with its error and the JDK that JMH prints, and give a
document's numbers their date and machine, as the popular bot's
[desktop design](docs/superpowers/specs/2026-12-22-popular-desktop-design.md) does.

## Private strings

Commits must not carry personal data or local paths: names of people, account names, personal
email addresses, home folders, local paths of a checkout or a worktree, worktree names.
`scripts/check-private-strings.py` refuses the strings on a list kept outside the repository:

- the `pre-commit` hook checks the staged files (`--staged`), the `commit-msg` hook the message and
  the author and committer identity (`--message`); enable them as in [Setup](#setup);
- CI's `private-strings` job checks a PR's added lines, its commits' identities and messages
  (`--range`) and the whole tree (`--all`), with the list from the repository secret
  `PRIVATE_STRINGS`; without the secret the job fails;
- a PR from a fork gets no secrets, so for it the job skips the list checks with a notice. Before
  merging a fork's PR, a maintainer checks out its branch and runs
  `python3 scripts/check-private-strings.py --range origin/main..HEAD` with the list.

The list has one rule per line, `CATEGORY<TAB>REGEX`: a category of lowercase letters, digits and
`-` (`^[a-z][a-z0-9-]{0,30}$`), a tab, and a Python regex; `#` starts a comment line. Two
categories are special: `allow` rules are removed from a line before the others are tried, and
`skip-path` rules name files that aren't read. A line that isn't a valid rule is refused by its
line number, never its text. The script reads the list, in order, from `--patterns FILE`, the file
named by `SCALAWIKI_PRIVATE_STRINGS_FILE` (a missing file is an error, not "no list"), the content
of `SCALAWIKI_PRIVATE_STRINGS` (CI's secret), or the default file
`%APPDATA%\scalawiki\private-strings` (Windows), `$XDG_CONFIG_HOME/scalawiki/private-strings` or
`~/.config/scalawiki/private-strings`; files are UTF-8, a byte order mark is fine. The list has
the same format as the wlxjury project's, so one file can serve both (a symlink works). Samples for
`--self-test` sit next to it in `private-strings.samples`, one `hit<TAB>TEXT` or `pass<TAB>TEXT`
per line.

Maintainers have the list; without it, or with one that has no rule but `allow` and `skip-path`,
the hooks warn and let the commit through, and CI fails; CI also fails on a refused line. The file
may have comments, but keep them out of the `PRIVATE_STRINGS` secret: GitHub masks each line of a
secret in all logs, and a short comment line would mask ordinary words. A hit names the file and
line and the rule's category, never the matched text. The list doesn't cover every name or home
folder, so review for those too.

Write repository-relative paths, `{user}`-style placeholders and neutral sample names
(`ExampleUser`, `ExampleBot`, `example.org`) with synthetic ids and dates. Test fixtures recorded
from a live wiki get their account names and ids replaced. A person's contact for the HTTP User-Agent comes
from the environment (`MEDIAWIKI4S_USER_AGENT`), never from the code; the only contact in the code is
the project page, in three places, each used unless that variable is set: the snapshot crawler's
(`codegen.Main.ProjectAgent`), the popular bot's desktop app's (`agent` in
`apps/popular-desktop/src-tauri/src/bot.rs`) and the popular, topics and metrics bots'
(`BotConfig.userAgent`). A real hit is fixed, not bypassed (no `--no-verify`).
