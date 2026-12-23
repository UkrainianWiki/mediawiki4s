# Opaque UserId and GlobalUserId Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every hand-written public signature that holds a user id holds an `id.UserId` (an
account's id on one wiki) or an `id.GlobalUserId` (CentralAuth's id, the same on every wiki of a
farm), from the records through `core`, the Wikimedia pack and the oversight bot; the two refuse
each other, and the number 0 that MediaWiki sends for "no account" never becomes an id. The pull
request also takes the three small follow-ups left by the `RevisionId` pull request.

**Architecture:** Two opaque types over `Long` join `PageId` and `RevisionId` in `model`'s `id`
package, shaped exactly like `RevisionId` (companion: `apply`, `value`, `unapply`, `Ordering`,
`CanEqual`), their codecs givens of `core`'s `json.IdCodecs`, their numbers givens of
`query.IdNumber`, so `Fields.optionalId[UserId]` reads 0 as `None`. Where 0 carries meaning today it
becomes a flag or a `None`: `Contributor.from` takes `unregistered: Boolean` instead of a user id 0,
and `session.UserInfo.id` is `Option[UserId]`, `None` for an anonymous session. Generated setters
still take numbers (step 2 of the design).

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, upickle 4.4.1, ScalaTest (FlatSpec).

**Spec:** `docs/superpowers/specs/2026-12-22-opaque-ids-design.md` (pull request 3 of step 1), as
amended by `docs/superpowers/specs/2026-12-23-json-free-model-design.md` (codecs in `core`).

## Global Constraints

- The equality policy stands (owner, 2026-12-23): a `CanEqual` given in each companion, no
  `strictEquality`. `UserId(1) == GlobalUserId(1)`, `UserId(1) == 1L` and `UserId(1) == PageId(1)`
  do not compile.
- Typed literals only: no entry point keeps a `Long` overload beside the typed one.
- Each companion has exactly `apply`, `value`, `unapply`, `given Ordering`, `given CanEqual[X, X]`;
  no implicit conversion, no arithmetic; codecs in `core`'s `json.IdCodecs`, never in `model`.
- The wire is unchanged: an id is sent and read as its number.
- An id is never 0: every place where the server sends 0 or `""` for none reads `None`
  (`optionalId`, or the block answer's reader), and nothing writes `UserId(0)` in main code.
- `MergedAccount.localId` is a `UserId` of the wiki its row names (`wiki`), not of the wiki asked;
  its scaladoc says so. No `(wiki, id)` pair type.
- Not in this pull request: log ids (`LogEvents.logid`, `Kind.Logging`, `blockEntry`), block ids
  (`BlockResult.blockId`, `UserBlock.id`), AbuseLog entry ids, `recentchanges`' `rcid`, the generated
  setters (`ususerids`, `ucuserids`, `BlockParams.userid`, `UserRightsParams.userid`,
  `GlobalUserInfoParams.id`, `GlobalUsersParams.centralids`), `blockedbyid` and `actorid` (not read
  today), a global id on the bot's `GlobalAccount` (it reads none today).
- Code rules (CLAUDE.md): no default arguments in new signatures (`AccountRecord`'s existing
  defaults stay), no `var`/`null`/`return`, no tuple accessors, no fully qualified names, named
  constants, fatal warnings; in the bots an id goes into a string as `id.value`.
- Tests write their expected values typed (`UserId(1001)`, `Some(GlobalUserId(7001))`), never
  `1001L`: `shouldBe` compares as `Any`.
- The bots do not compile between Task 3 and Task 5; each task's test command names the projects
  that do.
- Synthetic ids and neutral accounts; nothing personal in files or commit messages; the
  private-strings hook is never bypassed. Commits on branch `opaque-user-id`, each ending with the
  session's two attribution lines; the pull request is opened, never merged without the owner's
  approval.

## Review Focus

1. A revision or upload by an unregistered name (`"userid": 0`, not anonymous, not temporary) still
   gives `Contributor.Unregistered(name)` through `toRecord`, now without a 0 id (Task 3).
2. An anonymous session's `meta=userinfo` (`"id": 0, "anon": true`) reads `id = None`, and `mwx
   whoami` prints `id: none` for it (Task 4).
3. The block answer's `userID` of 0, `""` or absent reads `None`, a number or a string of digits
   `Some(UserId(n))`; the block id beside it is still read as before (Task 3).
4. `GlobalUserInfo.toRecord` fills `globalId` with the CentralAuth id and leaves `localId` `None`;
   `Users.toRecord` the reverse; swapping the two does not compile (Task 3).
5. `UserLookup.MissingId` carries the asked id as a `UserId` (Task 3).

---

### Task 1: The `RevisionId` follow-ups

The three minors the `RevisionId` review deferred and that need code. (Of the other three: an
archive answer item whose id is not a timestamp cannot occur, since `ApiRevisionDelete` keys the
items by `RevDelArchiveItem::getId()`, `ar_timestamp`, and keeps that `id` over `getApiData`'s, so
failing closed stands; `shouldBe` comparing as `Any` is documented in the design; the `Logging`
branch's empty `hide` goes to the `LogId` pull request with `logEntries`.)

**Files:**
- Modify: `core/src/main/scala/ua/org/wikimedia/mediawiki4s/modules/RevisionDelete.scala`
- Modify: `bots/oversight/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/oversight/NearMisses.scala:50`
- Modify: `bots/oversight/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/oversight/FinderRun.scala:252`
- Test: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/RevisionDeleteSpec.scala`

- [ ] **Step 1: Write the failing test** `"RevisionDelete.archived" should "refuse an instant
  with a fraction of a second inside F, sending nothing"`: a `ScriptedBackend.sync` with no steps
  (after the login of `TestSession.loggedIn()`), `wiki.call(RevisionDelete.archived("Example",
  Seq(Instant.parse("2026-12-01T12:00:00.500Z")), Nil, Nil, Suppress.Yes, "r"))` fails with an
  `IllegalArgumentException` whose message contains `2026-12-01T12:00:00.500Z` and `whole second`;
  `assertExhausted()`. A second case: building the call (without `wiki.call`) does not throw.
- [ ] **Step 2: Run it** — `sbt "core/testOnly *RevisionDeleteSpec"`. Expected: FAIL (the
  instant is sent truncated, the script has no step).
- [ ] **Step 3: Implement.** `typed` takes its params by name (`params: => RevisionDeleteParams`),
  evaluated in `request`; `archived` checks each `at` (`getNano != 0`) there and throws
  `IllegalArgumentException(s"RevisionDelete.archived: $instant is not a whole second; MediaWiki
  names a deleted revision by its second (yyyyMMddHHmmss)")`. Its scaladoc says so.
- [ ] **Step 4: Run it** — same command. Expected: PASS, the spec's other cases too.
- [ ] **Step 5: The bot's two edits** (behaviour unchanged, covered by `FinderSpec`'s "the text
  decides" cases and `NearMissesSpec`): `NearMisses` writes `s"rev:${id.value}"`; `FinderRun`'s
  correction keeps a finding unless `Kind.refine(Kind.Revision, f.item).exists(_.id == cur.revId)`,
  replacing the comparison of an `ItemRef[?]`'s id under universal equality.
- [ ] **Step 6: Run** `sbt core/test botsOversight/test`. Expected: PASS.
- [ ] **Step 7: Commit** `RevisionId follow-ups: archived refuses a fraction of a second; the bot's id comparisons checked`.

### Task 2: `id.UserId` and `id.GlobalUserId`

**Files:**
- Create: `model/src/main/scala/ua/org/wikimedia/mediawiki4s/id/UserId.scala`,
  `model/.../id/GlobalUserId.scala` (as `RevisionId.scala`; scaladoc: `UserId` is MediaWiki's
  `user_id` on one wiki, `GlobalUserId` CentralAuth's `gu_id`, shared by the farm; neither is 0,
  which MediaWiki sends for no account)
- Modify: `core/.../json/IdCodecs.scala`, `core/.../query/IdNumber.scala` (a given each)
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/id/UserIdSpec.scala`

- [ ] **Step 1: Write the failing spec**, following `RevisionIdSpec`: `UserId(1001).value shouldBe
  1001L`; `UserId(5) match { case UserId(5L) => }`; sorting `Vector(UserId(3), UserId(1))` gives
  `Vector(UserId(1), UserId(3))`; `typeCheckErrors` is non-empty for `UserId(1) == GlobalUserId(1)`,
  `UserId(1) == 1L`, `UserId(1) == PageId(1)`, `val u: UserId = 1L`, `val g: GlobalUserId =
  UserId(1)`, and empty for `UserId(1) == UserId(1)`; upickle writes `UserId(1001)` and
  `GlobalUserId(7001)` as `1001` and `7001` and reads them back typed;
  `Fields.optionalId[UserId]("userid")` reads `{"userid": 0}` and `{}` as `None` and `{"userid":
  1001}` as `Some(UserId(1001))`.
- [ ] **Step 2: Run it** — `sbt "core/testOnly *UserIdSpec"`. Expected: compilation fails (no
  `UserId`).
- [ ] **Step 3: Implement** the two files and the two givens.
- [ ] **Step 4: Run it** — same. Expected: PASS.
- [ ] **Step 5: Commit** `id.UserId and id.GlobalUserId`.

### Task 3: The records, `core`'s reads and the Wikimedia pack hold the ids

**Files:**
- Modify: `model/.../record/AccountRecord.scala` (`localId: Option[UserId]`, `globalId:
  Option[GlobalUserId]`), `model/.../record/Contributor.scala`
- Modify in `core/.../modules/`: `Users.scala` (`identity`: `required[UserId]`; `recordFields`;
  `toRecord`; the `MissingId` read), `Revisions.scala` (`userid`: `optionalId[UserId]`; the tuple
  types; `contributorOf`), `ImageInfo.scala`, `RecentChanges.scala`, `LogEvents.scala`,
  `UserContribs.scala`, `Compare.scala` (`fromuserid`, `touserid`), `Block.scala`
- Modify: `core/.../model/User.scala` (`UserLookup.MissingId(userId: UserId)`),
  `core/.../model/BlockResult.scala` (`Blocked(userId: Option[UserId], blockId: Option[Long], …)`)
- Modify: `ext-wikimedia/.../wikimedia/GlobalUserInfo.scala` (`identity`'s `id`:
  `required[GlobalUserId]`; `recordFields`; `toRecord`; `merged`'s `id` as `UserId`),
  `ext-wikimedia/.../wikimedia/model/GlobalUser.scala` (`MergedAccount.localId: UserId`, scaladoc:
  the account's id on `wiki`)
- Test: `RecordsSpec`, `UserModulesSpec`, `SelectedListsSpec`, `RevisionsSpec`, `ImageInfoSpec`,
  `BlockSpec`, `BindingSupportSpec`, `BindingStyleSpec`, `ListModulesIntegrationSpec`,
  `WikimediaBindingsSpec` (literal counts in the inventory: about 45)

**Interfaces:**
- Produces: `Contributor.from(user: Option[String], userId: Option[UserId], unregistered: Boolean,
  hidden: Boolean, anonymous: Boolean, temporary: Boolean): Option[Contributor]`; order: hidden,
  then temporary (`userId.map(Temporary(_, name))`, falling back to `Unregistered(name)` when
  there is no id and `unregistered` is set), then anonymous (`Ip`), then `unregistered`
  (`Unregistered(name)`), else `userId.map(Named(_, name))`. `Contributor.Named(id: UserId, …)`,
  `Temporary(id: UserId, …)`. `Revisions.contributorOf` passes `unregistered` through and no longer
  restores a 0.

- [ ] **Step 1: Write the failing tests.** `RecordsSpec`: `Contributor.from(Some("ExampleUser"),
  None, unregistered = true, hidden = false, anonymous = false, temporary = false) shouldBe
  Some(Unregistered("ExampleUser"))`; with `Some(UserId(1001))` and `unregistered = false`,
  `Some(Named(UserId(1001), "ExampleUser"))`; the temporary, IP and hidden cases with typed ids;
  `typeCheckErrors("AccountRecord(\"ExampleUser\", localId = Some(GlobalUserId(1)))")` non-empty.
  `RevisionsSpec` and `ImageInfoSpec`: an unregistered row (`"userid": 0`) still gives
  `Unregistered` through `toRecord` (Review Focus 1). `BlockSpec`: `userID` `0`, `""`, absent →
  `None`, `1003` and `"1003"` → `Some(UserId(1003))` (Review Focus 3). `UserModulesSpec`:
  `MissingId(UserId(999999999))`. `WikimediaBindingsSpec`: `toRecord` gives `AccountRecord(…,
  None, Some(GlobalUserId(7001)), …)`, `MergedAccount(…, UserId(5001), …)`. Every other expected id
  in the listed specs written typed.
- [ ] **Step 2: Run** `sbt core/Test/compile`. Expected: compilation fails on the typed
  expectations.
- [ ] **Step 3: Implement** the files above. `Block`'s reader keeps one `Option[Long]` helper for
  both keys and maps the user's with `UserId(_)`. `ListModulesIntegrationSpec` compares
  `_.userid.value > 0L`; `BindingStyleSpec` maps with `.value` where it builds `Seq[Vector[Long]]`.
- [ ] **Step 4: Run** `sbt core/test extWikimedia/test apidocs/test`. Expected: PASS.
- [ ] **Step 5: Commit** `The records, core's reads and the Wikimedia pack hold UserId and GlobalUserId`.

### Task 4: The session's user id, the test kit and `mwx whoami`

**Files:**
- Modify: `core/.../session/UserInfo.scala` (`id: Option[UserId]`, `None` for 0; scaladoc: an
  anonymous session has none), `testkit/.../TestSession.scala` (`user`'s `id =
  Some(UserId(1))`; the two JSON writes use `.fold(0L)(_.value)`, the wiki's 0 for none),
  `cli/.../mwx/WhoAmI.scala` (`id: none` when `None`, the number otherwise)
- Test: `UserInfoSpec`, `ReadListsSpec`, `WhoAmISpec`, `DiagnoseSpec`, `RunSpec` (cli)

- [ ] **Step 1: Write the failing tests.** `UserInfoSpec`: an answer `{"id": 0, "name":
  "127.0.0.1", "anon": true}` reads `id = None`, one with `"id": 1` reads `Some(UserId(1))`.
  `WhoAmISpec`: the anonymous lines hold `id: none`, the logged-in ones `id: 3` (Review Focus 2).
  The other specs build `UserInfo(Some(UserId(n)), …)` or `UserInfo(None, …)`.
- [ ] **Step 2: Run** `sbt "core/testOnly *UserInfoSpec" "cli/testOnly *WhoAmISpec"`. Expected:
  compilation fails.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `sbt core/test cli/test examples/test`. Expected: PASS.
- [ ] **Step 5: Commit** `session.UserInfo holds Option[UserId]; mwx whoami prints none for an anonymous session`.

### Task 5: The bots

**Files:**
- Modify: `bots/oversight/.../Model.scala` (`LocalAccount(id: UserId, …)`),
  `bots/oversight/.../WikiSiteReader.scala:46` (follows the binding), `bots/oversight/src/test/.../FakeSite.scala`
  (`UserRec.id: UserId`, its counter yielding `UserId`s; `operator` builds `UserInfo(Option.when(!anonymous)(UserId(1)), …)`)
- Test: `PlannerSpec` (7 literals), `WikiPortsSpec` (3), bots/common `SitesSpec` (follows `TestSession.user`)

- [ ] **Step 1: Write the typed expectations** in the specs (`LocalAccount(UserId(7), …)`,
  `UserInfo(Some(UserId(1)), …)`).
- [ ] **Step 2: Run** `sbt botsCommon/Test/compile botsOversight/Test/compile`. Expected:
  compilation fails until Step 3.
- [ ] **Step 3: Implement** the three files.
- [ ] **Step 4: Run** `sbt botsCommon/test botsOversight/test botsPopular/test`. Expected: PASS.
- [ ] **Step 5: Commit** `The oversight bot holds UserId`.

### Task 6: Documents and the whole build

**Files:**
- Modify: `docs/superpowers/specs/2026-11-30-api-client-architecture-design.md` and the sources
  addendum (`AccountRecord`, `Contributor`, `UserInfo` where the contract names them; `grep -n
  "userId\|localId\|globalId\|Contributor"`)
- Modify: `docs/compatibility.md` (the id line names `UserId` and `GlobalUserId`; an id is never
  0), `CLAUDE.md` (layering 10: `id` holds the four; `optionalId` names `UserId`; the session's
  `UserInfo.id`; `Block`'s result; `GlobalUserInfo`'s `id` and `MergedAccount`)

- [ ] **Step 1: Write the document changes.**
- [ ] **Step 2: Run the whole build as CI does**: `sbt -Dsbt.color=false -J-Xmx12g scalafmtAll
  scalafmtSbt scalafmtCheckAll scalafmtSbtCheck Test/compile "scalafixAll --check" test
  compatCheck`. Expected: exit 0, the tree unchanged by the formatter. Then `git grep -n -E
  "optionalId\[Long\]\(\"(userid|fromuserid|touserid)\"|localId: (Option\[)?Long|globalId:
  Option\[Long\]|id: Long, name"` outside `*/generated/*` gives nothing.
- [ ] **Step 3: Commit** `Documents: UserId and GlobalUserId`, push, open the pull request (`UserId
  and GlobalUserId: opaque user ids across the library and the bots`), report its checks; do not
  merge.
