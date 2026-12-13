# Oversight Bot Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A command-line bot that, for one attack by one account, finds every visible copy of the sensitive strings on every affected wiki, stops the account, makes clean edits where the current text still carries a string, suppresses exactly the items that carry one, verifies, and hands off what the operator cannot do.

**Architecture:** Two new unpublished sbt projects under `bots/`: `botsCommon` (sites, credentials, fan-out across wikis, safe error text, masking, the terminal) and `botsOversight` (matcher, finder, planner, applier, verifier, report, CLI). The engine talks to wikis only through two small ports (`SiteReader`, `SiteWriter`) and one central port (`Central`), so it is tested against an in-memory fake; one adapter per port implements it over the library's typed bindings. The library gains the typed bindings the adapter needs (`RevisionDelete`, `Block`, `AllDeletedRevisions`, two `Revisions` flags, and `SetGlobalAccountStatus` in the Wikimedia pack).

**Tech Stack:** Scala 3 (the version `build.sbt` has), sbt, the library's `core` and `ext-wikimedia`, sttp client4, upickle/ujson, scalatest 3.2.20 (FlatSpec), Docker (the Project 3 container, three instances).

**Spec:** `docs/superpowers/specs/2026-12-12-oversight-bot-design.md`. Its "Constraints", "Anti-goals" and the decisions marked as the owner's are binding.

## Global Constraints

- No sensitive string, and no account name whose level is not `NotSensitive`, reaches a file, a log, stdout or stderr outside the masked display, an exception message the bot prints, the saved plan, the report, the hand-off list, a test fixture, or the bot's own edit summary and reasons. The bot prints errors only through `SafeError.describe`.
- The bot never prints an `ApiRequest` (its `toString` shows parameter values such as edit text) and sets `WikiConfig.onWarning` and `onDryRun` to handlers that print a code and a module only.
- Neutral test data only: accounts `ExampleVandal`, `ExamplePatroller`, `ExampleAdmin`, `ExampleBot`; sensitive strings such as `1 Example Street` and `Example Person`; hosts `example.org` and loopback. No person's name, no real address, no local path, in files or commit messages (CLAUDE.md "Privacy rules").
- No test logs in to or writes to a real wiki. Global (CentralAuth) behaviour is scripted; local writes run against the loopback containers (`Container` tag).
- Credentials only from the environment (`Credentials.fromEnv`) or, in container specs, from `ContainerWiki`'s variables; never in code, configuration or tests.
- A Wikimedia host (`*.wikipedia.org`, `*.wikimedia.org`, `*.wiktionary.org`, `*.wikiquote.org`, `*.wikibooks.org`, `*.wikisource.org`, `*.wikinews.org`, `*.wikiversity.org`, `*.wikivoyage.org`, `*.wikidata.org`, `*.mediawiki.org`) is refused unless `UserAgent.fromEnv.hasContact`.
- Fixed texts the bot sends: edit summary `Removing personal data`, revision-deletion reason `Personal data`, block and lock reason `Cross-wiki abuse` (local: `Abuse`); each may be overridden by an option, and an override that the matcher matches is refused before anything is sent.
- `botsCommon`, `botsOversight` and the aggregate `bots` have `publish / skip := true`; `core` keeps depending only on sttp client4 and upickle; nothing published depends on `bots/`.
- New library bindings follow CLAUDE.md "Adding a New API Action" (shape of entry points, `BindingsOracleSpec` line, sanitised fixtures, typed writes on `params.toRequest`, error types under `ModuleError`).
- `sbt test` passes offline and `sbt scalafmtCheckAll scalafmtSbtCheck` passes after every task. Hooks enabled (`git config core.hooksPath .githooks`); `--no-verify` is never used; a private-strings hit is fixed, never quoted. Stage by path.
- A step marked **Owner action** is done by the repository owner; the implementer prepares, asks and waits.

## Review Focus

1. **An API error whose text echoes what was sent** (`badvalue` repeating an edit summary, an `HttpError` body holding page text, a `DecodeError` quoting a response). Expect the bot's output to name the error class and code only. Tests: Task 6 (`SafeError`), Task 15 (the CLI on a scripted `badvalue`).
2. **The account edits again between the search and the apply.** Expect the verification to report new activity on that wiki and the report to say "rerun", never "clean". Test: Task 13.
3. **Someone other than the account restored the vandal's text** (an unaware revert, a re-revert). Expect a `Redact` clean edit, not a `Restore` that discards that person's revision silently, and not an `Undo` of the account's revision alone. Test: Task 11.
4. **A string that a page carried before the attack** (an article about the street the address is on). Expect that page's findings to be handed off as pre-attack, never planned for suppression. Tests: Task 10 (marked), Task 11 (handed off).
5. **An account over the 1000-edit hide limit** (global or local). Expect a lock or block without the hide, `hide=user` per revision where the operator may suppress, and the limit named in the report. Tests: Task 11 (plan), Task 12 (the refusal codes mapped).

## Decisions this plan adds to the spec

- **No `AbuseLog` binding and no change to the `wikimedia` set.** The finder reads only the ids of the account's AbuseFilter log entries, with one raw request (`list=abuselog`, `afluser`, `aflprop=ids`) in the adapter, and hands each off as `Special:AbuseLog/{id}`. This avoids a second hand crawl of Commons; it is the bot's one raw request and is listed under Known gaps. The spec is updated in the commit that adds this plan.
- **No `DeletedRevisions` prop binding.** Deleted revisions are read with `list=alldeletedrevisions` only: by user (`adruser`) for the seeds, by page (`adrfrom` = `adrto` = the title, `adrnamespace`) for verification.
- **Old file versions** (`type=oldimage`, `filearchive`) are not searched: a file uploaded by the account is handed off with its page id. Listed under Known gaps.
- **Every link in the hand-off list is built from ids**, never from a title or a name: `index.php?curid={pageId}&action=delete`, `Special:Redirect/revision/{revId}`, `Special:Redirect/logid/{logId}`, `Special:AbuseLog/{id}`.
- **A wiki where the account never acted gets only the stop action**; a wiki where reports may sit without the account (a noticeboard on Meta) is added by the operator with `--site` and `--since`.
- **Diff sweep:** every edit of the window in every namespace, with no budget and no truncation (owner's correction, 2026-12-12: clean all of it, not an arbitrary share). Load is handled by sequential reads per wiki and `maxlag`.
- **Speed on a wiki where the operator has `noratelimit`** (owner's direction, 2026-12-12: remove a disclosure as fast as possible): that wiki's `WikiConfig.writeInterval` is 0 (default otherwise: the library's 10 s), and its work runs on `--writers N` workers (default 4 there, always 1 without `noratelimit`), each its own logged-in `Wiki`, so the library's one-write-at-a-time rule holds per `Wiki`. Work is split by page: a page's history reads, its clean edit and the suppressions of its revisions stay on one worker, in that order; archive and log suppressions are spread over the workers. `maxlag` is always honoured. Order of work on every wiki: the stop, then clean edits (current text, visible to every reader), then summaries and log entries, then older revisions' text.

## File structure

Roots: `BC` = `bots/common/src/main/scala/ua/org/wikimedia/mediawiki4s/bots`, `BCT` = `bots/common/src/test/scala/ua/org/wikimedia/mediawiki4s/bots`, `BO` = `bots/oversight/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/oversight`, `BOT` = `bots/oversight/src/test/scala/ua/org/wikimedia/mediawiki4s/bots/oversight`, `MAIN`/`TEST`/`RES` as in the Project 5 plan, `WM` = `ext-wikimedia/src/main/scala/ua/org/wikimedia/mediawiki4s/wikimedia`, `WMT` its tests.

| Path | Change | Responsibility |
|---|---|---|
| `MAIN/modules/Revisions.scala` | modify | `texthidden`, `suppressed` flags |
| `MAIN/modules/AllDeletedRevisions.scala`, `MAIN/model/DeletedPage.scala` | create | deleted revisions by user or page |
| `MAIN/modules/RevisionDelete.scala`, `MAIN/model/RevisionDeleteResult.scala` | create | typed write, per-item outcomes, `RevisionDeleteError` |
| `MAIN/modules/Block.scala`, `MAIN/model/BlockResult.scala` | create | typed write, `BlockError` |
| `WM/SetGlobalAccountStatus.scala`, `WM/model/GlobalStatusResult.scala` | create | typed write, `GlobalStatusError` |
| `RES/oversight/*.json`, `WMT`'s `resources/wikimedia/setglobalaccountstatus*.json` | create | shapes confirmed against the container or taken from CentralAuth's source |
| `build.sbt` | modify | `botsCommon`, `botsOversight`, aggregate `bots` |
| `BC/{Site,SafeError,Masking,BotConfig}.scala` | create | pure helpers every bot needs |
| `BC/{Terminal,FanOut,Sites}.scala` | create | hidden input, parallel runs (every wiki at once by default), opening and logging in a `Wiki` per site |
| `BO/{Sensitive,Matcher}.scala` | create | the strings and the name level; normalised matching, spans, redaction |
| `BO/{Model,Ports}.scala` | create | data the engine passes; `SiteReader`, `SiteWriter`, `Central` |
| `BO/{History,Finder,Planner,Applier,Verifier,Report}.scala` | create | the engine |
| `BO/{WikiSiteReader,WikiSiteWriter,WikiCentral}.scala` | create | the ports over the library |
| `BO/{Options,Main}.scala` | create | arguments and the interactive run |
| `BOT/FakeSite.scala` | create | in-memory wiki implementing the ports, for engine specs |
| `BOT/*Spec.scala`, `BOT/OversightContainerSpec.scala` | create | tests named in the tasks |
| `docker/mediawiki/{compose.yml,setup.sh}`, `scripts/mediawiki-container.sh` | modify | up to three wikis, suppression rights, vandal and patroller accounts |
| `CLAUDE.md`, `bots/README.md`, the spec | modify, create | final state, operator guide |

---

### Task 0: Login gate (done 2026-12-12)

Settled by research and a container check, recorded in the spec's "Login" section: a central bot password or owner-only OAuth 2 consumer carries `suppressrevision`, `deletedtext`, `block` and, on Meta, `centralauth-lock`/`centralauth-suppress`; **no grant carries `hideuser`**, so the bot never sends `hidename` (see Task 11's rules). No step is left.

**Execution order.** Tasks 2, 3, 4 and 6 to 13 do not need Project 5 and run first (Task 1 Step 3 alone before them). Tasks 1 (Steps 1 and 2), 5 and 14 to 17 run after Project 5 has landed.

### Task 1: Confirm the starting point

**Files:** none changed.

- [ ] **Step 1:** Rebase `bots-oversight` onto the branch where Project 5 has landed (`git rebase {p5-or-main}`), keeping the spec and this plan.
- [ ] **Step 2:** Run:

```bash
M=core/src/main/scala/ua/org/wikimedia/mediawiki4s; W=ext-wikimedia/src/main/scala/ua/org/wikimedia/mediawiki4s/wikimedia
ls $M/modules/{LogEvents,RecentChanges,Search,Backlinks,AllPages,Compare}.scala $W/GlobalUserInfo.scala
ls $W/generated/SetGlobalAccountStatusParams.scala $M/modules/generated/{RevisionDeleteParams,BlockParams,AllDeletedRevisionsParams}.scala
grep -nE "^\s+def (apply|byName|history|byUser)\b" $M/modules/{LogEvents,RecentChanges,Search,Backlinks,Compare}.scala $W/GlobalUserInfo.scala
grep -n "ADMIN" docker/mediawiki/setup.sh
```

Expected: every path exists; the `def` lines are the signatures Tasks 14 and 15 call (note them in the task's commit message if they differ from the Project 5 plan's); `setup.sh` exports the admin's variables (Project 5 Task 6).
- [ ] **Step 3:** Run `sbt -Dsbt.color=false test scalafmtCheckAll`. Expected: pass. If anything fails, stop and report.

### Task 2: `Revisions` hidden flags and `AllDeletedRevisions`

**Files:**
- Modify: `MAIN/modules/Revisions.scala`
- Create: `MAIN/model/DeletedPage.scala`, `MAIN/modules/AllDeletedRevisions.scala`
- Modify: `docker/mediawiki/setup.sh` (suppression rights, grants, the vandal and patroller accounts)
- Create (recorded from the container, sanitised): `RES/oversight/{revisions-hidden,alldeletedrevisions}.json`
- Test: `TEST/modules/DeletedRevisionsSpec.scala`; lines in `BindingsOracleSpec`

**Interfaces:**
- Produces:
  ```scala
  // Revisions
  /** The main slot's text is hidden (`slots.main.texthidden`); content is then None unless the user may see it. */
  val texthidden: Fields["texthidden" *: EmptyTuple, Boolean *: EmptyTuple]      // Gate.anyOf("content")
  /** Some part of the revision is suppressed (`suppressed`). */
  val suppressed: Fields["suppressed" *: EmptyTuple, Boolean *: EmptyTuple]      // gate per MediaWiki's ApiQueryRevisionsBase
  // model
  final case class DeletedPage[R](pageId: Option[Long], ns: Int, title: String, revisions: Vector[R])
  // modules; export generated.AllDeletedRevisionsParams; Response tier: selected
  object AllDeletedRevisions:
    def apply[N <: Tuple, V <: Tuple](fields: Fields[N, V], params: AllDeletedRevisionsParams): ListModule[DeletedPage[RowOf[N, V]]]
    def byUser[N <: Tuple, V <: Tuple](user: String, fields: Fields[N, V]): ListModule[DeletedPage[RowOf[N, V]]]
    def ofPage[N <: Tuple, V <: Tuple](ns: Int, title: String, fields: Fields[N, V]): ListModule[DeletedPage[RowOf[N, V]]]
  ```
- Rules: the selection takes `Revisions`' `Fields` values (the prop values are the same; the prop parameter is `adrprop` via `BindingSupport.propParameter` on `AllDeletedRevisionsParams.meta`); `adrlimit=max` unless set; `ofPage` sends `adrfrom` and `adrto` = the title without its namespace prefix and `adrnamespace` = `ns`. Whether `suppressed` and `texthidden` can be omitted is read from MediaWiki's `ApiQueryRevisionsBase.php` and stated in each scaladoc, as the house rule requires.

- [ ] **Step 0: Container rights.** In `setup.sh`: append to `LocalSettings.php` the group `suppress` with `hideuser`, `suppressrevision`, `suppressionlog`, `viewsuppressed`, `deletedhistory`, `deletedtext`, `deleterevision`, `deletelogentry`; add `ExampleAdmin` to `suppress` (`createAndPromote --force --custom-groups suppress`); extend the bot password's `--grants` with `blockusers,viewdeleted,delete,oversight`; create `ExampleVandal` (no groups) and `ExamplePatroller` (`sysop`) with generated passwords and bot passwords (grants `basic,editpage,createeditmovepage,delete`), written only to the environment file as `MEDIAWIKI4S_CONTAINER_VANDAL_USER`/`_PASSWORD` and `MEDIAWIKI4S_CONTAINER_PATROLLER_USER`/`_PASSWORD`; `ContainerWiki` gains `vandal` and `patroller` credentials built like `credentials`. `scripts/mediawiki-container.sh down` then `up`; the existing Container specs pass.
- [ ] **Step 1: Record the fixtures** from the container (hide a revision with `ExampleAdmin` through a scratch script using the library's raw tier, never committed, then record `prop=revisions&rvprop=ids|content|comment|user&rvslots=main` and `list=alldeletedrevisions&adruser=ExampleUser&adrprop=ids|content|comment|user|timestamp&adrslots=main`). Replace every value as the Project 5 "Recording" note says.
- [ ] **Step 2: Write the failing tests:**
  - `"Revisions" should "read texthidden and suppressed"`: on `revisions-hidden.json` through `wiki.query.revIds(Seq(7002)).prop(Revisions(Revisions.ids ++ Revisions.content ++ Revisions.texthidden ++ Revisions.suppressed))`, the row has `texthidden == true`, `suppressed == true`, `content == None`; a revision without the keys reads `false`, `false`.
  - `"AllDeletedRevisions" should "group deleted revisions by page"`: `byUser("ExampleUser", Revisions.ids ++ Revisions.comment)` sends `list=alldeletedrevisions`, `adruser=ExampleUser`, `adrprop=ids|comment`, `adrlimit=max`; the fixture gives `Vector(DeletedPage(None, 0, "Example page", Vector((revid = 7101L, parentid = None, comment = Some("Example summary")))))`.
  - `it should "read one page's deleted revisions"`: `ofPage(2, "User:ExampleUser", Revisions.ids)` sends `adrfrom=ExampleUser`, `adrto=ExampleUser`, `adrnamespace=2`.
  - In `BindingsOracleSpec`: `check(...)` is empty for both forms.
- [ ] **Step 3:** Run `sbt "core/testOnly *DeletedRevisionsSpec"`. Expected: does not compile.
- [ ] **Step 4:** Implement. Run the spec and `BindingsOracleSpec`. Expected: pass.
- [ ] **Step 5:** Commit `feat: deleted revisions by user or page, and the hidden flags of a revision`.

### Task 3: `RevisionDelete`, a typed write

**Files:**
- Create: `MAIN/modules/RevisionDelete.scala`, `MAIN/model/RevisionDeleteResult.scala`, `RES/oversight/revisiondelete-{ok,partial}.json`
- Test: `TEST/modules/RevisionDeleteSpec.scala`, `TEST/RevisionDeleteContainerSpec.scala`; a line in `BindingsOracleSpec` and in `GeneratedParamsSpec`'s write table if it lacks `revisiondelete`

**Interfaces:**
- Produces:
  ```scala
  // model
  final case class RevDelItem(id: Long, ok: Boolean, errors: Vector[String],   // message codes, e.g. "revdelete-hide-current"
      textHidden: Boolean, commentHidden: Boolean, userHidden: Boolean, suppressed: Boolean)
  enum RevisionDeleteResult:
    case Done(items: Vector[RevDelItem])
    case DryRun(request: ApiRequest)
  // modules; export generated.RevisionDeleteParams; Response tier: fixed
  object RevisionDelete:
    def apply(params: RevisionDeleteParams): ApiCall[RevisionDeleteResult]
  sealed abstract class RevisionDeleteError(message: String) extends ModuleError(message)
  object RevisionDeleteError:
    final case class NeedTarget(info: String) extends RevisionDeleteError(...)        // revdel-needtarget
    final case class OnlyRestricted(info: String) extends RevisionDeleteError(...)    // revdelete-only-restricted
    final case class NotAllowed(code: String, info: String) extends RevisionDeleteError(...)  // permissiondenied, badaccess-*
    final case class Other(error: WikiError) extends RevisionDeleteError(...)
  ```
- Rules: `request = params.toRequest` (write, csrf, POST). `decode` checks `response.isDryRun` first. A per-item refusal is a `RevDelItem` with `ok = false` and its codes, never an exception. The item's hidden flags are read from the keys the container answers (record them); the codes above are confirmed against MediaWiki's `ApiRevisionDelete.php` and the container, and a code the container answers differently replaces the one here. A message's text is not kept (it may quote the item).

- [ ] **Step 1: Write the failing tests** (`fx = TestSession.loggedIn(...)`, `Step.write`):
  - `"RevisionDelete" should "send type, target, ids, hide and suppress with the token last"`: `RevisionDelete(RevisionDeleteParams().`type`(Type.Revision).target("Example page").ids(7001, 7002).hide(Hide.Content, Hide.Comment).suppress(Suppress.Yes).reason("Personal data"))` sends exactly those parameters plus `token`, as POST.
  - `it should "read each item's outcome"`: on `revisiondelete-partial.json` the result is `Done(Vector(RevDelItem(7001, true, Vector(), true, true, false, true), RevDelItem(7003, false, Vector("revdelete-hide-current"), false, false, false, false)))`.
  - `it should "map its error codes"`: `revdel-needtarget` → `NeedTarget`, `revdelete-only-restricted` → `OnlyRestricted`, `permissiondenied` → `NotAllowed("permissiondenied", _)`, anything else → `Other`; each keeps the original as its cause.
  - `it should "answer a dry run without sending"`: with `dryRun = true`, `DryRun(_)` and nothing sent.
  - `RevisionDeleteContainerSpec` (`taggedAs Container`): on a fresh page with three revisions made by the container's bot password, hiding the content of the first two with `suppress=yes` gives two `ok` items with `textHidden` and `suppressed`; hiding the current revision's content gives `ok = false` with `revdelete-hide-current`; an anonymous `Wiki` then reads `texthidden == true` for the first two.
- [ ] **Step 2:** Run `sbt "core/testOnly *RevisionDeleteSpec"`. Expected: does not compile.
- [ ] **Step 3:** Implement; record `revisiondelete-ok.json` and `revisiondelete-partial.json` from the container run (Step 1's container case), sanitised.
- [ ] **Step 4:** Run the spec offline and, with the container up, `MEDIAWIKI4S_CONTAINER=1 sbt "core/testOnly *RevisionDelete*"`. Expected: pass.
- [ ] **Step 5:** Commit `feat: revisiondelete as a typed write with per-item outcomes`.

### Task 4: `Block`, a typed write

**Files:**
- Create: `MAIN/modules/Block.scala`, `MAIN/model/BlockResult.scala`, `RES/oversight/block-ok.json`
- Test: `TEST/modules/BlockSpec.scala`, cases in `TEST/RevisionDeleteContainerSpec.scala`; a line in `BindingsOracleSpec`

**Interfaces:**
- Produces:
  ```scala
  enum BlockResult:
    case Blocked(userId: Option[Long], blockId: Option[Long], expiry: String, hidden: Boolean)   // the name is not kept
    case DryRun(request: ApiRequest)
  // export generated.BlockParams; Response tier: fixed
  object Block:
    def apply(params: BlockParams): ApiCall[BlockResult]
  sealed abstract class BlockError(message: String) extends ModuleError(message)
  object BlockError:
    final case class CannotHide(info: String)         // canthide
    final case class HideTooManyEdits(info: String)   // ipb_hide_invalid ($wgHideUserContribLimit)
    final case class HideNotInfinite(info: String)    // ipb_expiry_temp
    final case class HideNotSitewide(info: String)    // ipb_hide_partial
    final case class AlreadyBlocked(info: String)     // alreadyblocked
    final case class NoSuchUser(info: String)         // nosuchuser
    final case class NotAllowed(code: String, info: String)
    final case class Other(error: WikiError)
  ```
- Rules: as `RevisionDelete`. Codes confirmed against `BlockUser.php` and `ApiBlock.php`. `hidden` is the response's `hidename`.

- [ ] **Step 1: Write the failing tests:** parameters of `Block(BlockParams().user("ExampleVandal").expiry("infinite").hidename().reblock().nocreate().autoblock().reason("Abuse"))` with the token last; `block-ok.json` gives `Blocked(Some(1003), Some(5), "infinite", false)` and a variant with `hidename` gives `hidden = true`; each code above maps to its case; dry run sends nothing. Container cases (the bot password, whose grants cannot carry `hideuser`): blocking `ExampleVandal` without `hidename` gives `Blocked(_, _, "infinite", false)`; the same with `hidename` fails with the mapped `CannotHide` (or the code the container answers, which then replaces it), even though `ExampleAdmin` holds `hideuser`.
- [ ] **Step 2:** Run; expected: does not compile.
- [ ] **Step 3:** Implement. Run offline and in the container. Expected: pass.
- [ ] **Step 4:** Commit `feat: block as a typed write`.

### Task 5: `SetGlobalAccountStatus`, a typed write in the Wikimedia pack

**Files:**
- Create: `WM/SetGlobalAccountStatus.scala`, `WM/model/GlobalStatusResult.scala`, `ext-wikimedia/src/test/resources/wikimedia/setglobalaccountstatus.json`
- Test: `WMT/SetGlobalAccountStatusSpec.scala`; a line in the pack's oracle spec

**Interfaces:**
- Produces:
  ```scala
  enum GlobalStatusResult:
    case Changed(locked: Option[String], hidden: Option[String])   // "locked" / "unlocked"; "", "lists", "suppressed"
    case DryRun(request: ApiRequest)
  // export generated.SetGlobalAccountStatusParams; Response tier: fixed. CentralAuth.
  object SetGlobalAccountStatus:
    def apply(params: SetGlobalAccountStatusParams): ApiCall[GlobalStatusResult]
  sealed abstract class GlobalStatusError(message: String) extends ModuleError(message)
  object GlobalStatusError:
    final case class TooManyEdits(info: String)       // centralauth-admin-too-many-edits
    final case class NoSuchAccount(info: String)      // the code ApiSetGlobalAccountStatus gives for a name without a global account
    final case class StateMismatch(info: String)      // statecheck
    final case class NotAllowed(code: String, info: String)
    final case class Other(error: WikiError)
  ```
- Rules: `params.toRequest` (its token type is `setglobalaccountstatus`, from the snapshot). The response shape and codes are taken from CentralAuth's `ApiSetGlobalAccountStatus.php` and `CentralAuthUser::adminLockHide` at a named commit, cited in the scaladoc; there is no container case. `ModuleUnavailable` on a wiki without CentralAuth, as Project 5 Task 7 does for a pack module.

- [ ] **Step 1: Write the failing tests:** `SetGlobalAccountStatus(SetGlobalAccountStatusParams().user("ExampleVandal").locked(Locked.Lock).hidden(Hidden.Suppressed).reason("Cross-wiki abuse"))` sends `action=setglobalaccountstatus`, those parameters and `token` (fetched with `type=setglobalaccountstatus`), POST; the fixture gives `Changed(Some("locked"), Some("suppressed"))`; each code maps; an `unknown_action` answer fails with `ModuleUnavailable("setglobalaccountstatus")`.
- [ ] **Step 2:** Run `sbt "extWikimedia/testOnly *SetGlobalAccountStatusSpec"` (the pack's project id as Project 5 named it). Expected: does not compile.
- [ ] **Step 3:** Implement. Run. Expected: pass.
- [ ] **Step 4:** Commit `feat: setglobalaccountstatus as a typed write`.

### Task 6: The `bots` projects and the safe helpers

**Files:**
- Modify: `build.sbt`
- Create: `BC/{Site,SafeError,Masking,BotConfig}.scala`
- Test: `BCT/{SafeError,Masking,BotConfig}Spec.scala`

**Interfaces:**
- Produces:
  ```scala
  // package ua.org.wikimedia.mediawiki4s.bots
  final case class Site(id: String, endpoint: sttp.model.Uri)
  object Site:
    def wikimedia(id: String, url: String): Site          // endpoint = url + "/w/api.php"
    def isWikimediaHost(host: String): Boolean            // the domains of Global Constraints
  object SafeError:
    def describe(error: Throwable): String
  object Masking:
    val Block: Char = '█'
    def mask(text: String, spans: Seq[(Int, Int)], context: Int = 24): String
  object BotConfig:
    def forSite(site: Site, userAgent: UserAgent, print: String => Unit): WikiConfig
  ```
- Rules:
  - `build.sbt`: `lazy val botsCommon = project.in(file("bots/common")).dependsOn(core % "compile->compile;test->test")`, `lazy val botsOversight = project.in(file("bots/oversight")).dependsOn(botsCommon % "compile->compile;test->test", extWikimedia /* the pack's id */)`, both with `integrationSettings`, scalatest, `publish / skip := true`, names `mediawiki4s-bots-common` and `mediawiki4s-bots-oversight`; `lazy val bots = project.in(file("bots")).aggregate(botsCommon, botsOversight).settings(publish / skip := true)`; `root` aggregates `bots`. `botsOversight` has `Compile / mainClass := Some("ua.org.wikimedia.mediawiki4s.bots.oversight.Main")`, `run / fork := true`, `run / connectInput := true`.
  - `describe`: `ApiError` → `ApiError({code})`; `HttpError` → `HttpError({status})`; `DecodeError` → `DecodeError`; `RetriesExhausted(n, last)` → `RetriesExhausted({n}, {describe(last)})`; `LoginFailed` → `LoginFailed({result})`; a `ModuleError` → its simple class name, plus `({code})` when the case class has a field named `code` (`NotAllowed(permissiondenied)`); anything else → its simple class name. Never `getMessage`, `info`, `body`, `data` or a cause's message.
  - `mask`: each span's characters become `Block` (one per character); text outside spans within `context` characters of a span is kept, the rest dropped, with `…` at each cut; overlapping spans merge.
  - `forSite`: `WikiConfig(site.endpoint, userAgent)` with `onWarning = m => print(s"warning ${m.code}${m.module.fold("")(" from " + _)}")`, `onDryRun = _ => ()`, `dryRun = false`; refuses (`IllegalArgumentException("set MEDIAWIKI4S_USER_AGENT with an operator contact")`) a Wikimedia host when `!userAgent.hasContact`.

- [ ] **Step 1: Write the failing tests:**
  - `"SafeError" should "never show what an error carries"`: for `ApiError("badvalue", "Unrecognized value 1 Example Street", data = ujson.Obj("x" -> "1 Example Street"))`, `HttpError(502, None, "<p>1 Example Street</p>")`, `DecodeError("1 Example Street", RuntimeException("1 Example Street"))`, `RetriesExhausted(3, ApiError("maxlag", "1 Example Street"))`, `EditError.Conflict("1 Example Street")` and `IllegalStateException("1 Example Street")`: `describe(e)` does not contain `Example Street`, and equals `ApiError(badvalue)`, `HttpError(502)`, `DecodeError`, `RetriesExhausted(3, ApiError(maxlag))`, `Conflict`, `IllegalStateException` respectively.
  - `"Masking" should "hide the spans and keep some context"`: `mask("aaaa 1 Example Street bbbb", Seq((5, 21)), context = 4)` is `"aaaa ████████████████ bbbb"`; with `context = 2` it is `"…a ████████████████ b…"`; overlapping spans `(0, 3), (2, 5)` mask five characters.
  - `"BotConfig" should "print only the code and module of a warning"`: `forSite(...).onWarning(ApiMessage("x", "1 Example Street", Some("query"), ujson.Null))` prints `warning x from query`; `it should "refuse a Wikimedia host without an operator contact"`: `forSite(Site.wikimedia("examplewiki", "https://xx.wikipedia.org"), UserAgent.Default, _ => ())` throws; a loopback site does not.
- [ ] **Step 2:** Run `sbt "botsCommon/test"`. Expected: does not compile.
- [ ] **Step 3:** Implement the build change and the four objects. Run `sbt botsCommon/test bots/compile scalafmtCheckAll scalafmtSbtCheck`. Expected: pass.
- [ ] **Step 4:** Commit `build: the bots projects; safe error text, masking and a bot's wiki configuration`.

### Task 7: The matcher

**Files:**
- Create: `BO/{Sensitive,Matcher}.scala`
- Test: `BOT/MatcherSpec.scala`

**Interfaces:**
- Produces:
  ```scala
  enum NameLevel:
    case NotSensitive, Metadata, Everywhere
  final class Sensitive private (val strings: Vector[String], val name: String, val level: NameLevel):
    override def toString: String = s"Sensitive(${strings.size} strings, $level)"
    def textMatcher: Matcher        // strings, plus the name when Everywhere
    def metaMatcher: Matcher        // strings, plus the name unless NotSensitive
  object Sensitive:
    def apply(strings: Seq[String], name: String, level: NameLevel): Sensitive  // refuses no strings and a blank one
  final class Matcher private (...):
    def matches(text: String): Boolean
    def spans(text: String): Vector[(Int, Int)]           // offsets in `text`, sorted, merged
    def redact(text: String, placeholder: String = "[removed]"): String
    def fragmentHit(lines: Seq[String]): Boolean
    override def toString: String = "Matcher(<redacted>)"
  object Matcher:
    def apply(patterns: Seq[String]): Matcher
  ```
- Rules: normalisation of both patterns and text, keeping a map back to the original offsets: Unicode NFKC; remove format characters (`Character.getType == FORMAT`: zero-width spaces and joiners, soft hyphen, bidi marks); case-fold (`toLowerCase(Locale.ROOT)` after `toUpperCase(Locale.ROOT)`); fold Cyrillic letters that look like Latin ones to the Latin letter (the builder's table; at least `а е о р с у х і ј ѕ к м т в н` and their capitals); every run of characters that are neither letters nor digits becomes one space; trimmed. A pattern matches where its normalised form occurs in the normalised text on word boundaries (no letter or digit just before or after). `fragmentHit` is true when some changed line, normalised, holds a whole normalised word (any length) of some pattern (ruling R7: a change that makes or breaks a match must touch a line holding one of its whole words, also when the match straddles lines). Combining marks are dropped only after a Latin, Cyrillic or Greek base letter (ruling R8).

- [ ] **Step 1: Write the failing tests:**
  - `"Matcher" should "match across case, punctuation and spacing"`: `Matcher(Seq("1 Example Street"))` matches `"at 1, EXAMPLE   street."` and `"1-example-street"`, not `"11 Example Streets"`.
  - `it should "fold look-alike Cyrillic letters and drop invisible characters"`: matches `"1 Ехаmрlе Street"` (Cyrillic `Е х а р е`) and `"1 Exam​ple Street"`.
  - `it should "give spans in the original text"`: `spans("see 1,  Example Street here")` is `Vector((4, 22))`; `redact` of that text is `"see [removed] here"`.
  - `it should "test diff lines conservatively"`: `fragmentHit(Seq("the Street was"))` is true, `fragmentHit(Seq("nothing here"))` false; for `Matcher(Seq("1 a b"))` any line gives true.
  - `"Sensitive" should "add the name by level"`: with name `ExampleVandal`: `NotSensitive` → neither matcher matches `"ExampleVandal"`; `Metadata` → only `metaMatcher` does; `Everywhere` → both. `toString` of `Sensitive` and of a `Matcher` contains neither the strings nor the name.
- [ ] **Step 2:** Run `sbt "botsOversight/testOnly *MatcherSpec"`. Expected: does not compile.
- [ ] **Step 3:** Implement. Run. Expected: pass.
- [ ] **Step 4:** Commit `feat(bots): the oversight bot's matcher`.

### Task 8: The engine's data, its ports and the fake wiki

**Files:**
- Create: `BO/{Model,Ports}.scala`, `BOT/FakeSite.scala`
- Test: `BOT/FakeSiteSpec.scala`

**Interfaces:**
- Produces (`BO/Model.scala`):
  ```scala
  final case class Hidden(text: Boolean, comment: Boolean, user: Boolean, suppressed: Boolean)
  object Hidden { val Visible: Hidden = Hidden(false, false, false, false) }
  final case class Rev(pageId: Long, ns: Int, title: String, revId: Long, parentId: Option[Long],
      timestamp: Instant, user: Option[String], comment: Option[String], hidden: Hidden, current: Boolean)
  final case class ArchivedRev(ns: Int, title: String, revId: Long, timestamp: Instant,
      user: Option[String], comment: Option[String], content: Option[String], hidden: Hidden)
  final case class Log(logId: Long, logType: String, action: String, ns: Int, title: Option[String],
      user: Option[String], comment: Option[String], params: Vector[String], timestamp: Instant,
      hidden: Hidden)                                   // `text` = the log's action/target hidden
  final case class Change(kind: String, ns: Int, title: String, pageId: Option[Long], revId: Option[Long],
      oldRevId: Option[Long], logId: Option[Long], user: Option[String], comment: Option[String],
      logParams: Vector[String], timestamp: Instant)
  final case class Diff(removed: Vector[String], added: Vector[String])
  final case class PageRef(pageId: Long, ns: Int, title: String)
  final case class LocalAccount(id: Long, editCount: Long, blocked: Boolean)
  final case class GlobalAccount(locked: Boolean, editCount: Long, attached: Vector[Site], unattached: Vector[Site])

  enum Part:
    case Text, Summary, Author, Target
  enum ItemType:
    case Revision, Archive, Logging
  final case class ItemRef(site: Site, itemType: ItemType, id: Long, pageId: Option[Long], target: Option[String])
  final case class Finding(item: ItemRef, parts: Set[Part], current: Boolean, preAttack: Boolean)

  enum Outcome:
    case Done
    case Refused(code: String)
    case Failed(description: String)                    // SafeError.describe
  final case class ItemOutcome(item: ItemRef, outcome: Outcome)
  ```
- Produces (`BO/Ports.scala`, every method in `F` with a `sttp.monad.MonadError[F]` given at the use site):
  ```scala
  trait SiteReader[F[_]]:
    def site: Site
    def operator: F[UserInfo]
    def oversighters: F[Int]                                     // members of `suppress`
    def account(name: String): F[Option[LocalAccount]]
    def contributions(name: String): F[Vector[Rev]]              // oldest first
    def deletedContributions(name: String): F[Vector[ArchivedRev]]
    def deletedOf(ns: Int, title: String): F[Vector[ArchivedRev]]
    def logsBy(name: String): F[Vector[Log]]
    def logsAbout(title: String): F[Vector[Log]]
    def window(since: Instant): F[Vector[Change]]                // oldest first, all types
    def history(pageId: Long, since: Instant): F[Vector[Rev]]    // the last revision before `since` (if any) first, then every later one
    def revisions(revIds: Seq[Long]): F[Vector[Rev]]
    def content(revIds: Seq[Long]): F[Map[Long, Option[String]]] // None: the reader may not see it
    def diff(from: Long, to: Long): F[Option[Diff]]              // None: the reader may not see one side
    def backlinks(title: String): F[Vector[PageRef]]
    def subpages(ns: Int, prefix: String): F[Vector[PageRef]]
    def search(query: String): F[Vector[PageRef]]
    def abuseLog(name: String): F[Vector[Long]]                  // empty without AbuseFilter
  trait SiteWriter[F[_]]:
    def site: Site
    def block(name: String, hideName: Boolean, reason: String): F[Outcome]
    def suppress(s: Suppression, reason: String): F[Vector[ItemOutcome]]
    def clean(edit: CleanEdit, summary: String, matcher: Matcher): F[Outcome]
  trait Central[F[_]]:
    def account(name: String): F[Option[GlobalAccount]]
    def rights: F[Set[String]]
    def lock(name: String, hide: Boolean, reason: String): F[Outcome]
  ```
  (`Suppression` and `CleanEdit` are Task 11's; declare them in `Model.scala` here: `final case class Suppression(site: Site, itemType: ItemType, target: Option[String], ids: Vector[Long], hide: Set[Part], pageId: Option[Long] = None)` (`pageId`: the page of a revision suppression, which decides its worker; `None` for archive and log suppressions; the saved plan writes it as `page=`), `enum CleanKind { case Restore(revId: Long); case Undo(revIds: Vector[Long]); case Redact }`, `final case class CleanEdit(site: Site, pageId: Long, title: String, baseRevId: Long, kind: CleanKind, preview: String)`.)
- `FakeSite` (test sources): `final class FakeSite(val site: Site)` holding pages, revisions with text, archived revisions, logs, recent changes, users and rights in mutable maps; builder methods `edit(title, user, text, comment, at)`, `delete(title, by, reason, at)`, `log(...)`, `grant(rights*)`, `revdel(...)`; it implements `SiteReader[Identity]` and `SiteWriter[Identity]` with MediaWiki's rules the engine relies on: the current revision's text cannot be hidden (`Refused("revdelete-hide-current")`), `hidename` over 1000 edits is `Refused("ipb_hide_invalid")`, a hidden part is visible only to a reader with `suppressrevision` (an `anonymous` view: `fake.reader(anonymous = true)`), `diff` gives the changed lines of a line diff. It records every write (`fake.writes`). `FakeCentral` does the same for `Central[Identity]` (`TooManyEdits` over 1000 edits as `Refused("centralauth-admin-too-many-edits")`).

- [ ] **Step 1: Write the failing tests** (`FakeSiteSpec`, the fake's own behaviour the engine specs rely on): an edit makes a revision current and the previous one not; `content` of a revision with hidden text is `None` for an anonymous reader and `Some` for a reader with `suppressrevision`; `suppress` of the current revision's text is refused per item; `history(pageId, since)` starts with the last revision before `since`.
- [ ] **Step 2:** Run; expected: does not compile.
- [ ] **Step 3:** Implement the model, the ports and the fakes. Run. Expected: pass.
- [ ] **Step 4:** Commit `feat(bots): the oversight engine's data and ports, and an in-memory wiki`.

### Task 9: Which revisions of a page carry a string

**Files:**
- Create: `BO/History.scala`
- Test: `BOT/HistorySpec.scala`

**Interfaces:**
- Consumes: `SiteReader.content`, `diff`; `Matcher.matches`, `fragmentHit`.
- Produces:
  ```scala
  enum Carry:
    case Yes, No, Unknown
  object History:
    /** `revs` oldest first; the first is the base (the last revision before the window, or the page's first). */
    def carriers[F[_]](revs: Vector[Rev], matcher: Matcher, reader: SiteReader[F])(using MonadError[F]): F[Map[Long, Carry]]
  ```
- Rules (the algorithm):
  ```text
  state := carry(content(base))                         -- content None => Unknown
  for each next revision r (previous p):
    if state == Unknown:            state := carry(content(r))
    else diff(p, r) match
      None                       => state := carry(content(r))
      Some(d) if matcher.fragmentHit(d.removed ++ d.added) => state := carry(content(r))
      Some(_)                    => state unchanged
    result(r) := state
  ```
  Contents are fetched in batches of 50 ids where several are needed at once.

- [ ] **Step 1: Write the failing tests** (on a `FakeSite`):
  - `"carriers" should "mark exactly the revisions between an addition and its removal"`: revisions r1 clean, r2 adds `1 Example Street`, r3 edits elsewhere, r4 removes it, r5 edits elsewhere → `r1 No, r2 Yes, r3 Yes, r4 No, r5 No`, with `content` fetched for r1, r2 and r4 only (count the fake's content reads).
  - `it should "follow a re-addition"`: r2 adds, r3 removes, r4 restores → `Yes, No, Yes`.
  - `it should "resynchronise after a revision it cannot read"`: r2's text hidden from the reader → r2 `Unknown`, r3 read in full.
  - `it should "catch a string split over lines"`: r2 changes `"1 Example\nStreet"` into place → `Yes`.
- [ ] **Step 2:** Run; expected: does not compile. **Step 3:** Implement. Run; expected: pass.
- [ ] **Step 4:** Commit `feat(bots): which revisions of a page carry a string`.

### Task 10: The finder

**Files:**
- Create: `BO/Finder.scala`
- Test: `BOT/FinderSpec.scala`

**Interfaces:**
- Consumes: Task 8's ports and model, Task 9's `History.carriers`, Task 7's `Sensitive`.
- Produces:
  ```scala
  final case class FindOptions(since: Option[Instant], searchStrings: Boolean = false)
  final case class PageState(page: PageRef, current: Rev, currentText: String,
      sinceClean: Vector[Rev],            // revisions after the last revision that does not carry, oldest first
      lastClean: Option[Long])
  final case class SiteFindings(site: Site, account: Option[LocalAccount], findings: Vector[Finding],
      dirtyPages: Vector[PageState],      // pages whose current text carries a string
      titleHits: Vector[PageRef], abuseLog: Vector[Long], unreadable: Vector[ItemRef],
      windowStart: Option[Instant], startedAt: Instant)
  object Finder:
    def find[F[_]](reader: SiteReader[F], sensitive: Sensitive, options: FindOptions, now: Instant)(using MonadError[F]): F[SiteFindings]
  ```
- Rules: seeds are `contributions`, `deletedContributions`, `logsBy(name)`, `logsAbout("User:" + name)`, `logsAbout("User talk:" + name)`; no seeds and no `since` → only `account` and `abuseLog` are read, no findings. `t0` = the earliest of the account's live and deleted contributions and its log entries as performer, account-creation entries (`newusers`) excluded (ruling R11), and of `since` when given (ruling R12). Seed logs, by and about the account, always yield findings, with or without a window (R12). Window rows from `window(t0)`. Followed pages = the seeds' pages ∪ `User:{name}`, `User talk:{name}` and their `subpages` ∪ `backlinks` of both ∪ pages of window rows whose comment or title `metaMatcher` matches ∪ `search(name)` when the level is `NotSensitive` ∪ `search` of each string when `options.searchStrings` ∪ pages whose window diff carries a match (the diff sweep: every window edit's diff, in every namespace, with no budget, owner's correction): `textMatcher.matches` on the joined added lines or on the joined removed lines of the diff — not `fragmentHit`, which would follow nearly every page (ruling R7). For each followed page: `History.carriers(history(pageId, t0), textMatcher, reader)`; a `Yes` gives `Part.Text`; any revision (also `No`) whose comment `metaMatcher` matches gives `Part.Summary`; a revision by the account gives `Part.Author` unless the level is `NotSensitive`; `Unknown` goes to `unreadable`. Deleted revisions: matched directly (`ItemType.Archive`, target = the title). Logs (seeds and window log rows): comment → `Summary`, title or a param → `Target`, performer = the account → `Author`; deduplicated by `logId`. A part already hidden and suppressed is dropped; a part hidden but not suppressed stays. Pre-attack is judged per page (ruling R11): the page's threshold is the account's first revision on that page, else `t0`; when the revision just before the threshold carries (`Yes`), every finding of that page has `preAttack = true`, and the page is not in `dirtyPages`. Deletion logs (type `delete` with action `delete`, `delete_redir` or `delete_redir2`, or `suppress` with action `delete`) whose comment or target matches lead to the page's archive whether or not they are already suppressed, and every followed page's deleted revisions are read (`deletedOf`). `titleHits` = followed pages and window titles that `metaMatcher` matches. `current` = the finding's revision is the page's current one.

- [ ] **Step 1: Write the failing tests** (one `FakeSite` staged as the spec's Intent, with `Sensitive(Seq("1 Example Street"), "ExampleVandal", Metadata)`):
  - `"Finder" should "find the vandal's revisions, the revert summary and the report"`: findings include the vandal's revision (`Text`, `Author`), the patroller's revert (`Summary` only, since its text no longer carries), the noticeboard revisions between the report and its removal (`Text`), and none of the noticeboard's later revisions.
  - `it should "find a deleted page's revisions and its deletion log comment"`.
  - `it should "list the talk page whose title carries the name"` in `titleHits`.
  - `it should "mark a page that carried the string before the attack"` (Review Focus 4): a page whose text held `1 Example Street` before the vandal's first edit gives findings with `preAttack = true`.
  - `it should "keep a summary that was hidden only to admins"` and `it should "drop a part already suppressed"`.
  - `it should "read nothing more on a wiki where the account never acted"`: the fake records no `window` or `history` call.
  - `it should "sweep every window edit"`: 5 window edits in namespace 0 and 2 in namespace 4 by other accounts → 7 diffs are read, whatever the namespace.
  - `it should "not send the strings to search unless asked"`: the fake's recorded `search` queries are empty for the `Metadata` level without `searchStrings`.
- [ ] **Step 2:** Run; expected: does not compile. **Step 3:** Implement. Run; expected: pass.
- [ ] **Step 4:** Commit `feat(bots): the finder`.

### Task 11: The planner

**Files:**
- Create: `BO/Planner.scala`
- Test: `BOT/PlannerSpec.scala`

**Interfaces:**
- Consumes: `SiteFindings`, `GlobalAccount`, `UserInfo` per site, central rights.
- Produces:
  ```scala
  enum Stop:
    case GlobalLock(hide: Boolean)
    case LocalBlock(site: Site, hideName: Boolean)
  enum HandOffReason:
    case NoRight(right: String)
    case TitleCarriesString
    case AbuseLog
    case PreAttack
    case Unreadable
    case HideLimit
    case HideName
    case Excluded
    case CleanEditStopped           // set by the applier
  final case class HandOff(site: Site, item: Option[ItemRef], parts: Set[Part], reason: HandOffReason, link: Option[String])
  final case class SitePlan(site: Site, oversighters: Int, stop: Option[Stop.LocalBlock],
      clean: Vector[CleanEdit], suppressions: Vector[Suppression], handOffs: Vector[HandOff])
  final case class Plan(global: Option[Stop.GlobalLock], sites: Vector[SitePlan])
  final case class PlanOptions(stop: Boolean = true, excluded: Set[String] = Set.empty)
  final case class SiteInput(findings: SiteFindings, operator: UserInfo, oversighters: Int)
  object Planner:
    def plan(name: NameLevel, accountName: String, account: Option[GlobalAccount], centralRights: Set[String],
        sites: Vector[SiteInput], textMatcher: Matcher, options: PlanOptions): Plan
  ```
- Rules:
  - Global: with `centralauth-lock` and an account → `GlobalLock(hide)`, `hide` = level ≠ `NotSensitive` ∧ `centralauth-suppress` ∧ `editCount ≤ 1000`; a wanted hide that the count forbids adds a `HideLimit` hand-off on the first site that is not excluded.
  - A revision is by the account when its user is `accountName`, at every name level (ruling R13).
- On a wiki where the local account is already `blocked`, no block is planned (MediaWiki would answer `alreadyblocked`), only the `HideName` or `HideLimit` hand-off below when the level is not `NotSensitive` (ruling R14).
- Local block on a site when there is no `GlobalLock(hide = true)` for it and the operator has `block`: `LocalBlock(hideName = false)` always, because no grant carries `hideuser` (Task 0); when the level is not `NotSensitive`, a `HideName` hand-off for that site (the operator hides the name interactively; `HideLimit` instead when the local edit count is over 1000).
  - The name is hidden on a site only when a `GlobalLock(hide = true)` covers it and the account was not already blocked there; there `Part.Author` is removed from findings of the account's own revisions and logs; elsewhere it stays, so the author is suppressed revision by revision.
  - Suppressions need `suppressrevision`; without it each finding becomes `NoRight("suppressrevision")`. Group by `(itemType, target, parts)`, chunk by 500 when the operator has `apihighlimits`, else 50. A `current` finding's `Text` stays in its suppression only when a clean edit is planned for its page.
  - Clean edits, for each `dirtyPage`: if every revision in `sinceClean` is by the account and `lastClean` is set → `Restore(lastClean)`; else if the first revision of `sinceClean` (the one that brought the string back in) is by the account → `Undo(the account's revisions in sinceClean, newest first)`; else → `Redact` (Review Focus 3). `preview` = `Masking.mask(currentText, textMatcher.spans(currentText))`.
  - Hand-offs: `titleHits` → `TitleCarriesString` with link `index.php?curid={pageId}&action=delete`; each `abuseLog` id → `AbuseLog` with `Special:AbuseLog/{id}`; `preAttack` findings → `PreAttack` (never suppressed); `unreadable` → `Unreadable`; an excluded site keeps only hand-offs (`Excluded`) and no stop.
- [ ] **Step 1: Write the failing tests:**
  - `"Planner" should "lock and hide globally for a steward"`: rights `centralauth-lock`, `centralauth-suppress`, a 10-edit account → `global == Some(GlobalLock(true))`, no `LocalBlock` on unblocked sites, no `LocalBlock` and a `HideName` hand-off on a site where the account was already blocked (R14).
  - `it should "block locally for a local oversighter and hand off the other wikis"`: rights on site A only → A has `LocalBlock(_, false)`, a `HideName` hand-off, suppressions whose account revisions keep `Part.Author`; B has `NoRight("suppressrevision")` hand-offs and no actions.
  - `it should "not hide over the edit limit"` (Review Focus 5): a 1500-edit account → `GlobalLock(false)`, a `HideLimit` hand-off, and `Part.Author` kept in the account's revisions' suppressions.
  - `it should "choose the clean edit"`: only the vandal since the last clean revision → `Restore(lastClean)`; the vandal added the string and an unaware user edited elsewhere afterwards → `Undo(Vector(vandal's revision))`; someone else restored the vandal's text after a revert (Review Focus 3) → `Redact`; a report by the patroller quoting the string → `Redact`.
  - `it should "hand off pre-attack pages, titles and AbuseLog entries with links made of ids"`: every `link` matches `^(index\.php\?curid=\d+&action=delete|Special:AbuseLog/\d+)$`.
  - `it should "chunk by the operator's limit"`: 120 revisions of one page → three suppressions of at most 50, or one with `apihighlimits`.
  - `it should "leave an excluded wiki to its oversighters"`.
- [ ] **Step 2:** Run; expected: does not compile. **Step 3:** Implement. Run; expected: pass.
- [ ] **Step 4:** Commit `feat(bots): the planner`.

### Task 12: The applier

**Files:**
- Create: `BO/Applier.scala`
- Test: `BOT/ApplierSpec.scala`

**Interfaces:**
- Produces:
  ```scala
  final case class Texts(summary: String, revdelReason: String, lockReason: String, blockReason: String)
  object Texts { val Default: Texts = Texts("Removing personal data", "Personal data", "Cross-wiki abuse", "Abuse") }
  final case class SiteOutcome(site: Site, stop: Option[Outcome], clean: Vector[(CleanEdit, Outcome)], items: Vector[ItemOutcome])
  object Applier:
    def global[F[_]](central: Central[F], name: String, lock: Stop.GlobalLock, texts: Texts)(using MonadError[F]): F[Outcome]
    def site[F[_]](writer: SiteWriter[F], name: String, plan: SitePlan, matcher: Matcher, texts: Texts)(using MonadError[F]): F[SiteOutcome]
    def checkTexts(texts: Texts, matcher: Matcher): Either[String, Texts]   // Left names the field that matches
  ```
- Rules: order within a site: stop, clean edits, suppressions in plan order. A failed write is an `Outcome`, never thrown on: a thrown `WikiError` becomes `Failed(SafeError.describe(e))`, a typed refusal `Refused(code)`. A clean edit that fails drops `Text` from the suppression of that page's formerly current revision and records `CleanEditStopped`. The writer's `clean` for `Undo` re-reads the current text after the undo and redacts what still matches (Task 14).
- [ ] **Step 1: Write the failing tests** (on a `FakeSite`): order of the fake's recorded writes is block, clean, suppress; a `Refused("ipb_hide_invalid")` block is reported and the suppressions still run (Review Focus 5); a failed clean edit leaves the formerly current revision's text unsuppressed and reported; `checkTexts` refuses a summary override `"About 1 Example Street"`.
- [ ] **Step 2:** Run; expected: does not compile. **Step 3:** Implement. Run; expected: pass.
- [ ] **Step 4:** Commit `feat(bots): the applier`.

### Task 13: The verifier and the report

**Files:**
- Create: `BO/{Verifier,Report}.scala`
- Test: `BOT/{Verifier,Report}Spec.scala`

**Interfaces:**
- Produces:
  ```scala
  final case class Verification(site: Site, notHidden: Vector[ItemRef], stillVisible: Vector[ItemRef],
      newActivity: Int, accountStopped: Boolean)
  object Verifier:
    def verify[F[_]](operator: SiteReader[F], anonymous: SiteReader[F], name: String, plan: SitePlan,
        findings: SiteFindings, sensitive: Sensitive)(using MonadError[F]): F[Verification]
  object Report:
    def render(plan: Plan, global: Option[Outcome], outcomes: Vector[SiteOutcome], checks: Vector[Verification]): String
    def handOffs(plan: Plan, outcomes: Vector[SiteOutcome]): String
    def planFile(plan: Plan): String         // ids and actions only; no preview
  ```
- Rules: `notHidden` = planned items whose parts the operator reader does not see as hidden and suppressed (`revisions` for revisions, `deletedOf` for archives, `logsBy`/`logsAbout` for logs); `stillVisible` = anonymous `window(findings.windowStart)` rows (none when it is `None`) and cleaned pages' current texts that `metaMatcher`/`textMatcher` still match; `newActivity` = anonymous and operator window rows since `findings.startedAt` by the account or matching (Review Focus 2); `accountStopped` = the operator reader's `account(name)` is blocked or the plan has a global lock that succeeded. `render` says `rerun` for a site with `newActivity > 0` or anything not hidden. The three texts contain no string and, at levels other than `NotSensitive`, no name; they show wiki ids, item ids, part names and reasons.
- [ ] **Step 1: Write the failing tests:**
  - `"Verifier" should "report an edit made during the run"` (Review Focus 2): a vandal edit added to the fake after `startedAt` gives `newActivity == 1`, and `render` contains `rerun` for that site.
  - `it should "report a planned item left visible"`.
  - `"Report" should "never contain a string or the name"`: for plans and outcomes generated from `FakeSite` scenarios with strings `1 Example Street`, `Example Person` and the name `ExampleVandal` at `Metadata`, none of `render`, `handOffs`, `planFile` contains any of them (also case-folded); `planFile` contains no `█`.
- [ ] **Step 2:** Run; expected: does not compile. **Step 3:** Implement. Run; expected: pass.
- [ ] **Step 4:** Commit `feat(bots): verification and the report`.

### Task 14: The ports over the library; sites and fan-out

**Files:**
- Create: `BO/{WikiSiteReader,WikiSiteWriter,WikiCentral}.scala`, `BC/{FanOut,Sites}.scala`
- Test: `BOT/WikiPortsSpec.scala` (scripted), `BCT/{FanOut,Sites}Spec.scala`

**Interfaces:**
- Produces:
  ```scala
  final class WikiSiteReader[F[_]](val site: Site, wiki: Wiki[F]) extends SiteReader[F]
  final class WikiSiteWriter[F[_]](val site: Site, wiki: Wiki[F]) extends SiteWriter[F]
  final class WikiCentral[F[_]](wiki: Wiki[F]) extends Central[F]
  // bots common
  object FanOut:
    def run[A](sites: Seq[Site], parallelism: Option[Int])(job: Site => A): Vector[(Site, Either[Throwable, A])]
  final case class OpenSite(site: Site, wiki: Wiki[Identity], user: UserInfo)
  object Sites:
    def open(site: Site, credentials: Credentials, config: WikiConfig, backend: Backend[Identity]): OpenSite
    def anonymous(site: Site, config: WikiConfig, backend: Backend[Identity]): Wiki[Identity]
  ```
- Rules: each reader method is one binding (Task 1's signatures): `contributions` → `UserContribs.byUser` with `ucdir=newer`; `deletedContributions`/`deletedOf` → `AllDeletedRevisions`; `logsBy`/`logsAbout` → `LogEvents`; `window` → `RecentChanges` with `rcstart`, `rcdir=newer`, `rcprop=title|ids|user|comment|loginfo|timestamp`; `history` → `Revisions.historyById` oldest first from the revision before `since` (one extra request with `rvdir=older`, `rvlimit=1`, `rvstart=since`); `revisions`/`content` → the query engine with `revIds` and `Revisions` (content with `texthidden`, `suppressed`); `diff` → `Compare` (`fromrev`, `torev`, `prop=diff`), the changed lines read from the diff's `diff-deletedline` and `diff-addedline` cells with HTML entities decoded and tags removed, `None` on a `missingcontent`/permission error; `backlinks` → `Backlinks`; `subpages` → `AllPages` with `apprefix`; `search` → `Search` sent as POST (`param` or the request's `post`, whichever the binding allows; the plan records which); `abuseLog` → the one raw request of Decisions; `oversighters` → `AllUsers` with `augroup=suppress`, counted; `account` → `Users.byNames` with edit count and block fields; `operator` → `wiki.session.userInfo`. The writer: `block` → `Block`; `suppress` → `RevisionDelete` (type, `target` when the type needs it, ids, hide, `suppress=yes`); `clean` → `Restore`: `Edit` with the clean revision's text and `baserevid` = `baseRevId`; `Undo`: `Edit` with `undo`/`undoafter` per revision, newest first, then, if `wiki.pages.text` still matches, `wiki.pages.edit(title, summary)(matcher.redact(_))`; `Redact`: that `wiki.pages.edit` alone. `WikiCentral`: `GlobalUserInfo.byName(name, Merged, Unattached, Editcount)` → `GlobalAccount` with `Site.wikimedia(wiki, url)`; `lock` → `SetGlobalAccountStatus(locked = lock, hidden = suppressed or empty)`. Typed errors become `Outcome.Refused(code)`. `FanOut` runs one virtual thread per site, every site at once when `parallelism` is `None` (the default, owner's decision 2026-12-12: rate limits are mostly per wiki), at most `n` at once with `Some(n)` (a semaphore); results in the order of `sites`, and a job's exception stays with its site. Within one site the job is sequential (one `Wiki` per site), except on a wiki where the operator has `noratelimit`: there `Sites.open` opens `writers` logged-in `Wiki`s with `writeInterval = 0`, and the finder's followed-page reads and the applier's per-page work are split over them by page (Decisions).
- [ ] **Step 1: Write the failing tests:** one scripted case per reader method with the exact parameters it sends (`ScriptedBackend.sync`, `Step.api`, ending with `assertExhausted()`); `diff` on a recorded `compare` fixture gives the changed lines without markup; the writer's `Undo` that still matches sends an undo and then a redacting edit guarded by the revision it read; `Refused("canthide")` for a scripted `canthide`; `FanOut` with `None` over 5 sites runs all 5 at once (each job waits on a gate until all 5 have started, no sleeps); with `Some(2)` it never runs 3 at once (an observable gate, no sleeps); and returns a failure for the failing site only; `Sites.open` logs in and returns the user's rights.
- [ ] **Step 2:** Run `sbt "botsOversight/testOnly *WikiPortsSpec" "botsCommon/testOnly *FanOutSpec *SitesSpec"`. Expected: does not compile. **Step 3:** Implement. Run; expected: pass.
- [ ] **Step 4:** Commit `feat(bots): the oversight ports over the library; sites and fan-out`.

### Task 15: The command-line run

**Files:**
- Create: `BO/{Options,Main}.scala`, `BC/Terminal.scala`
- Test: `BOT/{Options,Run}Spec.scala`

**Interfaces:**
- Produces:
  ```scala
  final case class Options(account: String, level: NameLevel, sites: Vector[Site], global: Boolean,
      central: Site, since: Option[Instant], stringsFile: Option[java.nio.file.Path], searchStrings: Boolean,
      parallelism: Option[Int], excluded: Set[String], planOut: Option[java.nio.file.Path],
      stopFirst: Boolean, texts: Texts)
  object Options:
    def parse(args: Seq[String]): Either[String, Options]
  trait Terminal:
    def readHidden(prompt: String): String
    def readLine(prompt: String): String
    def println(line: String): Unit
  object Terminal:
    def system: Terminal                    // System.console; fails when there is none
  object Run:
    def apply(options: Options, terminal: Terminal, open: Site => OpenSite, anonymous: Site => SiteReader[Identity],
        central: Option[Central[Identity]], readerOf: OpenSite => SiteReader[Identity],
        writerOf: OpenSite => SiteWriter[Identity], clock: () => Instant): Int   // exit code
  object Main:
    def main(args: Array[String]): Unit
  ```
- Rules: arguments `--account NAME`, `--name-level not-sensitive|metadata|everywhere` (default `metadata`), `--global` (sites from the central account) or `--site ID=ENDPOINT` (repeatable), `--central HOST` (default `meta.wikimedia.org`), `--since ISO`, `--strings-file PATH`, `--search-strings`, `--parallelism N` (optional cap; default every wiki at once), `--writers N` (workers per wiki where the operator has `noratelimit`; default 4), `--exclude ID,…`, `--plan-out PATH`, `--stop-first`, `--summary`, `--reason`. The strings are read with `readHidden`, one per prompt, until an empty answer (or from the file, which the bot does not delete and says so). The run: open sites (`FanOut`), optionally stop first (confirm `yes`), find (`FanOut`), plan, print the plan with masked previews and counts, ask `apply? (yes / no / per wiki)`, apply (`FanOut`), verify, print the report and the hand-offs, write `planFile` if asked. Any error printed goes through `SafeError.describe`. Exit 0 when every site verified clean, 1 when something is left (rerun or hand-offs), 2 on a usage error. `Main` wires `Credentials.fromEnv`, `BotConfig.forSite`, `DefaultSyncBackend`, `Sites`, the `Wiki*` ports and `Terminal.system`.
- [ ] **Step 1: Write the failing tests:**
  - `OptionsSpec`: a full argument list parses; `--name-level x` and a missing `--account` are `Left` naming the option; `--site a=http://localhost:8080/api.php` gives `Site("a", ...)`.
  - `"Run" should "apply nothing when the operator answers no"`: on two `FakeSite`s with a scripted `Terminal`, the fakes record no write.
  - `it should "show no string on the terminal except masked"`: everything the scripted `Terminal` printed contains no `Example Street` and no `ExampleVandal` (level `Metadata`), and contains `█`.
  - `it should "print an echoing API error safely"` (Review Focus 1): a site whose reader throws `ApiError("badvalue", "… 1 Example Street …")` is reported as `ApiError(badvalue)`; the other site is still planned.
  - `it should "exit 1 and say rerun when the account acted during the run"`.
- [ ] **Step 2:** Run; expected: does not compile. **Step 3:** Implement. Run; expected: pass.
- [ ] **Step 4:** Commit `feat(bots): the oversight bot's command line`.

### Task 16: Three container wikis and the end-to-end run

**Files:**
- Modify: `docker/mediawiki/compose.yml`, `docker/mediawiki/setup.sh`, `scripts/mediawiki-container.sh`, `TEST/ContainerWiki.scala` (only if a helper is shared)
- Create: `BOT/OversightContainerSpec.scala`, `BOT/ContainerSites.scala`

**Interfaces:**
- Produces: `MEDIAWIKI4S_CONTAINER_WIKIS=3 scripts/mediawiki-container.sh up` starts services `mediawiki`, `mediawiki2`, `mediawiki3` on loopback ports 8080, 8081, 8082 (each `MEDIAWIKI4S_CONTAINER_PORT{n}` overridable), sitenames `ExampleWiki`, `ExampleWiki2`, `ExampleWiki3`; `env` prints, for wiki `n` ≥ 2, every variable of Task 2's environment file with the suffix `_{n}`. Default (`WIKIS` unset) is one wiki, as today.
- Rules: `setup.sh` takes the sitename and the variable suffix from the environment `up` passes; each wiki gets Task 2's rights and accounts. `ContainerSites` builds the three `Site`s and credentials from those variables, refusing a non-loopback endpoint (`ContainerWiki.requireLoopback`) and checking each sitename before the first login.
- [ ] **Step 1: Write the failing spec** `OversightContainerSpec` (`taggedAs Container`), which stages with the vandal's and the patroller's sessions, then runs `Run` with a scripted `Terminal` answering `yes`, `--site` for the three wikis, the string `1 Example Street`, level `Metadata`, `--since` the start of the spec:
  - wiki 1: the vandal adds the string to page A; the patroller reverts with summary `Reverted edits by ExampleVandal`; the patroller creates `User talk:ExampleVandal`; the patroller reports on `Project:Noticeboard` quoting the string, and a later edit removes the report.
  - wiki 2: the vandal adds the string to page B; the patroller edits another section of B (so B's current text carries it); `ExampleAdmin` hides the vandal's revision's text without suppression.
  - wiki 3: the vandal creates page C with the string; the patroller deletes C (the default reason quotes the content).
  - Then, read anonymously: every revision that carried the string has `texthidden`; the revert summary is `commenthidden`; the noticeboard revisions after the removal are not hidden; B's current text no longer contains the string and the patroller's section edit is still in it; the vandal's revisions show `userhidden`; C's deletion log comment is hidden (operator reader: `suppressed`); the hand-off list names the talk page by `curid`; the run's exit code is 1 (the hand-off).
- [ ] **Step 2:** Run with the containers: `MEDIAWIKI4S_CONTAINER_WIKIS=3 scripts/mediawiki-container.sh up`, `eval "$(scripts/mediawiki-container.sh env)"`, `sbt "botsOversight/testOnly *OversightContainerSpec"`. Expected: fails (only one wiki starts).
- [ ] **Step 3:** Implement the container changes. Rerun. Expected: pass. Also run the core Container specs with `WIKIS` unset: pass. Then `scripts/mediawiki-container.sh down`.
- [ ] **Step 4:** Commit `test(bots): three container wikis and the oversight bot end to end`.

### Task 17: Documentation and full verification

**Files:**
- Create: `bots/README.md`
- Modify: `CLAUDE.md`, the spec

- [ ] **Step 1:** `bots/README.md`: what the bot does and does not do; the credential and grants (from Task 0's outcome: `basic`, `highvolume`, `editpage`, `blockusers`, `viewdeleted`, `delete`, `oversight`, `viewrestrictedlogs`, and `setglobalaccountstatus` for stewards; 2FA enrolled on the account; the name hide of a local block done by hand); `MEDIAWIKI4S_USER_AGENT` with a contact; every option; the run's steps; the three name levels; that strings are never written and the strings file is not deleted by the bot; the hand-off list; exit codes; Known gaps (below).
- [ ] **Step 2:** `CLAUDE.md`: under Modules, `bots` (the aggregate), `botsCommon`, `botsOversight` in two lines each; under Bindings, `RevisionDelete`, `Block`, `AllDeletedRevisions`, the `Revisions` flags, `SetGlobalAccountStatus`; under Known gaps: the raw `abuselog` read; old file versions not searched; AbuseFilter entries handed off; page titles handed off; the diff sweep is complete and therefore slow on a large wiki; history older than 30 days is reached only through the account's own contributions and logs and the followed pages; CentralAuth behaviour tested only by scripts; the bot's run is synchronous per site.
- [ ] **Step 3:** In the spec, mark the Decisions of this plan as recorded and the status as approved and planned.
- [ ] **Step 4:** Run `sbt -Dsbt.color=false test scalafmtCheckAll scalafmtSbtCheck` (expected: pass), `scripts/check-private-strings.py` through the hooks (commit), and the container run of Task 16 once more (expected: pass).
- [ ] **Step 5:** Commit `docs: the oversight bot`.
