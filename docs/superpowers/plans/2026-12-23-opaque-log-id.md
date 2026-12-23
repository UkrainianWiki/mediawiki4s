# Opaque LogId Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every hand-written public signature that holds a log entry's id holds an `id.LogId`, from
`core`'s reads and writes through the oversight bot; `RevisionDelete` gains its third typed form,
`logEntries`, and the bot's `Kind.Logging` is over `LogId`, so a log id is never taken for a
revision id or a plain number.

**Architecture:** One more opaque type over `Long` in `model`'s `id` package, shaped exactly like
`RevisionId` and `UserId` (companion: `apply`, `value`, `unapply`, `Ordering`, `CanEqual`), its codec
a given of `core`'s `json.IdCodecs`, its number a given of `query.IdNumber`. `core` reads `logid` as
`LogId` (`LogEvents`, `RecentChanges`, `Delete`) and `RevisionDelete.logEntries(ids: Seq[LogId], …)`
gives `RevisionDeleteResult[LogId]`, as `revisions` and `archived` give theirs. The bot's
`Suppression[LogId]` goes out through `logEntries`, replacing the raw `RevisionDelete(params)` call.
Generated setters still take numbers (step 2 of the design).

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, upickle 4.4.1, ScalaTest (FlatSpec).

**Spec:** `docs/superpowers/specs/2026-12-22-opaque-ids-design.md` (pull request 4 of step 1; its
"Revision deletion" section names `logEntries` and the rollout of `Kind.Logging`), as amended by
`docs/superpowers/specs/2026-12-23-json-free-model-design.md` (codecs in `core`).

## Global Constraints

- The equality policy stands (owner, 2026-12-23): a `CanEqual` given in the companion, no
  `strictEquality`. `LogId(1) == RevisionId(1)`, `LogId(1) == 1L` and `LogId(1) == PageId(1)` do not
  compile.
- Typed literals only: no entry point keeps a `Long` overload beside the typed one.
- The companion has exactly `apply`, `value`, `unapply`, `given Ordering`, `given CanEqual[LogId,
  LogId]`; no implicit conversion, no arithmetic; the codec in `core`'s `json.IdCodecs`, never in
  `model`.
- The wire is unchanged: a log id is sent and read as its number.
- A log id is never 0 (`log_id` counts from 1): where the server may send 0 for none
  (`recentchanges`' `rc_logid`, whose schema default is 0) it reads `None` (`optionalId`).
- `RevisionDelete.apply(params)` stays `RevisionDeleteResult[Long]`, the design's one named
  exception (its kind is known only when it runs).
- Not in this pull request: block ids (`BlockResult.blockId`, `UserBlock.id`), AbuseLog entry ids
  (`afl_id`, the bot's `abuseLog`, `Links.abuseLog`), `recentchanges`' `rcid`, the generated setters
  (`LogEventsParams` has no id parameter; `RevisionDeleteParams.ids` stays `Seq[String]`), the
  response oracle's own maps (`Seeded.logs` stays keyed by the number it reads from raw JSON, as
  `Seeded.revisions` is; the seeder writes `.value`).
- Code rules (CLAUDE.md): no default arguments in new signatures, no `var`/`null`/`return`, no tuple
  accessors, no fully qualified names, named constants, fatal warnings; in the bots an id goes into
  a string as `id.value` (`-Wtostring-interpolated`).
- Tests write their expected values typed (`LogId(7001)`, `Some(LogId(7005))`), never `7001L`:
  `shouldBe` compares as `Any`.
- The oversight bot does not compile between Task 2 and Task 3; each task's test command names the
  projects that do.
- Synthetic ids and neutral accounts; nothing personal in files or commit messages; the
  private-strings hook is never bypassed. Commits on branch `opaque-log-id`, each ending with the
  session's two attribution lines; the pull request is opened, never merged without the owner's
  approval.

## Review Focus

1. A `recentchanges` row: an edit (no `logid`) and a log row with `"logid": 0` read `None`, a log row
   with `"logid": 7005` reads `Some(LogId(7005))` (Task 2).
2. `logEntries` with no part to hide sends no `hide` (the `RevisionId` review's deferred minor: the
   bot's raw call sent `hide=` empty), with parts sends `hide=…`, and never sends `target` (Task 2,
   and the bot's request in `WikiPortsSpec`, Task 3).
3. A `revisiondelete` answer item of `type=logging` whose `id` is a number or a string of digits
   reads as that `LogId` (Task 2).
4. A `delete` answer with `"logid": null` still fails as `DeleteError.Other` with the code
   `delete-failure`; one with a number gives `Deleted(title, LogId(n))` (Task 2).
5. In the bot a log item and a revision item of the same number stay apart, and the near-miss key of
   a log row is still `log:{number}` (Task 3).

---

### Task 1: `id.LogId`

**Files:**
- Create: `model/src/main/scala/ua/org/wikimedia/mediawiki4s/id/LogId.scala` (as `UserId.scala`;
  scaladoc: a log entry's id, MediaWiki's `log_id`, never 0; not a recent change's `rcid`, a
  block's or an AbuseFilter log entry's id)
- Modify: `core/src/main/scala/ua/org/wikimedia/mediawiki4s/json/IdCodecs.scala`,
  `core/src/main/scala/ua/org/wikimedia/mediawiki4s/query/IdNumber.scala` (a given each)
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/id/LogIdSpec.scala`

**Interfaces:**
- Produces: `id.LogId` (`LogId(n: Long)`, `.value: Long`, `case LogId(7001L) =>`, `Ordering`,
  `CanEqual[LogId, LogId]`); `given ReadWriter[LogId]` in `json.IdCodecs`; `given IdNumber[LogId]`.

- [ ] **Step 1: Write the failing spec**, following `UserIdSpec`: `LogId(7001).value shouldBe
  7001L`; `LogId(5) match { case LogId(5L) => }`; sorting `Vector(LogId(3), LogId(1))` gives
  `Vector(LogId(1), LogId(3))`; `typeCheckErrors` non-empty for `val n: Long = LogId(5)`, `val l:
  LogId = 1L`, `val l: LogId = RevisionId(1)`, `LogId(1) == RevisionId(1)`, `LogId(1) == 1L`,
  `LogId(1) == PageId(1)`, and empty for `LogId(1) == LogId(1)`; upickle writes `LogId(7001)` as
  `7001` and reads it back typed; `Fields.optionalId[LogId]("logid")` reads `{"logid": 0}` and `{}`
  as `None` and `{"logid": 7001}` as `Some(LogId(7001))`.
- [ ] **Step 2: Run it** — `sbt "core/testOnly *LogIdSpec"`. Expected: compilation fails (no
  `LogId`).
- [ ] **Step 3: Implement** the file and the two givens.
- [ ] **Step 4: Run it** — same. Expected: PASS.
- [ ] **Step 5: Commit** `id.LogId`.

### Task 2: `core` reads and writes `LogId`; `RevisionDelete.logEntries`

**Files:**
- Modify: `core/src/main/scala/ua/org/wikimedia/mediawiki4s/modules/LogEvents.scala`
  (`required[LogId]("logid", Gate.anyOf("ids"))`), `.../modules/RecentChanges.scala`
  (`optionalId[LogId]("logid", Gate.anyOf("loginfo"))`; scaladoc: `ApiQueryRecentChanges` writes it
  for a log row only, and `rc_logid` defaults to 0), `.../model/DeleteResult.scala` (`Deleted(title:
  String, logId: LogId)`), `.../modules/Delete.scala` (`requiredKey[LogId]`),
  `.../modules/RevisionDelete.scala` (`logEntries`; the object's scaladoc names the three typed
  forms)
- Modify: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/Seeder.scala` (`.value` where a
  `LogId` goes into `Made`)
- Test: `RevisionDeleteSpec`, `SelectedListsSpec` (lines 47, 75, 138, 184, 193, 204),
  `PageManagementSpec`, and any spec the compiler names

**Interfaces:**
- Consumes: Task 1's `LogId`, its codec and `IdNumber`.
- Produces: `RevisionDelete.logEntries(ids: Seq[LogId], hide: Seq[RevisionDeleteParams.Hide], show:
  Seq[RevisionDeleteParams.Show], suppress: RevisionDeleteParams.Suppress, reason: String):
  ApiCall[RevisionDeleteResult[LogId]]` (`type=logging`, no `target`, through the private `change`,
  so an empty `hide` or `show` is not sent; items through `typed(…)(LogId(_))`).
  `LogEvents` rows' `logid: LogId`; `RecentChanges` rows' `logid: Option[LogId]`;
  `DeleteResult.Deleted(title: String, logId: LogId)`.

- [ ] **Step 1: Write the failing tests.** `RevisionDeleteSpec`: `"RevisionDelete.logEntries" should
  "send type=logging without a target and give log ids"` — a `Step.write("action" ->
  "revisiondelete", "type" -> "logging", "ids" -> "43|44", "hide" -> "content|user", "suppress" ->
  "yes", "reason" -> "Personal data")` answering `{"revisiondelete":{"status":"Success","type":
  "logging","items":[{"id":43,"actionhidden":true,"userhidden":true},{"id":"44","actionhidden":
  true,"userhidden":true}]}}` gives `Done(Vector(RevDelItem(LogId(43), true, Vector(), true, false,
  true), RevDelItem(LogId(44), true, Vector(), true, false, true)))` (Review Focus 3); `it should
  "send no hide when nothing is hidden"`: `logEntries(Seq(LogId(43)), Seq.empty, Seq.empty,
  Suppress.Nochange, "r").request.params` names exactly `type, ids, suppress, reason` (Review Focus
  2); `typeCheckErrors("RevisionDelete.logEntries(Seq(43L), Nil, Nil, Suppress.Yes, \"r\")")` and
  the same with `Seq(RevisionId(43))` non-empty. `SelectedListsSpec`: the `logid` expectations typed
  (`LogId(7001)`, `Some(LogId(7005))`), and a `recentchanges` row `{"type":"log","logid":0}` read
  with `RecentChanges.loginfo` gives `logid = None` (Review Focus 1). `PageManagementSpec`: the
  deletion's result is `Deleted("Example one", LogId(21))`, and `"logid": null` still fails as
  `DeleteError.Other` whose error's code is `delete-failure` (Review Focus 4).
- [ ] **Step 2: Run** `sbt core/Test/compile`. Expected: compilation fails on the typed
  expectations and `logEntries`.
- [ ] **Step 3: Implement** the files above.
- [ ] **Step 4: Run** `sbt core/test extWikimedia/test apidocs/test cli/test botsPopular/test`.
  Expected: PASS (the popular bot asks `LogEvents.ids` but reads no `logid`).
- [ ] **Step 5: Commit** `core reads and writes LogId; RevisionDelete.logEntries`.

### Task 3: The oversight bot holds `LogId`

**Files:**
- Modify in `bots/oversight/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/oversight/`:
  `Model.scala` (`Kind.Logging extends Kind[LogId](_.value)`; `Log.logId: LogId`;
  `Change.logId: Option[LogId]`), `Finder.scala` (`FileUpload(logId: LogId, …)`), `Verifier.scala`
  (`LogRow(logId: LogId, …)`, `Activity`'s `logId: Option[LogId]`, the sets of log ids),
  `Ports.scala` and `WikiSiteWriter.scala` (`blockEntry(name: String): Option[LogId]`; the
  `Kind.Logging` branch of `suppressOf` calls `RevisionDelete.logEntries(s.ids, hide, Vector.empty,
  yes, reason)`), `WikiSiteReader.scala` (follows the bindings), `NearMisses.scala`
  (`s"log:${id.value}"`), and whatever else the compiler names (`FinderRun`, `FinderItems`,
  `PlannerSite`, `Applier`)
- Modify: `bots/oversight/src/test/.../FakeSite.scala` (its logs' ids and counter as `LogId`,
  `blockEntry`)
- Test: `KindSpec`, `WikiPortsSpec` (the logging suppression at line 953), `ApplierSpec`,
  `FinderSpec`, `PlannerSpec`, `VerifierSpec`, `ReportSpec`, `FakeSiteSpec`, `NearMissesSpec`

**Interfaces:**
- Consumes: Task 2's `RevisionDelete.logEntries`, `LogEvents`' `logid: LogId`, `RecentChanges`'
  `logid: Option[LogId]`.
- Produces: `Kind.Logging: Kind[LogId]`; `SiteWriter.blockEntry(name: String): Option[LogId]`.

- [ ] **Step 1: Write the typed expectations.** `KindSpec`: `Kind.refine(Kind.Logging,
  log).map(_.id) shouldBe Some(LogId(5))`; `typeCheckErrors` non-empty for `ItemKey(Kind.Logging,
  5L)` and `ItemKey(Kind.Logging, RevisionId(5))`; `ItemKey(Kind.Logging, LogId(5)) ==
  ItemKey(Kind.Revision, RevisionId(5))` is `false` (Review Focus 5). `WikiPortsSpec`: the logging
  suppression of `LogId(43)` with `Set(Part.Target, Part.Author)` sends exactly `type=logging`,
  `ids=43`, `hide=content|user`, `suppress=yes`, `reason` and gives `ItemOutcome(ItemRef(site,
  Kind.Logging, LogId(43), None, None), Outcome.Done)`; a second case with only `Part.Summary`
  sends `hide=comment`. `NearMissesSpec`: a log row's key is `log:43`. Every log id in the listed
  specs written `LogId(n)`.
- [ ] **Step 2: Run** `sbt botsOversight/Test/compile`. Expected: compilation fails until Step 3.
- [ ] **Step 3: Implement** the files above.
- [ ] **Step 4: Run** `sbt botsCommon/test botsOversight/test botsPopular/test`. Expected: PASS.
- [ ] **Step 5: Commit** `The oversight bot holds LogId; log suppressions through RevisionDelete.logEntries`.

### Task 4: Documents and the whole build

**Files:**
- Modify: `docs/compatibility.md` (the id line names `LogId`), `CLAUDE.md` (layering 10: `id` holds
  the five, with `LogId(7001)`; `optionalId` names `LogId`; layering 7: `RevisionDelete`'s
  `logEntries`, `type=logging` with `LogId`s; layering 9: `DeleteResult.Deleted` with its `LogId`;
  the bot's `Kind`: `Logging` a `LogId`; "Adding a New API Action"'s list of `RevisionDelete`'s typed
  forms), the architecture design's "Cross-project contract" only where `grep -n
  "logId\|DeleteResult\|RevisionDelete"` finds a signature this pull request changes

- [ ] **Step 1: Write the document changes.**
- [ ] **Step 2: Run the whole build as CI does**: `sbt -Dsbt.color=false -J-Xmx12g scalafmtAll
  scalafmtSbt scalafmtCheckAll scalafmtSbtCheck Test/compile "scalafixAll --check" test
  compatCheck`. Expected: exit 0, the tree unchanged by the formatter. Then `git grep -n -E
  "\[Long\]\(\"logid\"|logId: (Option\[)?Long|Kind\[Long\]|blockEntry\(name: String\): Option\[Long\]"`
  outside `*/generated/*` gives nothing.
- [ ] **Step 3: Commit** `Documents: LogId`, push, open the pull request (`LogId: an opaque log id
  across the library and the oversight bot`), report its checks; do not merge.
