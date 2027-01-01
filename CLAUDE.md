# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

**mediawiki4s** is a Scala 3 (3.9.0, the long-term-support line) set of libraries for MediaWiki wikis (the client for the Action API, using sttp4 for HTTP and upickle for JSON; dumps and replicas; wikitext parsed and rendered without a wiki; tables), with bots and apps built on them.

## Privacy rules

- **No personal data or local paths in the repository:** files, commit messages and identities carry no names of people, account names, personal email addresses, home folders or local paths of a checkout or worktree. Write repository-relative paths and `{placeholder}` names. This covers docs, plans and specs too. The one exception is the copyright and licence notices in files of others that are included unchanged (Scribunto's Lua files in `wikitext-lua`, the two of Wikibase in `wikitext-wikidata` and the licence of mhchemParser in `wikitext-math`, whose authors' names and addresses the owner approved): their licences require them, so they stay as they are.
- **Neutral test data:** fixtures and examples use made-up accounts (`ExampleUser`, `ExampleBot`, `example.org`) with synthetic ids and dates; a response recorded from a live wiki gets its account names and ids replaced.
- **No contact in code:** the HTTP User-Agent names only the project page (`UserAgent.Default`); an operator's contact comes from `MEDIAWIKI4S_USER_AGENT`. There are three exceptions, which name the project page as the contact unless `MEDIAWIKI4S_USER_AGENT` is set: the project's own snapshot crawler, whose operator is the project (`codegen.Main.ProjectAgent`), the popular bot's desktop app, whose user has no place to set one (`agent` in `apps/popular-desktop/src-tauri/src/bot.rs`), and the popular, topics and metrics bots, which people run for themselves (`BotConfig.userAgent`; one set without a contact is refused, and the oversight bot, whose operator the wikis must be able to reach, has no default); a person's contact still never goes in a file. Credentials come from the environment (`MEDIAWIKI4S_BOT_USER` with `MEDIAWIKI4S_BOT_PASSWORD`, `MEDIAWIKI4S_OAUTH2_TOKEN`, or `MEDIAWIKI4S_ACCOUNT_USER` with `MEDIAWIKI4S_ACCOUNT_PASSWORD`; `Credentials.fromEnv`), never from code, config or tests. No test contains credentials for a real wiki and no test writes to one; the container's passwords are generated when it starts and are never written to the repository.
- **Release secrets and operator contacts:** release secrets exist only as secrets of the GitHub environment `release` (only `private-strings.yml` and `release.yml` read a secret); the POM's `developers` entry names the organisation's account only, with an empty address; a snapshot recorded from a live wiki stores no names people define there (the set's `enumsAsString`); a crawl of a Wikimedia wiki names the project page as its contact (`codegen.Main.ProjectAgent`), and a person who wants their own contact on a crawl sets `MEDIAWIKI4S_USER_AGENT` on the command, never in a file.
- **Enforced:** the hooks (`git config core.hooksPath .githooks`) and CI's `private-strings` job run `scripts/check-private-strings.py` against a list kept outside the repository. A hit is fixed, never bypassed (no `--no-verify`), and its matched text is never printed or quoted. The list doesn't cover every name, so review for others too ([CONTRIBUTING.md](CONTRIBUTING.md#private-strings)).

## Pull requests

- **Merge only on explicit approval:** an agent opens a pull request, pushes fixes to it and reports when its checks are green, but never merges it (no `gh pr merge`, no auto-merge, no merge through the web interface or the API) until the owner explicitly approves merging that pull request in the conversation. An approval covers that one pull request only; a finished plan, a clean review or green CI is not an approval. `main` takes changes only through pull requests: never push to it.
- **Review threads before merge:** every review thread, CodeRabbit's or a person's, gets a reply on the thread and is then resolved: the fixing commit for a point fixed in the pull request, where a point not fixed is recorded (a known gap, an issue) as a follow-up, or the reason it does not apply. If CodeRabbit posted nothing (its rate limit), the pull request does not wait for it. The `main` ruleset requires conversation resolution, so an unresolved thread blocks the merge; a point left in an open thread would be lost at the squash.
- **Squash merges; generated code in a pull request of its own:** a pull request lands with "Squash and merge", the only method the `main` ruleset allows, as one commit on `main`. A change that touches the generated set goes in two pull requests: first the generator's inputs (a snapshot, a name file or the generator itself) with the regenerated files and the hand-kept tables that follow them (a set's `WriteActions`), which CI's `generated` job requires together; then, once that has landed, the hand-written code that uses them (bindings, bots, their specs, `docs/coverage.md`). A pull request stacked on the first takes it with `git merge origin/main` after the squash. The owner made exceptions: for the two pull requests of the opaque-ids design's step 2 (namespaces, then ids, in the generated setters), for the remaining-ids pull request of its continuation (`docs/superpowers/specs/2026-12-24-remaining-ids-design.md`), for the second pull request of its users step (`docs/superpowers/specs/2026-12-24-user-names-design.md`) and for the second pull request of its titles step (`docs/superpowers/specs/2026-12-24-titles-design.md`): each holds the generator, the regenerated files and the hand-written call sites the new types force to change, since with no `Int`, `Long` or `String` overload the build would not compile between two halves; the step-2 pull requests' hand-written part is only those mechanical edits, and the remaining-ids pull request also holds, as its approved design lays out, the response side of the same ids (the bindings' `rcid`, block and AbuseFilter log ids, the Wikimedia pack's `FilterRef` and the oversight bot's ids); the users step's second pull request also holds the docs resource's `userTypes`, `apidocs`' reading of them and `Snippet`'s writing of a user value, without which the regenerated examples would not compile, while its first pull request (the types, the answers, the hand-written entry points and the bot) changes nothing generated; the titles step's second pull request, likewise, holds the docs resource's `titleForm`, `apidocs`' reading of it, `Snippet`'s writing of a title value and `wiki.query.titles`, and beside them, as its approved design lays out, the dump tables' title columns with a run's own site info (`DumpRun.titleCodec`) and `PageIndex`'s titles. The pull request of the `api/` group (`docs/superpowers/specs/2026-12-30-api-group-design.md`) is another exception: it moves generated and hand-written files together and changes nothing but paths. So are the tagged sums' 3 and 4 ([codegen/CLAUDE.md](codegen/CLAUDE.md#rules)). The generated folders are marked `linguist-generated` in `.gitattributes`, so a review collapses their diffs; the snapshots are not, because their diff is read for names (codegen/CONTRIBUTING.md, "Extension packs").

## Experiments and measurements

- **Persistent storage from the start:** throwaway code, test databases' scripts, downloads, logs and results of an experiment are written and run in a folder of their own under `$XDG_CACHE_HOME/mediawiki4s/perf/{date}-{what}/` (else `~/.cache/mediawiki4s/perf/…`), with a README and a script that runs it again. They are never kept only in a session's scratchpad or another temporary folder, which a restart empties; those are for files used within one step.
- **What was found goes in the repository:** the findings, with the versions and the conditions they were measured under, go in a note under `docs/research/` or in the design that uses them.

## Commands

```bash
sbt compile          # Compile all modules
sbt test             # Run all tests (offline but for the popular bot's six pinned fonts and the test files of MediaWiki's and two other wikitext parsers and of Lua, each fetched once into a cache; live-API tests are skipped)
sbt "core/testOnly ua.org.wikimedia.mediawiki4s.modules.ParamInfoSpec"  # Run a single test class
sbt clean            # Clean build artifacts
MEDIAWIKI4S_INTEGRATION=1 sbt test   # Also run the live-API tests (tagged Integration)
```

The metrics bot's page and the monument lists editor are npm projects (Node 26, only for them and for `botsMetricsCli`'s `assembly` and `run`); CI's `web` job runs their checks and tests. The commands are in [bots/metrics/ui/CLAUDE.md](bots/metrics/ui/CLAUDE.md) and [apps/monument-lists/CLAUDE.md](apps/monument-lists/CLAUDE.md).

- Tests are `scalatest`, FlatSpec style; JUnit in Java for what a user of `wikitext/java` sees.
- A spec that must see only the public API lives in package `ua.org.wikimedia.caller` (as `HandDrivenUploadSpec`), outside the library's packages.
- Concurrency tests hold replies and use observable gates, never sleeps, and pass on a one-thread pool.
- Live tests are tagged `Integration` and run only with `MEDIAWIKI4S_INTEGRATION=1` (the `*IntegrationSpec` classes; `ListModulesIntegrationSpec` reads `allusers`, `users`, `links`, `allpages`, `backlinks`, `userinfo`, `logevents`, `recentchanges` and `search`). Specs that need a wiki session or a write are scripted or tagged `Container` (`MEDIAWIKI4S_CONTAINER=1`).
- Specs tagged `Container` run with `MEDIAWIKI4S_CONTAINER=1` against the containers of [docker/README.md](docker/README.md), whose passwords are never printed or saved; those tagged `Replica` are run by a person only ([database/CLAUDE.md](database/CLAUDE.md)).
- `DocSnippetsSpec` (in `examples`) checks that the sections of `README.md` are in order, that its quick start has at most 20 lines, that every Scala block of it, of the published modules' `README.md` files and of `docs/migration-from-legacy.md` is compiled example code, and that these documents name no secret and no contact but `example.org`. CI's `smoke` job builds `smoke/` against the published artifacts on the build's Scala and on the newest 3.x; its `compat` job runs `sbt compatCheck`. `DocumentsSpec` checks every link of the living documents, the sizes of the `CLAUDE.md` files and the map below.
- JVM only (class files for Java 21); Scala.js and Scala Native are not attempted.

Code formatting uses Scalafmt 3.11.5 (max column 100, `scala3` dialect):
```bash
sbt scalafmtAll scalafmtSbt            # Format all sources and the build files
sbt scalafmtCheckAll scalafmtSbtCheck  # Check formatting (must pass; CI's build job runs it)
```

```bash
sbt compatCheck   # MiMa and TASTy-MiMa of the thirty-two published artifacts against CompatBaseline (empty until the first release; -Dmediawiki4s.compat.baseline={version} probes one); CI's compat job runs it
```
The policy (scheme, what "typed" promises, what a snapshot refresh may change) is in [docs/compatibility.md](docs/compatibility.md).

The build runs on sbt 1.13.1. Versions come from git tags (sbt-dynver, through sbt-ci-release): `v0.1.0` gives `0.1.0`, an untagged commit `0.0.0+{n}-{sha}-SNAPSHOT`; the POM settings (GPL-3.0-or-later, `ua.org.wikimedia`) are in `build.sbt`, and nothing is published by a task.

`smoke/` is a consumer of the locally published artifacts, its own sbt build and not a project of the root build: `sbt 'set ThisBuild / version := "0.0.0-SMOKE"' publishLocal`, then `cd smoke && sbt -Dsmoke.scala={Scala version} -Dsmoke.version=0.0.0-SMOKE run` (CI's `smoke` job runs it on the build's Scala and on the newest 3.x); remove `~/.ivy2/local/ua.org.wikimedia` afterwards.

Releases run from a `v{version}` tag through the protected `release` environment ([docs/releasing.md](docs/releasing.md)); nothing is published by a task.

## Code style

Hand-written code follows the rules of [CONTRIBUTING.md](CONTRIBUTING.md#code-style): a for-comprehension instead of nested `flatMap` (over an abstract `F`, with `sttp.monad.syntax.*`), no tuple accessors (`_1`, `_2`), named constants instead of magic literals (namespaces from `title.Namespace`, the multi-value limit from `session.UserInfo.multiValueLimit`), MediaWiki helpers in `model` or `core` and bot helpers in `botsCommon`, typed results with printing and exit codes only at the front end, and bindings instead of raw calls: the raw tier (`wiki.request`, `wiki.pager` of an `ApiRequest`, a hand-built `ApiRequest`, `ApiCall`, `PagedCall` or `ListModule`, `param(…)`, reading `response.body`) is for the library's users, to reach what is not typed yet; a bot of this repository that needs more extends the binding in `core` or a pack and uses it. Tools whose job is the raw API (an API explorer that shows everything a wiki exposes, such as `mwx`, and the snapshot crawler) are the exception; a raw call a bot cannot avoid yet is marked `// scalafix:ok DisableSyntax.rawRequest` with the binding it waits for and listed in the bot's known gaps.

The whole build is checked further: `sbt "scalafixAll --check"` runs the rules of `.scalafix.conf` on every project's main code, the generated code included (no tuple accessors, nested `flatMap`, magic numbers or fully qualified names, with the three local rules in `scalafix-rules/`; the bots' `bots/.scalafix.conf` adds no raw requests and no effect polymorphism; `examples`' main code, the documents' code, is left out) and the lighter `.scalafix-test.conf` (`DisableSyntax`, `NestedFlatMap` and `NoQualifiedName`) on every project's tests, and the compiler options (`styleChecks` in `build.sbt`; the bots' main code adds `-Wtostring-interpolated`, `botsChecks`) make warnings fatal; CI's build job runs both.

## Where things are

Before you plan or change something in a folder, read its `CLAUDE.md`, and that of the folder of each module you use: a search does not load them.

A new sentence goes in the lowest folder that holds all it is about: how to use a module in its `README.md`, what the code does not say by itself in its `CLAUDE.md`, a decision or a known gap in its `DECISIONS.md`. This file has only what holds everywhere, and `DocumentsSpec` holds its size: never raise a limit.

| Folder | What it is | Read |
|---|---|---|
| `model` | ids, titles, users, records and the port for items, on no library | [CLAUDE.md](model/CLAUDE.md) |
| `api` | the client for the Action API: the modules below and `testkit` | [CLAUDE.md](api/CLAUDE.md) |
| `api/core` | `Wiki`, the pipeline, the session, the query engine, the bindings, the writes; how to add an API action | [CLAUDE.md](api/core/CLAUDE.md) |
| `api/ext-wikibase` | the bindings of Wikibase's modules | [CLAUDE.md](api/ext-wikibase/CLAUDE.md) |
| `api/ext-wikimedia` | the bindings of the extensions on Wikimedia's wikis | [CLAUDE.md](api/ext-wikimedia/CLAUDE.md) |
| `api/ext-wikisource` | the bindings of ProofreadPage's modules | [CLAUDE.md](api/ext-wikisource/CLAUDE.md) |
| `api/apidocs` | the API's help, requests written as code, checks of a request | [CLAUDE.md](api/apidocs/CLAUDE.md) |
| `api/cli` | the command line `mwx` and the layer it is built on | [CLAUDE.md](api/cli/CLAUDE.md) |
| `api/cache` | a wiki's answers kept in a folder | [CLAUDE.md](api/cache/CLAUDE.md) |
| `api/integrations` | cats-effect, ZIO, pekko and ox | [CLAUDE.md](api/integrations/CLAUDE.md) |
| `codegen` | the generator of the request classes and of the dump tables, the snapshots in `snapshots/`, the version scan | [CLAUDE.md](codegen/CLAUDE.md) |
| `tables` | rows as typed columns in any format | [CLAUDE.md](tables/CLAUDE.md) |
| `database` | the wiki replicas and a tool's own database | [CLAUDE.md](database/CLAUDE.md) |
| `dumps` | Wikimedia's dumps: where they are read from, the SQL tables | [CLAUDE.md](dumps/CLAUDE.md) |
| `dumps/categories` | the category graph | [CLAUDE.md](dumps/categories/CLAUDE.md) |
| `dumps/history` | the edit history files | [CLAUDE.md](dumps/history/CLAUDE.md) |
| `dumps/pages` | the texts of pages | [CLAUDE.md](dumps/pages/CLAUDE.md) |
| `dumps/wikidata` | Wikidata's items | [CLAUDE.md](dumps/wikidata/CLAUDE.md) |
| `dumps/pageviews` | page views, from the dumps and from the API | [CLAUDE.md](dumps/pageviews/CLAUDE.md) |
| `wikitext` | wikitext read and rendered without a wiki | [CLAUDE.md](wikitext/CLAUDE.md) |
| `wikitext/core` | the parser and its edits | [CLAUDE.md](wikitext/core/CLAUDE.md) |
| `wikitext/java` | the parser for Java and Kotlin | [CLAUDE.md](wikitext/java/CLAUDE.md) |
| `wikitext/expand` | templates and parser functions | [CLAUDE.md](wikitext/expand/CLAUDE.md) |
| `wikitext/lua` | Lua modules | [CLAUDE.md](wikitext/lua/CLAUDE.md) |
| `wikitext/language-names` | what languages are called in each language | [CLAUDE.md](wikitext/language-names/CLAUDE.md) |
| `wikitext/wikidata` | what modules take from Wikidata | [CLAUDE.md](wikitext/wikidata/CLAUDE.md) |
| `wikitext/math` | formulas in TeX as MathML | [CLAUDE.md](wikitext/math/CLAUDE.md) |
| `wikitext/html` | the HTML of a page | [CLAUDE.md](wikitext/html/CLAUDE.md) |
| `wikitext/api` | `action=parse` answered without a wiki | [CLAUDE.md](wikitext/api/CLAUDE.md) |
| `wikitext/server` | the same behind HTTP | [CLAUDE.md](wikitext/server/CLAUDE.md) |
| `wikitext/tools` | what we support of what the wikis use | [CLAUDE.md](wikitext/tools/CLAUDE.md) |
| `bots` | the bots, unpublished: what they share and the server of their pages | [CLAUDE.md](bots/CLAUDE.md) |
| `bots/oversight` | the oversight bot | [CLAUDE.md](bots/oversight/CLAUDE.md) |
| `bots/popular` | the popular bot | [CLAUDE.md](bots/popular/CLAUDE.md) |
| `bots/topics` | the topics tool | [CLAUDE.md](bots/topics/CLAUDE.md) |
| `bots/metrics` | the metrics bot | [CLAUDE.md](bots/metrics/CLAUDE.md) |
| `bots/metrics/ui` | the server of its page, and how the page is made | [CLAUDE.md](bots/metrics/ui/CLAUDE.md) |
| `bots/metrics/web` | its page, an npm project | [CLAUDE.md](bots/metrics/web/CLAUDE.md) |
| `apps/popular-desktop` | the popular bot's desktop app | [CLAUDE.md](apps/popular-desktop/CLAUDE.md) |
| `apps/monument-lists` | the editor of the monument lists | [CLAUDE.md](apps/monument-lists/CLAUDE.md) |
| `benchmarks` | JMH benchmarks, unpublished | [CONTRIBUTING.md](CONTRIBUTING.md#benchmarks) |
| `examples` | unpublished; the compiled code of the READMEs and the migration guide (nothing runs), whose blocks `DocSnippetsSpec` checks; it depends on the published projects and nothing depends on it | |
| `smoke` | a consumer of the published artifacts, under "Commands" | |
| `docker` | the containers of the tests | [README.md](docker/README.md) |
| `snapshots` | what is recorded from the wikis, for `codegen` and `database`; never edited by hand | [CLAUDE.md](codegen/CLAUDE.md), "Commands" |
| `parser-features` | what our wikitext modules support, compared | [README.md](parser-features/README.md) |
| `docs` | guides, designs, plans and research notes | |

## Looking Up Library Sources

**Before searching the web for any library API** (sttp, upickle, scalatest etc.), check `target/dep-sources/` first — it contains extracted `.scala`/`.java` source files for all dependencies.

```bash
# One-time setup (re-run after adding new dependencies):
sbt extractDepSources

# Then search directly — much faster than web search:
# grep -r "trait SyncBackend" target/dep-sources/
# grep -r "trait Reader" target/dep-sources/
```

Layout: `target/dep-sources/<org>/<artifact-name>-<version>/`, where the artifact name carries the `_3` Scala suffix — e.g.:
- `target/dep-sources/com.softwaremill.sttp.client4/core_3-4.0.22`
- `target/dep-sources/org.scalatest/scalatest_3-3.2.20`
- `target/dep-sources/com.lihaoyi/upickle_3-{version}` (list the folder for the exact version)

If `target/dep-sources/` is empty or missing, run `sbt extractDepSources` once.
