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
  added or deleted file; see [Generated code](#generated-code). It needs no container and no secret.
- `smoke` publishes the artifacts locally and builds and runs `smoke/`, a consumer, on the build's
  Scala version and on the newest Scala 3, so a release that breaks a consumer is seen before it is
  tagged.
- `compat` runs `sbt compatCheck` against the last release; see [Compatibility](#compatibility).

The workflow `Native` builds the popular bot's native executable for five targets and checks each
against the bot's jar, on a pull request that touches the bot, what it is built of or the build, and on
every push to `main` (macOS only for a release's tag and when a maintainer starts it: start it on the branch of a change that may matter there); see [the bot's README](bots/popular/README.md#the-native-executable). Its
`app` jobs, which run only for a release's tag and when a maintainer starts the workflow, then make the
installers of [the desktop app](apps/popular-desktop/README.md) with those executables, install one on
each system and check that it runs; start it on the branch of a pull request that changes the app. It uses no secret and asks no wiki.

The workflow `Snapshot refresh` runs only when a maintainer starts it; see
[Generated code](#generated-code). The workflow `Release` runs from a `v{version}` tag; see
[Releasing](#releasing).

Tests that call a live wiki are tagged `Integration` and run only with `MEDIAWIKI4S_INTEGRATION=1`.
No workflow sets it, so they never run in CI.

## Pull requests

Every change reaches `main` through a pull request; the `main` ruleset refuses a direct push, a
force push and a merge while a required check fails. It also requires every review thread to be
resolved: each thread, CodeRabbit's or a person's, gets a reply (the commit that fixes the point,
where a point not fixed is recorded as a follow-up, or why it does not apply) and is then resolved.
A point left in an open thread would be lost at the squash.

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
  and `F[_]` rules): `DisableSyntax` (no `var`, `null`, `return`, XML or pattern in a `val`, no
  tuple accessor `._N`, no `println(` outside the console's edge, for the bots no raw request:
  `ApiRequest(`, `ApiCall(`, `PagedCall(`, `ListModule(`, `.request(`, `.param(`, `.copy(post`, no
  `sttp.monad`, `MonadError` or `F[_]`: the bots are plain blocking code),
  `RedundantSyntax`,
  `OrganizeImports` (java and javax, scala, the rest, each a block of its own; one import a
  package, more than five names as its wildcard),
  `ExplicitResultTypes`, and three
  rules of this repository in `scalafix-rules/`, loaded from source: `NestedFlatMap` (a `flatMap`
  whose lambda ends in another `flatMap`), `NoMagicNumber` (a number other than -1, 0 and 1
  that is not the whole right-hand side of a `val`, in the expression of a capitalised `val` or an
  argument of an enum case's parent) and `NoQualifiedName` (a name written from `java`, `javax`,
  `scala` or `ua` outside an import, export or package clause). Run `sbt "scalafixAll --check"`,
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

The request classes under `api/core/src/main/scala/ua/org/wikimedia/mediawiki4s/modules/generated` and
their examples under `api/core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/generated` are
generated from the snapshots in `snapshots/`, and so are the docs resources under
`api/apidocs/src/main/resources/` and MediaWiki's examples as code under
`api/apidocs/src/test/scala/ua/org/wikimedia/mediawiki4s/apidocs/generated`. The objects of the
database dumps' tables are generated from `snapshots/tables/`
([The dump tables](#the-dump-tables)). A generated file is never edited by hand: change the
snapshot or the generator, run `sbt generateModules`, and open the result as a pull request of its
own, apart from the hand-written change ([Pull requests](#pull-requests)). A snapshot file is never edited by hand either: it is what the
crawl recorded.

`sbt generateModules` runs the `codegen` project (`codegen/run generate`), then the `apidocsGen`
project (`apidocsGen/run`), then `scalafmtAll`. For every `snapshots/{set}/` that has a `set.json` it writes one `{Module}Params.scala` per module that
is neither internal nor a format, the set's registry (`ModuleRegistry` for `core`) and, under the
set's `testOutput`, `{registry}Examples.scala`; when `set.json` names a `docsOutput`, it also
writes the set's docs resource `docs.json` there. Each `.scala` file starts with a header that names
its snapshot file. The scaladoc of a generated class (the class, its setters, its enum cases and the
`@param` lines of its `apply`) is the module's recorded help, beside the generated facts (wire name,
type, limits, default); a set recorded without help has the facts only. `docs.json` holds, for each
generated module, its code names (class, setters, enum cases), the facts of its parameters and the
text of its help, in a form a program reads; it is the resource of the published project `apidocs`
(`mediawiki4s-apidocs`), whose code (`ApiDocs`, `Snippet`, `Explain`) is hand-written. Everything
is checked before anything is written: the generator changes only `.scala` files in its output directories and
`docs.json` in a `docsOutput`, removes the ones it no longer generates, and stops on a `.scala`
file there without its header, on a symbolic link and on file names that differ only in case. The
same snapshot, name files and generator give byte-identical files.

`apidocsGen` then reads the fresh `docs.json` of the built-in sets, those of `ApiDocs.Sets`
(`core`, `wikibase`, `wikimedia` and `wikisource`; not every set with a `docsOutput`), and writes each one's
examples (those of its help, without the ones `droppedExamples` lists or `excludedExamples` names)
as code: `{Set}Examples.scala` under `api/apidocs/src/test/scala/ua/org/wikimedia/mediawiki4s/apidocs/generated`,
one entry per example, its query and a function that builds it through `Snippet`. It rewrites a file
only when its code changed, compared without layout, so a formatted file is left as it is.
`ExamplesSpec` compiles them and checks that each builds exactly its query's parameters with its
action's post, write and token type; an example that cannot (none today) goes in its
`Unreproducible` table with the reason. `ExplainSpec` checks that `Explain.check` finds nothing in
any example but those of its `Invalid` table (`emailuser#0`, whose required `subject` MediaWiki's
own example leaves out).

`snapshots/{set}/` holds `set.json` (hand-kept), `manifest.json`, one normalised
`modules/{path}.json` per module, with sorted keys and without help texts, and one
`help/{path}.json` per module with its help. The manifest names the set, its source, the MediaWiki
version, the date, the module paths, `droppedKeys`, `help` (`true` when every module has a help
file; a set recorded before the help was kept has neither the key nor the files), `unpairedHelp`,
`droppedExamples` and, when the recording dropped a value the set excludes, `excludedValues`. The
help is recorded in the same crawl as the modules, never written or edited by hand: two more
`paraminfo` passes with `helpformat=wikitext` and `helpformat=raw`, in English (`uselang=en`), give
each text in wikitext and the messages it was rendered from, kept together. A text is split into
its parts (a parameter's description, its notes, each value's text) only where
the split is certain; a text kept whole is listed in `unpairedHelp`, as `{path}` for a module's
description or examples and `{path}:{param}` for a parameter's texts. The recording filters the help
before it is written:

- an example is left out when an account it names is not a placeholder (`Example`, `ExampleUser`,
  `Alice`, `Bob`, `FooBot`, `WikiSysop`) or an address or range inside the documentation blocks
  (RFC 5737, a /24 or longer; RFC 3849, a /32 or longer): an account in a parameter of type `user`
  of its own module, or one that any value of its query or its description names through a user
  page or a link to one (`User:{name}`, `User talk:{name}`; an account's special page with the name
  as its subpage, `Special:Contributions/{name}`, `Contribs`, `DeletedContributions`,
  `EmailUser`, `Block`, `Unblock`, `CentralAuth`, `UserRights`, `ListFiles`, `Log/{name}` or
  `Log/{type}/{name}` (a subpage that is exactly a log type is a type, and outside a wiki link so
  is one that is a log type up to a space, a `?` or trailing punctuation; a link that starts with
  an interwiki or language prefix, `[[w:Special:Log/…]]`, is a wiki link too), or as its `target` or
  `user`, `Special:Contributions?target={name}`, `&target=`, `wpTarget`, `Special:Log?user=`,
  before or after the page in one address; any unnamed or numbered argument of a template that
  links to an account, `{{user|{name}}}`, `{{u|…}}`, `{{ping|…}}`, ..., `subst:` or `safesubst:`
  before it, one holding a nested template call failing closed; in any case, with `_`, `+`, a
  Unicode space or percent-encoding for a space, bidi marks dropped, read again with its HTML
  comments dropped (an unclosed one to the end) and with their markers alone dropped, and after up to
  three rounds of decoding its entities, `&#58;`, `&nbsp;`, `&amp;` and the HTML5 names of the
  characters a name or a link is told by, `&colon;`, `&sol;`, `&ensp;`, and each run of
  well-formed percent escapes, even beside a malformed `%`; a named reference the filter does not
  know in a link target, a template call, a URL or an example's query fails closed); an example
  `set.json` lists in `excludedExamples` is left out too;
- any other text of the help that names an account so (a description, a note, a value's text)
  makes the crawl fail, naming the help file and the place in it but not the name, before anything
  is written: the filter is fixed, never the file; `Snapshot.read` runs the same check on every
  help file it reads, and a help file names every parameter of its module file or none. So a
  filter that is tightened can find a name in help already stored: `Snapshot.read`, and with it
  `sbt generateModules` and CI's `generated` job, then refuses that set's help, naming the file and
  the place, until the set is recorded again with the new filter (`core` from the container, the
  Wikimedia sets by hand, as [Extension packs](#extension-packs) says). Run `sbt generateModules`
  on a change of `HelpFilter` before opening it, and record the sets it refuses in the same pull
  request;
- a parameter recorded as a plain string (`enumsAsString`) keeps no text of its values;
- the text of a module whose help is under a licence the project cannot carry is left out; its
  help file keeps the licence and the help links. A `licensetag` is compatible when it is an id of
  `HelpFilter.CompatibleLicences` or an SPDX expression over them (`HelpFilter.compatibleLicence`):
  `A OR B` when either is, `A AND B` when both are, parentheses grouping, `A WITH {exception}` read
  as `A`; a tag that is no well-formed expression is not;
- a licence link on a loopback host (the container's own page) is not kept.

Every example left out is listed in `droppedExamples` as `{path}#{index}` (its position in the
module's help, from 0), a module's text left out as `{path}#licence`. The crawl that writes them,
`MEDIAWIKI4S_CONTAINER=1 sbt "snapshotParamInfo core"`, reads `paraminfo` anonymously from the stock
container (`scripts/mediawiki-container.sh up`; the endpoint from `MEDIAWIKI4S_CONTAINER_URL`, by
default `http://localhost:8080/api.php`), refuses an endpoint that is not on a loopback host,
follows no redirect, and fails when the wiki's version does not match the `mediawiki` of `set.json`.
An unchanged wiki leaves the tree unchanged. Its one line of output gives the module count, the
version, the help files, the unpaired texts, the dropped examples and the dropped keys.

The `generated` job of the `Build` workflow runs `sbt generateModules` on the pull request and fails
when `git status` then shows any modified or untracked file: generated sources that differ from the
snapshot, or a source file that is not formatted (`sbt generateModules` also formats). Run
`sbt generateModules` locally on Java 21 (Temurin), the major version CI uses: the generator's word
splitting, capitalisation, identifier check and escaping all use the JDK's Unicode tables, so
another major could render a different file and the job would fail for a tree that is up to date.
The job name `generated` is stable, so a branch ruleset can require it.

The snapshot is refreshed by the `Snapshot refresh` workflow, which a maintainer starts by hand from
the Actions page, on `main`. It starts the stock container, records `paraminfo`, regenerates, and
when anything changed pushes the branch `snapshot-refresh`, opens or updates a pull request and
starts `Build` and `Private strings` on that branch. It stages only `snapshots/` and the generated
directories named by each `snapshots/*/set.json`, and fails if anything else is modified. The branch
is replaced on every run, so a commit of a person's on `snapshot-refresh` would be lost: the
workflow refuses to push while the branch has a commit, not on `main`, whose author or committer is
not the workflow's own (`snapshot-refresh@example.org`); an amended commit keeps its author, so the
committer counts too. It pushes with a lease on the commit it checked
(`--force-with-lease=refs/heads/snapshot-refresh:{commit}`, or that the branch is absent), so a
commit that reaches the branch between the check and the push is not overwritten: the run fails
instead. A failing `git` command stops the step. Merge or remove such commits before the next run;
to fix a refresh, commit the fix to a branch of your own, not to `snapshot-refresh`. The pull
request body names the run that made it and the MediaWiki version, which must be a plain
`1.47.1`-style number.

The repository owner has to enable "Allow GitHub Actions to create and approve pull requests"
(Settings, Actions, General, Workflow permissions) before the workflow can open its pull request;
until then a run pushes the branch and fails at that step. To run it weekly, once the setting is on,
add this under `on:` in `.github/workflows/snapshot-refresh.yml` (it is left out so that no scheduled
run fails before the setting exists):

```yaml
  schedule:
    - cron: "17 4 * * 1"
```

Also for the owner: no ruleset may block the workflow's token from creating or force-pushing
`snapshot-refresh`, and, because that branch is force-pushed, a ruleset that requires approval
should dismiss stale approvals on new pushes (or require approval of the most recent push).

### The name files

The files in `codegen/src/main/resources/` are kept by hand. All are tab-separated, one entry per
line, sorted (as plain text, by the whole line) and without duplicates; a line that starts with `#`
and a blank line are skipped; an error names the line number. The four `table-*.tsv` files are
described under [The dump tables](#the-dump-tables); the other three are:

- `module-names.tsv`: `{module path}<TAB>{class name}`. Without a line a module's class is its name
  capitalised (`categorymembers` would give `CategorymembersParams`), because the API's names have
  no word boundaries. The class name is an identifier that starts with a capital and equals,
  ignoring case, the path's last segment or, to tell two modules apart, all the path's segments
  joined (`QueryTokens` for `query+tokens`); `Params` is appended to it.
- `open-enums.tsv`: `{family}<TAB>{module path glob}<TAB>{parameter name glob}`. The enumeration of
  a parameter that a line matches stays open (its setter takes a string too, and its enum has
  `Other`): use it for values that depend on a wiki's configuration or extensions (tags, content
  models, groups, rights). The family names the kind of value for the reader; in a glob `*` is any
  text, `?` one character and everything else literal; the parameter name is the unprefixed one,
  with a template's `{var}`. `NameFilesSpec` fails for a line that matches no parameter of any
  snapshot set, so a line that only another version or an unrecorded extension needs is kept as a
  comment line under the heading at the end of the file. `GeneratedSetBehaviours` fails for a
  generated enumeration whose openness is not what this file, a submodule list or the lack of values
  gives.
- `id-params.tsv`: `{module path or *}<TAB>{unprefixed parameter name}<TAB>{type}`, the type one of
  `PageId`, `RevisionId`, `UserId`, `GlobalUserId`, `LogId`, `RecentChangeId`, `BlockId`,
  `AbuseLogId`, `AbuseFilterId` and `FileArchiveId`. The `integer` parameter a line names
  takes that id type of `mediawiki4s-model` in its setter or argument of `apply` (a snapshot types
  an id only as `integer`), and its docs resource entry gives it as `idType`. A `*` line names the
  parameter in every module of every set; a module is a path or `*` alone, never a pattern.
  `sbt generateModules` fails when a line matches a parameter that is not an `integer` or two lines
  match one parameter; `NameFilesSpec` also fails for a line that matches no parameter of any set,
  and lists every `integer` parameter whose name ends in `id` or `ids` that is neither in the file
  nor in its `LeftOut` table, each kind there with its reason (empty today: every such parameter
  has its type): a new id parameter gets a line here or an entry there.
- `id-keys.tsv`: `{module path or *}<TAB>{key path}<TAB>{type}`, the response side's table, the
  type one of `id-params.tsv`'s or `Namespace`: the key a binding's selection reads in the answer
  object it decodes (`parentid`; `merged[].id` for a key of an array's objects) and the kind it
  holds. The generator does not read it; codegen's `IdKeys` refuses a malformed line, an unknown
  kind, a module pattern and two lines that would give one key path its kind by their order, and
  core's test `IdKeyCheck` (run by core and the packs on their own bindings) fails for a selection
  field whose kind (`Fields.Spec.kind`, recorded from `query.ValueKind` where the field is built) is
  not its key's, for an id-like key (`id`, or a name ending in `id` or `ids`) read as a plain value
  that is neither in the file nor in its `LeftOut` table, and for a line no field reads. A nested
  path is read by a model's own reader, out of the check's sight, and is listed in its `Nested`
  table with that reader. A new id field of a selection gets a line here.

### MediaWiki added or changed a parameter

1. `scripts/mediawiki-container.sh up`, then `MEDIAWIKI4S_CONTAINER=1 sbt "snapshotParamInfo core"`,
   then `scripts/mediawiki-container.sh down`. Read `git diff snapshots/`: it is the upstream
   change, the help files' diff included. Read `unpairedHelp`, `droppedExamples` and
   `excludedValues` in the manifest (each entry of `excludedValues` must be a value the recording
   wiki defines for its own tests, such as the container's group `oracle`, never a stock one):
   an example left out because it names an account that is not a placeholder is right, but an
   account name that reached a help file is a bug of `HelpFilter` (in
   `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/Help.scala`): fix the filter and
   record again, never the file. A new entry of `unpairedHelp` fails `UnpairedHelpSpec`, and an
   entry it lists that the recording paired fails it as stale: fix the pairing in `Help.scala`, or
   give the entry its reason in the spec's table. A non-empty `droppedKeys` in the manifest means that MediaWiki added a key the snapshot
   does not know (`module:{key}` or `parameter:{key}`): decide in
   `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/Snapshot.scala` whether it is kept
   (`ModuleKeys`, `ParameterKeys`) or dropped, and record again.
2. `sbt generateModules`. Read the diff of the generated files: an added method breaks nothing; a
   removed or retyped one breaks callers, and the pull request says so.
3. `sbt test`. A compile error in a binding, or a line from `BindingsOracleSpec`, names the
   parameter that changed under a hand-written response side: fix that side.
4. A new module whose name has several words gets a line in `module-names.tsv`; an enumeration
   whose values depend on configuration gets a line in `open-enums.tsv`, and a new id parameter a
   line in `id-params.tsv` (or an entry of `NameFilesSpec`'s `LeftOut`). When the generator stops
   because two names collide, its message says which file to change. Regenerate.
5. Commit the snapshot and the generated files together as
   `chore: refresh the paraminfo snapshot and regenerate` (the message `Snapshot refresh` uses), and
   the hand-written fixes after it, in commits of their own.
6. A parameter or value that only a newer MediaWiki has is sent with `param(wireName, value)` until
   the minimum version moves.

### A second snapshot set

Create `snapshots/{set}/set.json` with:

- `source`: `stock-container` for the local container; any other value is a live wiki, whose
  endpoint the crawl takes as an argument;
- `mediawiki` (optional): the version the wiki must report, such as `1.47`;
- `moduleSources`: the `source` values that `paraminfo` reports for the modules to keep
  (`MediaWiki` for core). The code is not always the extension's name: Wikidata's repository
  modules (`wbgetentities`, `wbeditentity`, …) report `WikibaseClient`, which is why the Wikibase
  set lists it;
- `package`: under `ua.org.wikimedia.mediawiki4s`, because the generated classes use the
  package-private `ParamsSupport`;
- `output` and `testOutput`: directories inside the repository, one per set and kind;
- `registry`: the name of the registry object, which must not be a module's class name.
- `enumsAsString` (optional): unprefixed parameter names whose values people define on the wiki
  (tag names, wiki ids, language codes, global group names): the crawl records an enumeration of
  such a name as a plain string, so the snapshot stores none of its values, and its help keeps no
  text of them;
- `excludedExamples` (optional): examples of the help to leave out, as `{path}#{index}` (the
  example's position, from 0, among the examples the crawl reads for the module, before any is
  dropped, as in `droppedExamples`: the stored help file holds only the kept ones, so after a drop
  its positions differ; when the examples of the two help passes do not pair, they are merged one
  per query, the wikitext pass's queries first, then the raw pass's not seen yet, and the index is
  the place in that list), for one the filter would keep but that must not be recorded; an entry that names no example of a module the set keeps fails the recording,
  naming the entry;
- `excludedValues` (optional): wire values the recording wiki defines for its own tests (the core
  container's user group `oracle`): the crawl drops them from every enumeration (its values,
  deprecated and internal values and submodules) and their texts from the help, and the manifest
  lists each drop under `excludedValues` as `{path}:{param}={value}` (the key only when one was
  dropped); `Snapshot.read` refuses a module file that still holds one, naming the file, the
  parameter and the value;
- `docsOutput` (optional): the directory, inside the repository, of the set's `docs.json`, one per
  set, under `api/apidocs/src/main/resources/ua/org/wikimedia/mediawiki4s/apidocs/{set}`; without it no
  docs resource is written.

Then run `sbt "snapshotParamInfo {set} {endpoint}"` (its User-Agent names the project page as
the contact; `MEDIAWIKI4S_USER_AGENT` overrides it), then `sbt generateModules`. The generator and the `generated` job pick the set up without a change; the
`Snapshot refresh` workflow records `core` only.

A set with a `docsOutput` gets its `docs.json`, but `ApiDocs()` reads it, and `apidocsGen` writes
and the specs check its examples, only once the set is registered as a built-in set, in the same
pull request as its first `docs.json`:

1. add its name to `ApiDocs.Sets` (`api/apidocs/src/main/scala/ua/org/wikimedia/mediawiki4s/apidocs/ApiDocs.scala`),
   in the order `ApiDocs()` searches the sets: `WriteExamples` then writes its
   `{Set}Examples.scala` beside the others;
2. put its pack on `apidocs`' test classpath in `build.sbt` (`.dependsOn(core, extWikibase % Test,
   extWikimedia % Test, extWikisource % Test, …)`), so its examples, which build the pack's classes,
   compile;
3. add its `{Set}Examples.all` to `all` in `ExamplesSpec` and to the two lists of every set's
   examples in `ExplainSpec`;
4. run `sbt generateModules` and commit the new examples file with the rest.

### The dump tables

`sbt generateModules` also writes the objects in
`dumps/core/src/main/scala/ua/org/wikimedia/mediawiki4s/dumps/tables`, one for each table of the wikis'
database dumps, from `snapshots/tables/` and the `table-*.tsv` files. `snapshots/tables/` is no set
(it has no `set.json`). It holds:

- `sources.tsv`, kept by hand: the schema files of MediaWiki and its extensions, each with its
  repository, commit, path and licence;
- `schemas/{file}.json`: those files as they are at that commit;
- `created/{table}.sql`: each published table's `CREATE TABLE`, without rows;
- `published.tsv`: the published tables, each with the wiki and the run its `CREATE TABLE` is from,
  the name of its job in the run's `dumpstatus.json`, and `current`, or `kept` when the newest runs
  lack it;
- `globalusage-licence.txt`, kept by hand: the notice that GlobalUsage's MIT licence asks for.

Only a maintainer refreshes it, by hand, never from a workflow or CI:

1. In `sources.tsv`, set each commit to the head of its repository's master branch, and the licence
   to the one the repository names there. The crawl refuses a licence that
   `HelpFilter.compatibleLicence` does not take.
2. `sbt snapshotTables`. It reads the schema files from GitHub, then from dumps.wikimedia.org the
   newest complete run of `ukwiki`, `wikidatawiki` and `commonswiki` and the start of each table's
   file, one request after another, with the User-Agent of the other crawls. The site allows an
   address three connections at once (<https://dumps.wikimedia.org/>), so run at most two other
   downloads from it meanwhile. A crawl that fails writes nothing. If it was cut while it wrote
   (a full disk, a killed process), restore `snapshots/tables` from git first, set the commits
   again, and then run it again: running it again alone repairs only the tables still published,
   since the file of a `kept` one is taken as it is, even cut.
3. Read `git diff snapshots/tables`:
   - names: the comments are upstream's text, and no name of a person or an account may be
     committed;
   - licences: a changed one in `sources.tsv`, and whether a notice has to go with the copy;
   - `published.tsv`: a new line is a new table, and a line that turned from `current` to `kept` is
     a table the newest runs lack, which keeps its object. A later run in a line, and another
     `AUTO_INCREMENT` in `created/`, are what every refresh brings;
   - column types: a changed one in `created/`, since the generator does not compare them.
4. `sbt generateModules`. It stops, before it writes anything, until the files below agree with what
   was recorded; the message names the table or column and the file to change. A column type the
   generator does not know is the exception: its message names no file, and the change is in
   `TableRenderer`.
5. Read the diff of the generated objects against
   [what a refresh may change](docs/compatibility.md#what-a-snapshot-refresh-may-change), and open
   the snapshot, the `table-*.tsv` files and the generated files as one pull request, apart from
   hand-written changes.

What the schema files do not say is in four files of `codegen/src/main/resources/`; the comment at
the head of each gives its fields:

- `table-names.tsv`: the class name of each published table;
- `table-columns.tsv`: a line for each column that needs one: its Scala name where the column's name
  without its prefix does not do; `text` or `bytes`, `boolean`, `namespace` or `expiry`; the column
  whose id it holds; the value that means none (`''` or `0`); a remark for its scaladoc;
- `table-differences.tsv`: each accepted difference between a schema file and the published table
  (`not in production`, `only in production`, `may be null in production`), with its reason;
- `table-reserved-labels.tsv`: the members of every named tuple, which no column may be named as;
  `GeneratedTablesSpec` compares it with `Fields.Reserved` of `core`.

The generation stops when:

- a published table is described by no schema file, or by more than one. A missing schema file gets
  a line in `sources.tsv`; what to do with a table that no schema describes any more is decided
  then;
- a published table has no class name, or a line names a table or a column that is not there;
- a `binary`, `blob`, `string` or `text` column is said to be neither text nor bytes, or a column's
  type is one the generator does not know;
- a line does not suit its column's type, or refers to a column that no schema file has;
- a column of a schema is missing from the published table, only the published table has it, or it
  may be null only in production, and no line of `table-differences.tsv` accepts that, or a line
  accepts a difference that is no longer there. Only the columns' names and whether they may be null
  are compared: not their types, nor their order;
- a column's Scala name is reserved, or is another's too.

### The wiki replicas' views

`docker/replicas/views.sql` holds the views of the local replicas ([Tests that write](#tests-that-write)),
made from Wikimedia's own definitions. Nothing of the library is generated from them. The folder
`snapshots/replicas/` holds:

- `sources.tsv`, kept by hand: the three files below, each with its repository, commit, path and
  licence;
- `maintain-views.yaml`: the views that hide something;
- `tables-catalog.yaml`: which tables are public whole;
- `tables-generated.sql`: MediaWiki's own tables.

A maintainer refreshes them by hand, never from a workflow:

1. Copy each file unchanged from GitHub at a newer commit (`sources.tsv` gives the address), and set
   that commit, and the licence if it changed, in `sources.tsv`.
2. `python3 scripts/replica-views.py --self-test`, then
   `python3 scripts/replica-views.py > docker/replicas/views.sql`. The script stops at anything in the
   files that it does not read, so that no condition of a view is left out: teach it the new form, with
   a case in its self-test.
3. Read the diff of `views.sql`: a condition that is gone shows what was hidden.
4. `sbt "replicas/test"`, whose `ReplicaViewsSpec` compares `views.sql` with the recorded files, then
   the container specs of the module.

`views.sql` is never edited by hand. A view that a test needs and the file lacks goes in the script's
`WANTED`, and its made-up rows in `docker/replicas/rows.sql`.

### Adding a field to a selection

A response type never uses `Option` to mean "this prop was not requested": a module with selectable
props takes a `Fields` selection, one `Fields` value per prop value, and a field that was not
selected does not compile. Inside a selection a field is plain when the server always sends it for
that prop, `Boolean` for a flag, and `Option` only when the server can omit it for a selected prop.
Which of these applies is decided by reading the module's PHP source in MediaWiki, at the minimum
version, not by a recording, which cannot show an omission; the field's scaladoc gives the reason.
An empty string or 0 that means "none" reads as `None`. The selection's prop value must be one the
module's generated metadata lists, or the binding refuses it.

## Extension packs

`snapshots/` holds four sets: `core` (the stock container), `wikibase` (recorded from
`www.wikidata.org`), `wikimedia` (recorded from `commons.wikimedia.org`) and `wikisource`
(recorded from `en.wikisource.org`); the packs `ext-wikibase`, `ext-wikimedia` and
`ext-wikisource` generate their request sides from the last three. What a set's
`set.json` holds (`moduleSources`, `enumsAsString`, `excludedExamples`, `excludedValues`,
`docsOutput`) is under
[A second snapshot set](#a-second-snapshot-set).

Only a maintainer refreshes a Wikimedia set, by hand, never from a workflow or CI: one wiki at a
time, at least 60 seconds between two crawls. The crawler's User-Agent names the project page as
the contact (`codegen.Main.ProjectAgent`), since the project runs the crawl; a maintainer who wants
their own contact on it sets `MEDIAWIKI4S_USER_AGENT` on the command, never in a file:

```bash
sbt "snapshotParamInfo wikimedia https://commons.wikimedia.org/w/api.php"
sbt generateModules
```

Review `git diff snapshots/` before committing, the help files included: no account name, wiki
id, tag or language code may appear among the recorded values or in the help (add the parameter to
`enumsAsString`, or an example to `excludedExamples`, and record again if one does; an account
name in an example that the filter kept is a bug of `HelpFilter`, fixed there), and a removed value or parameter is a break for callers, which the `compat` job names.
Open the snapshot and the generated files as one pull request, apart from hand-written changes. A snapshot
file is never edited by hand. A pack describes the wiki on the day it was recorded.

## Compatibility

The policy for the published artifacts, and what a snapshot refresh may change, is in
[docs/compatibility.md](docs/compatibility.md). `sbt compatCheck` enforces the binary and TASTy
part against the last release.

## The mwx command line

`api/cli/` holds the published command-line layer (package `cli`: terminal, masking, signals, exit
statuses, help layout, suggestions, completion) and `mwx` (package `cli.mwx`), a raw API explorer on
`Wiki[Identity]` in direct style. Where a change goes:

- **A tool option** is a `ToolOption` in `Options.scala`, listed in `Options.Tool` (help and completion
  read that list), read by the parser in `CommandLine.scala` and carried in `Options`; its behaviour
  is in `Run.scala`. A parameter is not an option: parameters are the action's words, read by
  `ParamReader` against the recorded docs. Add the option to `CommandLineSpec` and, when it changes
  what is sent or printed, to `RunSpec`.
- **A hint** after an error code is a line of `Hints.Table`; the explanation of a request's own
  mistakes is `Diagnose`, from the docs' findings, not a hint. A secret never appears in a message.
- **A command** (like `whoami`) is a `Command` case in `Invocation.scala`, named in
  `CommandLine.Commands` (the list `Help.root` and `Complete` show), read in
  `CommandLine.commandOf` and run in `Run.dispatch`.
- **What the bots share with it** (`Terminal`, `Masking`, `CtrlC`, `StopSignal`) is in the package
  `cli`; a bot depends on `cli` and never on `cli.mwx`.
- **Visibility:** every definition of `cli.mwx` is `private[mediawiki4s]` but `Main` and `Mwx`
  (`Mwx.run`, the tool as a call, which `smoke/` uses), so the binary gates do not freeze the tool's
  implementation ([docs/compatibility.md](docs/compatibility.md)); a new file of the package starts
  its definitions with `private[mediawiki4s]`. Its specs share one recording `RecordingIo` in the
  test sources, which `examples` reaches through `cli % "test->test"`.

Every line of the README's `mwx` section that starts with `mwx ` is parsed by `MwxReadmeSpec`
(`examples`), and the Container spec `MwxContainerSpec` runs the tool against the disposable wiki
with the other Container specs. The tool's command line is not promised before 1.0
([docs/compatibility.md](docs/compatibility.md)).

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
- `MEDIAWIKI4S_CONTAINER_ORACLE_USER`, `MEDIAWIKI4S_CONTAINER_ORACLE_BLOCKED_USER` and `MEDIAWIKI4S_CONTAINER_ORACLE_HIDDEN_USER`, each with its `_PASSWORD`: the bot passwords of the response oracle's accounts, which seed its states.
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

None of these asks Wikimedia's replicas: only the specs tagged `Replica` do, by hand with `MEDIAWIKI4S_REPLICA=1`, a tunnel and one's own account ([README](README.md#the-wiki-replicas)).

A pull request that changes a typed core read binding, its model, `snapshots/core/` or `docker/mediawiki/` runs the response oracle locally, with the container up and its variables set (`sbt "core/testOnly *oracle.ResponseOracleSpec"`), and says so in its description: a new difference is fixed in the binding or entered in `OracleTable` with its reason, and a new refusal of the server in `OracleRefusals` with its reason.

## The version scan

The version scan measures how far the Action API of each MediaWiki release from 1.27 to 1.48 is from 1.47's, the version the library is built against, and writes a dated report with the evidence ([the design](docs/superpowers/specs/2026-12-18-version-scan-design.md)). It is local and on demand: no CI job runs it.

```bash
scripts/version-scan.sh image                    # build mediawiki4s-scan/mediawiki:1.48 from the pinned commits (docker/mediawiki/scan/1.48/commits.env)
scripts/version-scan.sh request [{version}…]     # every minor version 1.27 to 1.48 when none is given
scripts/version-scan.sh response [{version}…]    # 1.27, 1.31, 1.35, 1.39, 1.43, 1.47 and 1.48 when none is given
scripts/version-scan.sh report [{date}]          # today when no date is given
scripts/version-scan.sh shapes                   # target/version-scan/shapes.md and shapes.json: each response version's key facts against 1.47's
scripts/version-scan.sh all [{version}…]         # request, response, report and shapes; 1.47 always included
```

- **Docker must be on.** Each version runs on a fresh container of the compose project `mediawiki4s-version-scan`, one wiki on the loopback port `MEDIAWIKI4S_SCAN_PORT` (8090), so the everyday container (`scripts/mediawiki-container.sh up`, port 8080) may run beside it and is never touched; `MEDIAWIKI4S_CONTAINER_WIKIS` is not read for it. The scan refuses to start while its own project has a container left from an earlier run (remove it with `scripts/mediawiki-container.sh --scan down`), and takes down only the containers it started: `scripts/mediawiki-container.sh` exits 3 when its `up` refused before compose's `up` ran (a leftover container, a project it cannot list, the 1.48 image not built) and 2 for a usage error, both meaning nothing was started, and 1 for any failure after compose's `up` ran, which the scan records in `up-failed.txt` and takes down. Without `--scan`, `scripts/mediawiki-container.sh up --version {v}` starts the everyday wiki on another version, and refuses (status 3) while the everyday project has a container: run `down` first.
- **The request layer** records each version's `paraminfo` with the tolerant crawler, diffs it with `snapshots/core/` (what the typed bindings send is marked) and sends each typed read binding's requests once, anonymously and without seeding. Writes are never sent there; they are judged from the diff alone. **The response layer** runs the response oracle in its reporting mode: its findings, the seeding steps that failed and the refusals become data, and the strict oracle against 1.47 is unchanged. Where the library's own session or pipeline fails on a version, that version's response layer stops there and reports the layer. The response run also asks the version's own prop values beyond 1.47's (`Shape.NewerPropValue`), once per reader, and records their refusals and the keys they brought in `response-oracle/newer-values.json`: they inform the shapes and never the ratings. `response` crawls a version's `paraminfo` first (`codegen/run scan-crawl`) when `paraminfo/scan.json` is missing; if that crawl fails, the run goes on with 1.47's values.
- **The shapes** (`shapes`, `sbt "codegen/run scan-shapes"`) compare what each response version's oracle saw, key path by key path, with 1.47's and write `target/version-scan/shapes.md` and `shapes.json` (never committed). A present key is `✓` with marks (`opt`, `0`, `ex`, and `t:{types}` and `g:{props}` where they differ from 1.47's); an absent one is `n/a` when the version knows none of the prop values that bring it, `—` otherwise, `—*` on a version whose seeding had a gap; `?` is a module not observed or a blocked run. A gate is compared over the prop values both versions know, so a value one of them lacks is no change. `shapes.md` shows only the rows that differ, the counts against 1.47 per version and the newer prop values with their refusals and new keys; `shapes.json` keeps every row with each version's facts. Two runs over the same files give the same bytes. It fails without response output, and without 1.47's or when 1.47's run was blocked.
- **Its output** stays under `target/version-scan/{version}/` (never `snapshots/`, and never read by `sbt generateModules`). `report` writes `docs/version-scan/{date}-report.md` and copies each version's `setup-findings.tsv`, `request-diff.json`, `request-probe.json` and `response.json` to `docs/version-scan/{date}/{version}/`; those are committed, in a pull request of their own, after `scripts/check-private-strings.py` and a read of the JSON for anything but `Example…` names and the container's texts. The report rates each finding by the fixed table `ScanTiers.Rules`, printed at its end; a finding whose cause the evidence cannot settle is "undetermined", with its evidence. The report quotes a failure by its layer, step, class or code and request, never by an answer's body or a seeded title, so the same findings render the same text whichever run found them; but a second run need not find the same: a seeding step bound by a wait (an `await …` step) can leave a gap in one run and not in another, and that difference is evidence of the version, read by hand.
- **A full run takes about 2 hours:** the request layer 22 × about 3.5 min, the response layer 7 × about 6 min, the report under a minute; about 2.5 hours on a machine without the images (21 pulls of about 250 MB and the 1.48 build of 10 to 20 min). A version whose install fails gets `up-failed.txt` and the run goes on with the next.
- **The census** (`docs/version-scan/census.md`) is no part of the tool: it is refreshed by hand, with one read-only request per site and the project's User-Agent, and copied into each report verbatim. The report's "Conclusions" section is written empty: the conclusions are a person's.

## The wikitext parser

`mediawiki4s-wikitext` reads wikitext as MediaWiki does, so MediaWiki judges it. Its decisions and known gaps are listed in
[wikitext/core/DECISIONS.md](wikitext/core/DECISIONS.md). `sbt "wikitextCore/test"` needs no
Docker, but the network once, for the suites below. `SavedTreesSpec` compares the parser with MediaWiki 1.47's own trees, about 3,900 of pages as they are viewed and
1,000 of pages as they are transcluded, kept in `wikitext/core/src/test/resources/trees/`, and needs no network. **Only the script writes those files.** A text that finds a
bug goes into the table of `TreeReaderSpec` with the tree MediaWiki gives for it.

A change to how the parser reads is compared again, by hand, with `scripts/wikitext-truth.sh`. It asks a throw-away
`mediawiki:1.47` of its own, without network (the container `mediawiki4s-wikitext-truth-{process id}`, removed at
the end), and reads and writes JSON lines, a text a line:

```bash
M=ua.org.wikimedia.mediawiki4s.wikitext
sbt "wikitextCore/Test/runMain $M.WriteGenerated {seed} 30000 $PWD/target/generated.jsonl"   # made-up texts; take a new seed
scripts/wikitext-truth.sh trees target/generated.jsonl target/trees.jsonl                # MediaWiki's preprocessor
sbt "wikitextCore/Test/runMain $M.CompareTrees $PWD/target/trees.jsonl"                      # exits 1 when a tree differs
sbt "wikitextCore/Test/runMain $M.WriteGenerated {seed} 30000 $PWD/target/marked.jsonl marked"  # texts full of <noinclude> and its kin
scripts/wikitext-truth.sh transcluded target/marked.jsonl target/marked-trees.jsonl      # as pages that call them get them; then CompareTrees
scripts/wikitext-truth.sh links {pages}.jsonl target/links.jsonl                         # MediaWiki's recorded links
sbt "wikitextCore/Test/runMain $M.CompareLinks $PWD/target/links.jsonl"                      # exits 1 when a text differs
```

The input is lines `{"id","text"}` (the id may be left out). `trees` expects `0 differ` for any text: a difference is
a bug of the parser. `links` compares the pages that the links of a text name, with its template calls taken out;
some texts differ for known reasons, listed with their kinds in
[the research note](docs/research/2026-12-26-wikitext-parsers.md#9-the-parser-of-stage-1). Pages of a wiki name
accounts: keep them, and what is made of them, out of the repository.

**What we support** of the tags, functions, variables and switches that Wikimedia's wikis have is on
[docs/parser-features.md](docs/parser-features.md), made from cases that MediaWiki answered. A change of what a module
supports changes our answers there, and `OurAnswersSpec` fails until they are written again
([parser-features/README.md](parser-features/README.md#making-it-again)).

The saved trees are written again, after a change to `Generated` or for a new MediaWiki, with

```bash
scripts/wikitext-truth.sh save {seed} wikitext/core/src/test/resources/trees/mediawiki-1.47.jsonl [{more}.jsonl]
scripts/wikitext-truth.sh save-transcluded {seed} wikitext/core/src/test/resources/trees/mediawiki-1.47-transcluded.jsonl
```

which makes 3,000 texts of `Generated` from the seed, adds the texts of `{more}.jsonl` (made-up texts only: they are
committed) and keeps as many as fit in 2 MB; the second makes 1,000 and keeps 1 MB (the file has the seed 20261231). The first file has the seed 20261228 and, as `{more}`,
the random texts on which a parser of the research note differed from MediaWiki. The extension tags that the
throw-away wiki knows are listed in `docker/wikitext/Truth.php`; they are those of `WikiSyntax.wikimedia`, which
`SavedTreesSpec` checks.

`mediawiki4s-wikitext-expand` is compared in the same way, by the text of whole pages with their templates expanded. Its
decisions and gaps are in [wikitext/expand/DECISIONS.md](wikitext/expand/DECISIONS.md). A new case goes into
`wikitext/expand/src/test/resources/expansions/cases.jsonl` (made-up texts only), and MediaWiki's answers beside it are
written again, never by hand. What goes by the language of the wiki has cases for an English one too, in `cases-en.jsonl`
and `mediawiki-1.47-en.jsonl`, for which the script takes a last word `en`:

```bash
E=ua.org.wikimedia.mediawiki4s.wikitext.expand
scripts/wikitext-truth.sh save-expansions 20261227 wikitext/expand/src/test/resources/expansions/mediawiki-1.47.jsonl
scripts/wikitext-truth.sh save-expansions 20261227 wikitext/expand/src/test/resources/expansions/mediawiki-1.47-en.jsonl en
T=wikitext/expand/src/test/resources/expansions/display-titles.jsonl; scripts/wikitext-truth.sh expand $T $T   # titles that pages give themselves; a new case goes at its end
T=wikitext/expand/src/test/resources/expansions/coordinates.jsonl; scripts/wikitext-truth.sh expand $T $T      # {{#coordinates:}}, each case with "coordinates":true; coordinates-en.jsonl with en at the end
sbt "wikitextExpand/Test/runMain $E.WritePages {seed} 30000 $PWD/target/pages.jsonl"                  # made-up pages with templates; take a new seed
scripts/wikitext-truth.sh expand target/pages.jsonl target/expanded.jsonl
sbt "wikitextExpand/Test/runMain $E.CompareExpansions $PWD/target/expanded.jsonl $PWD/target/differences.txt"   # expects 0 wait, 0 differ
```

`WritePages` takes `expr`, `numbers`, `words` or `times` as a last word, for pages of nothing but `#expr`, `formatnum`,
`plural` and `grammar`, or `#time`.

How PHP reads a date is asked of PHP itself, in a container whose clock stands still, so that `now` and `next monday` have
one answer. A new case goes into `wikitext/expand/src/test/resources/dates/cases.jsonl`:

```bash
scripts/php-dates.sh save 20261227                             # PHP's answers for PhpDateSpec
sbt "wikitextExpand/Test/runMain $E.WriteDates {seed} 300000 $PWD/target/dates.jsonl"   # random dates; take a new seed
scripts/php-dates.sh read target/dates.jsonl target/php.jsonl
sbt "wikitextExpand/Test/runMain $E.CompareDates $PWD/target/php.jsonl $PWD/target/differences.txt"
scripts/php-dates.sh zones                                     # writes the short names of zones that PHP knows to zones.tsv, which PhpZones reads
```

The rules of numbers, plurals, dates and cases of every language are a table that MediaWiki writes, with its versions in the first line, never
edited by hand:

```bash
scripts/wikitext-truth.sh save-language-rules wikitext/expand/src/main/resources/ua/org/wikimedia/mediawiki4s/wikitext/expand/languages/rules.tsv
```

What comes of them is compared in every language that MediaWiki knows, by calls on a text of the interface in it (`SavedLanguagesSpec`,
and `ModuleLanguagesSpec` for modules). A new line of calls, `{"id","calls","pages"}`, goes before the answers, in which `$code` is the
language; `"codes"` names the only languages to ask, and `"numerals":false` turns the digits of languages off. The answers are written again,
never by hand:

```bash
F=wikitext/expand/src/test/resources/expansions/languages.jsonl; scripts/wikitext-truth.sh languages $F $F
F=wikitext/lua/src/test/resources/modules/languages.jsonl; scripts/wikitext-truth.sh languages $F $F
```

Pages that call modules are compared as the pages with templates are. A new case goes into
`wikitext/lua/src/test/resources/modules/cases.jsonl` (made-up modules only). Scribunto is taken at one pinned commit, by
`scripts/extension-source.sh`, both for the wiki that answers and for its Lua files in the module's resources, which are
never edited by hand. The names of languages come from the extension `cldr`, and the tables of Commons in the cases are read by the extension
`JsonConfig`, both pinned in the same script:

```bash
scripts/wikitext-truth.sh save-modules wikitext/lua/src/test/resources/modules/mediawiki-1.47.jsonl
F=wikitext/lua/src/test/resources/modules/files.jsonl; scripts/wikitext-truth.sh expand $F $F   # modules that ask of files; a new case goes at its end
F=wikitext/lua/src/test/resources/modules/titles.jsonl; scripts/wikitext-truth.sh expand $F $F  # modules that ask of titles, in the same way
scripts/scribunto-files.sh                                     # writes the Lua files again, after a new pin
scripts/wikitext-truth.sh save-languages wikitext/lua/src/main/resources/ua/org/wikimedia/mediawiki4s/wikitext/lua/languages/languages.tsv \
  wikitext/language-names/src/main/resources/ua/org/wikimedia/mediawiki4s/wikitext/languagenames/names   # the names of languages, those in English and Ukrainian beside the table too
```

What modules take from Wikidata is compared with a wiki that has Wikibase, at the commit of `scripts/wikibase-files.sh`, and items of its own.
The decisions and gaps are in [wikitext/wikidata/DECISIONS.md](wikitext/wikidata/DECISIONS.md). A new case, or an item, goes into
`wikitext/wikidata/src/test/resources/wikidata/cases.jsonl` (made-up ones only; its first line has the items), and the answers beside it are written again,
never by hand, with what each page took of which item:

```bash
scripts/wikitext-truth.sh save-wikidata wikitext/wikidata/src/test/resources/wikidata/mediawiki-1.47.jsonl
scripts/wikitext-truth.sh save-wikidata wikitext/wikidata/src/test/resources/wikidata/mediawiki-1.47-de.jsonl de   # and ar, crh, ja, pl, sr, zh
scripts/wikibase-files.sh                                      # writes the Lua files again, after a new pin
```

`WikibaseSuiteSpec` runs Wikibase's own Lua tests, downloaded once as the suites below are; those that do not pass have a line in
`suites/wikibase.tsv`, and a line that is not needed fails.

A change to the patterns of `mw.ustring` is compared on random calls, 50 to a page:

```bash
L=ua.org.wikimedia.mediawiki4s.wikitext.lua
sbt "wikitextLua/Test/runMain $L.WriteModules {seed} 1000 $PWD/target/modules.jsonl"   # take a new seed
scripts/wikitext-truth.sh expand target/modules.jsonl target/answers.jsonl
sbt "wikitextLua/Test/runMain $L.CompareModules $PWD/target/answers.jsonl $PWD/target/differences.txt"   # expects 0 differ
```

`mediawiki4s-wikitext-lua` is compared with the Lua of MediaWiki, its LuaSandbox, by what small chunks give. Its decisions and
gaps are in [wikitext/lua/DECISIONS.md](wikitext/lua/DECISIONS.md). A new case goes into
`wikitext/lua/src/test/resources/lua/cases.jsonl`, and the answers beside it are written again, never by hand:

```bash
L=ua.org.wikimedia.mediawiki4s.wikitext.lua.vm
scripts/lua-truth.sh save 20261227                             # LuaSandbox's answers for SavedChunksSpec
sbt "wikitextLua/Test/runMain $L.WritePrograms {seed} 3000 $PWD/target/lua.jsonl"      # random programs; take a new seed
sbt "wikitextLua/Test/runMain $L.WriteCalls {seed} 60000 $PWD/target/lua.jsonl"        # or random calls of the library
scripts/lua-truth.sh run target/lua.jsonl target/lua-c.jsonl
sbt "wikitextLua/Test/runMain $L.ComparePrograms $PWD/target/lua-c.jsonl $PWD/target/differences.txt"   # expects 0 differ
```

A change to what counts as work is tried with `HostileLua {number}`, which runs one of the programs that never end or fill the
memory with a page's whole limits, in a JVM of its own (`-Xmx512m`): each must end within 20 s. `LuaCosts {file}` prints, for chunks that
return the seconds they took, those of LuaSandbox, those counted and those that Java takes.

`LuaSuiteSpec` runs the tests of Lua 5.1 itself, downloaded once from lua.org and kept as the two suites below are. What they ask of
functions that LuaSandbox does not give is left out, each place with a line in `wikitext/lua/src/test/resources/suites/lua-5.1.tsv`, and a
line that is not needed fails. `ScribuntoSuiteSpec` runs Scribunto's own tests of its libraries in the same way, with
`suites/scribunto.tsv`, at the commit of `scripts/extension-source.sh`.

`mediawiki4s-wikitext-html` is compared with MediaWiki part by part: its repair of badly nested tags (`tidy`), its filter of tags
(`filter`), its other steps each alone (`passes`) and whole pages (`html`). Its decisions and gaps are in [wikitext/html/DECISIONS.md](wikitext/html/DECISIONS.md). After a change compare random texts
too:

```bash
H=ua.org.wikimedia.mediawiki4s.wikitext.html
X=ua.org.wikimedia.mediawiki4s.wikitext.expand
sbt "wikitextExpand/Test/runMain $X.tidy.WriteTags {seed} 100000 $PWD/target/tags.jsonl"       # take a new seed
scripts/wikitext-truth.sh tidy target/tags.jsonl target/tidied.jsonl
sbt "wikitextExpand/Test/runMain $X.tidy.CompareTidy $PWD/target/tidied.jsonl $PWD/target/differences.txt"      # expects 0 differ
sbt "wikitextExpand/Test/runMain $X.filter.WriteFiltered {seed} 100000 $PWD/target/texts.jsonl"       # take a new seed
scripts/wikitext-truth.sh filter target/texts.jsonl target/filtered.jsonl
sbt "wikitextExpand/Test/runMain $X.filter.CompareFiltered $PWD/target/filtered.jsonl $PWD/target/differences.txt"     # expects 0 differ
sbt "wikitextHtml/Test/runMain $H.WritePasses {seed} 100000 $PWD/target/steps.jsonl"         # take a new seed
scripts/wikitext-truth.sh passes target/steps.jsonl target/passed.jsonl
sbt "wikitextHtml/Test/runMain $H.ComparePasses $PWD/target/passed.jsonl $PWD/target/differences.txt"         # expects 0 differ
sbt "wikitextHtml/Test/runMain $H.WritePages {seed} 50000 $PWD/target/pages.jsonl"           # take a new seed
scripts/wikitext-truth.sh html target/pages.jsonl target/rendered.jsonl
sbt "wikitextHtml/Test/runMain $H.ComparePages $PWD/target/rendered.jsonl $PWD/target/differences.txt"        # about 1 in 5,000 differs, by the headings of DECISIONS.md; `footnotes`, `pictures` or `galleries` after WritePages' file gives pages of those
```

What a skin adds to a page, the contents box and the links for editing, and the sections are compared by `PageViewSpec` with `html/boxes.jsonl`, which the
script's mode `boxes` writes in the same way (`"wrapper"` beside a page is the class of the `<div>` around it), and on random pages by `CompareViews`:

```bash
scripts/wikitext-truth.sh boxes wikitext/html/src/test/resources/html/boxes.jsonl wikitext/html/src/test/resources/html/boxes.jsonl
scripts/wikitext-truth.sh boxes target/pages.jsonl target/boxes.jsonl
sbt "wikitextHtml/Test/runMain $H.CompareViews $PWD/target/boxes.jsonl $PWD/target/differences.txt"           # about 1 in 1,000 differs, by DECISIONS.md
```

The table of the digits of footnotes (`cite/numbers.tsv`) is MediaWiki's too:

```bash
scripts/wikitext-truth.sh save-numbers wikitext/html/src/main/resources/ua/org/wikimedia/mediawiki4s/wikitext/html/cite/numbers.tsv
```

`mediawiki4s-wikitext-api` is compared with the answers of MediaWiki's own API to the requests of `wikitext/api/src/test/resources/api/answers.jsonl`, whole. Its
decisions and gaps are in [wikitext/api/DECISIONS.md](wikitext/api/DECISIONS.md). A new case is a line `{"id","query"}` at the end of that file, its id beginning with
`parse-` or `expand-`; the pages of the wiki that is asked are in the file's line `{"saved"…}`. A part of an answer that differs for good has a line with its
reason in `api/differs.tsv`, and a line that is not needed fails:

```bash
A=wikitext/api/src/test/resources/api/answers.jsonl; scripts/wikitext-truth.sh api $A $A
```

What a page takes from Wikidata (`{{#property:}}`, `{{#statements:}}` and `mw.wikibase` of modules) is asked of the same
wiki with Wikibase and the libraries that it needs, which `scripts/wikibase-source.sh` puts together once and keeps in the
cache: the extension at the commit of `scripts/extension-source.sh`, its libraries by
`docker/wikitext/wikibase/composer.lock`, Composer's own lock file for that commit without the people whom it names. The
first line of the input has the items and the properties, each as `wbgetentities` gives it with `formatversion=2`; an
answer has the HTML and `usage`, what the page took from which item. The items are written back, so a file of answers can
be asked about again:

```bash
scripts/wikitext-truth.sh wikidata docker/wikitext/wikidata-cases.jsonl target/taken.jsonl
```

`docker/wikitext/wikidata-cases.jsonl` holds made-up items. Items of Wikidata may name people, so they are never copied
into the repository. Saving takes a tenth of a second for each small item and up to a third for real ones, so many pages
are asked about in one run. To take another commit of Wikibase, change its lines in `scripts/extension-source.sh`, then run
`scripts/wikibase-source.sh lock`, which writes the lock file anew without names of people, and the cases above.

`LinkRulesSpec` (in `core`) holds the rules of links of MediaWiki's own languages against its answers, which only
`scripts/wikitext-truth.sh save-link-rules api/core/src/test/resources/siteinfo/link-rules.jsonl` writes.

A new case goes at the end of `tidy/tidy.jsonl` or `filter/filter.jsonl` (both of `wikitextExpand`), `html/passes.jsonl`, `html/pages.jsonl`, `html/references.jsonl` (footnotes), `html/special-pages.jsonl` (links to special pages), `html/indicators.jsonl` (what stands beside the title), `html/files.jsonl` (pictures and galleries) or `html/module-files.jsonl` (modules that place pictures by their sizes) in the test resources, as
`{"id","html"}`, `{"id","text"}`, `{"id","pass","text"}` or `{"id","title","text","pages"}`, with `"wikimedia":true` for footnotes with the settings of Wikimedia's wikis and `"files"` for the wiki's files (`width`, `height`, `mime`, `repository`, and for modules `size` and `length`); give
the file to the script as its input and its output, and it writes MediaWiki's answer for every case.

`ParserTestsSpec` runs MediaWiki's own tests of its parser and of its extensions Cite and Kartographer, those that show a page of an English wiki, downloaded once at the commits of 1.47 and
kept as the suites below are. A test that does not pass has a line with its reason in `wikitext/html/src/test/resources/suites/parser-tests.tsv`, and a line
that is not needed fails. `sbt "wikitextHtml/Test/runMain ua.org.wikimedia.mediawiki4s.wikitext.html.suites.CompareParserTests {file}"` writes the differences to a file.

The tests of two other parsers, mwparserfromhell and Sweble, are run too (`TokenSuiteSpec`, `SwebleSuiteSpec`). Their
files hold whole pages that name accounts, so they are never copied into the repository: `SuiteFiles` downloads each
suite once from GitHub, at a pinned commit, into `$XDG_CACHE_HOME/mediawiki4s/suites/{name}-{commit}/` (else
`~/.cache/…`) and checks at every run that the files are the pinned ones; files that were changed are downloaded
again. A case that does not pass whole has a line in `wikitext/core/src/test/resources/suites/{suite}.tsv`: its kind
(`exception`, or `stage 2` or `stage 3` for what the parser reads from then on), in how many pieces it differs, why,
and what MediaWiki gives. A case that needs a line and has none fails, and so does a line that is not needed.

To renew a pin:

1. Put the new `commit` in the suite's entry of `SuiteFiles` and run its spec. It fails and tells the `hash` of the
   files that it got. Look at what changed between the two commits, then put that hash in `sha256`.
2. Run the spec again, and correct the numbers of cases that it states and the lines of the table. A new `exception`
   needs MediaWiki's answer (`scripts/wikitext-truth.sh`). In Sweble's table a real page's case is named by a number
   (`page-1`), in the order of the files, so a page added there moves the numbers after it.
3. Remove the old folder from the cache; nothing else does.

## Benchmarks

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
