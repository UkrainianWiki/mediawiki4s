# Tagged sums, part 1: recent changes and the recorded groups — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Read a recent change as the kind it is, with the ids that kind has (pull request 1), and
record from the test container which parameters of each core module exclude each other, into
`snapshots/core/groups.json` (pull request 2).

**Architecture:** Pull request 1 is hand-written in `core`: a gate that asks for several prop values
at once, a typed `changetype`, and a `change` field that reads the type with the ids. Pull request
2 is a codegen command: a probe over a small interface of the wiki (testable without HTTP), an HTTP
session to the loopback container, and a sorted JSON file in the snapshot that nothing generated
reads yet. Pull requests 3 and 4 of the design (the table and the mechanism, the other groups) get a
plan of their own once this one has landed, since their table is written over the recorded file.

**Tech Stack:** Scala 3.9.0, sttp client4 (`SyncBackend`, `SyncBackendStub` in tests), ujson,
scalatest FlatSpec.

**Spec:** `docs/superpowers/specs/2026-12-31-tagged-sums-design.md`

## Global Constraints

- Each pull request is its own branch from `origin/main`; nothing is merged without the owner's
  approval of that pull request.
- No account names, passwords or local paths in any file, message or log line; the container's
  variables are never printed (an error names a missing variable, never a value).
- The recording runs only against a loopback host with `MEDIAWIKI4S_CONTAINER=1`, never a live wiki.
- `groups.json` holds no value that was sent; it is sorted, and the same wiki gives a byte-identical
  file.
- Option only where the server can leave out a value it was asked for (a hidden log action, 0 for
  none); never for "not requested".
- Code style of CONTRIBUTING.md: for-comprehensions, no `_1`/`_2`, named constants, warnings fatal,
  `sbt "scalafixAll --check"`, `sbt scalafmtCheckAll scalafmtSbtCheck`.
- `DocumentsSpec` holds the sizes of the `CLAUDE.md` files: add to them only what fits.

## Review Focus

1. A recent change whose `type` is none of the five (a later MediaWiki): the read fails naming
   `changetype`, not a crash elsewhere — Task 2.
2. A log entry whose action is hidden from the reader: `Change.Log(None)`, not a failure — Task 3.
3. The recording started against a container of another MediaWiki version than `set.json` names:
   refused after `siteinfo`, before any probe request — Task 6.
4. The session lost in the middle of a run (a module that logs out or ends the session): the
   recorder logs in again and the next module is probed logged in — Task 5.
5. The admin variables unset: the error names `MEDIAWIKI4S_CONTAINER_ADMIN_USER` or `…_PASSWORD`,
   and no request is sent — Task 6.

---

## Pull request 1: recent changes' `change` (branch `recent-change-kinds`)

### Task 1: a gate that asks for several prop values

**Files:**
- Modify: `api/core/src/main/scala/ua/org/wikimedia/mediawiki4s/query/Fields.scala` (`enum Gate`,
  `object Gate`, `Fields.values`, `single`'s empty-gate check)
- Modify: `api/core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/Compare.scala:151`,
  `oracle/OracleCoverageSpec.scala:45,268`, `oracle/Report.scala:113` (each match gains the case)
- Test: `api/core/src/test/scala/ua/org/wikimedia/mediawiki4s/query/FieldsSpec.scala`

**Interfaces:**
- Produces: `Gate.AllOf(props: Seq[String])`, "sent when every one of these is requested; never
  empty", and `Gate.allOf(prop: String, more: String*): Gate`. `Fields.values` adds every prop of
  an `AllOf`.

- [ ] **Step 1: Write the failing tests** in `FieldsSpec`:

```scala
it should "ask for every prop value of an all-of gate" in {
  val both = Fields.computed("both", Gate.allOf("ids", "loginfo"))(_ => 0)
  both.values shouldBe Set("ids", "loginfo")
  (both ++ Fields.optional[Long]("x", Gate.anyOf("ids"))).values shouldBe Set("ids", "loginfo")
}

it should "refuse an empty all-of gate" in {
  an[IllegalArgumentException] should be thrownBy
    Fields.computed("none", Gate.AllOf(Seq.empty))(_ => 0)
}
```

- [ ] **Step 2: Run them to see them fail**

Run: `sbt "core/testOnly ua.org.wikimedia.mediawiki4s.query.FieldsSpec"`
Expected: compile error, `AllOf` is not a member of `Gate`.

- [ ] **Step 3: Add the case and its handling**: `Fields.values` folds an `AllOf` by adding all its
  props; `single` refuses an empty `AllOf` as it refuses an empty `AnyOf`. The oracle's `Compare.mismatch`
  treats `AllOf` like `AnyOf` (it sends all of its props); `OracleCoverageSpec`'s two matches expect
  every prop of an `AllOf` among the module's values and none excluded; `Report.gate` writes
  `{"all": [sorted props]}`.

- [ ] **Step 4: Run the tests and the oracle's offline specs**

Run: `sbt "core/testOnly ua.org.wikimedia.mediawiki4s.query.* ua.org.wikimedia.mediawiki4s.oracle.*"`
Expected: PASS (the `Container` ones cancel).

- [ ] **Step 5: Commit** `feat: a gate that asks for several prop values`

### Task 2: the change type as an enum

**Files:**
- Modify: `api/core/src/main/scala/ua/org/wikimedia/mediawiki4s/modules/RecentChanges.scala`
- Modify: `api/core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/SelectedListsSpec.scala`
  (its `changetype` assertions)
- Modify: `bots/oversight/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/oversight/WikiSiteReader.scala:177`
  and the bot's `Change` model where it holds the type as a `String`
- Test: `SelectedListsSpec`

**Interfaces:**
- Produces: `RecentChanges.ChangeType` (`Edit`, `New`, `Log`, `Categorize`, `External`, each with
  `wire: String` = `edit`, `new`, `log`, `categorize`, `external`, as
  `RecentChangeStore::convertSourceToType`); `RecentChanges.changetype: Fields["changetype" *:
  EmptyTuple, ChangeType *: EmptyTuple]`.

- [ ] **Step 1: Write the failing tests**: in `SelectedListsSpec` the existing edit and log rows
  read `ChangeType.Edit` and `ChangeType.Log`; a new test decodes a row with `"type": "flow"` and
  expects a `DecodeError` whose message contains `changetype` (and not the row's other fields).
- [ ] **Step 2: Run them to see them fail**

Run: `sbt "core/testOnly ua.org.wikimedia.mediawiki4s.modules.SelectedListsSpec"`
Expected: FAIL (type mismatch: `String` found, `ChangeType` required).

- [ ] **Step 3: Type the field** with a `FieldReader[ChangeType]` that matches the wire names and
  fails on any other, naming the value through the module's usual error. Scaladoc: the five values
  are those of 1.47's `convertSourceToType`, which writes `external` for every source it does not
  know. Change the oversight bot's `Change` to hold the `ChangeType` (its comparisons with `"log"`
  become `ChangeType.Log`).
- [ ] **Step 4: Run** `sbt "core/testOnly *SelectedListsSpec *TypedBindingsSpec" "botsOversight/test"`
  Expected: PASS.
- [ ] **Step 5: Commit** `feat: a recent change's type as an enum`

### Task 3: the `change` field

**Files:**
- Modify: `api/core/src/main/scala/ua/org/wikimedia/mediawiki4s/modules/RecentChanges.scala`
- Modify: `api/apidocs/src/main/scala/ua/org/wikimedia/mediawiki4s/apidocs/TypedBindings.scala:429`
  (the binding's selections gain `Selection.of("change", RecentChanges.change)`)
- Create: `api/core/src/test/resources/recentchanges-kinds.json` (synthetic: one row of each type,
  a log row whose action is hidden, `ExampleUser`, ids in the 9xxx/5xxx/7xxx ranges of the existing
  fixture)
- Test: `api/core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/SelectedListsSpec.scala`

**Interfaces:**
- Consumes: `Gate.allOf` (Task 1), `ChangeType` (Task 2), `Fields.keyed`.
- Produces:

```scala
enum Change:
  case Edit(revision: RevisionId, previous: RevisionId)
  case New(revision: RevisionId)
  case Log(id: Option[LogId])                 // None: the action is hidden from this reader
  case Categorize(revision: Option[RevisionId]) // None where the server sends 0
  case External(revision: Option[RevisionId], previous: Option[RevisionId])

val change: Fields["change" *: EmptyTuple, Change *: EmptyTuple]
// Fields.keyed("change", Gate.allOf("ids", "loginfo"), Vector("type", "revid", "old_revid", "logid"))
```

- [ ] **Step 1: Write the failing tests** over `recentchanges-kinds.json`, selecting
  `RecentChanges.change` alone (the request must send `rcprop=ids|loginfo`, checked with the spec's
  `one(…)` helper's request comparison):

```scala
rows.map(_.change) shouldBe Vector(
  Change.Edit(RevisionId(5002), RevisionId(5001)),
  Change.New(RevisionId(5003)),
  Change.Log(Some(LogId(7005))),
  Change.Log(None),
  Change.Categorize(Some(RevisionId(5004))),
  Change.External(Some(RevisionId(5005)), Some(RevisionId(5004)))
)
```

  and one test that an `edit` row with `"old_revid": 0` fails with a `DecodeError` naming `change`.
- [ ] **Step 2: Run them to see them fail**

Run: `sbt "core/testOnly ua.org.wikimedia.mediawiki4s.modules.SelectedListsSpec"`
Expected: compile error, `change` is not a member of `RecentChanges`.

- [ ] **Step 3: Write the field.** Before writing the `Categorize` and `External` cases, read in
  1.47.1 where a categorisation's and an external change's `rc_this_oldid`/`rc_last_oldid` come from
  (`CategoryMembershipChange`, `RecentChangeFactory`; Wikibase's `ExternalChangeFactory` for
  external) and put what they send, with the file names, in the scaladoc; if a case's value can
  never be 0 there, make it plain and change its test. The scaladoc also says that the selection asks
  for `ids` and `loginfo` together, and that a hidden log action leaves out both its ids and its log
  id (`ApiQueryRecentChanges::extractRowInfo`).
- [ ] **Step 4: Run the module's specs, the id check and the bindings table**

Run: `sbt "core/testOnly *SelectedListsSpec *IdKeyCheckSpec *BindingStyleSpec" "apidocs/testOnly *TypedBindingsSpec"`
Expected: PASS. `IdKeyCheck` accepts the field because it has no kind and `ids` and `loginfo` read
each of its id keys alone.

- [ ] **Step 5: Check against the container** (by hand, the oracle is a `Container` spec): with the
  scan wiki up (`scripts/mediawiki-container.sh --scan up --version 1.47`,
  `eval "$(scripts/mediawiki-container.sh --scan env)"`, never printed), run
  `MEDIAWIKI4S_CONTAINER=1 sbt "core/testOnly *BindingsOracleSpec"`. Expected: no finding for
  `query+recentchanges`. Take the wiki down afterwards (`--scan down`).
- [ ] **Step 6: Commit** `feat: a recent change read as its kind`

### Task 4: open pull request 1

- [ ] **Step 1:** Full check: `sbt scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check" test`.
  Expected: PASS.
- [ ] **Step 2:** Push `recent-change-kinds`, open the pull request ("Tagged sums, 1 of 4: a recent
  change read as its kind"), ending with the attribution line; report its checks to the owner.

---

## Pull request 2: the recorded groups (branch `recorded-groups`)

### Task 5: the probe, over an interface of the wiki

**Files:**
- Create: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/Groups.scala` (the model and
  its JSON)
- Create: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/GroupProbe.scala` (the
  algorithm and the sample values)
- Test: `codegen/src/test/scala/ua/org/wikimedia/mediawiki4s/codegen/GroupProbeSpec.scala`,
  `codegen/src/test/scala/ua/org/wikimedia/mediawiki4s/codegen/GroupsSpec.scala`

**Interfaces:**
- Consumes: `SnapshotModule` and `SnapshotParam` (`Snapshot.read`).
- Produces:

```scala
enum GroupCheck(val wire: String):   // only, max, least, conflict
  case Only extends GroupCheck("only"); case Max extends GroupCheck("max")
  case Least extends GroupCheck("least"); case Conflict extends GroupCheck("conflict")

final case class RecordedGroup(check: GroupCheck, members: Vector[String], trigger: Option[String])
final case class Unreached(step: String, code: String, key: String) // step: "required" | "optional"
final case class ModuleGroups(path: String, groups: Vector[RecordedGroup], unreached: Vector[Unreached])
final case class GroupsFile(mediawiki: String, modules: Vector[ModuleGroups])

object Groups:
  val FileName = "groups.json"
  def render(file: GroupsFile): String            // sorted, 2-space ujson, trailing newline
  def read(directory: Path): Option[GroupsFile]  // None when the set has no groups.json

/** What the probe sees of one request: no error, or the error's code, key and the names in its
  * message's parameters by position (each a `<var>name</var>`, a plain name or a list of them). */
final case class ProbeError(code: String, key: String, params: Vector[Vector[String]])

trait ProbeWiki:
  def send(module: SnapshotModule, params: Map[String, String]): Option[ProbeError]

object GroupProbe:
  val Budget = 150
  def sample(param: SnapshotParam): Option[String]
  def probe(module: SnapshotModule, wiki: ProbeWiki): ModuleGroups
```

  Members are unprefixed and sorted; a module's groups are sorted by check, then members; modules by
  path. A module with no group and nothing unreached is written too (an empty object), so the file
  names every module probed.

- [ ] **Step 1: Write the failing tests.** `GroupsSpec`: `render` sorts members, groups and modules
  whatever their input order, rendering twice gives the same text, and `read` gives back what was
  rendered. `GroupProbeSpec` uses a `FakeWiki` that implements MediaWiki's four helpers over a
  made-up module `query+example` (prefix `ex`):
  - `requireOnlyOneParameter(a, b)` → `only [a, b]`;
  - `requireMaxOneParameter(page, pageid, oldid, text)`, `(page, pageid, oldid, title)`,
    `(page, pageid, oldid, revid)` (parse's three) → three `max` groups, each with exactly those
    members, not the subsets the exploration also meets;
  - `requireNoConflictingParameters(id, [newblock, reblock])` → `conflict [newblock, reblock]`
    with trigger `id`;
  - `requireAtLeastOneParameter(text, appendtext)` → `least [appendtext, text]`;
  - an error with no name after the clashes (`nosuchrevid`) → `Unreached("optional", "nosuchrevid",
    "apierror-nosuchrevid")`;
  - a module whose every request clashes again → stops at `Budget` requests, with
    `Unreached("optional", "budget", "")`;
  - `sample` gives `Main Page` for a `title` parameter, `infinite` for `expiry`, `wikitext` and
    `text/x-wiki` for a content model and format, `999999` (within `min`/`max`) for an integer, the
    first value of an enumeration, and nothing for `upload` and `password`; a templated parameter's
    `{slot}` becomes `main`.
- [ ] **Step 2: Run them to see them fail**

Run: `sbt "codegen/testOnly *GroupProbeSpec *GroupsSpec"`
Expected: compile error, `GroupProbe` not found.

- [ ] **Step 3: Write `Groups` and `GroupProbe`.** The algorithm is the trial's
  (`$XDG_CACHE_HOME/mediawiki4s/perf/2026-12-31-exclusive-params/bin/probe.py`):
  1. *Required step:* send the required parameters (not `token`). On
     `apierror-missingparam-one-of`, record `only` with the names of its first parameter, add the
     first member that has a sample, send again; on `apierror-missingparam-at-least-one-of`, record
     `least` the same way; on `apierror-missingparam` or `paramvalidator-missingparam`, add the
     named parameter; stop on success, or on any other error, recorded as `Unreached("required", …)`;
     the optional step runs in either case. At most 10 rounds.
  2. *Optional step:* add every other parameter with a sample (never `token` or `continue`). Keep a
     queue of sets of dropped names, starting empty, and a set of those seen. For each: on
     `apierror-invalidparammix`, the names of its first parameter that were sent form a clash; queue,
     for each of them, the set that drops the others. On `apierror-invalidparammix-cannotusewith`,
     the first parameter's names are the conflicts and the second's the trigger; queue the set
     dropping the conflicts and the set dropping the trigger. On another error that names sent
     parameters, queue the set dropping them; on one that names none, record it as
     `Unreached("optional", …)` and take the next set. Stop when the queue is empty or after
     `Budget` requests.
  3. *Groups:* a clash whose members equal an `only` set's is that set; of the other clashes keep
     only the maximal ones (a clash that is a subset of another recorded clash is dropped); they are
     `max`. Conflicts become `conflict` with their trigger.
- [ ] **Step 4: Run the tests**

Run: `sbt "codegen/testOnly *GroupProbeSpec *GroupsSpec"`
Expected: PASS.
- [ ] **Step 5: Commit** `feat(codegen): the probe of a module's exclusive parameters`

### Task 6: the container session and the command

**Files:**
- Create: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/ContainerSession.scala`
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/Main.scala` (the command
  `snapshot-groups {set}` and `snapshotGroups(root, set, endpoint, env, backend)`)
- Modify: `build.sbt` (`addCommandAlias("snapshotGroups", "codegen/run snapshot-groups")`, with a
  comment like its neighbours')
- Test: `codegen/src/test/scala/ua/org/wikimedia/mediawiki4s/codegen/ContainerSessionSpec.scala`

**Interfaces:**
- Consumes: `ProbeWiki`, `ProbeError`, `GroupProbe.probe`, `Groups.render` (Task 5);
  `Main.loopback`, `Main.ProjectAgent`, `Snapshot.readConfig`, `Snapshot.read`.
- Produces:

```scala
final class ContainerSession(endpoint: Uri, agent: String, backend: SyncBackend) extends ProbeWiki:
  def login(user: String, password: String): Unit  // clientlogin; CrawlError naming the status
  def loggedIn: Boolean                             // meta=userinfo id != 0
  def version: String                               // siteinfo's generator, as Crawler reads it
  def send(module: SnapshotModule, params: Map[String, String]): Option[ProbeError]

def snapshotGroups(root: Path, set: String, endpoint: Option[String],
                   env: Map[String, String], backend: SyncBackend): Unit
```

  Every request is a POST of `format=json`, `formatversion=2`, `errorformat=raw`, with the
  session's cookies sent back (`request.cookies(response)` of the previous answers) and the module's
  token (`meta=tokens`, kept per token type until a new login). A `query+…` module is sent as
  `action=query` with `{group}={name}`, a `prop` module with `titles=Main Page`. The auth modules
  (`login`, `clientlogin`, `createaccount`, `linkaccount`, `unlinkaccount`,
  `changeauthenticationdata`, `removeauthenticationdata`, `resetpassword`) are sent in a second,
  anonymous session; `main` and `logout` are not probed; `query` itself is.

- [ ] **Step 1: Write the failing tests** with `SyncBackendStub`:
  - `login` posts `action=clientlogin` with the user, the password, a login token and a return URL;
    a status other than `PASS` fails with `CrawlError` naming the status, and its message contains
    neither the user nor the password;
  - `send` parses the raw error `{"code":"invalidparammix","key":"apierror-invalidparammix",
    "params":[{"list":["<var>a</var>","<var>b</var>"]},2]}` into
    `ProbeError("invalidparammix", "apierror-invalidparammix", Vector(Vector("a", "b"), Vector()))`,
    and the plain form `"params":["rvexpandtemplates","rvslots"]` into
    `Vector(Vector("rvexpandtemplates"), Vector("rvslots"))`; check the list form against the
    container in Task 7 and fix the parser and this test if 1.47 writes it otherwise;
  - a cookie set by the login answer is sent with the next request;
  - `snapshotGroups` refuses, before any request: without `MEDIAWIKI4S_CONTAINER=1`, a host that is
    not loopback, a set whose source is not `stock-container`, and a missing
    `MEDIAWIKI4S_CONTAINER_ADMIN_USER` or `MEDIAWIKI4S_CONTAINER_ADMIN_PASSWORD` (the message names
    the variable);
  - it refuses after `siteinfo` when the wiki's version is not the set's `mediawiki`;
  - when `loggedIn` turns false after a module, it logs in again before the next one;
  - it writes `snapshots/{set}/groups.json` and leaves `modules/`, `help/` and `manifest.json` as
    they were.
- [ ] **Step 2: Run them to see them fail**

Run: `sbt "codegen/testOnly *ContainerSessionSpec"`
Expected: compile error, `ContainerSession` not found.

- [ ] **Step 3: Write the session and the command.** The endpoint is the argument, else
  `MEDIAWIKI4S_CONTAINER_URL`, else the crawl's default, checked with `loopback` as `snapshot` does;
  the agent is `MEDIAWIKI4S_USER_AGENT`, else `ProjectAgent`. Answers are read with the crawler's
  size limit (`readLimited`, `CrawlLimits.Default.maxBodyBytes`).
- [ ] **Step 4: Run the codegen's specs**

Run: `sbt "codegen/test"`
Expected: PASS.
- [ ] **Step 5: Commit** `feat(codegen): sbt snapshotGroups records a set's groups from the container`

### Task 7: record core and write it down

**Files:**
- Create: `snapshots/core/groups.json` (written by the command, never by hand)
- Modify: `codegen/CLAUDE.md` ("How it fits together", step 1, and "Commands": the recording, that
  it logs in as the container's admin and runs only against the container)
- Modify: `codegen/CONTRIBUTING.md` ("MediaWiki added or changed a parameter": record the groups
  with each recording of `core`, and read `groups.json`'s diff before committing)

- [ ] **Step 1: Record.** `scripts/mediawiki-container.sh --scan up --version 1.47`, then in the
  same shell `eval "$(scripts/mediawiki-container.sh --scan env)"` (never printed) and
  `sbt "snapshotGroups core"`. Expected: the command ends with status 0 and writes
  `snapshots/core/groups.json`.
- [ ] **Step 2: Compare with the trial.** Expected, at least: `block` `only [id, user, userid]`,
  `max [newblock, reblock]`, `conflict [newblock, reblock]` with trigger `id`; `edit` `only [pageid,
  title]` and `least [appendtext, prependtext, text, undo]`; `parse`'s three `max` groups;
  `query+categorymembers` `only [pageid, title]`; `query+usercontribs` `only [iprange, user, userids,
  userprefix]`; `purge` and `query` a `max` group of the page set's parameters; every pair the trial
  found (its `out/1.47/results.jsonl`). An `unreached` entry for each miss the design lists. A pair
  the trial found that the recording lacks is a bug of Task 5 or 6: fix it, record again.
- [ ] **Step 3: Record a second time** on another fresh wiki (`--scan down`, `--scan up`), with the
  first file saved aside. Expected: `cmp` of the two files finds no difference (the file is not
  committed yet, so `git diff` would show nothing either way; a second run on the same wiki keeps
  the groups but may reach other errors, since the probe writes). Take the wiki down:
  `scripts/mediawiki-container.sh --scan down`.
- [ ] **Step 4: Write the two documents' lines**, and run
  `sbt "examples/testOnly *DocumentsSpec"`. Expected: PASS.
- [ ] **Step 5: Check that nothing generated changed**: `sbt generateModules` then `git status`.
  Expected: no change outside `snapshots/core/groups.json` and the documents.
- [ ] **Step 6: Commit** `feat(snapshots): the exclusive parameters of core, recorded from MediaWiki 1.47`

### Task 8: open pull request 2

- [ ] **Step 1:** Full check: `sbt scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check" test`.
  Expected: PASS.
- [ ] **Step 2:** Push `recorded-groups`, open the pull request ("Tagged sums, 2 of 4: the
  exclusive parameters recorded from the wiki"), saying in its body that the generator reads nothing
  of it yet; report its checks to the owner.
