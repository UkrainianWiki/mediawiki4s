# Breadth and Publication (Project 5) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Type the remaining commonly used core modules, add the Wikibase and Wikimedia extension packs and the interactive login, and publish the library with compatibility gates, documentation and a coverage report of modules reachable and modules typed.

**Architecture:** Every new binding is a hand-written response side on a `{Module}Params` class that Project 4 generates; nothing is added to `Wiki`. The two packs are sbt projects that depend on `core` and are generated from their own snapshot sets (`snapshots/wikibase`, `snapshots/wikimedia`) by the unchanged generator. `clientlogin` is a pure state machine (`ClientLogin.move`) driven by `SessionCore`. Publication is sbt-ci-release from a tag, behind MiMa, TASTy-MiMa and a consumer project compiled against locally published artifacts.

**Tech Stack:** Scala 3 (the version `build.sbt` has), sbt 1.13.1, sbt-scalafmt 2.5.6 with scalafmt 3.11.5, sbt-ci-release 1.12.1 (brings sbt-dynver and sbt-pgp), sbt-mima-plugin 1.2.1, sbt-tasty-mima 1.4.0 running tasty-mima 1.4.1 with tasty-query 1.10.0, sttp client4 4.0.22, upickle/ujson 4.4.1, scalatest 3.2.20, GitHub Actions, Docker (the Project 3 container).

**Spec:** `docs/superpowers/specs/2026-11-30-api-client-architecture-design.md` ("Cross-project contract" is binding; "Project 5: breadth and publication" is the scope; decisions 8, 10 and 11 are settled).

## Global Constraints

- Names and signatures of the spec's "Cross-project contract" are used verbatim. This plan only adds members; each addition is listed under "Decisions this plan adds to the spec".
- `core` keeps depending only on sttp client4 and upickle. `ext-wikibase` and `ext-wikimedia` depend only on `core`. `codegen`, `examples` and `smoke` are never published and nothing published depends on them.
- A response type never uses `Option` to mean "this prop was not requested". A module with selectable props takes a `Fields` selection, as `Revisions`, `ImageInfo` and `Info` do: one `Fields` value per prop value, a `default` selection, rows read by field name, and a field that was not selected does not compile. Inside a selection a field is a plain value when the server always sends it for that prop, a `Boolean` for a flag, and `Option` only when the server can omit it for a selected prop. Where this plan lists a case class with one `Option` per prop, read it as such a selection; a plain case class that other sources can produce comes from a pure `toRecord` over a `recordFields` selection. (Decided during Project 4: optional fields that force unwrapping at every call site are the main complaint about an existing typed client.)
- Published coordinates: organisation `ua.org.wikimedia`; artifacts `mediawiki4s-core`, `mediawiki4s-testkit`, `mediawiki4s-cats`, `mediawiki4s-zio`, `mediawiki4s-pekko`, `mediawiki4s-ext-wikibase`, `mediawiki4s-ext-wikimedia` (each with the `_3` suffix); one version for all of them, taken from the tag `v{version}`; `versionScheme` is `early-semver`; the first release is `0.1.0`.
- JVM only, class files for Java 17. Scala.js and Scala Native are not attempted.
- Minimum MediaWiki 1.43 for `core`. The packs describe the wiki they were recorded from: `www.wikidata.org` (`wikibase`) and `commons.wikimedia.org` (`wikimedia`).
- Generated code and `docs/coverage.md` are produced only by `sbt generateModules` and `sbt coverageReport`, are checked in, and are never edited by hand; CI regenerates both and fails on a difference. Recorded snapshots and generated output are committed in their own commits, apart from hand-written changes.
- A snapshot stores no value that people define on a wiki (tag names, wiki ids, language codes, global group names, badge items): the set's `enumsAsString` list turns those parameters into plain strings before anything is written (Task 8).
- A Wikimedia wiki is crawled only by hand, by a maintainer, with an operator contact in `MEDIAWIKI4S_USER_AGENT`: two GET requests per set, one set at a time, at least 60 s between two crawls, no retry loop. No workflow crawls a Wikimedia wiki.
- No test writes to or logs in to a real wiki. Writes and logins are scripted (`TestSession`) or tagged `Container` (`MEDIAWIKI4S_CONTAINER=1`); `Integration` specs only read.
- Credentials come only from the environment or the caller, never from code, configuration, fixtures or tests. Release secrets exist only as secrets of the GitHub environment `release`.
- No file, commit message, POM or workflow carries a name of a person, a personal address, a home folder or a local path. This plan writes `{project-url}` for the project page URL inside `UserAgent.Default` (`MAIN/WikiConfig.scala`) and `{org-account}` for the account segment of that URL; a file that needs them copies them from there. The POM's `developers` entry names `{org-account}` only, with an empty address.
- Third-party actions are pinned by full commit SHA with the tag in a trailing comment. Only `private-strings.yml` and `release.yml` read a secret.
- `sbt test` passes offline and `sbt scalafmtCheckAll` passes after every task. Hooks are enabled (`git config core.hooksPath .githooks`); `--no-verify` is never used; a private-strings hit is fixed, never quoted. Stage by path, never the whole tree.
- A step marked **Owner action** is performed by the repository owner. The implementer prepares what it needs, asks, and waits; the implementer never registers a namespace, creates a key, adds a secret, pushes a tag, posts on a wiki or renames the repository.
- Out of scope: the REST API, a response cache, OAuth 1.0a, a Wikibase datamodel and typed Wikibase edits, wikitext parsing, a bot framework, `{{bots}}` exclusion compliance (the README names it as the caller's responsibility).

## Carried from Project 4

Items Project 4 left open, to be placed in the task that touches the code concerned:

- Keep `singlepageonly` in the snapshot and in `ParamMeta`: the snapshot drops `info`, which carries it, so `Revisions`' list of enumeration-only parameters is kept by hand.
- Pin `ParamMeta.open` in both directions: no test fails when an enumeration that `open-enums.tsv` opens is generated closed, or the reverse.
- Split a set's registry and examples into chunks: each is one initialiser today, which a set of a few thousand modules would not compile.
- A Java facade names the package `modules.generated`: the generated classes live there, and the bindings' `export` does not reach Java.
- Make `max` for limits and the generator prefix `g` facts of the generator's language-neutral model; the Scala emitter writes both as literals.
- Generation runs on the JDK major that CI uses (Temurin 21), because the generator escapes characters by the JDK's Unicode tables; a change of that major regenerates in its own commit.
- State `Response tier: selected` in the scaladoc of `AllUsers`, `Categories`, `LangLinks`, `UserContribs` and `Users` before the coverage report counts typed modules (Task 12).
- Before a set from a third party is read: `Snapshot.read` checks each module file's `path` against its file name, and the manifest's module list against the files present.
- `Snapshot.write` refuses two module paths that differ only in case, as `Output` does for class files.
- Before the first crawl of a wiki that is not the local container: the crawler bounds its loop (the number of `paraminfo` requests) and the size of a response it reads, and escapes the wiki's text in its messages.
- Decide `ApiModel.tokenTypeOf`'s fallback: when no parameter is named `token`, a module's token type is that of its first parameter that has one (`createaccount`'s `createtoken`), which `ModuleMeta.request` never sends as a token type; keep it as metadata and say so, or drop it.
- Before a `schedule` is enabled for `Snapshot refresh`: split it into a read-only job (container, crawl, generation, compile) and a job that only commits, pushes and opens the pull request, and pin the container image by digest.
- Inconsistencies between the bindings that Project 4 left: the limit `max` is still not sent for caller's params without a limit in `Categories.generator(params)`, `UserContribs.apply(params, fields)`, `CategoryMembers(params)` and `EmbeddedIn(params)`; `Users.apply` and `UserContribs.apply` take the params first, the other selection bindings the fields first; `Revisions`, `ImageInfo`, `Links`, `Templates`, `Images`, the generators and `AllUsers.active` use default arguments where `Info`, `Categories` and `LangLinks` use overloads.
- Left by the last review of Project 4's final fixes: pin `Pipeline.SessionActions` by a literal in a `core` spec (the scaladoc of `ApiModel.SessionActions` promises more than the mirror test checks); `Test / baseDirectory` of `codegen` set to the build root, so the forked tests' "no absolute path" check compares with the repository root; `LocaleSpec` removes its temporary directory; one message style for the width check of `ImageInfo`.

## Review Focus

1. **A pack module called on a wiki that lacks the extension.** Expect `ModuleUnavailable(path)`, never typed rows with empty data and never a bare `badvalue`. Tests in Task 7 (the query engine, `wiki.site.require`), Task 10 (`GlobalUserInfo`, `GlobalUsage`) and Task 11 (`WbGetEntities`).
2. **A `clientlogin` that answers `UI` twice, or for ever.** Expect the responder to be asked each time with the fields of that answer, and `LoginFailed("UI", …)` after 5 answers, never a loop and never an anonymous session. Tests in Task 6.
3. **A `delete` or `move` whose response is lost.** Expect the transport failure to surface unchanged and the write not to be sent again by any layer; the caller finds out with `wiki.pages.exists`. Test in Task 5.
4. **A snapshot refresh that removes an enum case a caller uses, between two published versions.** Expect the `compat` job to fail in the refresh pull request and name the member. Probe in Task 14, Step 5.
5. **A consumer on another Scala 3 minor.** Expect a consumer on the build's Scala version and on the newest Scala 3 release to compile and run against the published artifacts, and an older minor to fail with the compiler's TASTy message, which the README explains. Job and probe in Task 13.

## Decisions this plan adds to the spec

- **Per-action error types exist only for the four writes that take a token** (`MoveError`, `DeleteError`, `UndeleteError`, `ProtectError`), in the shape of `EditError`. Reads (`parse`, `expandtemplates`, `compare`, the lists) and `purge` fail with `ApiError`.
- **`LogEvent`, `ParseResult`, `ExpandResult`, `CompareResult`, `MoveResult.Moved` and the Wikibase models carry `raw`**, because their payload depends on the log type, the requested props, the pages moved along or the entity type. No other new model holds `ujson`.
- **`globaluserinfo` lives in the Wikimedia pack** (CentralAuth is not part of MediaWiki core); `userinfo` is the core binding `modules.UserInfo` over `session.UserInfo`.
- **CirrusSearch needs no pack code.** Its seven modules are all internal; what it adds to `search` are values of `srsort`, which `SearchParams.sort` accepts as a string because Project 4 lists it as an open enum, and the parameters `srqiprofile` and `srqdprofile`, which stock MediaWiki 1.43 lacks, so they are sent with `param(wireName, value)`.
- **Packs:** directories `ext-wikibase` and `ext-wikimedia`; packages `ua.org.wikimedia.mediawiki4s.wikibase` and `ua.org.wikimedia.mediawiki4s.wikimedia` (generated code in their `generated` subpackage); registries `WikibaseRegistry` and `WikimediaRegistry`.
- **One `wikimedia` set, recorded from `commons.wikimedia.org` alone.** Commons has every module the pack types or generates (CentralAuth, GlobalUsage, PageImages, TextExtracts, GeoData, PageViewInfo); a merged snapshot would describe a wiki that does not exist, and two sets would generate the same classes twice.
- **A set selects modules by the `source` that `paraminfo` reports**, which is not always the extension that owns the module: on Wikidata the repository's modules (`wbgetentities`, `wbeditentity`, …) report `WikibaseClient`, and GlobalUsage reports `Global Usage`. This is why a capability check cannot use `siteinfo`.
- **Capability check by `paraminfo`.** `wiki.site.missingModules` and `wiki.site.require` ask the target wiki for the module paths (answers cached per `Wiki`). Without the check: an unknown action fails with `ModuleUnavailable` through the binding's `mapError`; the query engine fails with `ModuleUnavailable` when the wiki reports a requested prop or generator as unrecognised; a list run through `wiki.pager` keeps Project 4's behaviour (no items, warning surfaced).
- **`enumsAsString`**, an optional key of `set.json`, is the one change to `codegen`'s snapshot recorder. `Naming`, `Renderer`, `Generator` and `Output` are not changed.
- **Wikimedia sets are refreshed by hand.** A crawl is two requests (`siteinfo`, then `paraminfo` with `main+**`, which a Wikimedia wiki answers in one response). CI cannot do it: a compliant User-Agent carries an operator contact, which must not be in the repository, and runner addresses share one rate limit.
- **`clientlogin`:** `Credentials` gains `Account(user, password)`, read from `MEDIAWIKI4S_ACCOUNT_USER` with `MEDIAWIKI4S_ACCOUNT_PASSWORD` after the two existing sources; `Session` gains `clientLogin`; `login(Account)` is the same flow with a responder that aborts. A lost session is not repaired for `Account`, as for `OAuth2`. The request is built as a non-write POST, not with `ClientLoginParams.toRequest`, so that dry run and write pacing never touch a login.
- **Lockstep versions.** All artifacts share one version and must be used at one version; `private[mediawiki4s]` members are the interface between them and are outside the compatibility gates.
- **Compatibility baseline in one place:** `CompatBaseline` in `build.sbt`, `None` until the first release, overridable with `-Dmediawiki4s.compat.baseline={version}` for a probe.
- **TASTy-MiMa runs with overrides** (`tasty-mima` 1.4.1, `tasty-query` 1.10.0): sbt-tasty-mima 1.4.0 alone stops at "TASTy signature has wrong version" on Scala 3.8 and later.
- **Coverage is derived, not listed.** `sbt coverageReport` counts a module as typed when a hand-written binding file exports its generated class (`export generated.{Module}Params`) and states `Response tier: fixed` or `selected` in its scaladoc, both of which the binding shape requires; five selection bindings of Project 4 state no tier yet and gain it first (see "Carried from Project 4").
- **No documentation generator.** Every Scala block of `README.md` and of the migration guide is a run of lines of a compiled file of the unpublished `examples` project, checked by a test.
- **The first release is uploaded, not auto-published** (`CI_SONATYPE_RELEASE=sonaUpload`): the owner publishes or drops the deployment in the Central Portal.

## Decisions taken during execution

The plan was executed task by task (2026-12-13); the tasks below are kept as written, and where they
disagree with the code the code and `CLAUDE.md` win. Each decision changed behaviour, a signature or
the text of a task, in the order made. Two came from the repository owner:

- **From the owner: response types follow the rule of Project 4** (no `Option` for "not requested").
  `LogEvents`, `RecentChanges`, `Search`, `Parse`, `ExpandTemplates`, `Compare`, `GlobalUserInfo` and
  `WbGetEntities` take field selections; `AllPages`, `Backlinks`, `UserInfo`, `GlobalUsage` and
  `WbSearchEntities` have fixed rows; lookups are case types (`EntityLookup`). No model carries `raw`
  beside typed fields; `docs/compatibility.md` states the rule.
- **From the owner: the licence is Apache-2.0 and the organisation `ua.org.wikimedia`.**
- **Added tasks.** 2a (one binding style before the first release: the limit `max` in every form,
  the selection before the params, overloads instead of default arguments, a tier line in every
  binding, the style check by reflection shared with the packs), 2b (save and edit wait for the write
  slot before they read; `Upload.chunk` stays public), 8a (the generator's crawl caps, `Shown` and a
  third-party set checked when read, before any crawl of a live wiki) and 12a (the shared model as
  the eighth artifact, `mediawiki4s-model`). Tasks 3–6, 9, 10, 13 and 16 were split; 10a merged
  into 10.
- **`model.PageRef` is `model.PageEntry`**; `modules.UserInfo` has only `apply()`; the names that a
  binding shares with a model type (`SiteInfo`, `CategoryInfo`, `UserInfo`) stay, in different
  packages.
- **An incomplete diff fails** (`CompareError.IncompleteDiff`) instead of reading as no difference.
- **`clientlogin` fields carry `value` and `options`**; an account password logs in through the
  existing login path, and once the login succeeds the session keeps no account password.
- **An unknown generator is `ModuleUnavailable`**, from the `badgenerator` error (the brief's warning
  rule never fires against a real wiki).
- **The crawl caps fail the crawl loudly** and write nothing; no crawl deadline in code (the Wikimedia
  crawls run under an external timeout). The two Wikimedia sets were recorded by a task with the
  default User-Agent, one wiki at a time.
- **`globe` and `context` are open enumerations**; an image size of 0 reads as `None`.
- **Publication.** `model` is published and checked like the others (eight artifacts); the gates'
  probes ran in a throw-away worktree; Task 15, Step 5 (the first baseline) and Task 17, Step 6 (the
  live run with an operator contact) are the owner's, with the other owner actions listed in
  `docs/releasing.md`. `PGP_SECRET` is the base64 of the armored key.

## File structure

Roots: `MAIN` = `core/src/main/scala/ua/org/wikimedia/mediawiki4s`, `TEST` = `core/src/test/scala/ua/org/wikimedia/mediawiki4s`, `RES` = `core/src/test/resources`, `KIT` = `testkit/src/main/scala/ua/org/wikimedia/mediawiki4s/testkit`, `CG` = `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen`, `CGT` = `codegen/src/test/scala/ua/org/wikimedia/mediawiki4s/codegen`, `WB` = `ext-wikibase/src/main/scala/ua/org/wikimedia/mediawiki4s/wikibase`, `WBT` = `ext-wikibase/src/test/scala/ua/org/wikimedia/mediawiki4s/wikibase`, `WM` = `ext-wikimedia/src/main/scala/ua/org/wikimedia/mediawiki4s/wikimedia`, `WMT` = `ext-wikimedia/src/test/scala/ua/org/wikimedia/mediawiki4s/wikimedia`, `EX` = `examples/src/main/scala/ua/org/wikimedia/mediawiki4s/examples`.

| Path | Change | Responsibility |
|---|---|---|
| `MAIN/model/{PageRef,SearchHit,LogEvent,RecentChange}.scala` | create | results of the read lists |
| `MAIN/modules/{LogEvents,RecentChanges,AllPages,Backlinks,Search,UserInfo}.scala` | create | response sides of the read lists and of `userinfo` |
| `MAIN/model/{ParseResult,ExpandResult,CompareResult}.scala`, `MAIN/modules/{Parse,ExpandTemplates,Compare}.scala` | create | page-content actions |
| `MAIN/model/{MoveResult,DeleteResult,UndeleteResult,ProtectResult,PurgeResult}.scala`, `MAIN/modules/{Move,Delete,Undelete,Protect,Purge}.scala` | create | page-management writes and their error types |
| `MAIN/session/ClientLogin.scala` | create | statuses, challenge, answer, the pure machine, the two requests |
| `MAIN/session/{Credentials,Session,SessionCore}.scala` | modify | `Credentials.Account`, `Session.clientLogin`, the flow |
| `MAIN/modules/ModuleUnavailable.scala` | create | the typed failure and its two detectors |
| `MAIN/SiteOps.scala`, `MAIN/query/QueryRun.scala` | modify | `missingModules`, `require`; the unrecognised-module rule |
| `docker/mediawiki/setup.sh` | modify | grants `delete,protect`; the admin's name and password in the test environment |
| `TEST/ContainerWiki.scala` | modify | `account` |
| `RES/lists/*.json`, `RES/content/*.json` | create (recorded, sanitised) | fixtures of the reads |
| `RES/manage/*.json` | create | shapes of the writes, confirmed against the container |
| `TEST/modules/{ReadLists,PageContent,PageManagement,ModuleUnavailable}Spec.scala`, `TEST/PageManagementContainerSpec.scala`, `TEST/session/ClientLoginSpec.scala`, `TEST/ClientLoginContainerSpec.scala` | create | the tests named in the tasks |
| `TEST/modules/GeneratedSetBehaviours.scala` | create (from `GeneratedParamsSpec`) | the round-trip tests of a generated set, shared with the packs |
| `TEST/modules/{GeneratedParams,BindingsOracle,ListModulesIntegration}Spec.scala`, `TEST/SiteOpsSpec.scala`, `TEST/query/QueryRunSpec.scala`, `TEST/session/CredentialsSpec.scala` | modify | new cases |
| `CG/Snapshot.scala`, `CGT/{Snapshot,NameFiles}Spec.scala` | modify | `enumsAsString`; the open-enum list checked against every set |
| `CG/Coverage.scala`, `CGT/CoverageSpec.scala`, `CG/Main.scala` | create, create, modify | the coverage report and its `coverage` command |
| `codegen/src/main/resources/{module-names,open-enums}.tsv` | modify | names and open enums of the pack modules |
| `snapshots/{wikibase,wikimedia}/set.json` | create (hand-kept) | what each set is and where it is generated to |
| `snapshots/{wikibase,wikimedia}/manifest.json`, `modules/*.json` | create (recorded) | the two snapshots |
| `WB/generated/*.scala`, `WM/generated/*.scala`, `WBT/generated/WikibaseRegistryExamples.scala`, `WMT/generated/WikimediaRegistryExamples.scala` | create (generated) | request sides and registries of the packs |
| `WB/{WbGetEntities,WbSearchEntities}.scala`, `WB/model/{WikibaseEntity,WbSearchPage}.scala` | create | Wikibase response sides |
| `WM/{GlobalUserInfo,GlobalUsage,PageImages,Extracts}.scala`, `WM/model/{GlobalUser,GlobalUse,PageImage}.scala` | create | Wikimedia response sides |
| `WBT/*Spec.scala`, `WMT/*Spec.scala`, `ext-wikibase/src/test/resources/wikibase/*.json`, `ext-wikimedia/src/test/resources/wikimedia/*.json` | create | pack tests and fixtures |
| `docs/coverage.md` | create (generated) | modules reachable, with generated parameters, typed, per set |
| `build.sbt`, `project/plugins.sbt`, `project/build.properties` | modify | pack, `examples` projects; publish settings; three plugins; sbt 1.13.1; aliases `coverageReport`, `compatCheck` |
| `LICENSE` | create | Apache License 2.0 text |
| `smoke/build.sbt`, `smoke/project/build.properties`, `smoke/src/main/scala/smoke/Smoke.scala` | create | the consumer project, outside the root build |
| `.github/workflows/build.yml` | modify | job `generated` also checks the report; jobs `smoke` and `compat` |
| `.github/workflows/snapshot-refresh.yml` | modify | regenerates and commits `docs/coverage.md` |
| `.github/workflows/release.yml` | create | publishes from a tag |
| `EX/{QuickStart,Streaming,LoginAndEdit,Tiers,Migration}.scala`, `examples/src/test/scala/ua/org/wikimedia/mediawiki4s/examples/DocSnippetsSpec.scala` | create | every documented code block, compiled; the test that ties the documents to it |
| `README.md`, `docs/migration-from-legacy.md`, `docs/compatibility.md`, `docs/releasing.md`, `docs/mediawiki-client-code-entry.md` | create | user documentation, policy, release procedure, the catalogue entry for the owner to post |
| `CLAUDE.md`, `CONTRIBUTING.md` | modify | final state |

Conventions of the test steps: each test is given as its name, then its assertions. `fx(dir, name)` is `Fixtures.load`. Unless a task says otherwise, `backend = ScriptedBackend.sync(steps*)` and `wiki = Wiki(TestWiki.config, backend)`; `ok`, `err(code)` and `fx = TestSession.loggedIn(steps*)` are Project 3's (`fx.wiki`, `fx.sent`, `fx.time`). `check(request, names*)` and `modules(names*)` are the helpers of `BindingsOracleSpec`. `t` = `Instant.parse("2026-01-02T03:04:05Z")`.

Recording a read fixture (network once, with an operator agent in `MEDIAWIKI4S_USER_AGENT`):

```bash
rec() { curl -sS --get -A "${MEDIAWIKI4S_USER_AGENT:?set an operator User-Agent}" "https://$1/w/api.php" \
  --data-urlencode format=json --data-urlencode formatversion=2 "${@:2}" | python3 -m json.tool --indent 2; }
```

A recorded file is sanitised by hand before it is saved: every key and the structure stay; accounts become `ExampleUser` (id 1001) and `ExampleBot` (id 1002); page titles, comments, hosts, ids and dates become the values the task's assertions show; every value of a `continue` object becomes `"x"` except the key `continue`; the file is read once more for anything real.

---

### Task 1: Confirm the starting point

**Files:** none changed.

- [ ] **Step 1:** Run `sbt -Dsbt.color=false test scalafmtCheckAll`. Expected: every suite passes, no formatting error.
- [ ] **Step 2: Generated request sides.** Run:

```bash
M=core/src/main/scala/ua/org/wikimedia/mediawiki4s; G=$M/modules/generated
ls $G/{Parse,ExpandTemplates,Compare,Move,Delete,Undelete,Protect,Purge,LogEvents,RecentChanges,AllPages,Backlinks,Search,UserInfo,ClientLogin}Params.scala
grep -hE "^  def apply\(" $G/{Move,Undelete,Protect,Search,ExpandTemplates}Params.scala
grep -lE "def toGeneratorParams" $G/{RecentChanges,AllPages,Backlinks,Search,LogEvents}Params.scala
grep -cE "^searchprofiles" codegen/src/main/resources/open-enums.tsv
```

Expected: 15 paths; `def apply(to: String): MoveParams`, `def apply(title: String): UndeleteParams`, `def apply(protections: Seq[String]): ProtectParams`, `def apply(search: String): SearchParams`, `def apply(text: String): ExpandTemplatesParams`; four files with `toGeneratorParams` (not `LogEventsParams`); a count of 1 (the other `searchprofiles` lines are comments: stock 1.43 lacks their parameters). Where a generated signature differs (stock 1.43 marks another parameter required), the generated one wins: Tasks 3 to 5 build the same request through it, and their scripted parameter maps do not change.
- [ ] **Step 3: What Projects 1 to 3 left.** Run:

```bash
grep -n "abstract class ModuleError" $M/WikiError.scala; grep -n "def mapError" $M/api/ApiCall.scala
grep -nE "def (login|userInfo|token|logout)\b" $M/session/Session.scala
grep -nE "final case class State|def loginRequest|val loginTokenRequest" $M/session/SessionCore.scala
grep -n "val SessionActions" $M/api/Pipeline.scala; grep -n "val Default" $M/WikiConfig.scala
grep -nE "def (info|titleCodec)\b" $M/SiteOps.scala; grep -nE "def (generator|apply)\[A\]" $M/query/ListModule.scala
grep -n "ADMIN_PASSWORD" docker/mediawiki/setup.sh; grep -n "def credentials" core/src/test/scala/ua/org/wikimedia/mediawiki4s/ContainerWiki.scala
```

Expected: at least one line from every `grep`; four methods on `Session`; `ADMIN_PASSWORD` is generated in `setup.sh` and not yet exported.
- [ ] **Step 4: What Project 4 left.** Run:

```bash
grep -nE "final case class SetConfig|def write\(" codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/Snapshot.scala
grep -n "def unmatched" codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/NameFiles.scala
grep -nE "snapshotParamInfo|generateModules" build.sbt; ls snapshots/core/set.json snapshots/core/manifest.json
ls .github/workflows; grep -nE "^  (build|generated):" .github/workflows/build.yml
git grep -lE "^export generated\.[A-Za-z]+Params" -- $M/modules | wc -l; git grep -L "Response tier:" -- $M/modules/*.scala
```

Expected: the case class and `write`; `unmatched`; both aliases; both files; `build.yml`, `private-strings.yml`, `snapshot-refresh.yml`; both jobs; 18 binding files with an export; the last command prints the two files that are not bindings (`BindingSupport.scala`, `ModuleMeta.scala`) and the five selection bindings of Project 4 whose scaladoc states no tier yet (`AllUsers.scala`, `Categories.scala`, `LangLinks.scala`, `UserContribs.scala`, `Users.scala`; see "Carried from Project 4").
- [ ] **Step 5:** Run `ls README.md LICENSE 2>&1; cat project/build.properties; grep -n "ThisBuild / version" build.sbt`. Expected: both files missing; an sbt version below 1.11; the line `ThisBuild / version := "0.1.0-SNAPSHOT"`. If `README.md` or `LICENSE` exists, Tasks 13 and 16 modify it instead of creating it.
- [ ] **Step 6:** If any expectation fails, stop and report which: this plan does not rebuild what an earlier project should have left.

### Task 2: Rename (done before Project 0)

The owner chose the name `mediawiki4s` on 2026-11-30 and the rename was made then, before Project 0: the package is `ua.org.wikimedia.mediawiki4s`, the artifacts are `mediawiki4s-{module}`, the environment prefix is `MEDIAWIKI4S_`, the User-Agent product is `mediawiki4s/0.1`. This plan and the others were rewritten with the new name at the same time.

Not renamed, on purpose: `scripts/check-private-strings.py`, `.githooks/`, `.github/workflows/private-strings.yml` and what they read (`SCALAWIKI_PRIVATE_STRINGS_FILE`, `SCALAWIKI_PRIVATE_STRINGS`, the list file `scalawiki/private-strings` in the user's configuration folder with its `private-strings.samples`, the secret `PRIVATE_STRINGS`): the list lives outside the repository and is shared with another project.

**Owner action, still open:** rename the repository itself. The project page address in `UserAgent.Default`, in the publish settings of Task 13 and in the documentation of Task 16 follows it.

- [ ] **Step 1:** Run `git grep -in "scalawiki" -- . ':!docs/superpowers' ':!reports' ':!scripts/check-private-strings.py' ':!.githooks' | grep -viE "private[-_\\/]strings|scalawiki-new"`. Expected: no output. A hit is a file written with the old name after the rename; fix it in the commit that introduced it.

### Task 3: Read lists and `userinfo`

**Files:**
- Create: `MAIN/model/{PageRef,SearchHit,LogEvent,RecentChange}.scala`, `MAIN/modules/{LogEvents,RecentChanges,AllPages,Backlinks,Search,UserInfo}.scala`
- Create (recorded, sanitised): `RES/lists/{logevents,recentchanges,allpages,backlinks,search}.json`
- Test: `TEST/modules/ReadListsSpec.scala`; lines in `TEST/modules/BindingsOracleSpec.scala` and `TEST/modules/ListModulesIntegrationSpec.scala`

**Interfaces:**
- Consumes: `ListModule.apply`, `ListModule.generator`, `GeneratorModule` (Project 2); the generated `LogEventsParams`, `RecentChangesParams`, `AllPagesParams`, `BacklinksParams`, `SearchParams`, `UserInfoParams`; `session.UserInfo.request` and `decode` (Project 3).
- Produces:
  ```scala
  // package ua.org.wikimedia.mediawiki4s.model
  final case class PageRef(pageId: Long, ns: Int, title: String)
  final case class BacklinkPage(pageId: Long, ns: Int, title: String,
      redirect: Boolean,                      // the linking page is a redirect
      via: Vector[PageRef])                   // blredirect: pages that link through that redirect; else empty
  final case class SearchHit(ns: Int, title: String, pageId: Long,
      size: Option[Long], wordCount: Option[Long],          // srprop=size, wordcount
      snippet: Option[String],                              // srprop=snippet, HTML
      timestamp: Option[Instant],                           // srprop=timestamp
      titleSnippet: Option[String], redirectTitle: Option[String], sectionTitle: Option[String])
  final case class LogEvent(
      logId: Option[Long], pageId: Option[Long],            // leprop=ids
      ns: Option[Int], title: Option[String],               // leprop=title; None when the action is hidden
      logType: Option[String], action: Option[String],      // leprop=type
      user: Option[String], userId: Option[Long],           // leprop=user, userid; None when hidden
      timestamp: Option[Instant], comment: Option[String], tags: Option[List[String]],
      actionHidden: Boolean, userHidden: Boolean, commentHidden: Boolean,
      raw: ujson.Obj)                                       // the entry; `params` (leprop=details) differs per log type
  final case class RecentChange(
      changeType: String,                                   // `type`: edit, new, log, categorize, external; always sent
      ns: Option[Int], title: Option[String],               // rcprop=title
      pageId: Option[Long], revId: Option[Long], oldRevId: Option[Long], rcId: Option[Long],   // rcprop=ids
      user: Option[String], userId: Option[Long],           // rcprop=user, userid
      bot: Option[Boolean], isNew: Option[Boolean], minor: Option[Boolean],                    // rcprop=flags
      oldLen: Option[Long], newLen: Option[Long],           // rcprop=sizes
      timestamp: Option[Instant], comment: Option[String], tags: Option[List[String]],
      logId: Option[Long], logType: Option[String], logAction: Option[String])                 // rcprop=loginfo

  // package ua.org.wikimedia.mediawiki4s.modules; each file has `export generated.{Module}Params`
  /** Response tier: selected (`model.LogEvent`, read as a selection: see Global Constraints). Not a generator. */
  object LogEvents:
    def apply(params: LogEventsParams = LogEventsParams().limitMax()): ListModule[LogEvent]
  /** Response tier: selected (`model.RecentChange`, read as a selection: see Global Constraints). */
  object RecentChanges:
    def apply(params: RecentChangesParams = RecentChangesParams().limitMax()): ListModule[RecentChange] & GeneratorModule
  /** Response tier: fixed (`model.PageRef`). */
  object AllPages:
    def apply(params: AllPagesParams = AllPagesParams().limitMax()): ListModule[PageRef] & GeneratorModule
  /** Response tier: fixed (`model.BacklinkPage`). */
  object Backlinks:
    def apply(params: BacklinksParams): ListModule[BacklinkPage] & GeneratorModule
    def apply(title: String): ListModule[BacklinkPage] & GeneratorModule     // BacklinksParams().title(title).limitMax()
  /** Response tier: selected (`model.SearchHit`, read as a selection: see Global Constraints). `searchinfo` stays in the raw tier. */
  object Search:
    def apply(params: SearchParams): ListModule[SearchHit] & GeneratorModule
    def apply(query: String): ListModule[SearchHit] & GeneratorModule        // SearchParams(query).limitMax()
  /** Response tier: fixed (`session.UserInfo`). Sends `uiprop=groups|rights|ratelimits`. */
  object UserInfo:
    def apply(): ApiCall[session.UserInfo]                                   // session.UserInfo.request, session.UserInfo.decode
  ```
- Rules: each list is `ListModule(name, params.toParams)(item)` or `ListModule.generator(…)`. An id of `0` (`pageid`, `revid`, `old_revid`, `logid`) is `None`. A JSON `null` and an absent key are both `None`; a hidden flag (`actionhidden`, `userhidden`, `commenthidden`) is `true` when its key is present and true.

- [ ] **Step 1: Record the fixtures** from `test.wikipedia.org` with `rec`, each with `action=query`:
  - `logevents.json`: `list=logevents`, `lelimit=2`, `leprop=comment|details|ids|tags|timestamp|title|type|user|userid`. After sanitising, the second entry has `"userhidden": true` and no `user` or `userid` key.
  - `recentchanges.json`: `list=recentchanges`, `rclimit=2`, `rctype=edit|log`, `rcprop=comment|flags|ids|loginfo|sizes|tags|timestamp|title|user|userid`; keep one `edit` and one `log` entry, in that order.
  - `allpages.json`: `list=allpages`, `aplimit=2`. `backlinks.json`: `list=backlinks`, `bltitle=Main Page`, `bllimit=2`, `blredirect=1`; keep one redirect with one `redirlinks` entry and one plain page.
  - `search.json`: `list=search`, `srsearch=example`, `srlimit=2`, `srprop=size|wordcount|snippet|timestamp|titlesnippet`; from the second hit remove every key but `ns`, `title`, `pageid`.
- [ ] **Step 2: Write the failing tests** (`one(call, dir, name)` = the items of `call.decodeBatch` on the decoded fixture, through `wiki.pager(call).step(None).items` with a one-step script of the call's own parameter map):
  - `"LogEvents" should "decode an entry and keep its details in raw"`: the first item `.copy(raw = ujson.Obj())` is `LogEvent(Some(7001L), Some(101L), Some(0), Some("Example page"), Some("move"), Some("move"), Some("ExampleUser"), Some(1001L), Some(t), Some("Example move"), Some(Nil), false, false, false, ujson.Obj())`; its `raw("params")("target_title").str shouldBe "Example page two"`.
  - `it should "read a hidden user as None with the flag set, and a page id of 0 as None"`: the second item has `(pageId, user, userId, userHidden, tags) shouldBe (None, None, None, true, Some(List("example-tag")))`.
  - `it should "send lelimit=max by default and not be a generator"`: `LogEvents().request.params shouldBe Vector("list" -> Single("logevents"), "lelimit" -> Single("max"))`; `"LogEvents(): GeneratorModule"` does not compile (`typeCheckErrors` is not empty).
  - `"RecentChanges" should "decode an edit and a log entry"`: the first item is `RecentChange("edit", Some(0), Some("Example page"), Some(101L), Some(5002L), Some(5001L), Some(9002L), Some("ExampleUser"), Some(1001L), Some(false), Some(false), Some(true), Some(20L), Some(120L), Some(t), Some("Example edit"), Some(Nil), None, None, None)`; the second has `(changeType, revId, oldRevId, bot, logId, logType, logAction) shouldBe ("log", None, None, Some(true), Some(7001L), Some("move"), Some("move"))`.
  - `it should "leave unrequested properties empty"`: the inline reply `{"batchcomplete":true,"query":{"recentchanges":[{"type":"new"}]}}` gives `RecentChange("new", None, None, None, None, None, None, None, None, None, None, None, None, None, None, None, None, None, None, None)`.
  - `"AllPages" should "decode pages and follow the continuation"`: `allpages` followed by the same request plus `"apcontinue" -> "x", "continue" -> "-||"` answering `{"batchcomplete":true,"query":{"allpages":[]}}`: `wiki.pager(AllPages()).all shouldBe Vector(PageRef(101L, 0, "Example page"), PageRef(102L, 0, "Example page two"))`; `backend.assertExhausted()`.
  - `"Backlinks" should "decode a redirect with the pages behind it"`: `one(Backlinks(BacklinksParams().title("Example page").redirect().limit(2)), …) shouldBe Vector(BacklinkPage(103L, 0, "Example redirect", true, Vector(PageRef(104L, 0, "Example linker"))), BacklinkPage(105L, 1, "Talk:Example page", false, Vector.empty))`; `Backlinks("Example page").params shouldBe Vector("bltitle" -> Single("Example page"), "bllimit" -> Single("max"))`.
  - `"Search" should "decode a full hit and a bare one"`: the items are `Vector(SearchHit(0, "Example page", 101L, Some(120L), Some(20L), Some("An <span class=\"searchmatch\">example</span> page"), Some(t), Some("<span class=\"searchmatch\">Example</span> page"), None, None), SearchHit(0, "Example page two", 102L, None, None, None, None, None, None, None))`.
  - `it should "take CirrusSearch values as strings"`: `Search(SearchParams("example").sort("last_edit_desc").param("srqiprofile", Single("popular_inclinks"))).params shouldBe Vector("srsearch" -> Single("example"), "srsort" -> Single("last_edit_desc"), "srqiprofile" -> Single("popular_inclinks"))`.
  - `"the four generators" should "yield g-prefixed parameters"`: `wiki.query.generator(AllPages(AllPagesParams().limit(5))).requests(50).map(_.params) shouldBe Vector(Vector("generator" -> Single("allpages"), "gaplimit" -> Single("5")))`; `Search("example").generatorParams.take(2) shouldBe Vector("generator" -> Single("search"), "gsrsearch" -> Single("example"))`; `Backlinks("A").generatorParams.head` and `RecentChanges().generatorParams.head` name `backlinks` and `recentchanges`.
  - `"UserInfo" should "send the session's request and decode its model"`: `Step.api("action" -> "query", "meta" -> "userinfo", "uiprop" -> "groups|rights|ratelimits")(Reply.fixture("/session", "userinfo_anon"))`: `wiki.call(UserInfo()).anonymous shouldBe true`.

  In `BindingsOracleSpec`, under `"every binding"`: `check(call.request, "query", name) shouldBe empty` for `LogEvents(LogEventsParams().limit(2).dir(LogEventsParams.Dir.Newer).prop(LogEventsParams.Prop.Ids, LogEventsParams.Prop.Details))`, `RecentChanges(RecentChangesParams().show(RecentChangesParams.Show.NotBot).toponly())`, `AllPages(AllPagesParams().namespace(0).filterredir(AllPagesParams.Filterredir.Nonredirects))`, `Backlinks("A")`, `Search("example")` and `UserInfo()` (with `userinfo`); and `ParamInfoOracle.generatorViolations(g.generatorParams, modules(name).head, modules("query").head) shouldBe empty` for the four generators.

  In `ListModulesIntegrationSpec` (`taggedAs Integration`, `Wiki("test.wikipedia.org")`): `wiki.pager(AllPages(AllPagesParams().limit(3))).take(3)` has 3 pages, each with `pageId > 0`; `wiki.pager(LogEvents(LogEventsParams().limit(2))).take(2) should have size 2`; `wiki.pager(Search(SearchParams("wiki").limit(2).sort("last_edit_desc"))).take(2) should not be empty`; `wiki.call(UserInfo()).anonymous shouldBe true`.
- [ ] **Step 3:** Run `sbt "core/testOnly *ReadListsSpec"`. Expected: does not compile (`LogEvents` not found).
- [ ] **Step 4:** Implement the models and the six objects, each written the way `MAIN/modules/AllUsers.scala` is.
- [ ] **Step 5:** Run `sbt test scalafmtCheckAll`. Expected: PASS; the integration cases are skipped.
- [ ] **Step 6:** Commit: `git add core && git commit -m "feat: fixed-tier logevents, recentchanges, allpages, backlinks, search and userinfo"`.

### Task 4: Page-content actions: `parse`, `expandtemplates`, `compare`

**Files:**
- Create: `MAIN/model/{ParseResult,ExpandResult,CompareResult}.scala`, `MAIN/modules/{Parse,ExpandTemplates,Compare}.scala`
- Create (recorded, sanitised): `RES/content/{parse,expandtemplates,compare}.json`
- Test: `TEST/modules/PageContentSpec.scala`; lines in `TEST/modules/BindingsOracleSpec.scala`

**Interfaces:**
- Consumes: `ApiCall` (Project 1); the generated `ParseParams`, `ExpandTemplatesParams`, `CompareParams` and their `toRequest`.
- Produces:
  ```scala
  // package ua.org.wikimedia.mediawiki4s.model
  final case class ParsedLink(ns: Int, title: String, exists: Boolean)
  final case class ParsedCategory(category: String, sortKey: String, hidden: Boolean, missing: Boolean)
  final case class ParseResult(
      title: Option[String], pageId: Option[Long],          // pageId None for 0 (text parsed without a page)
      revId: Option[Long],                                  // prop=revid
      text: Option[String],                                 // prop=text, HTML
      wikitext: Option[String],                             // prop=wikitext
      displayTitle: Option[String],                         // prop=displaytitle
      categories: Option[Vector[ParsedCategory]],           // prop=categories
      links: Option[Vector[ParsedLink]], templates: Option[Vector[ParsedLink]],
      images: Option[Vector[String]], externalLinks: Option[Vector[String]],
      warnings: Option[Vector[String]],                     // prop=parsewarnings
      raw: ujson.Obj)                                       // the `parse` object: every other prop
  final case class ExpandResult(wikitext: Option[String], ttl: Option[Long], volatile: Option[Boolean], raw: ujson.Obj)
  final case class CompareResult(
      fromTitle: Option[String], fromRevId: Option[Long], toTitle: Option[String], toRevId: Option[Long],   // prop=title, ids
      body: Option[String],                                 // prop=diff, HTML table rows
      diffSize: Option[Long],                               // prop=diffsize
      raw: ujson.Obj)

  // package ua.org.wikimedia.mediawiki4s.modules; each file has `export generated.{Module}Params`
  /** Response tier: selected (`model.ParseResult`, read as a selection: see Global Constraints). Failures: `ApiError` (`missingtitle`, `nosuchrevid`, `nosuchsection`). */
  object Parse:
    def apply(params: ParseParams): ApiCall[ParseResult]
    def page(title: String, props: ParseParams.Prop*): ApiCall[ParseResult]
    def wikitext(text: String, title: String, props: ParseParams.Prop*): ApiCall[ParseResult]
  /** Response tier: selected (`model.ExpandResult`, read as a selection: see Global Constraints). */
  object ExpandTemplates:
    def apply(params: ExpandTemplatesParams): ApiCall[ExpandResult]
    def apply(text: String): ApiCall[ExpandResult]          // ExpandTemplatesParams(text).prop(Wikitext)
  /** Response tier: selected (`model.CompareResult`, read as a selection: see Global Constraints). */
  object Compare:
    def apply(params: CompareParams): ApiCall[CompareResult]
    def revisions(from: Long, to: Long): ApiCall[CompareResult]   // CompareParams().fromrev(from).torev(to)
  ```
- Rules: every request is `params.toRequest` (a read: no token, GET, or POST when the encoded query passes 2,000 bytes). `Parse.page` is `ParseParams().page(title).prop(props*)` and `Parse.wikitext` is `ParseParams().text(text).title(title).contentmodel("wikitext").prop(props*)`; with no prop given both send `prop=text`. The decoders read the objects `parse`, `expandtemplates` and `compare`; their absence is a `NoSuchElementException`, which `Wiki.call` reports as `DecodeError`.

- [ ] **Step 1: Record the fixtures** from `test.wikipedia.org` with `rec`. None of the three reads a page, so nothing of the wiki's content enters them:
  - `parse.json`: `action=parse`, `title=Example page`, `contentmodel=wikitext`, `text=[[Example one]] [[Category:Example category]] {{Example template}} [https://example.org x]`, `prop=text|wikitext|displaytitle|categories|links|templates|images|externallinks|parsewarnings`.
  - `expandtemplates.json`: `action=expandtemplates`, `title=Example page`, `text={{PAGENAME}} {{#expr:1+1}}`, `prop=wikitext|ttl|volatile`.
  - `compare.json`: `action=compare`, `fromslots=main`, `fromtext-main=line one`, `toslots=main`, `totext-main=line two`, `prop=diff|diffsize`.

  Read each file for a host name or a `servedby` key and remove what is not asserted below.
- [ ] **Step 2: Write the failing tests** (`run(call, name)` = `wiki.call(call)` against a one-step script of the call's own parameter map answering `Reply.fixture("/content", name)`):
  - `"Parse" should "decode the requested props and leave the others empty"`: for `r = run(Parse.wikitext(text, "Example page", Text, Wikitext, Displaytitle, Categories, Links, Templates, Images, Externallinks, Parsewarnings), "parse")` (the cases of `ParseParams.Prop`): `(r.title, r.pageId, r.revId) shouldBe (Some("Example page"), None, None)`; `r.text.get should include("mw-parser-output")`; `r.wikitext shouldBe Some(text)`; `r.categories shouldBe Some(Vector(ParsedCategory("Example_category", "", hidden = false, missing = true)))`; `r.links.get should contain(ParsedLink(0, "Example one", exists = false))`; `r.templates shouldBe Some(Vector(ParsedLink(10, "Template:Example template", exists = false)))`; `(r.images, r.externalLinks, r.warnings) shouldBe (Some(Vector.empty), Some(Vector("https://example.org")), Some(Vector.empty))`; `r.raw.value.contains("displaytitle") shouldBe true`.
  - `it should "send prop=text when none is given"`: `Parse.page("Example page").request shouldBe ApiRequest("parse", Vector("page" -> Single("Example page"), "prop" -> Multi(Seq("text"))))`; `Parse.wikitext("x", "Example page").request.params shouldBe Vector("text" -> Single("x"), "title" -> Single("Example page"), "contentmodel" -> Single("wikitext"), "prop" -> Multi(Seq("text")))`.
  - `it should "give None for every prop a bare answer lacks"`: `{"parse":{"title":"Example page","pageid":101}}` decodes to a result with `pageId shouldBe Some(101L)` and `(text, wikitext, categories, links, warnings) shouldBe (None, None, None, None, None)`.
  - `it should "leave a missing page to ApiError"`: `err("missingtitle")`: `intercept[ApiError](…).code shouldBe "missingtitle"`.
  - `"ExpandTemplates" should "decode the expanded text"`: `run(ExpandTemplates(ExpandTemplatesParams("{{PAGENAME}} {{#expr:1+1}}").title("Example page").prop(Wikitext, Ttl, Volatile)), "expandtemplates").wikitext shouldBe Some("Example page 2")`; `ExpandTemplates("x").request.params shouldBe Vector("text" -> Single("x"), "prop" -> Multi(Seq("wikitext")))`.
  - `"Compare" should "decode a diff of two texts"`: for `r = run(Compare(CompareParams().fromslots("main").fromtextSlot("main", "line one").toslots("main").totextSlot("main", "line two").prop(CompareParams.Prop.Diff, CompareParams.Prop.Diffsize)), "compare")`: `r.body.get should include("line two")`; `r.diffSize.get should be > 0L`; `(r.fromRevId, r.toTitle) shouldBe (None, None)`.
  - `it should "compare two revisions"`: `Compare.revisions(5001L, 5002L).request.params shouldBe Vector("fromrev" -> Single("5001"), "torev" -> Single("5002"))`; `{"compare":{"fromid":101,"fromrevid":5001,"fromns":0,"fromtitle":"Example page","toid":101,"torevid":5002,"tons":0,"totitle":"Example page","body":"<tr></tr>"}}` decodes to `(fromTitle, fromRevId, toTitle, toRevId) shouldBe (Some("Example page"), Some(5001L), Some("Example page"), Some(5002L))`.

  In `BindingsOracleSpec`: `check(call.request, name) shouldBe empty` for the `Parse.wikitext` call above and `Parse.page("A")` (`parse`), the `ExpandTemplates` call (`expandtemplates`), the `Compare` call and `Compare.revisions(1L, 2L)` (`compare`).
- [ ] **Step 3:** Run `sbt "core/testOnly *PageContentSpec"`. Expected: does not compile. Then implement the models and the three objects.
- [ ] **Step 4:** Run `sbt test scalafmtCheckAll`. Expected: PASS. Where the recording shows another value for a pinned field (the HTML wrapper differs between MediaWiki versions), the assertion follows the recording; the field list does not change.
- [ ] **Step 5:** Commit: `git add core && git commit -m "feat: fixed-tier parse, expandtemplates and compare"`.

### Task 5: Page-management writes: `move`, `delete`, `undelete`, `protect`, `purge`

**Files:**
- Create: `MAIN/model/{MoveResult,DeleteResult,UndeleteResult,ProtectResult,PurgeResult}.scala`, `MAIN/modules/{Move,Delete,Undelete,Protect,Purge}.scala`, `RES/manage/{move,delete,undelete,protect,purge}.json`
- Modify: `docker/mediawiki/setup.sh` (the `--grants` list)
- Test: `TEST/modules/PageManagementSpec.scala`, `TEST/PageManagementContainerSpec.scala`; lines in `TEST/modules/BindingsOracleSpec.scala`

**Interfaces:**
- Consumes: `ModuleError`, `ApiCall.mapError`, the dry-run marker (`Pipeline.isDryRun`), `Step.write`, `TestSession` (Project 3); the generated `MoveParams`, `DeleteParams`, `UndeleteParams`, `ProtectParams`, `PurgeParams` and their `toRequest`.
- Produces:
  ```scala
  // package ua.org.wikimedia.mediawiki4s.model
  enum MoveResult:
    case Moved(from: String, to: String, redirectCreated: Boolean,
        talkFrom: Option[String], talkTo: Option[String],     // present when the talk page moved too
        raw: ujson.Obj)                                       // `subpages`, `talkmove-errors`, …
    case DryRun(request: ApiRequest)
  enum DeleteResult:
    case Deleted(title: String, logId: Option[Long])          // logId None when the wiki queued the deletion
    case DryRun(request: ApiRequest)
  enum UndeleteResult:
    case Restored(title: String, revisions: Int, fileVersions: Int)
    case DryRun(request: ApiRequest)
  final case class AppliedProtection(action: String, level: Option[String], expiry: String)   // level None: unrestricted
  enum ProtectResult:
    case Protected(title: String, protections: Vector[AppliedProtection])
    case DryRun(request: ApiRequest)
  final case class PurgedPage(title: String, ns: Option[Int], purged: Boolean, linkUpdate: Boolean,
      missing: Boolean, invalidReason: Option[String])
  enum PurgeResult:
    case Purged(pages: Vector[PurgedPage])
    case DryRun(request: ApiRequest)

  // package ua.org.wikimedia.mediawiki4s.modules; each file has `export generated.{Module}Params`
  /** Response tier: fixed (`model.MoveResult`). Failures: `MoveError`. */
  object Move:
    def apply(params: MoveParams): ApiCall[MoveResult]
    def apply(from: String, to: String, reason: String): ApiCall[MoveResult]     // MoveParams(to).from(from).reason(reason)
  /** Response tier: fixed (`model.DeleteResult`). Failures: `DeleteError`. */
  object Delete:
    def apply(params: DeleteParams): ApiCall[DeleteResult]
    def apply(title: String, reason: String): ApiCall[DeleteResult]              // DeleteParams().title(title).reason(reason)
  /** Response tier: fixed (`model.UndeleteResult`). Failures: `UndeleteError`. */
  object Undelete:
    def apply(params: UndeleteParams): ApiCall[UndeleteResult]
    def apply(title: String, reason: String): ApiCall[UndeleteResult]            // UndeleteParams(title).reason(reason)
  /** Response tier: fixed (`model.ProtectResult`). Failures: `ProtectError`. */
  object Protect:
    def apply(params: ProtectParams): ApiCall[ProtectResult]
    /** `protections` pairs an action with a level: "edit" -> "sysop"; the level "all" lifts the restriction. */
    def apply(title: String, protections: Seq[(String, String)], expiry: String, reason: String): ApiCall[ProtectResult]
  /** Response tier: fixed (`model.PurgeResult`). A write without a token; failures: `ApiError`. */
  object Purge:
    def apply(params: PurgeParams): ApiCall[PurgeResult]
    def titles(titles: Seq[String]): ApiCall[PurgeResult]                        // PurgeParams().titles(titles*)

  sealed abstract class MoveError(message: String) extends ModuleError(message)      // Missing(title), TargetExists(info), SelfMove(info), Protected(info)
  sealed abstract class DeleteError(message: String) extends ModuleError(message)    // Missing(title), TooBig(info)
  sealed abstract class UndeleteError(message: String) extends ModuleError(message)  // NothingToRestore(info)
  sealed abstract class ProtectError(message: String) extends ModuleError(message)   // Missing(title), InvalidLevel(code, info), InvalidExpiry(code, info)
  ```
  Each error type has a companion object that holds its cases, as `final case class`es like `EditError`'s (every `info` and `code` is a `String`): the ones named above and the common `NotAllowed(code: String, info: String)`, `Blocked(info: String)`, `RateLimited(attempts: Int)`, `ReadOnly(attempts: Int)`, `Other(error: WikiError)`; and `private[mediawiki4s] def from(error: WikiError): WikiError`, which is the binding's `mapError`.
- Rules:
  - Every request is `params.toRequest`: `post = true`, `write = true`, and `token = Some("csrf")` for all but `purge`, which has none. `purge` is therefore paced by `writeInterval` and gated by dry run like the others. `Protect(title, protections, expiry, reason)` is `ProtectParams(protections.map((a, l) => s"$a=$l")).title(title).expiry(expiry).reason(reason)`.
  - Decoding: a dry-run marker gives `DryRun(request)`; otherwise the object `move`, `delete`, `undelete` or `protect`, or the array `purge`. In a `protect` answer each element of `protections` has `expiry` and one other key: that key is the action, its value the level, an empty value `None`. In `purge`, `missing` and `invalidreason` are read as they are and `title` is required.
  - `from`, per action (every mapped case keeps the original as its cause):

    | Failure | `MoveError` | `DeleteError` | `UndeleteError` | `ProtectError` |
    |---|---|---|---|---|
    | `missingtitle`, `nosuchpageid` | `Missing` | `Missing` | `Other` | `Missing` |
    | `articleexists` | `TargetExists` | `Other` | `Other` | `Other` |
    | `selfmove` | `SelfMove` | | | |
    | `protectedpage`, `cascadeprotected`, `protectedtitle` | `Protected` | `NotAllowed` | `NotAllowed` | `NotAllowed` |
    | `bigdelete` | | `TooBig` | | |
    | `cantundelete` | | | `NothingToRestore` | |
    | `protect-invalidaction`, `protect-invalidlevel` | | | | `InvalidLevel` |
    | `invalidexpiry`, `pastexpiry`, `toofewexpiries` | | | | `InvalidExpiry` |
    | `permissiondenied`, `cantmove`, `cantmove-anon`, `cantmovefile`, `immobilenamespace`, `cantdelete`, `cantedit`, `protectednamespace` | `NotAllowed` | `NotAllowed` | `NotAllowed` | `NotAllowed` |
    | `blocked`, `autoblocked` | `Blocked` | `Blocked` | `Blocked` | `Blocked` |
    | `RetriesExhausted(n, ApiError("ratelimited"))`, `RetriesExhausted(n, ApiError("readonly"))` | `RateLimited(n)`, `ReadOnly(n)` | the same | the same | the same |
    | any other `ApiError` | `Other` | `Other` | `Other` | `Other` |
    | anything that is not an `ApiError` (transport failure, `HttpError`, `DecodeError`, `LoginFailed`) | unchanged | unchanged | unchanged | unchanged |

    An empty cell is `Other`. The container cases of Step 5 are the authority on the codes: where the container reports another code for a pinned situation, the code is added to its row and to the offline case; no row is removed.

- [ ] **Step 1: Create the fixtures** (made-up names only; the container cases of Step 5 confirm every key the decoders read):

```json
// RES/manage/move.json
{"move":{"from":"Example one","to":"Example two","reason":"r","redirectcreated":true,"moveoverredirect":false,"talkfrom":"Talk:Example one","talkto":"Talk:Example two","talkmoveoverredirect":false}}
// RES/manage/delete.json
{"delete":{"title":"Example one","reason":"r","logid":21}}
// RES/manage/undelete.json
{"undelete":{"title":"Example one","revisions":2,"fileversions":0,"reason":"r"}}
// RES/manage/protect.json
{"protect":{"title":"Example one","reason":"r","protections":[{"edit":"sysop","expiry":"infinite"},{"move":"","expiry":"infinite"}]}}
// RES/manage/purge.json
{"batchcomplete":true,"purge":[{"ns":0,"title":"Example one","purged":true,"linkupdate":true},{"ns":0,"title":"Missing page","missing":true},{"title":"<bad>","invalidreason":"The requested page title contains invalid characters.","invalid":true}]}
```

- [ ] **Step 2: Write the failing tests** (`mv` = `Move("Example one", "Example two", "r")`; `mvStep(reply)` = `Step.write("action" -> "move", "to" -> "Example two", "from" -> "Example one", "reason" -> "r")(reply)`; `del` = `Delete("Example one", "r")`; `delStep(reply)` = `Step.write("action" -> "delete", "title" -> "Example one", "reason" -> "r")(reply)`; `run(call, step)` = `TestSession.loggedIn(TestSession.csrf(), step).wiki.call(call)`; `sentOf(fx, action)` = `fx.sent.count(_.params.get("action").contains(action))`):
  - `"the four token writes" should "be POSTed writes that need a csrf token"`: for `mv`, `del`, `Undelete("Example one", "r")`, `Protect("Example one", Seq("edit" -> "sysop"), "infinite", "r")`: `(call.request.post, call.request.write, call.request.token) shouldBe (true, true, Some("csrf"))`.
  - `"Move" should "decode a move with its talk page"`: `run(mv, mvStep(Reply.fixture("/manage", "move")))` is `MoveResult.Moved("Example one", "Example two", true, Some("Talk:Example one"), Some("Talk:Example two"), _)`.
  - `it should "map each API code to its MoveError"`: `run(mv, mvStep(err(code)))` throws `MoveError.Missing` for `missingtitle`, `TargetExists` for `articleexists`, `SelfMove` for `selfmove`, `Protected` for `protectedpage`, `NotAllowed("cantmove", _)` for `cantmove`, `Blocked` for `blocked`, `Other` for `unknownerror`; each has an `ApiError` as `getCause`.
  - `"a move whose response is lost" should "surface the failure and not be sent again"`: `fx = TestSession.loggedIn(TestSession.csrf(), mvStep(Reply.fail(new java.io.IOException("read timed out"))))`: `fx.wiki.call(mv)` throws `sttp.client4.SttpClientException` (not a `MoveError`); `sentOf(fx, "move") shouldBe 1`; `fx.backend.assertExhausted()`.
  - `"a delete whose response is lost" should "surface the failure and not be sent again"`: the same with `del` and `delStep`: `sentOf(fx, "delete") shouldBe 1`.
  - `"Delete" should "decode a deletion and a queued one"`: the fixture gives `DeleteResult.Deleted("Example one", Some(21L))`; `{"delete":{"title":"Example one","reason":"r","scheduled":true}}` gives `Deleted("Example one", None)`.
  - `it should "map missingtitle, bigdelete and permissiondenied"`: `DeleteError.Missing`, `TooBig`, `NotAllowed("permissiondenied", _)`.
  - `it should "report ratelimited and readonly after the retries"`: on `TestWiki.config.copy(retry = RetryPolicy(maxAttempts = 2))`, two `delStep(err("ratelimited"))`: `intercept[DeleteError.RateLimited](…).attempts shouldBe 2`; with `readonly`: `DeleteError.ReadOnly(2)`.
  - `"Undelete" should "decode a restoration and map cantundelete"`: `Step.write("action" -> "undelete", "title" -> "Example one", "reason" -> "r")` answering the fixture gives `UndeleteResult.Restored("Example one", 2, 0)`; answering `err("cantundelete")` throws `UndeleteError.NothingToRestore`.
  - `"Protect" should "send action=level pairs and decode the applied protections"`: `Step.write("action" -> "protect", "protections" -> "edit=sysop|move=all", "title" -> "Example one", "expiry" -> "infinite", "reason" -> "r")(Reply.fixture("/manage", "protect"))` for `Protect("Example one", Seq("edit" -> "sysop", "move" -> "all"), "infinite", "r")` gives `ProtectResult.Protected("Example one", Vector(AppliedProtection("edit", Some("sysop"), "infinite"), AppliedProtection("move", None, "infinite")))`.
  - `it should "map an invalid level and an invalid expiry"`: `protect-invalidlevel` gives `ProtectError.InvalidLevel("protect-invalidlevel", _)`; `pastexpiry` gives `InvalidExpiry("pastexpiry", _)`.
  - `"Purge" should "be a paced write without a token and decode each page"`: `Purge.titles(Seq("Example one", "Missing page", "<bad>")).request` has `(post, write, token) shouldBe (true, true, None)`; `fx = TestSession.loggedIn(TestSession.csrf(), delStep(Reply.fixture("/manage", "delete")), Step.user("action" -> "purge", "titles" -> "Example one|Missing page|<bad>")(Reply.fixture("/manage", "purge")))`: after `call(del)`, `call(Purge.titles(…)) shouldBe PurgeResult.Purged(Vector(PurgedPage("Example one", Some(0), true, true, false, None), PurgedPage("Missing page", Some(0), false, false, true, None), PurgedPage("<bad>", None, false, false, false, Some("The requested page title contains invalid characters."))))`; `fx.time.slept shouldBe Vector(10.seconds)`.
  - `"a dry run" should "send none of the five and return the would-be request"`: on `TestSession.loggedIn(TestWiki.config.copy(dryRun = true))()`: `call(mv) shouldBe MoveResult.DryRun(mv.request)`, and the same shape for `Delete`, `Undelete`, `Protect` and `Purge`; `fx.sent shouldBe empty`.

  In `BindingsOracleSpec`, with `asSent` of Project 3: `check(asSent(call.request), name) shouldBe empty` for `Move(MoveParams("B").from("A").reason("r").movetalk().noredirect())`, `Delete(DeleteParams().title("A").reason("r").deletetalk())`, `Undelete("A", "r")`, `Protect("A", Seq("edit" -> "sysop"), "infinite", "r")` and `Purge(PurgeParams().titles("A").forcelinkupdate())`.
- [ ] **Step 3:** Run `sbt "core/testOnly *PageManagementSpec"`. Expected: does not compile. Implement the models, the five bindings and the four error types.
- [ ] **Step 4:** Run `sbt test scalafmtCheckAll`. Expected: PASS.
- [ ] **Step 5: Container cases.** In `docker/mediawiki/setup.sh`, extend the `--grants` list to `basic,highvolume,editpage,createeditmovepage,uploadfile,uploadeditmovefile,delete,protect`. Write `PageManagementContainerSpec` (`taggedAs Container`; `wiki = ContainerWiki.loggedIn()`; `a`, `b` = fresh `ContainerWiki.uniqueTitle("Manage")` titles per test):
  - `"move" should "move a page, leave a redirect, and refuse a missing source and an existing target"`: after `pages.save(a, "text", "s")`: `call(Move(a, b, "r"))` is `Moved(a, b, true, _, _, _)`; `pages.exists(Seq(a, b)) shouldBe Map(a -> true, b -> true)`; `call(Move(ContainerWiki.uniqueTitle("None"), b, "r"))` throws `MoveError.Missing`; after saving a second page `c`, `call(Move(c, b, "r"))` throws `MoveError.TargetExists`.
  - `"delete and undelete" should "remove and restore a page"`: after `save(a, …)`: `call(Delete(a, "r"))` is `Deleted(a, Some(_))`; `pages.exists(Seq(a)) shouldBe Map(a -> false)`; a second `Delete` throws `DeleteError.Missing`; `call(Undelete(a, "r"))` is `Restored(a, 1, 0)`; `pages.text(a).map(_.content) shouldBe Some("text")`; `call(Undelete(ContainerWiki.uniqueTitle("None"), "r"))` throws `UndeleteError.NothingToRestore`.
  - `"protect" should "apply and lift a protection and refuse an unknown level"`: `call(Protect(a, Seq("edit" -> "sysop"), "infinite", "r"))` is `Protected(a, ps)` with `ps should contain(AppliedProtection("edit", Some("sysop"), "infinite"))`; `call(Protect(a, Seq("edit" -> "all"), "infinite", "r"))` has `ps.find(_.action == "edit").flatMap(_.level) shouldBe None`; `Seq("edit" -> "nosuchlevel")` throws `ProtectError.InvalidLevel`.
  - `"purge" should "report a purged, a missing and an invalid title"`: `call(Purge.titles(Seq(a, ContainerWiki.uniqueTitle("None"), "<bad>")))` is `Purged(pages)` with `pages.map(p => (p.purged, p.missing, p.invalidReason.isDefined)) shouldBe Vector((true, false, false), (false, true, false), (false, false, true))`.

  Run `scripts/mediawiki-container.sh down; scripts/mediawiki-container.sh up; eval "$(scripts/mediawiki-container.sh env)" && sbt "core/testOnly *PageManagementContainerSpec *EditContainerSpec"`. Expected: 4 new tests and Project 3's pass. A code or a key that differs from Steps 1 and 2 is corrected there, per the rule above.
- [ ] **Step 6:** Commit: `git add core docker && git commit -m "feat: move, delete, undelete, protect and purge with per-action errors"`.

### Task 6: `clientlogin`

**Files:**
- Create: `MAIN/session/ClientLogin.scala`
- Modify: `MAIN/session/Credentials.scala`, `MAIN/session/Session.scala`, `MAIN/session/SessionCore.scala`, `docker/mediawiki/setup.sh`, `TEST/ContainerWiki.scala`
- Test: `TEST/session/ClientLoginSpec.scala`, `TEST/ClientLoginContainerSpec.scala`; cases in `TEST/session/CredentialsSpec.scala` and `TEST/modules/BindingsOracleSpec.scala`

**Interfaces:**
- Consumes: `SessionCore` (its state cell, login limiter, `loginTokenRequest`, the identity check of the bot-password login), `Pipeline.run`, `LoginFailed`, `TestSession` (Project 3); the generated `ClientLoginParams`.
- Produces:
  ```scala
  // session/Credentials.scala: one case added to the enum; toString "Account(ExampleAdmin, ***)"
  case Account(user: String, password: String)        // a main-account password, for clientlogin
  // Credentials.from: …, else MEDIAWIKI4S_ACCOUNT_USER with MEDIAWIKI4S_ACCOUNT_PASSWORD gives Account

  // session/Session.scala: one method added
  def clientLogin(account: Credentials.Account)(respond: ClientLogin.Challenge => F[ClientLogin.Answer]): F[UserInfo]

  // session/ClientLogin.scala
  object ClientLogin:
    final case class Field(name: String, kind: String, label: Option[String], help: Option[String],
        optional: Boolean, sensitive: Boolean)                      // kind: the wiki's `type` (string, password, …)
    final case class AuthRequest(id: String, required: String, provider: Option[String], account: Option[String],
        fields: Vector[Field])
    enum Status:
      case Pass(username: String)
      case Fail(message: Option[String], code: Option[String])
      case Ui(message: Option[String], requests: Vector[AuthRequest])
      case Redirect(target: String, requests: Vector[AuthRequest])
      case Restart(message: Option[String])
      def name: String                                              // "PASS", "FAIL", "UI", "REDIRECT", "RESTART"
    type Challenge = Status.Ui | Status.Redirect
    enum Answer:
      case Submit(fields: Map[String, String])
      case Abort
    enum Move:
      case Finish(username: String)
      case Ask(challenge: Challenge)
      case StartOver
      case Stop(failure: LoginFailed)
    val MaxRounds: Int = 5                                          // answers submitted in one login
    val MaxRestarts: Int = 1
    def decode(response: ApiResponse): Status                       // DecodeError for an unknown status
    def move(status: Status, rounds: Int, restarts: Int): Move      // the whole machine, pure
    private[mediawiki4s] def firstRequest(account: Credentials.Account, token: String, returnUrl: String): ApiRequest
    private[mediawiki4s] def continueRequest(fields: Map[String, String], token: String): ApiRequest
  ```
- `decode` reads the object `clientlogin`: `status`; `username` for `PASS`; `message` and `messagecode` for `FAIL` and `RESTART`; `message` and `requests` for `UI`; `redirecttarget` and `requests` for `REDIRECT`. A request has `id`, `required`, `provider`, `account` and the object `fields`, whose entries (in the order sent) hold `type`, `label`, `help` and the flags `optional` and `sensitive`.
- `move`:

  | Status | Condition | Result |
  |---|---|---|
  | `Pass(u)` | | `Finish(u)` |
  | `Fail(m, c)` | | `Stop(LoginFailed("FAIL", c.orElse(m)))` |
  | `Ui`, `Redirect` | `rounds < MaxRounds` | `Ask(status)` |
  | `Ui`, `Redirect` | otherwise | `Stop(LoginFailed(status.name, Some("no PASS after 5 answers")))` |
  | `Restart(m)` | `restarts < MaxRestarts` | `StartOver` |
  | `Restart(m)` | otherwise | `Stop(LoginFailed("RESTART", m))` |

- The two requests are `ApiRequest("clientlogin", params, post = true)`: not a write, no token type, so neither dry run nor write pacing applies, and the pipeline's rules for `Pipeline.SessionActions` do. Parameters, built on `ClientLoginParams`: first `username`, `password`, `loginreturnurl`, `loginmessageformat=wikitext`, `logintoken`; continuation `logincontinue` (a flag), the answer's fields in key order, `loginmessageformat=wikitext`, `logintoken`.
- Flow in `SessionCore`, inside the login limiter, every request straight to the pipeline as in the bot-password login:
  1. Set `credentials = Some(account)`, `user = None`, `bearer = None`; clear the wallet.
  2. Fetch a login token with `loginTokenRequest`; send `firstRequest(account, token, config.endpoint.toString)`.
  3. Apply `move(decode(response), rounds, restarts)`. `Finish`: the identity check of the bot-password login (an anonymous user, or another name, is `LoginFailed("NoSession", …)`), then `user = Some(info)` and `generation + 1`. `Ask(c)`: `respond(c)`; `Submit(fields)` sends `continueRequest(fields, token)` and adds 1 to `rounds`; `Abort` fails with `LoginFailed("Aborted", Some(c.name))`. `StartOver`: step 2 again with `restarts + 1`. `Stop(f)`: fail with `f`.
  - `login(Credentials.Account)` is `clientLogin` with a responder that answers `Abort`. `logout` treats `Account` as it treats `BotPassword`. The repair of a lost session stays limited to `BotPassword`. A failed login leaves `credentials` set, so later requests still carry `assert`.

- [ ] **Step 1: Write the failing tests.** `ClientLoginSpec` (`acct` = `Credentials.Account("ExampleAdmin", TestSession.Password)`; `tokenStep` and `whoStep` = the first and third step of `TestSession.login()`; `first(reply)` = `Step.api("action" -> "clientlogin", "username" -> "ExampleAdmin", "password" -> TestSession.Password, "loginreturnurl" -> "https://example.org/w/api.php", "loginmessageformat" -> "wikitext", "logintoken" -> TestSession.LoginToken)(reply)`; `cont(code)(reply)` = `Step.api("action" -> "clientlogin", "logincontinue" -> "", "OATHToken" -> code, "loginmessageformat" -> "wikitext", "logintoken" -> TestSession.LoginToken)(reply)`; `pass` = `Reply.json("""{"clientlogin":{"status":"PASS","username":"ExampleAdmin"}}""")`; `ui` = `Reply.json("""{"clientlogin":{"status":"UI","message":"Enter the code.","requests":[{"id":"ExampleSecondFactorRequest","metadata":{},"required":"required","provider":"Example second factor","account":"ExampleAdmin","fields":{"OATHToken":{"type":"string","label":"Code","help":"The six digits."}}}]}}""")`; `fail` = `Reply.json("""{"clientlogin":{"status":"FAIL","message":"Incorrect username or password entered.","messagecode":"wrongpassword"}}""")`; `redirect` = `Reply.json("""{"clientlogin":{"status":"REDIRECT","redirecttarget":"https://example.org/auth","requests":[]}}""")`; `restart` = `Reply.json("""{"clientlogin":{"status":"RESTART","message":"Start again."}}""")`; `asked` collects each challenge; `fieldsOf(c)` = the field names of a challenge, by a `match` on `Status.Ui` and `Status.Redirect`; `answer(codes*)` is a responder that records the challenge and submits `Map("OATHToken" -> next code)`):
  - `"decode" should "read each of the five statuses"`: `pass` gives `Status.Pass("ExampleAdmin")`; `ui` gives `Status.Ui(Some("Enter the code."), Vector(AuthRequest("ExampleSecondFactorRequest", "required", Some("Example second factor"), Some("ExampleAdmin"), Vector(Field("OATHToken", "string", Some("Code"), Some("The six digits."), false, false)))))`; `fail` gives `Fail(Some("Incorrect username or password entered."), Some("wrongpassword"))`; `redirect` gives `Redirect("https://example.org/auth", Vector.empty)`; `restart` gives `Restart(Some("Start again."))`; `{"clientlogin":{"status":"NEW"}}` throws `DecodeError`.
  - `"move" should "follow the table"`: `move(Status.Pass("A"), 0, 0) shouldBe Move.Finish("A")`; `move(Status.Fail(Some("m"), Some("c")), 0, 0) shouldBe Move.Stop(LoginFailed("FAIL", Some("c")))`; `move(Status.Fail(Some("m"), None), 0, 0) shouldBe Move.Stop(LoginFailed("FAIL", Some("m")))`; for `u = Status.Ui(None, Vector.empty)`: `move(u, 4, 0) shouldBe Move.Ask(u)` and `move(u, 5, 0) shouldBe Move.Stop(LoginFailed("UI", Some("no PASS after 5 answers")))`; `move(Status.Restart(None), 0, 0) shouldBe Move.StartOver`; `move(Status.Restart(Some("m")), 0, 1) shouldBe Move.Stop(LoginFailed("RESTART", Some("m")))`.
  - `"a plain password login" should "post the password once, without a write promise, and verify the identity"`: script `tokenStep, first(pass), whoStep`: `wiki.session.login(acct) shouldBe TestSession.user`; `backend.sent.map(_.method) shouldBe Vector("GET", "POST", "GET")`; `backend.sent(1).uri should not include "password"`; `backend.sent(1).headers.get("promise-non-write-api-action") shouldBe None`; `backend.sent(1).headers("cookie") shouldBe TestSession.SessionCookie`.
  - `it should "be sent in a dry run and with maxlag configured"`: the same script on `TestWiki.config.copy(dryRun = true, maxLag = Some(5))` passes.
  - `"a wiki that answers UI twice" should "ask the responder each time and log in on PASS"`: script `tokenStep, first(ui), cont("000000")(ui), cont("111111")(pass), whoStep`: `wiki.session.clientLogin(acct)(answer("000000", "111111")) shouldBe TestSession.user`; `asked.map(fieldsOf) shouldBe Vector(Vector("OATHToken"), Vector("OATHToken"))`; `backend.assertExhausted()`.
  - `"a wiki that answers UI for ever" should "stop after 5 answers with LoginFailed"`: script `tokenStep, first(ui)` and five `cont("000000")(ui)`: `intercept[LoginFailed](clientLogin(acct)(answer(Seq.fill(5)("000000")*))).result shouldBe "UI"`; `asked should have size 5`; `backend.sent should have size 7`; `backend.assertExhausted()`.
  - `"login without a responder" should "abort at the first challenge"`: script `tokenStep, first(ui)`: `intercept[LoginFailed](wiki.session.login(acct))` has `(result, reason) shouldBe ("Aborted", Some("UI"))`; two requests were sent.
  - `"FAIL" should "become LoginFailed and leave the session asserting"`: script `tokenStep, first(fail), Step.user("action" -> "query", "list" -> "allpages")(ok)`: `intercept[LoginFailed](login(acct))` has `(result, reason) shouldBe ("FAIL", Some("wrongpassword"))`; the following `wiki.request(ApiRequest("query", "list" -> Single("allpages")))` succeeds.
  - `"RESTART" should "start over once with a new token, then give up"`: script `tokenStep, first(restart), tokenStep, first(pass), whoStep` logs in; script `tokenStep, first(restart), tokenStep, first(restart)` throws `LoginFailed` with `result shouldBe "RESTART"`.
  - `"REDIRECT" should "be handed to the responder with its target"`: script `tokenStep, first(redirect)` with a responder that records and answers `Abort`: `asked shouldBe Vector(Status.Redirect("https://example.org/auth", Vector.empty))`; the failure is `LoginFailed("Aborted", Some("REDIRECT"))`.
  - `"a PASS that leaves an anonymous session" should "fail the identity check"`: script `tokenStep, first(pass)` and `whoStep` answering the `userinfo_anon` fixture: `intercept[LoginFailed](…).result shouldBe "NoSession"`.
  - `"a lost session" should "not be repaired for an account login"`: after the plain login, `Step.user("action" -> "query", "list" -> "allpages")(err("assertuserfailed"))`: `intercept[ApiError](…).code shouldBe "assertuserfailed"`; `backend.assertExhausted()`.
  - `"logout" should "post the csrf token after an account login"`: after the plain login, `TestSession.csrf(), Step.api("action" -> "logout", "token" -> TestSession.CsrfToken)(Reply.json("{}"))`: `logout` succeeds; `backend.assertExhausted()`.

  In `CredentialsSpec`: `Credentials.from(Map("MEDIAWIKI4S_ACCOUNT_USER" -> "ExampleAdmin", "MEDIAWIKI4S_ACCOUNT_PASSWORD" -> "not-a-real-password")) shouldBe Some(Credentials.Account("ExampleAdmin", "not-a-real-password"))`; with the two bot variables also set the result is a `BotPassword`; with only `MEDIAWIKI4S_ACCOUNT_USER` it is `None`; `Credentials.Account("ExampleAdmin", "not-a-real-password").toString shouldBe "Account(ExampleAdmin, ***)"`.

  In `BindingsOracleSpec`: for `r = ClientLogin.firstRequest(Credentials.Account("ExampleAdmin", "not-a-real-password"), "t+\\", "https://example.org/w/api.php")`: `check(r.copy(params = r.params.filterNot(p => Set("username", "password")(p._1))), "clientlogin") shouldBe empty` (the two fields are dynamic parameters, which `paraminfo` does not list); the same for `ClientLogin.continueRequest(Map.empty, "t+\\")`.
- [ ] **Step 2:** Run `sbt "core/testOnly *ClientLoginSpec *CredentialsSpec"`. Expected: does not compile.
- [ ] **Step 3:** Implement `ClientLogin`, the `Account` case, `Session.clientLogin` and the flow. Do not touch the bodies of the bot-password and OAuth 2 logins; the compiler's exhaustivity warnings point at the two matches on `Credentials` that need the new case.
- [ ] **Step 4:** Run `sbt test scalafmtCheckAll`. Expected: PASS; every case of Project 3's `SessionSpec` and `SessionRepairSpec` passes unchanged.
- [ ] **Step 5: Container.** In `docker/mediawiki/setup.sh`, add two lines to the environment file: `export MEDIAWIKI4S_CONTAINER_ADMIN_USER=ExampleAdmin` and `export MEDIAWIKI4S_CONTAINER_ADMIN_PASSWORD=${ADMIN_PASSWORD}`. In `ContainerWiki`, add `def account: Credentials.Account`, built from the two variables, `IllegalStateException` naming the one that is unset. `ClientLoginContainerSpec` (`taggedAs Container`):
  - `"clientlogin" should "log in with the account password"`: `info = ContainerWiki.wiki().session.login(ContainerWiki.account)`: `(info.name, info.anonymous) shouldBe ("ExampleAdmin", false)`.
  - `it should "fail with FAIL on a wrong password"`: `intercept[LoginFailed](wiki.session.login(Credentials.Account("ExampleAdmin", "0" * 32))).result shouldBe "FAIL"`.
  - `it should "log out to an anonymous session"`: after `login` and `logout`, `wiki.session.userInfo.anonymous shouldBe true`.

  Run `scripts/mediawiki-container.sh down; scripts/mediawiki-container.sh up; eval "$(scripts/mediawiki-container.sh env)" && sbt "core/testOnly *ClientLoginContainerSpec *SessionContainerSpec"`. Expected: 3 new tests and Project 3's pass. Run `git grep -nE "PASSWORD=[A-Za-z0-9]" -- docker scripts`. Expected: no output. If the container's `FAIL` or `PASS` has another shape than Step 1 assumes, correct the decoder and the offline case to what the wiki sends.
- [ ] **Step 6:** Commit: `git add core docker && git commit -m "feat: clientlogin as a state machine with a caller-supplied responder"`.

### Task 7: Capability check and `ModuleUnavailable`

**Files:**
- Create: `MAIN/modules/ModuleUnavailable.scala`
- Modify: `MAIN/SiteOps.scala`, `MAIN/query/QueryRun.scala`
- Test: `TEST/modules/ModuleUnavailableSpec.scala`; cases in `TEST/SiteOpsSpec.scala` and `TEST/query/QueryRunSpec.scala`

**Interfaces:**
- Consumes: `ModuleError` (Project 3), `ModuleMeta` (Project 4), `modules.ParamInfo` (Project 1), `Wiki.multiValueLimit`, `ApiRuntime.unsafeCell`, `QueryTestKit.counter` (Project 2).
- Produces:
  ```scala
  // package ua.org.wikimedia.mediawiki4s.modules
  /** The target wiki does not have this module: the extension is absent, or the module is disabled. */
  final case class ModuleUnavailable(path: String) extends ModuleError(s"the wiki does not have the module $path")
  object ModuleUnavailable:
    /** For the `mapError` of an action binding. */
    def fromError(meta: ModuleMeta)(error: WikiError): WikiError
    /** For the decoder of a `meta=` or `list=` binding: throws when the wiki did not recognise the module. */
    def check(meta: ModuleMeta, response: ApiResponse): Unit
    private[mediawiki4s] def unrecognized(response: ApiResponse): Set[String]

  // class SiteOps, added
  def missingModules(modules: Seq[ModuleMeta]): F[Vector[ModuleMeta]]   // those the wiki lacks, in input order
  def require(modules: ModuleMeta*): F[Unit]                            // ModuleUnavailable(path) of the first one missing
  ```
- Rules:
  - `unrecognized`: the strings in `data.values` of every warning whose code is `unrecognizedvalues` and whose module is `query`. The warning's text is never parsed (it is localised).
  - `fromError`: `ApiError` with code `badvalue` and module `main` becomes `ModuleUnavailable(meta.path)` with the original as its cause; anything else is returned unchanged (a `badvalue` of the module itself is a bad parameter value).
  - `check`: throws `ModuleUnavailable(meta.path)` when `unrecognized(response)` contains `meta.name`.
  - `missingModules`: answers come from a `Cell[F, Map[String, Boolean]]` allocated when the `Wiki` is built. Paths without an answer are asked with `modules.ParamInfo(paths*)`, at most `multiValueLimit` paths per request; a path is available when the reply lists a module with that `path`. `require` fails inside `F`.
  - Query engine: after each response of a query that `QueryRun` runs, when `unrecognized(response)` contains the name of a requested prop module or of the generator, the step fails with `ModuleUnavailable("query+" + name)` (the first such name in request order). A value that no requested module has leaves the response as it is.

- [ ] **Step 1: Write the failing tests.** `meta(path, name, group)` = a `ModuleMeta` with those three, prefix `""`, source `"Example"`, every flag false, no parameter. `warn(values*)` = `ApiMessage("unrecognizedvalues", "x", Some("query"), ujson.Obj("values" -> ujson.Arr(values.map(ujson.Str(_))*)))`. `info(paths*)` = `Reply.json` of `{"paraminfo":{"helpformat":"none","modules":[…]}}` with one `{"name":…,"classname":"X","path":…,"prefix":""}` per path.
  - `"fromError" should "turn an unknown action into ModuleUnavailable and keep the cause"`: for `m = meta("wbgetentities", "wbgetentities", ModuleGroup.Action)` and `e = ApiError("badvalue", "x", Some("main"))`: `fromError(m)(e) shouldBe ModuleUnavailable("wbgetentities")`; its `getCause shouldBe e`.
  - `it should "leave a bad value of the module itself and other failures alone"`: `ApiError("badvalue", "x", Some("wbgetentities"))`, `ApiError("missingtitle", "x")` and `HttpError(500, None, "")` are returned unchanged.
  - `"check" should "throw only when the wiki did not recognise this module"`: for `m = meta("query+globaluserinfo", "globaluserinfo", ModuleGroup.Meta)`: `check(m, ApiResponse(ujson.Obj(), List(warn("globaluserinfo")), None, true))` throws `ModuleUnavailable("query+globaluserinfo")`; with `warn("foo")`, with no warning, and with a warning of the same values whose module is `main`, it returns.
  - `"missingModules" should "ask paraminfo once and remember the answers"`: script `Step.api("action" -> "paraminfo", "modules" -> "query+info|wbgetentities", "helpformat" -> "none")(info("query+info"))`: `wiki.site.missingModules(Seq(infoMeta, wbMeta)).map(_.path) shouldBe Vector("wbgetentities")`; a second call gives the same and sends nothing; `backend.assertExhausted()`.
  - `it should "ask in batches of the multi-value limit"`: 51 metas `query+m1` … `query+m51`, two steps whose `modules` hold 50 and 1 paths and answer with all of them: the result is empty; `backend.sent should have size 2`.
  - `"require" should "pass for an available module and fail with ModuleUnavailable"`: after the first script: `wiki.site.require(infoMeta)` returns; `wiki.site.require(infoMeta, wbMeta)` throws `ModuleUnavailable("wbgetentities")`; nothing more was sent.
  - In `QueryRunSpec`: `"a prop the wiki does not have" should "fail the query with ModuleUnavailable"`: `Step.api("action" -> "query", "prop" -> "extracts", "titles" -> "A", "extractsx" -> "1")` answering `{"batchcomplete":true,"warnings":[{"code":"unrecognizedvalues","text":"x","data":{"values":["extracts"]},"module":"query"}],"query":{"pages":[{"pageid":1,"ns":0,"title":"A"}]}}`: `wiki.query.titles(Seq("A")).prop(QueryTestKit.counter("extracts")).pages.all` throws `ModuleUnavailable("query+extracts")`.
  - `it should "fail for a generator the wiki does not have"`: the same warning naming `links` for `wiki.query.generator(QueryTestKit.links).pages.all` throws `ModuleUnavailable("query+links")`.
  - `it should "leave a warning about another value alone"`: Project 2's case with the fixture `/warnings/unrecognizedvalues` (value `foo`) still passes, unchanged.
- [ ] **Step 2:** Run `sbt "core/testOnly *ModuleUnavailableSpec *SiteOpsSpec *QueryRunSpec"`. Expected: does not compile.
- [ ] **Step 3:** Implement `ModuleUnavailable`, the two `SiteOps` methods and the engine rule.
- [ ] **Step 4:** Run `sbt test scalafmtCheckAll`. Expected: PASS, with Project 4's `UserModulesSpec` case "give no users and surface the warning on a wiki without the module" unchanged (a list through `wiki.pager` is not the query engine).
- [ ] **Step 5:** Commit: `git add core && git commit -m "feat: capability check by paraminfo and ModuleUnavailable"`.

### Task 8: Pack projects, `enumsAsString`, shared round-trip tests

**Files:**
- Modify: `build.sbt`, `CG/Snapshot.scala`, `CGT/SnapshotSpec.scala`, `CGT/NameFilesSpec.scala`, `TEST/modules/GeneratedParamsSpec.scala`
- Create: `TEST/modules/GeneratedSetBehaviours.scala`

**Interfaces:**
- Consumes: `SetConfig`, `Snapshot.readConfig`, `Snapshot.write`, `OpenEnums.unmatched` (Project 4); the round-trip cases of `GeneratedParamsSpec` (Project 4, Task 9).
- Produces:
  ```scala
  // build.sbt
  lazy val extWikibase = project.in(file("ext-wikibase")).dependsOn(core % "compile->compile;test->test")
    .settings(integrationSettings, name := "mediawiki4s-ext-wikibase",
      libraryDependencies += "org.scalatest" %% "scalatest" % ScalaTestVersion % Test)
  lazy val extWikimedia = project.in(file("ext-wikimedia")).dependsOn(core % "compile->compile;test->test")
    .settings(integrationSettings, name := "mediawiki4s-ext-wikimedia",
      libraryDependencies += "org.scalatest" %% "scalatest" % ScalaTestVersion % Test)
  // root: add extWikibase, extWikimedia to .aggregate(...)

  // CG/Snapshot.scala: one field added at the end of SetConfig; set.json key "enumsAsString", optional
  enumsAsString: Vector[String] = Vector.empty

  // TEST/modules/GeneratedSetBehaviours.scala, package ua.org.wikimedia.mediawiki4s.modules
  abstract class GeneratedSetBehaviours(set: String, registry: ModuleSet, examples: Vector[ParamsExample])
      extends AnyFlatSpec with Matchers
  // TEST/modules/GeneratedParamsSpec.scala becomes
  class GeneratedParamsSpec extends GeneratedSetBehaviours("core", generated.ModuleRegistry, generated.ModuleRegistryExamples.all)
  ```
- `enumsAsString` lists unprefixed parameter names. `Snapshot.write` applies it after `normalise`: in every kept module, a parameter or templated parameter whose `name` is listed and whose `type` is a list is stored with `"type": "string"` and without `deprecatedvalues` and `internalvalues`. The generator then sees an ordinary string parameter; no generated enum, required argument or example needs a rule of its own.
- `GeneratedSetBehaviours` holds the cases of `GeneratedParamsSpec` that do not name a `core` module (`login`, `logout`) or its size ("a hundred modules or more"), unchanged, reading `/{set}/manifest.json` and `/{set}/modules/{path}.json` from the test classpath; the oracle gets `info("main")` only when the manifest lists `main`, and then with the action Project 4 computes.

- [ ] **Step 1: Write the failing tests.** In `SnapshotSpec` (with Project 4's `raw` module and `config`):
  - `"readConfig" should "read enumsAsString and default it to empty"`: a `set.json` with `"enumsAsString": ["site", "tags"]` gives `Vector("site", "tags")`; the copy of `snapshots/core/set.json` gives `Vector.empty`.
  - `"write" should "record a listed enum as a string and keep the others"`: with `config.copy(enumsAsString = Vector("prop"))`: for `m = Snapshot.read(dir).modules.head`: `(m.parameters(0).name, m.parameters(0).typeName, m.parameters(0).values) shouldBe ("prop", "string", Vector.empty)`; `m.templated.head.typeName shouldBe "enum"`; the text of `modules/query+samples.json` does not contain `"ids"`.
  - `it should "ignore a listed name whose parameter is not an enum"`: with `enumsAsString = Vector("limit")` the stored file equals the one written without the key.

  In `NameFilesSpec`, replace the case "have no line that matches nothing in the core snapshot" by `it should "have no line that matches nothing in any snapshot set"`: `OpenEnums.load().unmatched(allSets) shouldBe empty`, where `allSets` reads every directory beside the directory of the classpath resource `/core/set.json` that holds a `manifest.json`.
- [ ] **Step 2:** Run `sbt "codegen/testOnly *SnapshotSpec *NameFilesSpec"`. Expected: does not compile (`enumsAsString` is not a member of `SetConfig`).
- [ ] **Step 3:** Implement the field and its use in `write`; move the body of `GeneratedParamsSpec` into `GeneratedSetBehaviours`; add the two projects with an empty source tree each.
- [ ] **Step 4:** Run `sbt test scalafmtCheckAll`, then `sbt generateModules` and `git status --short core snapshots`. Expected: PASS with the same number of `core` tests as before; generation changes nothing.
- [ ] **Step 5:** Commit: `git add build.sbt codegen core && git commit -m "feat: pack projects, enumsAsString for sets recorded from a live wiki"`.

### Task 9: Record the Wikibase and Wikimedia snapshots and generate the packs

**Owner action:** provide an operator User-Agent for the crawl in the implementer's environment as `MEDIAWIKI4S_USER_AGENT` (client name, version, and a contact page or address, per the Wikimedia User-Agent policy). It is never written to a file. Without it this task stops at Step 2.

**Files:**
- Create (hand-kept): `snapshots/wikibase/set.json`, `snapshots/wikimedia/set.json`
- Modify: `codegen/src/main/resources/module-names.tsv`, `codegen/src/main/resources/open-enums.tsv`
- Create (recorded): `snapshots/{wikibase,wikimedia}/manifest.json`, `snapshots/{wikibase,wikimedia}/modules/*.json`
- Create (generated): `WB/generated/*.scala`, `WM/generated/*.scala`, `WBT/generated/WikibaseRegistryExamples.scala`, `WMT/generated/WikimediaRegistryExamples.scala`
- Test: `WBT/WikibaseGeneratedSpec.scala`, `WMT/WikimediaGeneratedSpec.scala`

**Interfaces:**
- Consumes: `sbt "snapshotParamInfo {set} {endpoint}"`, `sbt generateModules` (Project 4); `enumsAsString`, `GeneratedSetBehaviours` (Task 8).
- Produces: `ua.org.wikimedia.mediawiki4s.wikibase.generated.WikibaseRegistry` and `ua.org.wikimedia.mediawiki4s.wikimedia.generated.WikimediaRegistry`, each with one `{Module}Params` per module of its set that is not internal.
- `snapshots/wikimedia/set.json`, exactly (no `mediawiki` key: Wikimedia runs weekly branches):
  ```json
  {
    "enumsAsString": ["add", "excludegroup", "group", "remove", "site", "tags"],
    "moduleSources": ["CentralAuth", "GeoData", "Global Usage", "PageImages", "PageViewInfo", "TextExtracts"],
    "output": "ext-wikimedia/src/main/scala/ua/org/wikimedia/mediawiki4s/wikimedia/generated",
    "package": "ua.org.wikimedia.mediawiki4s.wikimedia.generated",
    "registry": "WikimediaRegistry",
    "source": "commons.wikimedia.org",
    "testOutput": "ext-wikimedia/src/test/scala/ua/org/wikimedia/mediawiki4s/wikimedia/generated"
  }
  ```
- `snapshots/wikibase/set.json`: the same keys with `"enumsAsString": ["badges", "fromsite", "language", "languages", "linksite", "site", "sitefilter", "sites", "tags", "tosite"]`, `"moduleSources": ["PropertySuggester", "WikibaseClient", "WikibaseLexeme", "WikibaseQualityConstraints"]`, the `ext-wikibase/…/wikibase/generated` paths, package `ua.org.wikimedia.mediawiki4s.wikibase.generated`, registry `WikibaseRegistry`, source `www.wikidata.org`.
- Lines added to `module-names.tsv` (shown as `path=Name`; in the file a tab separates the two), merged in sort order:
  ```text
  centralauthtoken=CentralAuthToken createlocalaccount=CreateLocalAccount deleteglobalaccount=DeleteGlobalAccount
  globaluserrights=GlobalUserRights query+entityterms=EntityTerms query+geosearch=GeoSearch
  query+globalallusers=GlobalAllUsers query+globalgroups=GlobalGroups query+globalrenamequeue=GlobalRenameQueue
  query+globalrenamestatus=GlobalRenameStatus query+globalusage=GlobalUsage query+globaluserinfo=GlobalUserInfo
  query+globalusers=GlobalUsers query+mostviewed=MostViewed query+pageimages=PageImages query+pageterms=PageTerms
  query+pageviews=PageViews query+siteviews=SiteViews query+wbcontentlanguages=WbContentLanguages
  query+wbentityusage=WbEntityUsage query+wblistentityusage=WbListEntityUsage query+wbsubscribers=WbSubscribers
  query+wikisets=WikiSets setglobalaccountstatus=SetGlobalAccountStatus wbavailablebadges=WbAvailableBadges
  wbcheckconstraintparameters=WbCheckConstraintParameters wbcheckconstraints=WbCheckConstraints
  wbcreateclaim=WbCreateClaim wbcreateredirect=WbCreateRedirect wbeditentity=WbEditEntity
  wbformatentities=WbFormatEntities wbformatvalue=WbFormatValue wbgetclaims=WbGetClaims wbgetentities=WbGetEntities
  wbgraphql=WbGraphQl wblinktitles=WbLinkTitles wblmergelexemes=WblMergeLexemes wbmergeitems=WbMergeItems
  wbparsevalue=WbParseValue wbremoveclaims=WbRemoveClaims wbremovequalifiers=WbRemoveQualifiers
  wbremovereferences=WbRemoveReferences wbsearchentities=WbSearchEntities wbsetaliases=WbSetAliases
  wbsetclaim=WbSetClaim wbsetclaimvalue=WbSetClaimValue wbsetdescription=WbSetDescription wbsetlabel=WbSetLabel
  wbsetqualifier=WbSetQualifier wbsetreference=WbSetReference wbsetsitelink=WbSetSiteLink
  wbsgetsuggestions=WbsGetSuggestions
  ```
- Lines added to `open-enums.tsv` (values that a Wikibase installation's configuration decides): `datatypes<TAB>wb*<TAB>datatype`, `datatypes<TAB>wbparsevalue<TAB>parser`, `entitytypes<TAB>wb*<TAB>new`, `entitytypes<TAB>wbsearchentities<TAB>type`.

- [ ] **Step 1:** Write the two `set.json` files and the lines of the two name files.
- [ ] **Step 2: Record**, one set at a time:

```bash
test -n "$MEDIAWIKI4S_USER_AGENT" || { echo "ask the owner for an operator User-Agent"; exit 1; }
sbt "snapshotParamInfo wikimedia https://commons.wikimedia.org/w/api.php"
sleep 60
sbt "snapshotParamInfo wikibase https://www.wikidata.org/w/api.php"
```

Each command sends two GET requests (`siteinfo`, then `paraminfo` with `main|main+**`) and, only if the wiki returns less than it names, batches of 50 module paths. Expected (counts of 2026-11-30): `wikimedia` 20 module files, among them `query+globaluserinfo.json`, `query+globalusage.json`, `query+pageimages.json`, `query+extracts.json`, `query+coordinates.json`, `query+geosearch.json`, `query+pageviews.json`; `wikibase` 44, among them `wbgetentities.json`, `wbsearchentities.json`, `wbeditentity.json`, `query+entityterms.json`. A command that ends with a `CrawlError` for HTTP 429 or 5xx is not repeated before the `Retry-After` it names, or 5 minutes, has passed, and at most once. A non-empty `droppedKeys` is handled as Project 4's Task 4, Step 6 says.
- [ ] **Step 3: Review what was recorded.** Run:

```bash
python3 - <<'EOF'
import collections, glob, json
seen = collections.defaultdict(set)
for path in glob.glob("snapshots/wiki*/modules/*.json"):
    module = json.load(open(path))
    for p in module.get("parameters", []) + module.get("templatedparameters", []):
        if isinstance(p["type"], list):
            seen[p["name"]].update(map(str, p["type"]))
for name in sorted(seen):
    print(len(seen[name]), name, sorted(seen[name])[:8])
EOF
grep -rnE "https?://|localhost" snapshots/wikibase snapshots/wikimedia
```

Expected: no line for a name of the two `enumsAsString` lists; every listed value is a word of the software (a prop, a sort order, a data type), and the longest list has under 30 values; the `grep` prints nothing. Read every list. A list whose values people define on the wiki (a tag, a wiki, a group, an account, a title) means its parameter name is added to the set's `enumsAsString` and the set is recorded again; a snapshot file is never edited. Then run `git add snapshots/wikibase snapshots/wikimedia && python3 scripts/check-private-strings.py --staged; git restore --staged snapshots/wikibase snapshots/wikimedia`. Expected: no hit.
- [ ] **Step 4: Generate.** Run `sbt generateModules`, then `sbt Test/compile` and `git status --short core`. Expected: 35 `…Params.scala` files and `WikibaseRegistry.scala` under `WB/generated`, 20 and `WikimediaRegistry.scala` under `WM/generated`, one examples file per pack; everything compiles; nothing under `core` changed. A `GenerationError` is fixed where it points (`module-names.tsv`, `open-enums.tsv`, or `enumsAsString` followed by a new recording), never in generated text.
- [ ] **Step 5: Write the tests.** `class WikibaseGeneratedSpec extends GeneratedSetBehaviours("wikibase", WikibaseRegistry, WikibaseRegistryExamples.all)` with these cases added:
  - `"the Wikibase request sides" should "take free-text families as strings"`: `WbSearchEntitiesParams("example", "en").toParams shouldBe Vector("search" -> Single("example"), "language" -> Single("en"))`; `WbGetEntitiesParams().ids("Q101", "Q102").props(WbGetEntitiesParams.Props.Labels).languages("en", "uk").toParams shouldBe Vector("ids" -> Multi(Seq("Q101", "Q102")), "props" -> Multi(Seq("labels")), "languages" -> Multi(Seq("en", "uk")))`.
  - `it should "derive a token write and escape a keyword"`: for ``r = WbEditEntityParams("{}").`new`("item").toRequest``: `(r.action, r.post, r.write, r.token) shouldBe ("wbeditentity", true, true, Some("csrf"))`; `r.params shouldBe Vector("data" -> Single("{}"), "new" -> Single("item"))`.

  `class WikimediaGeneratedSpec extends GeneratedSetBehaviours("wikimedia", WikimediaRegistry, WikimediaRegistryExamples.all)` with:
  - `"the Wikimedia request sides" should "send prefixed names and string families"`: `GlobalUserInfoParams().user("ExampleUser").prop(GlobalUserInfoParams.Prop.Merged, GlobalUserInfoParams.Prop.Editcount).toParams shouldBe Vector("guiuser" -> Single("ExampleUser"), "guiprop" -> Multi(Seq("merged", "editcount")))`; `GlobalUsageParams().site("enwiki").toParams shouldBe Vector("gusite" -> Multi(Seq("enwiki")))`.
  - `it should "know generators and token types"`: `GeoSearchParams().coord("50.45|30.52").radius(1000L).toGeneratorParams shouldBe Vector("generator" -> Single("geosearch"), "ggscoord" -> Single("50.45|30.52"), "ggsradius" -> Single("1000"))`; `GlobalUserRightsParams().toRequest.token shouldBe Some("userrights")`.
- [ ] **Step 6:** Run `sbt test scalafmtCheckAll`. Expected: PASS, the `codegen` case of Task 8 included (no open-enum line is unmatched).
- [ ] **Step 7:** Four commits: `git add snapshots/wikibase/set.json snapshots/wikimedia/set.json codegen && git commit -m "feat: snapshot sets and names for the Wikibase and Wikimedia packs"`; `git add snapshots/wikibase snapshots/wikimedia && git commit -m "chore: paraminfo snapshots of the Wikibase and Wikimedia modules"`; the generated directories of both packs with `chore: generated request sides of the Wikibase and Wikimedia packs`; the two specs with `test: the pack request sides round-trip against their snapshots`. Then run `sbt generateModules` and `git status --porcelain`. Expected: no output.

### Task 10: `ext-wikimedia` response sides

**Files:**
- Create: `WM/{GlobalUserInfo,GlobalUsage,PageImages,Extracts}.scala`, `WM/model/{GlobalUser,GlobalUse,PageImage}.scala`
- Create (recorded, sanitised): `ext-wikimedia/src/test/resources/wikimedia/{globaluserinfo,pageprops}.json`
- Test: `WMT/WikimediaBindingsSpec.scala`, `WMT/WikimediaIntegrationSpec.scala`

**Interfaces:**
- Consumes: `PropModule`, `ApiCall`, `ModuleUnavailable.check`, the engine rule of Task 7; the generated `GlobalUserInfoParams`, `GlobalUsageParams`, `PageImagesParams`, `ExtractsParams`.
- Produces:
  ```scala
  // package ua.org.wikimedia.mediawiki4s.wikimedia.model
  final case class LocalAccount(wiki: String, url: Option[String], editCount: Option[Long],
      registration: Option[Instant], attached: Option[Instant], method: Option[String])   // attached: `timestamp`
  final case class GlobalUser(id: Long, name: String, home: Option[String], registration: Option[Instant],
      locked: Boolean,
      groups: Option[List[String]], rights: Option[List[String]],           // guiprop=groups, rights
      merged: Option[Vector[LocalAccount]], unattached: Option[Vector[LocalAccount]],   // guiprop=merged, unattached
      editCount: Option[Long])                                              // guiprop=editcount
  final case class GlobalUse(title: String, wiki: String,
      url: Option[String], pageId: Option[Long], ns: Option[Int])           // guprop=url, pageid, namespace
  final case class ImageSource(source: String, width: Int, height: Int)
  final case class PageImage(name: Option[String], thumbnail: Option[ImageSource], original: Option[ImageSource])

  // package ua.org.wikimedia.mediawiki4s.wikimedia; each file has `export generated.{Module}Params`
  /** Response tier: fixed (`model.GlobalUser`); None for a name without a global account. CentralAuth. */
  object GlobalUserInfo:
    def apply(params: GlobalUserInfoParams): ApiCall[Option[GlobalUser]]
    def byName(user: String, props: GlobalUserInfoParams.Prop*): ApiCall[Option[GlobalUser]]
  /** Response tier: fixed (`model.GlobalUse`). GlobalUsage. */
  object GlobalUsage:
    def apply(params: GlobalUsageParams = GlobalUsageParams().limitMax()): PropModule["globalusage", Vector[GlobalUse]]
  /** Response tier: fixed (`model.PageImage`). PageImages. */
  object PageImages:
    def apply(params: PageImagesParams = PageImagesParams().limitMax()): PropModule["pageimages", PageImage]
  /** Response tier: fixed: the extract, None for a page without one. TextExtracts. */
  object Extracts:
    def apply(params: ExtractsParams = ExtractsParams().limitMax()): PropModule["extracts", Option[String]]
  ```
- Rules: `GlobalUserInfo`'s request is `ApiRequest("query", ("meta" -> Single("globaluserinfo")) +: params.toParams)`; its decoder first calls `ModuleUnavailable.check(GlobalUserInfoParams.meta, response)`, then reads `query.globaluserinfo`: `missing` gives `None`. `GlobalUse.pageId` and `ns` arrive as JSON strings or numbers and are read from either. `PageImages` reads the page's keys `pageimage`, `thumbnail` and `original`; `Extracts` reads `extract`. Merging across fragments: `GlobalUsage` appends; `PageImages` joins field by field with `orElse`; `Extracts` is `orElse`.

- [ ] **Step 1: Record the fixtures** from `commons.wikimedia.org` with `rec`: `globaluserinfo.json` with `action=query`, `meta=globaluserinfo`, `guiprop=editcount|groups|merged|rights|unattached` and `guiuser=` a name taken from `list=allusers&aulimit=1&auwitheditsonly=1`; `pageprops.json` with `action=query`, `prop=pageimages|extracts|globalusage`, `piprop=name|original|thumbnail`, `pithumbsize=100`, `exintro=1`, `explaintext=1`, `exlimit=max`, `guprop=url|pageid|namespace`, `gulimit=2` and `titles=` a file page that is used on another wiki, a page with text, and `NoSuchPageXyz123`. Sanitise to: user `ExampleUser`, id 1001, home `examplewiki`, registration `2020-01-02T03:04:05Z`, `groups` and `rights` `[]`, `editcount` 42, `merged` two accounts (`examplewiki`, `https://example.org`, editcount 40, method `login`; `example2wiki`, `https://two.example.org`, editcount 2, method `new`), `unattached` `[]`; pages `File:Example.jpg` (pageid 101, ns 6, `pageimage` `Example.jpg`, thumbnail `https://upload.example.org/thumb/Example.jpg/100px-Example.jpg` 100 by 75, original `https://upload.example.org/Example.jpg` 800 by 600, two uses `Example_page` on `en.example.org` with pageid `"201"` and ns `"0"`, `Example_two` on `uk.example.org` with `"202"` and `"4"`), `Example page` (pageid 102, ns 0, extract `Example extract.`) and the missing `Missing page`.
- [ ] **Step 2: Write the failing tests** (`gui(reply)` = `Step.api("action" -> "query", "meta" -> "globaluserinfo", "guiuser" -> "ExampleUser", "guiprop" -> "merged|editcount")(reply)`; `call` = `GlobalUserInfo.byName("ExampleUser", GlobalUserInfoParams.Prop.Merged, GlobalUserInfoParams.Prop.Editcount)`):
  - `"GlobalUserInfo" should "decode a global account with its local accounts"`: for `u = wiki.call(call).get` on the fixture: `(u.id, u.name, u.home, u.locked, u.editCount) shouldBe (1001L, "ExampleUser", Some("examplewiki"), false, Some(42L))`; `u.merged.get.map(a => (a.wiki, a.url, a.editCount, a.method)) shouldBe Vector(("examplewiki", Some("https://example.org"), Some(40L), Some("login")), ("example2wiki", Some("https://two.example.org"), Some(2L), Some("new")))`; `u.unattached shouldBe Some(Vector.empty)`.
  - `it should "give None for a name without a global account"`: `gui(Reply.json("""{"batchcomplete":true,"query":{"globaluserinfo":{"missing":true}}}"""))` gives `None`.
  - `it should "leave unrequested properties empty"`: `{"batchcomplete":true,"query":{"globaluserinfo":{"home":"examplewiki","id":1001,"registration":"2020-01-02T03:04:05Z","name":"ExampleUser"}}}` gives `(groups, rights, merged, unattached, editCount) shouldBe (None, None, None, None, None)`.
  - `it should "fail with ModuleUnavailable on a wiki without CentralAuth"`: `gui(Reply.json("""{"batchcomplete":true,"warnings":[{"code":"unrecognizedvalues","text":"x","data":{"values":["globaluserinfo"]},"module":"query"}],"query":{}}"""))`: `wiki.call(call)` throws `ModuleUnavailable("query+globaluserinfo")`.
  - `"the three props" should "name their modules and send their limits"`: `(GlobalUsage().name, PageImages().name, Extracts().name) shouldBe ("globalusage", "pageimages", "extracts")`; `GlobalUsage().params shouldBe Vector("gulimit" -> Single("max"))`; `Extracts(ExtractsParams().intro().plaintext()).params shouldBe Vector("exintro" -> Flag, "explaintext" -> Flag)`.
  - `it should "decode a row per page in one query"`: `Step.api("action" -> "query", "prop" -> "pageimages|extracts|globalusage", "titles" -> "File:Example.jpg|Example page|Missing page", "pilimit" -> "max", "exlimit" -> "max", "gulimit" -> "max")(Reply.fixture("/wikimedia", "pageprops"))`: for `rows = wiki.query.titles(Seq("File:Example.jpg", "Example page", "Missing page")).prop(PageImages()).prop(Extracts()).prop(GlobalUsage()).pages.all.collect { case PageResult.Found(id, _, _, r, _) => id -> r }.toMap`: `rows(101L).pageimages shouldBe PageImage(Some("Example.jpg"), Some(ImageSource("https://upload.example.org/thumb/Example.jpg/100px-Example.jpg", 100, 75)), Some(ImageSource("https://upload.example.org/Example.jpg", 800, 600)))`; `rows(101L).globalusage shouldBe Vector(GlobalUse("Example_page", "en.example.org", Some("https://en.example.org/wiki/Example_page"), Some(201L), Some(0)), GlobalUse("Example_two", "uk.example.org", Some("https://uk.example.org/wiki/Example_two"), Some(202L), Some(4)))`; `rows(102L).extracts shouldBe Some("Example extract.")`; `(rows(102L).pageimages, rows(102L).globalusage) shouldBe (PageImage(None, None, None), Vector.empty)`.
  - `it should "fail with ModuleUnavailable on a wiki without GlobalUsage"`: the same request with `"prop" -> "globalusage"` only, answering the warning for `globalusage`: `….prop(GlobalUsage()).pages.all` throws `ModuleUnavailable("query+globalusage")`.
  - `"merge" should "append uses and keep the first image and extract"`: `GlobalUsage().merge(Vector(a), Vector(b)) shouldBe Vector(a, b)`; `PageImages().merge(PageImage(Some("A.jpg"), None, None), PageImage(None, None, Some(src))) shouldBe PageImage(Some("A.jpg"), None, Some(src))`; `Extracts().merge(None, Some("x")) shouldBe Some("x")`.
  - `"the bindings" should "send only what the snapshot lists"`: with `info(path)` = `ModuleInfo` read from `/wikimedia/modules/{path}.json`: `ParamInfoOracle.violations("query", params, Seq(info(path))) shouldBe empty` for `GlobalUsage(GlobalUsageParams().limit(2).prop(GlobalUsageParams.Prop.Url, GlobalUsageParams.Prop.Pageid, GlobalUsageParams.Prop.Namespace).filterlocal()).params` with `query+globalusage`, `PageImages(PageImagesParams().prop(PageImagesParams.Prop.Name, PageImagesParams.Prop.Original).thumbsize(100L)).params` with `query+pageimages`, `Extracts(ExtractsParams().intro().plaintext().sentences(2L)).params` with `query+extracts`, and `call.request.params.filterNot(_._1 == "meta")` with `query+globaluserinfo`.

  `WikimediaIntegrationSpec` (`taggedAs Integration`): on `Wiki("commons.wikimedia.org")`: `wiki.site.require(GlobalUserInfoParams.meta, GlobalUsageParams.meta, PageImagesParams.meta, ExtractsParams.meta)` returns; `wiki.call(GlobalUserInfo.byName("NoSuchUserXyz12345")) shouldBe None`; `wiki.query.titles(Seq("Main Page")).prop(Extracts(ExtractsParams().intro().plaintext())).pages.take(1)` is one `Found` page. On `Wiki("www.mediawiki.org")`: `wiki.site.missingModules(Seq(GeoSearchParams.meta, ExtractsParams.meta)).map(_.path) shouldBe Vector("query+geosearch")`.
- [ ] **Step 3:** Run `sbt "extWikimedia/testOnly *WikimediaBindingsSpec"`. Expected: does not compile. Implement the models and the four objects.
- [ ] **Step 4:** Run `sbt test scalafmtCheckAll`. Expected: PASS.
- [ ] **Step 5:** Commit: `git add ext-wikimedia && git commit -m "feat: fixed-tier globaluserinfo, globalusage, pageimages and extracts in the Wikimedia pack"`.

### Task 10a: Global accounts as records

**Files:**
- Modify: `WM/GlobalUserInfo.scala` and its spec under `ext-wikimedia/src/test/`

**Interfaces:**
- Consumes: `wikimedia.model.GlobalUser` (Task 10); `record.AccountRecord` (the spec's "Shared model").
- Produces:
  ```scala
  object GlobalUserInfo:
    /** The global account: `globalId` is the CentralAuth id; `localId` is not known from this module. */
    def toRecord(user: GlobalUser): AccountRecord
  ```
- Rule: `AccountRecord(user.name, localId = None, globalId = Some(user.id), registered = user.registration, editCount = user.editCount)`. An account id inside a `Contributor` is always local, so a caller who needs to match a contributor with a signed-in user compares names, or looks the name up here.

- [ ] **Step 1: Write the failing test** `"GlobalUserInfo.toRecord" should "carry the global id and leave the local id open"`: `GlobalUserInfo.toRecord(GlobalUser(7001L, "ExampleUser", None, Some(Instant.parse("2020-01-02T03:04:05Z")), locked = false, None, None, None, None, Some(420L))) shouldBe AccountRecord("ExampleUser", None, Some(7001L), Some(Instant.parse("2020-01-02T03:04:05Z")), Some(420L))`.
- [ ] **Step 2:** Run the pack's test task for that spec. Expected: does not compile. Implement. Run again. Expected: PASS.
- [ ] **Step 3:** Commit: `git add -A ext-wikimedia && git commit -m "feat: global accounts as account records"`.

### Task 11: `ext-wikibase` response sides

**Files:**
- Create: `WB/{WbGetEntities,WbSearchEntities}.scala`, `WB/model/{WikibaseEntity,WbSearchPage}.scala`
- Create (recorded, sanitised): `ext-wikibase/src/test/resources/wikibase/{entities,search}.json`
- Test: `WBT/WikibaseBindingsSpec.scala`, `WBT/WikibaseIntegrationSpec.scala`

**Interfaces:**
- Consumes: `ApiCall`, `ModuleUnavailable.fromError` (Task 7); the generated `WbGetEntitiesParams`, `WbSearchEntitiesParams` and their `toRequest`.
- Produces:
  ```scala
  // package ua.org.wikimedia.mediawiki4s.wikibase.model
  enum WikibaseEntity:
    case Found(id: String, entityType: String,
        pageId: Option[Long], lastRevId: Option[Long], modified: Option[Instant],     // props=info
        raw: ujson.Obj)                        // labels, descriptions, aliases, claims, sitelinks: as Wikibase sends them
    case Missing(id: Option[String], site: Option[String], title: Option[String])     // whichever was asked for
  final case class WbSearchHit(id: String, label: Option[String], description: Option[String],
      conceptUri: Option[String], matchType: Option[String], matchText: Option[String], raw: ujson.Obj)
  final case class WbSearchPage(hits: Vector[WbSearchHit],
      next: Option[Long])                      // `search-continue`: the value for the `continue` parameter

  // package ua.org.wikimedia.mediawiki4s.wikibase; each file has `export generated.{Module}Params`
  /** Response tier: fixed, carrying the entity as JSON. This pack has no Wikibase datamodel and no typed edits. */
  object WbGetEntities:
    val MaxIds: Int = 50
    def apply(params: WbGetEntitiesParams): ApiCall[Vector[WikibaseEntity]]
    def byIds(ids: Seq[String], props: WbGetEntitiesParams.Props*): ApiCall[Vector[WikibaseEntity]]
  /** Response tier: fixed, one page of hits. Wikibase continues with its own key, so this is not a `PagedCall`. */
  object WbSearchEntities:
    def apply(params: WbSearchEntitiesParams): ApiCall[WbSearchPage]
    def apply(search: String, language: String): ApiCall[WbSearchPage]
  ```
- Rules: both requests are `params.toRequest`; both bindings' `mapError` is `ModuleUnavailable.fromError({Module}Params.meta)`. `WbGetEntities` reads the object `entities` in key order: a value with a `missing` key is `Missing(id, site, title)`, any other is `Found`. `byIds` fails inside `F` with `IllegalArgumentException` for no id and for more than `MaxIds`. `WbSearchEntities` reads the array `search` (`id`, `label`, `description`, `concepturi`, `match.type`, `match.text`) and `search-continue`. Every other `wb*` module is reachable in the raw tier: `wiki.request(WbEditEntityParams(data).id("Q101").toRequest)`.

- [ ] **Step 1: Record the fixtures** from `www.wikidata.org` with `rec`: `entities.json` with `action=wbgetentities`, `ids=Q1|Q999999999999`, `props=info|labels|descriptions`, `languages=en`; `search.json` with `action=wbsearchentities`, `search=universe`, `language=en`, `limit=2`. Sanitise to: entity `Q101` (type `item`, pageid 101, lastrevid 5001, modified `2026-01-02T03:04:05Z`, English label `Example item`, description `an example`), missing `Q102`; hits `Q101` (`Example item`, `an example`, concept URI `http://www.example.org/entity/Q101`, match type `label`, text `Example item`) and `Q103` (`Example item two`); `search-continue` 2; no other host name.
- [ ] **Step 2: Write the failing tests:**
  - `"WbGetEntities" should "tell a found entity from a missing one and keep its content as JSON"`: `Step.api("action" -> "wbgetentities", "ids" -> "Q101|Q102", "props" -> "info|labels")(Reply.fixture("/wikibase", "entities"))` for `WbGetEntities.byIds(Seq("Q101", "Q102"), WbGetEntitiesParams.Props.Info, WbGetEntitiesParams.Props.Labels)`: the result is `Vector(Found("Q101", "item", Some(101L), Some(5001L), Some(t), raw), Missing(Some("Q102"), None, None))` with `raw("labels")("en")("value").str shouldBe "Example item"`.
  - `it should "read a lookup by site and title that found nothing"`: `{"entities":{"-1":{"site":"examplewiki","title":"Missing page","missing":""}},"success":1}` gives `Vector(Missing(None, Some("examplewiki"), Some("Missing page")))`.
  - `it should "fail inside F for no id and for more than 50, sending nothing"`: `wiki.call(WbGetEntities.byIds(Nil))` and the call for 51 ids throw `IllegalArgumentException`; `backend.sent shouldBe empty`.
  - `it should "fail with ModuleUnavailable on a wiki without Wikibase"`: the step answering `{"errors":[{"code":"badvalue","text":"x","module":"main"}]}`: `wiki.call(WbGetEntities.byIds(Seq("Q101")))` throws `ModuleUnavailable("wbgetentities")`.
  - `"WbSearchEntities" should "decode a page of hits and the continuation value"`: `Step.api("action" -> "wbsearchentities", "search" -> "example", "language" -> "en")(Reply.fixture("/wikibase", "search"))`: for `p = wiki.call(WbSearchEntities("example", "en"))`: `p.hits.map(h => (h.id, h.label, h.matchType)) shouldBe Vector(("Q101", Some("Example item"), Some("label")), ("Q103", Some("Example item two"), Some("label")))`; `p.next shouldBe Some(2L)`; a reply without `search-continue` gives `next shouldBe None`.
  - `"the bindings" should "send only what the snapshot lists"`: `ParamInfoOracle.violations("wbgetentities", WbGetEntities.byIds(Seq("Q101"), WbGetEntitiesParams.Props.Info).request.params, Seq(info("wbgetentities"))) shouldBe empty`; the same for `WbSearchEntities(WbSearchEntitiesParams("example", "en").limit(2).continue(2L))` with `wbsearchentities`.

  `WikibaseIntegrationSpec` (`taggedAs Integration`): on `Wiki("www.wikidata.org")`: `wiki.call(WbGetEntities.byIds(Seq("Q1"), WbGetEntitiesParams.Props.Info))` is one `Found` whose `id shouldBe "Q1"`; `wiki.call(WbSearchEntities("universe", "en")).hits should not be empty`. On `Wiki("en.wikipedia.org")`: `wiki.call(WbGetEntities.byIds(Seq("Q1")))` throws `ModuleUnavailable("wbgetentities")`, and `wiki.site.missingModules(Seq(WbGetEntitiesParams.meta)) should have size 1`.
- [ ] **Step 3:** Run `sbt "extWikibase/testOnly *WikibaseBindingsSpec"`. Expected: does not compile. Implement the models and the two objects.
- [ ] **Step 4:** Run `sbt test scalafmtCheckAll`. Expected: PASS.
- [ ] **Step 5:** Commit: `git add ext-wikibase && git commit -m "feat: wbgetentities and wbsearchentities in the Wikibase pack"`.

### Task 12: Coverage report

**Files:**
- Create: `CG/Coverage.scala`, `docs/coverage.md` (generated)
- Modify: `CG/Main.scala`, `build.sbt`, `.github/workflows/build.yml`, `.github/workflows/snapshot-refresh.yml`
- Test: `CGT/CoverageSpec.scala`

**Interfaces:**
- Consumes: `Snapshot.read`, `SnapshotSet`, `ModuleNames.classNameOf`, `GenerationError`, `Main` (Project 4).
- Produces:
  ```scala
  final case class TypedBinding(path: String, tier: String, file: String)      // file relative to the repository root
  final case class SetCoverage(set: String, source: String, mediawiki: String,
      reachable: Int, generated: Int, typed: Vector[TypedBinding])
  object Coverage:
    def of(root: Path, set: SnapshotSet, names: ModuleNames): SetCoverage
    def render(sets: Seq[SetCoverage]): String
  // Main: "coverage" writes docs/coverage.md from every set under snapshots/, sets sorted by name
  ```
  `build.sbt`: `addCommandAlias("coverageReport", "codegen/run coverage")`.
- Rules:
  - `reachable` is the number of modules of the set (internal ones and formats included): each can be called through `wiki.request`. `generated` is the number that are not internal and not of group `format`: each has a `{Module}Params`. `GeneratedSetBehaviours` already proves that the registry of a set lists exactly those.
  - `typed`: the binding directory of a set is the parent of its `output`. Every `.scala` file directly in it with a line `export generated.{Class}Params` is a binding; its tier is the word after the first `Response tier:` in the file, and counts when it is `fixed` or `selected`. `{Class}` must be the class name of a generated module of the set. A binding file without a `Response tier:` line, with a tier other than `raw`, `fixed` or `selected`, or exporting a class the set does not have, is a `GenerationError` naming the file. Bindings are sorted by module path.
  - `render`, exactly this layout, with one row and one section per set (the first two counts of the example row are illustrative):
    ```markdown
    <!-- Generated by `sbt coverageReport` from snapshots/ and the binding files. Do not edit. -->
    # Module coverage

    | Set | Snapshot of | MediaWiki | Modules reachable | With generated parameters | Typed responses |
    |---|---|---|---|---|---|
    | core | stock-container | 1.43.5 | 123 | 115 | 32 |

    Reachable: every module of the set can be called through `wiki.request`. With generated parameters: the module has a `{Module}Params` class. Typed: a binding decodes the response into a fixed or selected model.

    ## core

    | Module | Tier | Binding |
    |---|---|---|
    | `edit` | fixed | `core/src/main/scala/ua/org/wikimedia/mediawiki4s/modules/Edit.scala` |
    ```

- [ ] **Step 1: Write the failing tests** (a temporary root with a copy of Project 4's golden set under `snapshots/sample` whose `set.json` has `"output": "bind/generated"`; `bind/Samples.scala` containing the two lines ``/** Response tier: fixed (`X`). */`` and `export generated.SamplesParams`; `bind/Helper.scala` containing `object Helper`):
  - `"of" should "count reachable, generated and typed modules"`: `Coverage.of(root, set, ModuleNames.parse("")) shouldBe SetCoverage("sample", "hand-made", "1.43.0", 7, 5, Vector(TypedBinding("query+samples", "fixed", "bind/Samples.scala")))`.
  - `it should "not count a raw-tier binding"`: with `Response tier: raw` in `Samples.scala`, `typed shouldBe empty`.
  - `it should "stop at a binding without a tier line or with an unknown class"`: `Samples.scala` without the scaladoc line throws `GenerationError` containing `Samples.scala`; a file exporting `generated.NoSuchParams` throws `GenerationError` containing its name.
  - `"render" should "give the pinned layout, byte for byte and stable"`: for the coverage above, `render(Seq(c))` starts with the comment line and contains `| sample | hand-made | 1.43.0 | 7 | 5 | 1 |` and ``| `query+samples` | fixed | `bind/Samples.scala` |``; `render(Seq(c)) shouldBe render(Seq(c))`; `render(Seq(b, a))` lists the sets as given.
  - `"Main coverage" should "write docs/coverage.md and change nothing on a second run"`.
- [ ] **Step 2:** Run `sbt "codegen/testOnly *CoverageSpec"`. Expected: does not compile. Implement `Coverage`, the `coverage` branch of `Main.main` and the alias.
- [ ] **Step 3:** Run `sbt coverageReport`, then `grep -E "^\| (core|wikibase|wikimedia) " docs/coverage.md | awk -F'|' '{print $2, $7}'`. Expected: `core 32`, `wikibase 2`, `wikimedia 4`. The 32 are: `categorymembers`, `revisions`, `imageinfo`, `paraminfo`, `info`, `categoryinfo`, `embeddedin`, `siteinfo`, `edit`, `upload`, `links`, `templates`, `images`, `categories`, `langlinks`, `users`, `allusers`, `usercontribs`, and the 14 of Tasks 3 to 5. A `GenerationError`, or a missing module, names a binding file that lacks its export or its tier line: fix that file.
- [ ] **Step 4: CI.** In the job `generated` of `build.yml`, run `sbt -Dsbt.color=false coverageReport` after `generateModules` and before the step that fails on a difference, and extend that step's message with "or 'sbt coverageReport'". In `snapshot-refresh.yml`, run `sbt -Dsbt.color=false coverageReport` after `generateModules` and add `docs/coverage.md` to the `git add` of its last step.
- [ ] **Step 5:** Run `sbt test scalafmtCheckAll`. Expected: PASS.
- [ ] **Step 6:** Two commits: `git add codegen build.sbt .github/workflows && git commit -m "feat: coverage report of modules reachable, generated and typed"`; `git add docs/coverage.md && git commit -m "chore: generated coverage report"`. Then run `sbt generateModules coverageReport && git status --porcelain docs core ext-wikibase ext-wikimedia`. Expected: no output.

### Task 12a: The shared model as its own artifact

**Files:**
- Create: `model/` (sbt project; sources moved, none written)
- Move: `core/src/main/scala/ua/org/wikimedia/mediawiki4s/title/` and `…/record/` to `model/src/main/scala/ua/org/wikimedia/mediawiki4s/`
- Modify: `build.sbt`
- Delete: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/record/SharedModelPuritySpec.scala`

**Interfaces:**
- Consumes: the shared model of Project 2 (packages `title` and `record`, free of sttp and of the `api`, `query`, `session`, `modules` and `model` packages).
- Produces: sbt project `model` with `name := "mediawiki4s-model"`, whose only library dependency is `"com.lihaoyi" %% "upickle"` at the version `core` resolves today (read it with `sbt "core/dependencyTree"`); `core.dependsOn(model)`; `model` in the root aggregate. Package names do not change, so no import changes anywhere. It is the eighth published artifact: Tasks 13, 14 and 16 list it with the other seven. Later modules for dumps and database access depend on it and not on `core`.

- [ ] **Step 1:** Add the project to `build.sbt` and move the two folders with `git mv`. Tests stay in `core`, which sees the model through its dependency.
- [ ] **Step 2:** Run `sbt -Dsbt.color=false model/compile`. Expected: success. A failure here names an import the purity test of Project 2 did not catch; move that code to `core`, not the dependency to `model`.
- [ ] **Step 3:** Run `sbt "model/dependencyTree"`. Expected: no `sttp` artifact in the output.
- [ ] **Step 4:** Delete `SharedModelPuritySpec` (compiling `model` without sttp now enforces the rule). Run `sbt -Dsbt.color=false test scalafmtCheckAll`. Expected: all pass.
- [ ] **Step 5:** Commit: `git add -A && git commit -m "build: the shared model (title, record) as its own artifact"`.

### Task 13: Publish settings and the consumer smoke project

**Owner action:** confirm the licence (this plan assumes Apache License 2.0) and the organisation `ua.org.wikimedia` (it needs a verified namespace on the Central Portal, see Task 15). With another choice, the two values of Step 2 change and nothing else does.

**Files:**
- Modify: `project/build.properties`, `project/plugins.sbt`, `build.sbt`, `.github/workflows/build.yml`
- Create: `LICENSE`, `smoke/build.sbt`, `smoke/project/build.properties`, `smoke/src/main/scala/smoke/Smoke.scala`

**Interfaces:**
- Produces: versions from git tags (sbt-dynver); the POM settings; the job `smoke` (id and name) of the `Build` workflow.
- `project/build.properties`: `sbt.version = 1.13.1` (sbt-ci-release 1.12.1 publishes through the Central Portal and needs sbt 1.11 or later; sbt 2 is not used because sbt-tasty-mima is published for sbt 1 only). `project/plugins.sbt`: `addSbtPlugin("com.github.sbt" % "sbt-ci-release" % "1.12.1")`.
- `build.sbt`: the line `ThisBuild / version := "0.1.0-SNAPSHOT"` is deleted; `ProjectUrl` and `OrgAccount` are string values copied from `UserAgent.Default`:
  ```scala
  inThisBuild(List(
    organization := "ua.org.wikimedia",
    homepage := Some(url(ProjectUrl)),
    licenses := List(License.Apache2),
    developers := List(Developer(OrgAccount, OrgAccount, "", url(s"https://github.com/$OrgAccount"))),
    scmInfo := Some(ScmInfo(url(ProjectUrl), s"scm:git:$ProjectUrl.git")),
    versionScheme := Some("early-semver"),
    scalacOptions ++= Seq("-java-output-version", "17")
  ))
  ```
  `publish / skip := true` on `root` and `codegen`. One `description` per published project: `core` "MediaWiki Action API client for Scala 3: request pipeline, query engine, session and typed module bindings"; `testkit` "Scripted sttp backend and fixtures for testing code that uses mediawiki4s"; `cats` "fs2 streams and a cats-effect runtime for mediawiki4s"; `zio` "ZIO streams and runtime for mediawiki4s"; `pekko` "Pekko Streams sources for mediawiki4s"; `extWikibase` "Wikibase modules for mediawiki4s, generated from a wikidata.org snapshot"; `extWikimedia` "Wikimedia extension modules for mediawiki4s, generated from a commons.wikimedia.org snapshot".
- `smoke/` is its own build, not a project of the root build: `scalaVersion := sys.props("smoke.scala")`, one dependency `"ua.org.wikimedia" %% s"mediawiki4s-$m" % sys.props("smoke.version")` for each of `core`, `testkit`, `cats`, `zio`, `pekko`, `ext-wikibase`, `ext-wikimedia`, and the same `sbt.version`. `Smoke.scala` has `@main def smoke(): Unit`, uses only public API, and:
  1. runs `wiki.query.titles(Seq("Example page")).prop(Info()).pages.all` on `Wiki(TestWiki.config, ScriptedBackend.sync(Step.api("action" -> "query", "prop" -> "info", "titles" -> "Example page")(Reply.json("""{"batchcomplete":true,"query":{"pages":[{"pageid":101,"ns":0,"title":"Example page","lastrevid":5001}]}}"""))))` and requires that the rows' `info.lastrevid` are `Vector(Some(5001L))` (a named-tuple field read from outside the library);
  2. builds, without running them, `Move("A", "B", "r")`, `GlobalUserInfo.byName("ExampleUser")` and `WbGetEntities.byIds(Seq("Q101"))`, and imports `cats.syntax.{*, given}`, `zio.syntax.{*, given}` and `pekko.syntax.*` of the library;
  3. prints `smoke ok`.

- [ ] **Step 1:** Bump sbt, add the plugin, run `sbt -Dsbt.color=false test scalafmtCheckAll`. Expected: PASS on sbt 1.13.1. If a plugin of the build fails to load, raise that plugin to its latest release for sbt 1 and say so in the commit message.
- [ ] **Step 2:** Add the settings and `LICENSE` (the unmodified text of the Apache License, Version 2.0, without an appendix). Run `sbt -Dsbt.color=false "print core/version" core/makePom` and read the POM under `core/target`. Expected: a version derived from git (`0.0.0+…-SNAPSHOT` without a tag); the POM has `groupId` `ua.org.wikimedia`, `artifactId` `mediawiki4s-core_3`, `name`, `description`, `url`, one licence, `scm`, and one developer whose `id` and `name` are `{org-account}`; `grep -c "@" core/target/scala-*/mediawiki4s-core_3-*.pom` prints 0.
- [ ] **Step 3: The version follows the tag.** Run `git tag v0.0.0-probe && sbt -Dsbt.color=false "print core/version"; git tag -d v0.0.0-probe`. Expected: `0.0.0-probe`, followed by a `+…` suffix while the working tree has uncommitted changes. The tag is local and is deleted in the same command; it is never pushed.
- [ ] **Step 4: Write `smoke/`** and run:

```bash
sbt -Dsbt.color=false 'set ThisBuild / version := "0.0.0-SMOKE"' publishLocal
S=$(sbt -Dsbt.color=false -error "print core/scalaVersion" | tail -1)
(cd smoke && sbt -Dsbt.color=false -Dsmoke.scala="$S" -Dsmoke.version=0.0.0-SMOKE run)
(cd smoke && sbt -Dsbt.color=false -Dsmoke.scala=3.10.1 -Dsmoke.version=0.0.0-SMOKE run)
(cd smoke && sbt -Dsbt.color=false -Dsmoke.scala=3.7.4 -Dsmoke.version=0.0.0-SMOKE compile)
rm -r ~/.ivy2/local/ua.org.wikimedia
```

Expected: eight artifacts published locally; `smoke ok` twice (`3.10.1` stands for the newest Scala 3 release on the day; when the build itself is on it, the second run repeats the first); the third command (`3.7.4` stands for any minor older than the build's) fails with the compiler's message that a TASTy file was produced by a more recent release, which is what a consumer on an older minor sees. Note the message's first line for the README of Task 16.
- [ ] **Step 5: Job `smoke`** in `build.yml`, beside `build`: the same triggers, `permissions: contents: read`, pinned actions and Java setup, `timeout-minutes: 30`, checkout with `fetch-depth: 0` and `persist-credentials: false`, no secret; `strategy.matrix.scala: ["build", "3.10.1"]`; steps: the `publishLocal` command of Step 4; a step that resolves `build` to the value of `core/scalaVersion`; `sbt -Dsmoke.scala=… -Dsmoke.version=0.0.0-SMOKE run` in `smoke`.
- [ ] **Step 6:** Run `sbt test scalafmtCheckAll` and the YAML check of Project 4's Task 13, Step 4. Expected: PASS; `grep -n "secrets\." .github/workflows/build.yml` prints nothing.
- [ ] **Step 7:** Commit: `git add project build.sbt LICENSE smoke .github/workflows/build.yml && git commit -m "build: publish settings, versions from tags, and a consumer smoke project"`.

### Task 14: Compatibility gates and the policy

**Files:**
- Modify: `project/plugins.sbt`, `build.sbt`, `.github/workflows/build.yml`
- Create: `docs/compatibility.md`

**Interfaces:**
- Produces: the alias `compatCheck`; the job `compat` (id and name); the baseline switch.
- `project/plugins.sbt`: `addSbtPlugin("com.typesafe" % "sbt-mima-plugin" % "1.2.1")`, `addSbtPlugin("ch.epfl.scala" % "sbt-tasty-mima" % "1.4.0")`.
- `build.sbt`:
  ```scala
  // The last released version. None until the first release; Task 15 sets it.
  val CompatBaseline: Option[String] = sys.props.get("mediawiki4s.compat.baseline").orElse(None)
  lazy val compatSettings = Seq(
    mimaPreviousArtifacts := {
      val (org, module) = (organization.value, moduleName.value)
      CompatBaseline.map(version => org %% module % version).toSet
    },
    tastyMiMaPreviousArtifacts := mimaPreviousArtifacts.value,
    tastyMiMaVersionOverride := Some("1.4.1"),
    tastyMiMaTastyQueryVersionOverride := Some("1.10.0"),
    tastyMiMaConfig ~= (_.withMoreArtifactPrivatePackages(java.util.Arrays.asList("ua.org.wikimedia.mediawiki4s")))
  )
  addCommandAlias("compatCheck", "mimaReportBinaryIssues; tastyMiMaReportIssues")
  ```
  `compatSettings` goes on `core`, `testkit`, `cats`, `zio`, `pekko`, `extWikibase`, `extWikimedia`. With an empty set both tasks succeed ("mimaPreviousArtifacts is empty, not analyzing binary compatibility"). `tasty-query` 1.10.0 reads TASTy up to Scala 3.10; a build on a newer Scala raises that override to the release that names it.
- `docs/compatibility.md` states, in this order:
  1. **Versions.** Every artifact of a release has the same version; a classpath holds them at one version. `private[mediawiki4s]` members are the interface between the artifacts and are not covered by anything below.
  2. **Scheme.** `early-semver`. Before `1.0.0`, `0.y.z` to `0.y.(z+1)` is binary and TASTy compatible and `0.(y+1).0` may break; from `1.0.0`, only a new major version may break.
  3. **What "typed" promises.** A generated `{Module}Params` method sends the wire name and the value form that the set's snapshot documents; it does not promise that the target wiki accepts them (`wiki.site.require` answers that). A fixed-tier field that is not `Option` was present in every recorded response of the request the binding sends; an `Option` field is `None` when the property was not requested or the server left it out; unknown keys are ignored. A selected-tier row has exactly the selected fields.
  4. **What the gates see.** MiMa compares class files; TASTy-MiMa compares signatures as the compiler sees them. A named tuple erases to a tuple, so a renamed, added or retyped field of a selected row is invisible to MiMa: TASTy-MiMa reports it, and the compile-time tests of Project 2 fail first.
  5. **What a snapshot refresh may change in a compatible release:** add a module, a parameter method, an enum case, a known case of an open enum; change scaladoc; mark something deprecated. **What waits for a breaking version:** a removed or renamed module, method or enum case; a setter whose argument type changed (a closed enum that became open included); a parameter that became required. Until then the refresh pull request stays open, and a parameter the snapshot lost stays reachable with `param(wireName, value)`.
  6. **Not promised:** source compatibility (a new enum case can make a `match` without a default non-exhaustive; a new field of a fixed-tier case class is a breaking change and is made only in a breaking version, which is why those models carry `Option` fields and, where the payload varies, `raw`); what a wiki answers; `codegen`, `examples`, `smoke`, the layout of `snapshots/`.
  7. **Platforms.** Built with the Scala version of `build.sbt`; a consumer needs that minor or a newer one. Java 17 or later. No Scala.js, no Scala Native. MediaWiki 1.43 or later for `core`.

- [ ] **Step 1:** Add the plugins, the settings and the alias. Run `sbt -Dsbt.color=false compatCheck`. Expected: success, with the "is empty" line for each of the eight projects.
- [ ] **Step 2: Publish a probe baseline.** Run `sbt -Dsbt.color=false 'set ThisBuild / version := "0.0.0-PROBE"' publishLocal`. Create a throw-away branch `compat-probe`; nothing of it is kept.
- [ ] **Step 3: A named-tuple change.** In `MAIN/modules/Info.scala`, change the label of the `talkid` field to `"talkpageid"` (its key stays `talkid`). Run `sbt -Dsbt.color=false -Dmediawiki4s.compat.baseline=0.0.0-PROBE core/mimaReportBinaryIssues`. Expected: success (MiMa does not see it). Run `sbt -Dsbt.color=false -Dmediawiki4s.compat.baseline=0.0.0-PROBE core/tastyMiMaReportIssues`. Expected: FAIL with an `IncompatibleTypeChange` that names `Info.talkid`. If instead it stops with "TASTy signature has wrong version", raise `tastyMiMaTastyQueryVersionOverride` to the tasty-query release that supports the build's Scala and repeat; if no such release exists, record that in `docs/compatibility.md` under point 4, leave the task `tastyMiMaReportIssues` out of `compatCheck`, and report it. Run `git checkout -- core`.
- [ ] **Step 4: An addition.** Add the value `"example-added"` to the `type` list of the parameter `dir` in `snapshots/core/modules/query+allcategories.json`, run `sbt generateModules`, then `sbt -Dsbt.color=false -Dmediawiki4s.compat.baseline=0.0.0-PROBE compatCheck`. Expected: success. Run `git checkout -- core snapshots`.
- [ ] **Step 5: A removed enum case.** Remove the value `"descending"` from the same list, run `sbt generateModules`, then the same `compatCheck`. Expected: FAIL; MiMa's report names `AllCategoriesParams` and `Descending`, and TASTy-MiMa's a `MissingTermMember` for `AllCategoriesParams.Dir.Descending`. (If a binding of the tree uses that case, compilation fails first, which is Project 4's gate; pick an enum value of a module without a hand-written binding.) Run `git checkout -- core snapshots`, delete the branch, and run `rm -r ~/.ivy2/local/ua.org.wikimedia`.
- [ ] **Step 6: Job `compat`** in `build.yml`, beside `build`, with the same triggers, permissions, pins and setup, no secret: one step `sbt -Dsbt.color=false compatCheck`. Because `Snapshot refresh` dispatches `Build` on its branch, a refresh that breaks compatibility fails this job in its pull request.
- [ ] **Step 7:** Write `docs/compatibility.md`. Run `sbt test scalafmtCheckAll`. Expected: PASS.
- [ ] **Step 8:** Commit: `git add project build.sbt .github/workflows/build.yml docs/compatibility.md && git commit -m "build: MiMa and TASTy-MiMa gates and the compatibility policy"`.

### Task 15: Release workflow

**Files:**
- Create: `.github/workflows/release.yml`, `docs/releasing.md`
- Modify (after the first release): `build.sbt`

**Interfaces:**
- Produces: the workflow `Release` with one job `release`; the procedure the owner follows.
- `release.yml`:
  - `on: push: tags: ["v[0-9]+.[0-9]+.[0-9]+"]`; nothing else starts it. `permissions: contents: read`. `concurrency` group `release`, never cancelled.
  - Job `release`: `if: github.event.repository.fork == false`; `environment: release`; `runs-on: ubuntu-latest`; `timeout-minutes: 60`. Checkout with `fetch-depth: 0` and `persist-credentials: false`; Java and sbt as in `build.yml`; every action pinned by SHA.
  - Steps, in order: `git merge-base --is-ancestor "$GITHUB_SHA" origin/main` (the tag is on `main`); `sbt -Dsbt.color=false scalafmtCheckAll test compatCheck`; `sbt -Dsbt.color=false generateModules coverageReport` followed by `test -z "$(git status --porcelain)"`; then `sbt -Dsbt.color=false ci-release` with `PGP_PASSPHRASE`, `PGP_SECRET`, `SONATYPE_USERNAME` and `SONATYPE_PASSWORD` from `secrets` and `CI_SONATYPE_RELEASE: sonaUpload`. The four secrets appear on that one step and nowhere else.
  - A header comment in the style of `private-strings.yml`: what starts the job; that the secrets belong to the environment `release`, whose protection rule makes the job wait for the owner's approval; that a fork has neither the environment nor the secrets and is refused by the `if`; that the upload is not published automatically.
- `docs/releasing.md`, in two parts. "Once" lists the owner's set-up; "Each release" lists: the checks to see green on `main` (`build`, `generated`, `smoke`, `compat`, `private-strings`); the tag to push; the approval; the deployment to inspect and publish in the Central Portal; the pull request that raises `CompatBaseline`; the change notes, which list every removed or retyped generated member of a breaking version.

**Owner actions** (all in `docs/releasing.md`; none is performed by the implementer):
1. Register and verify the namespace `ua.org.wikimedia` on the Central Portal (a DNS record on the organisation's domain), or name another verified namespace for Task 13.
2. Create a signing key used for this project only, whose user id names the project and not a person, and publish its public part to a key server.
3. Create a Central Portal user token.
4. Create the GitHub environment `release` with a required reviewer, restricted to tags `v*`, and add the four secrets to it. Add a tag ruleset that lets only maintainers create `v*` tags.
5. Add `smoke`, `compat` and `generated` to the required checks of the branch ruleset.
6. For a release: push the tag `v{version}` on a commit of `main`, approve the job, inspect the deployment in the Central Portal, publish it or drop it.

- [ ] **Step 1:** Look up the SHA pins as Project 0's Task 1, Step 1 does and write `release.yml`.
- [ ] **Step 2:** Run the YAML check, then `grep -c "secrets\." .github/workflows/release.yml` and `grep -nE "pull_request|workflow_dispatch|schedule" .github/workflows/release.yml`. Expected: the file parses; 4; no output.
- [ ] **Step 3:** Run the job's gate commands locally: `sbt -Dsbt.color=false scalafmtCheckAll test compatCheck` and `sbt -Dsbt.color=false generateModules coverageReport && test -z "$(git status --porcelain core ext-wikibase ext-wikimedia docs)"`. Expected: all succeed.
- [ ] **Step 4:** Write `docs/releasing.md`. Commit: `git add .github/workflows/release.yml docs/releasing.md && git commit -m "ci: release from a tag through the protected release environment"`.
- [ ] **Step 5 (after the owner reports that `0.1.0` is on Maven Central):** On a branch `compat-baseline-0.1.0`, change `.orElse(None)` to `.orElse(Some("0.1.0"))` in `CompatBaseline`. Run `sbt -Dsbt.color=false compatCheck`. Expected: success, now with a comparison against `0.1.0` for each of the seven artifacts. Commit: `build: check compatibility against 0.1.0`, and hand the branch to the owner. Until this step, the first release has no baseline and nothing is promised about it.

### Task 16: Documentation

**Files:**
- Create: `README.md`, `docs/migration-from-legacy.md`, `docs/mediawiki-client-code-entry.md`, `EX/{QuickStart,Streaming,LoginAndEdit,Tiers,Migration}.scala`, `examples/src/test/scala/ua/org/wikimedia/mediawiki4s/examples/DocSnippetsSpec.scala`
- Modify: `build.sbt`, `CLAUDE.md`, `CONTRIBUTING.md`

**Interfaces:**
- Consumes: the public API of every earlier task and project.
- Produces: `lazy val examples = project.in(file("examples")).dependsOn(core % "compile->compile;test->test", cats, extWikibase, extWikimedia).settings(name := "mediawiki4s-examples", publish / skip := true, Test / fork := true, Test / baseDirectory := (ThisBuild / baseDirectory).value, libraryDependencies += "org.scalatest" %% "scalatest" % ScalaTestVersion % Test)`, aggregated by `root`.
- `DocSnippetsSpec` reads `README.md` and `docs/migration-from-legacy.md` from the working directory. A block is the text between a line ```` ```scala ```` and the next ```` ``` ````. A block is covered when its lines, with trailing spaces removed and its common indentation dropped, occur as consecutive lines (compared the same way) in one file under `examples/src/main/scala`.
- `README.md` has these second-level headings, in this order: `Install`, `Quick start`, `Streaming`, `Logging in and editing`, `Three response tiers`, `Extension packs`, `Etiquette defaults`, `Compatibility`, `Not in scope`.
  - *Before the first heading:* what the library is, in three sentences: a Scala 3 client for the MediaWiki Action API; every module is reachable, the most used are typed; protocol concerns are handled once.
  - *Install:* the eight coordinates, the Scala and Java minimum, and the compiler message of Task 13, Step 4 with what it means.
  - *Quick start:* one block of at most 20 lines, `Identity`, from `EX/QuickStart.scala`: `Wiki("commons.wikimedia.org")`; `wiki.query.generator(CategoryMembers(…)).prop(Info()).prop(Revisions(Revisions.ids ++ Revisions.timestamp)).pages.take(10)`; a `match` on `PageResult.Found` that reads `row.info.lastrevid` and `row.revisions.head.timestamp`; `wiki.pages.text("…")`.
  - *Streaming:* one block from `EX/Streaming.scala`: `import ua.org.wikimedia.mediawiki4s.cats.syntax.{*, given}` and `wiki.pager(CategoryMembers("…")).stream`; one sentence each for `zstream` and `source`.
  - *Logging in and editing:* one block from `EX/LoginAndEdit.scala`: `Credentials.fromEnv`, `wiki.session.login`, `wiki.pages.edit(title, summary)(transform)`, a `case EditError.Conflict`, and `WikiConfig(dryRun = true)`; the three pairs of credential variables; one sentence on `clientLogin` and its responder.
  - *Three response tiers:* raw (`wiki.request(ApiRequest(…))` and `{Module}Params.toRequest`), fixed, selected, one block from `EX/Tiers.scala`; a link to `docs/coverage.md`.
  - *Extension packs:* the two artifacts, what each types, `wiki.site.require`, `ModuleUnavailable`, that a pack describes Wikidata or Commons on the day of its snapshot, and that Wikibase edits and a datamodel are not provided.
  - *Etiquette defaults:* `maxlag=5`; one request at a time per wiki (up to 3); 10 s between writes; retries with back-off and `Retry-After`; `assert=user` once logged in; the default User-Agent names only the project, and an operator sets `MEDIAWIKI4S_USER_AGENT`, for example `ExampleBot/1.0 (https://example.org/ExampleBot; bot@example.org)`; the warning when it is missing on a Wikimedia host; `{{bots}}` and `{{nobots}}` exclusion is the caller's responsibility.
  - *Compatibility:* two sentences and a link to `docs/compatibility.md`. *Not in scope:* the list of this plan's Global Constraints.
- `docs/migration-from-legacy.md`: one section per row, the old shape in words, the new call as a block from `EX/Migration.scala`. No legacy code is copied and no person is named.

  | Legacy pattern | New call |
  |---|---|
  | a bot obtained per host from a process-wide cache, logged in from `SCALAWIKI_LOGIN` and `SCALAWIKI_PASSWORD` | `Wiki(host)` or `Wiki(config, backend)`, then `wiki.session.login(Credentials.fromEnv.get)`; a bot password in `MEDIAWIKI4S_BOT_USER` and `MEDIAWIKI4S_BOT_PASSWORD` |
  | a generator (`categorymembers`, `embeddedin`) with `info`, `revisions` and `imageinfo`, accumulated in memory | `wiki.query.generator(CategoryMembers(…)).prop(Info()).prop(Revisions(…)).prop(ImageInfo(…)).pages`, as a pager or a stream |
  | ids first, then details in hand-made slices of 50 | `wiki.query.pageIds(ids).prop(…).pages`: batched by 50, or 500 with `apihighlimits` |
  | a cheap listing of page id, revision id and timestamp to detect changes | `wiki.pages.revisionIds(generator)` |
  | page ids absent from an answer treated as deleted | `wiki.pages.exists(titles)`, or `PageResult.Missing` from `wiki.query.pageIds(ids).pages` |
  | the text of one page, or of a batch | `wiki.pages.text(title)`, `wiki.pages.texts(titles)` |
  | the whole history of a page | `wiki.pager(Revisions.history(title, fields)).take(n)` |
  | whole-page replacement, with or without conflict parameters | `wiki.pages.save(title, text, summary)`; read-modify-write with `wiki.pages.edit(title, summary)(transform)` |
  | a new section on a talk page | `wiki.pages.addSection(title, heading, text, summary)` |
  | upload of a local file with a hard-coded media type | `wiki.pages.upload(fileName, bytes, text, comment)`, `UploadOptions(ignoreWarnings = true)` |
  | user lookups and contributions | `Users.byNames`, `UserContribs.byUser`, `AllUsers` through `wiki.pager` |
  | `globaluserinfo` | `GlobalUserInfo.byName` from `mediawiki4s-ext-wikimedia` |
  | subcategories; pages that transclude a template; links and language links | `CategoryMembers` with the `type` case `CategoryMembersParams.Type.Subcat`; `EmbeddedIn(title)`; `Links()`, `LangLinks()` as props |
  | a hand-built parameter map posted directly | `wiki.request(ApiRequest(action, params*))` |
  | a response cache around the bot | none in the library: cache in the caller, keyed by `wiki.pages.revisionIds` |
  | process-wide switches for dry run and write limits | `WikiConfig(dryRun = true)`, `writeInterval`, `maxConcurrent` |
  | `assert=bot` on every write | `WikiConfig(assertAs = AssertAs.Bot)`; the default is `user` |
- `docs/mediawiki-client-code-entry.md`: the text of an entry for the "API:Client code" page of mediawiki.org, as wikitext in a fenced block: the name, `{project-url}`, "Scala 3", "Apache-2.0", the minimum MediaWiki version 1.43, and one sentence of description; above the block, the sentence "For the owner to post; not posted by an agent."

**Owner action:** post the entry on mediawiki.org after the first release.

- [ ] **Step 1: Write the failing test.** `DocSnippetsSpec`:
  - `"README.md" should "have its sections in order"`: the second-level headings equal the list above.
  - `it should "have a quick start of at most 20 lines"`: the first block under `## Quick start` has at most 20 lines.
  - `"every Scala block of README.md" should "be compiled example code"`: every block is covered; the test names the first uncovered block by its first line.
  - `"every Scala block of the migration guide" should "be compiled example code"`: the same for `docs/migration-from-legacy.md`, which has at least 17 blocks.
  - `"the documents" should "name no secret and no real contact"`: neither file matches `(?i)password\s*=\s*"[^"]`, and every match of `[\w.+-]+@[\w-]+\.[\w.]+` in them ends with `@example.org`.
- [ ] **Step 2:** Run `sbt "examples/testOnly *DocSnippetsSpec"`. Expected: FAIL (`README.md` not found).
- [ ] **Step 3:** Add the project; write the five example files so that each documented call compiles (a method per snippet; nothing runs); write the README and the guide by copying their blocks out of those files; write the entry.
- [ ] **Step 4: `CLAUDE.md`** (`GEMINI.md` and `QWEN.md` are symlinks and follow it).
  - **Privacy rules:** release secrets live only in the environment `release`; the POM names `{org-account}` only; a snapshot recorded from a live wiki stores no on-wiki names (`enumsAsString`); an operator contact is needed to crawl Wikimedia and never enters a file.
  - **Build & Development Commands:** add `sbt coverageReport`, `sbt compatCheck`, the smoke commands of Task 13, and `sbt "snapshotParamInfo wikimedia https://commons.wikimedia.org/w/api.php"`.
  - **Modules:** add `ext-wikibase`, `ext-wikimedia`, `examples` (unpublished) and `smoke` (its own build).
  - **Layering:** the capability check and `ModuleUnavailable`; `clientLogin`; that pack bindings follow the same shape as core's.
  - **Adding a New API Action:** add a fourth step: run `sbt coverageReport` and commit `docs/coverage.md` alone; for an extension module, the set it belongs to and how to record it.
  - **Testing:** `GeneratedSetBehaviours`, `DocSnippetsSpec`, the jobs `smoke` and `compat`.
  - **Roadmap:** the six projects are complete; the section becomes one sentence pointing at the design and `docs/compatibility.md`.
  - **Known gaps:** remove "no `clientlogin`", "only `edit` and `upload` are typed writes" and "extension modules and Wikimedia snapshots are Project 5". Keep or add: no OAuth 2 authorisation-code flow; an upload holds the file in memory; no `{{bots}}` check; no response cache; `searchinfo` and a Wikibase datamodel are raw; a pack reflects one wiki's configuration on one day; JVM only.
- [ ] **Step 5: `CONTRIBUTING.md`.** New section "Extension packs" after "Generated code": the two sets and what `moduleSources` and `enumsAsString` mean; the refresh procedure (the commands and rules of Task 9, Steps 2 and 3; who may run it; never from CI); the review of recorded values. New sections "Compatibility" and "Releasing", each two sentences and a link. In "CI", add the jobs `smoke` and `compat` and the workflow `Release`. In "Tests that write", add `MEDIAWIKI4S_CONTAINER_ADMIN_USER`, `MEDIAWIKI4S_CONTAINER_ADMIN_PASSWORD`, `MEDIAWIKI4S_ACCOUNT_USER` and `MEDIAWIKI4S_ACCOUNT_PASSWORD`.
- [ ] **Step 6:** Run `sbt test scalafmtCheckAll`. Expected: PASS, `DocSnippetsSpec` included. Run `grep -c "No \`clientlogin\`" CLAUDE.md`. Expected: 0.
- [ ] **Step 7:** Commit: `git add build.sbt examples README.md docs/migration-from-legacy.md docs/mediawiki-client-code-entry.md CLAUDE.md CONTRIBUTING.md && git commit -m "docs: README, migration guide, compiled examples and the final contributor notes"`.

### Task 17: Full verification

- [ ] **Step 1: Whole suite.** Run `sbt clean compile test scalafmtCheckAll`. Expected: every suite of `core`, `codegen`, `cats`, `zio`, `pekko`, `extWikibase`, `extWikimedia` and `examples` passes offline; `testkit` compiles; no `Container` or `Integration` test ran.
- [ ] **Step 2: Container suite**, on a fresh wiki, twice:

```bash
scripts/mediawiki-container.sh down; scripts/mediawiki-container.sh up
eval "$(scripts/mediawiki-container.sh env)"
sbt "core/testOnly *ContainerSmokeSpec *ContainerSpec"; sbt "core/testOnly *ContainerSmokeSpec *ContainerSpec"
scripts/mediawiki-container.sh down
```

Expected: Project 3's 13 tests and this plan's 7 (4 of Task 5, 3 of Task 6) pass both times.
- [ ] **Step 3: Regenerate and diff.** Run `sbt generateModules coverageReport`, then `git status --porcelain`. Expected: no output. Run `grep -E "^\| (core|wikibase|wikimedia) " docs/coverage.md`. Expected: three rows whose last columns are 32, 2 and 4.
- [ ] **Step 4: Compatibility.** Run `sbt -Dsbt.color=false compatCheck`. Expected: success (against the baseline once Task 15, Step 5 is done; with the "is empty" lines before).
- [ ] **Step 5: Consumer.** Run the first four commands of Task 13, Step 4 and its last. Expected: `smoke ok` twice.
- [ ] **Step 6: Live reads**, with an operator agent in `MEDIAWIKI4S_USER_AGENT`: `MEDIAWIKI4S_INTEGRATION=1 sbt test`. Expected: the `Integration` cases pass, those of Tasks 3, 10 and 11 included. A case that fails because a public wiki changed its extensions is reported, not deleted.
- [ ] **Step 7: Boundaries.** Run:

```bash
git grep -nE "wikipedia\.org|wikimedia\.org|wikidata\.org|mediawiki\.org" -- "*ContainerSpec.scala" core/src/test/scala/ua/org/wikimedia/mediawiki4s/session
git grep -n "write = true" -- "*IntegrationSpec.scala"
git grep -nE "dependsOn\((codegen|examples)" -- build.sbt; git grep -n "secrets\." -- .github/workflows
```

Expected: nothing from the first three; the fourth prints only lines of `private-strings.yml` and four lines of `release.yml`. Then run the script of Task 9, Step 3 once more. Expected: as there, no line for a name of an `enumsAsString` list.
- [ ] **Step 8: Private strings.** Stage what the steps above changed, by path (`git add build.sbt project codegen core testkit cats zio pekko ext-wikibase ext-wikimedia examples smoke snapshots docker scripts docs .github README.md LICENSE CLAUDE.md CONTRIBUTING.md`), and run `python3 scripts/check-private-strings.py --staged`. Expected: no hit. Then `python3 scripts/check-private-strings.py --range origin/main..HEAD`. Expected: no file or message hit from this plan's commits. A hit is fixed in the file, never bypassed and never quoted.
- [ ] **Step 9:** Commit what Step 8 staged, if anything: `git commit -m "chore: breadth and publication verification fixes"`. Hand the branch to the owner with the list of owner actions of Tasks 2, 9, 13, 15 and 16.
