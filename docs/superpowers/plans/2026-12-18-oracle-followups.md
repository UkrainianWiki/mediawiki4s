# Response oracle: the small follow-ups — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Seed an old file version hidden by revision deletion, name the reason the search hit's
redirect and section keys are never seen, and fix the small faults beside the oracle (the bot's
redundant `slots`, a fixture's `null`, AbuseLog's `details` and REL1_43 `revid`, RevisionDelete's
hidden flag of a file version or log entry).

**Architecture:** Two new catalogue states seeded by `Seeder` through the typed writes, with the
table entries they retire removed; reason texts in `OracleTable`; small binding fixes in `core` and
`ext-wikimedia`, each with a scripted spec that fails first; one line removed from the bot and its
container spec. Lands as **one pull request**; the generated set (`snapshots/`, every
`generated/` folder) is untouched.

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, scalatest, sttp4, upickle/ujson; the container MediaWiki
1.43 (Docker).

**Spec:** [docs/superpowers/specs/2026-12-18-oracle-followups-design.md](../specs/2026-12-18-oracle-followups-design.md)

## Global Constraints

- Code style of CONTRIBUTING.md ("Code style"): no tuple accessors, no nested `flatMap`, named
  constants, no default arguments; `.scalafix-test.conf` on tests; warnings are fatal.
- Fixtures are sanitised: `Example…` accounts, `example.org`, synthetic ids and dates.
- Container runs: `scripts/mediawiki-container.sh up`, then `eval "$(scripts/mediawiki-container.sh env)"`
  (never print its output: it holds passwords), `down` afterwards. The container is never started
  for a task that does not say so.
- The full checks, before the pull request:
  `sbt test "scalafixAll --check" scalafmtCheckAll scalafmtSbtCheck compatCheck`.
- No `--no-verify`; the private-strings hook must pass on every commit.
- One pull request; no change under `snapshots/` or a `generated/` folder.

## Review Focus

- The suppressor (`ExampleAdmin`) gets no `url` or `sha1` for a hidden file version either
  (`getInfo` returns early for every reader): Task 2's `SeedContainerSpec` asserts it.
- The current version of a file whose old version is hidden keeps every key and no hidden flag:
  Task 2's `SeedContainerSpec` asserts it.
- An AbuseLog `details` that is neither an object nor an empty array (`[1]`, `"x"`) fails the
  decode, never reads as an empty object: Task 5's spec.
- A REL1_43 `revid` that is a non-empty text fails the decode; only `""` reads as `None`: Task 5.
- A `RevisionDelete` item refused (`ok = false`) that sends none of the three hidden keys reads
  `textHidden = false`: Task 6's spec.

---

### Task 1: Search hits through a redirect or in a section — the reason

**Files:** Modify `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/OracleTable.scala`
(`search`, the four `PresenceNotSeeded` entries of `redirecttitle`, `redirectsnippet`,
`sectiontitle`, `sectionsnippet`), `CLAUDE.md` (Known gaps, the oracle's line).

- [ ] Give the four entries one shared state text, two constants in `OracleTable`:
  `RedirectHit = "a hit through a redirect from an engine that reports it, such as CirrusSearch: the stock database engines never do (SqlSearchResult, through RevisionSearchResultTrait::getRedirectTitle, returns null)"`
  and `SectionHit` the same with "in a section" and `getSectionTitle`. Keys and labels unchanged.
- [ ] CLAUDE.md: the oracle's known-gap sentence "An old file version hidden by revision deletion
  and a search hit through a redirect or in a section are not seeded yet." keeps its first half
  ("An old file version hidden by revision deletion is not seeded yet.", which Task 2 drops) and
  gains: "A search hit's
  `redirecttitle`, `redirectsnippet`, `sectiontitle` and `sectionsnippet` are sent only by an
  engine that fills them (CirrusSearch), never by the stock database engines, so they stay
  accepted as not seeded."
- [ ] Offline: `sbt "core/testOnly *OracleCoverageSpec *OracleRunSpec *ReportSpec"` passes.
- [ ] Container (the entries must still be used, not stale): `up`, `eval` env, then
  `sbt "core/testOnly *ResponseOracleSpec *SeedContainerSpec *ObserverContainerSpec"` twice on the
  same container, `down`, `up`, once more: 36/36 each time, `query+search` green, and the rows per
  state at the end of `target/response-oracle/summary.md` the same in the three runs. `down`.
- [ ] Commit: `Oracle: the search hit's redirect and section keys, never sent by the stock engines`.

### Task 2: An old file version hidden by revision deletion

**Files:**
- Modify `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/Catalogue.scala`
- Modify `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/Seeder.scala`
- Modify `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/OracleTable.scala` (`imageInfo`)
- Test `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/SeedContainerSpec.scala`
- Modify `core/src/main/scala/ua/org/wikimedia/mediawiki4s/modules/ImageInfo.scala` (scaladoc of
  `userhidden`, `commenthidden`, `filehidden` only)
- Modify `CLAUDE.md` (the oracle's known gap)

**Interfaces:**
- Produces `Catalogue.OldVersionHidden: StateId = StateId("old version hidden")` and
  `Catalogue.OldVersionSuppressed: StateId = StateId("old version suppressed")`, in `Catalogue.all`
  after `OldVersionDeleted`, both in `Seeder.HidingStates`.
- Produces `private def fileWithOldVersionHidden(state: StateId, fileName: String, suppress: Suppress): Made`
  in `Seeder`, files `{fileNamePrefix}Old version hidden.png` and `…Old version suppressed.png`.

- [ ] **Test** in `SeedContainerSpec`'s one test (no new test case; the count stays 36): for each
  of the two states, its one target (`only(state)`) read with raw
  `prop=imageinfo&iiprop=timestamp|user|comment|url|sha1&iilimit=max`:
  - by the anonymous reader: two versions; the old one (the second) has `filehidden`,
    `userhidden`, `commenthidden` `true` and still `timestamp`, and lacks `user`, `comment`,
    `url`, `sha1`; `suppressed` is `true` exactly for `OldVersionSuppressed`; the current one has
    `user`, `url`, `sha1` and none of the four flags;
  - by `admin`: the old version still lacks `url` and `sha1` (and has `user` and `comment`).
  - `seeded.logs.values` holds neither state (their log entries are ordinary, `HidingStates`).
- [ ] Run it on a fresh container (`up`, `eval` env,
  `sbt "core/testOnly *SeedContainerSpec"`): FAIL, no target of `old version hidden`.
- [ ] **Seed.** `fileWithOldVersionHidden`: `file(state, fileName, text)` (two uploads), read the
  old version's archive name with `admin.pager(ImageInfo.history(title, ImageInfo.archivename))`
  (exactly one, else fail as `fileWithOldVersionDeleted` does), then
  `admin.call(RevisionDelete(RevisionDeleteParams(Type.Oldimage, Seq(archiveName.takeWhile(_ != '!'))).target(title).hide(Hide.Content, Hide.User, Hide.Comment).suppress(suppress).reason(Reason)))`
  through `done`. The ids of `oldimage` are the archive name's timestamp
  (`RevDelFileList::doQuery`). Add both calls to `seed` after `fileWithOldVersionDeleted`.
- [ ] Run the test again: PASS.
- [ ] **Retire.** Run the three container specs on the same container:
  `sbt "core/testOnly *ResponseOracleSpec *SeedContainerSpec *ObserverContainerSpec"`. Expected:
  only `query+imageinfo` fails, with exactly the 19 stale entries the design lists and one unread
  key `query.pages[].imageinfo[].suppressed`. A different list is examined against
  `ApiQueryImageInfo::getInfo` (REL1_43) before the table changes, and the design is amended if it
  was wrong.
- [ ] In `OracleTable.imageInfo`: remove those 19 entries (the groups "uploader hidden…",
  "comment hidden…", "file is hidden…", "thumbnail cannot be made" and "short description URL"
  go whole; "file is missing" keeps `timestamp`, `bytes`, `width`, `height`; the `absent` lines of
  `filehidden`, `commenthidden`, `userhidden` go) and add
  `Accepted.Unread(module, s"$rows.suppressed", NoField)`.
- [ ] `ImageInfo.scala`: `userhidden` "The uploader is hidden (revision deletion, suppressed or
  not): …", `commenthidden` and `filehidden` likewise; no code change.
- [ ] CLAUDE.md: drop "An old file version hidden by revision deletion is not seeded yet." from
  the oracle's known gap (Task 1 left it), and name the two states in the Testing paragraph's
  oracle sentence only if it lists states (it does not today).
- [ ] Run twice on that container and once on a fresh one (`down`, `up`, `eval` env):
  36/36 each time; the rows per state in `summary.md` the same in the three runs, with rows of
  `old version hidden` and `old version suppressed`. `down`.
- [ ] Offline: `sbt "core/testOnly *OracleCoverageSpec *ImageInfoSpec"` passes.
- [ ] Commit: `Oracle: an old file version hidden, and suppressed, by revision deletion`.

### Task 3: The oversight bot's redundant `slots`

**Files:** Modify `bots/oversight/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/oversight/WikiSiteReader.scala:328`,
`bots/oversight/src/test/scala/ua/org/wikimedia/mediawiki4s/bots/oversight/OversightContainerSpec.scala:211`.
Test `WikiPortsSpec.scala` (unchanged).

- [ ] `WikiSiteReader.deleted`: `AllDeletedRevisions(ArchiveFields, params)`; `ArchiveFields` holds
  `Revisions.content`, so `BindingSupport.mainSlot` sends `adrslots=main`.
- [ ] `OversightContainerSpec`: drop the `.slots(AllDeletedRevisionsParams.Slots.Main)` line; its
  selection's `Revisions.texthidden` is gated on `content`, so the request is unchanged.
- [ ] `sbt "botsOversight/testOnly *WikiPortsSpec"` passes unchanged (`deletedProps` still
  expects `adrslots -> main`; `ScriptedBackend` compares maps). `sbt "bots/scalafix --check"`
  passes (no unused import).
- [ ] Container, three wikis: `MEDIAWIKI4S_CONTAINER_WIKIS=3 scripts/mediawiki-container.sh up`,
  `eval` env, `sbt "botsOversight/testOnly *OversightContainerSpec"` passes; `down`.
- [ ] Commit: `Oversight bot: adrslots from the binding, not set twice`.

### Task 4: The imageinfo fixture without `"archivename": null`

**Files:** Modify `core/src/test/resources/imageinfo/basic.json:28`. Test
`core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/ImageInfoSpec.scala` (unchanged).

- [ ] Remove the line `"archivename": null,` (a current version has no `archivename`; the server
  never sends null).
- [ ] `sbt "core/testOnly *ImageInfoSpec"` passes; "give None, never a sentinel, for what the
  server leaves out" still reads `archivename` as `None`. `grep -rn '"archivename": null' core`
  finds nothing.
- [ ] Commit: `ImageInfoSpec: the fixture's current version without archivename`.

### Task 5: AbuseLog — `details` always an object, REL1_43's `revid: ""`

**Files:**
- Modify `ext-wikimedia/src/main/scala/ua/org/wikimedia/mediawiki4s/wikimedia/AbuseLog.scala`
  (`details`, `revid`, the object's scaladoc: decided from `QueryAbuseLog::execute` on master
  `86b31a6` and REL1_43 `95a7be2`)
- Modify `core/src/main/scala/ua/org/wikimedia/mediawiki4s/modules/BindingSupport.scala`
  (`answerObjectOf`'s scaladoc names AbuseLog's `details` as a user; no code change)
- Create `ext-wikimedia/src/test/resources/wikimedia/abuselog-details.json` (master: one entry with
  `details` an object of two variables, one with `details: []`)
- Create `ext-wikimedia/src/test/resources/wikimedia/abuselog-rel143.json` (REL1_43: an entry with
  `"revid": ""` and `"filter_id": ""`, one with `"revid": 31`)
- Test `ext-wikimedia/src/test/scala/ua/org/wikimedia/mediawiki4s/wikimedia/WikimediaBindingsSpec.scala`
- Modify `CLAUDE.md` (Wikimedia pack bindings: "`details` as a `ujson.Obj`, empty when the
  reader may not see them; `revid` as `Option`, REL1_43's `""` read as `None`")

**Interfaces:** `AbuseLog.details: Fields["details" *: EmptyTuple, ujson.Obj *: EmptyTuple]`;
`AbuseLog.revid` keeps its type `Option[Long]`.

- [ ] **Tests** (scripted with the `abuselog` helper, `afllimit=max`):
  - "read details as an object, an empty array as an empty object": `AbuseLog.byUser("ExampleVandal", AbuseLog.ids ++ AbuseLog.details)`
    over `abuselog-details.json` gives `details.obj.keySet == Set("action", "user_name")` and
    `ujson.Obj()`;
  - "fail on details that are neither an object nor an empty array": an inline answer with
    `"details":[1]` fails the pager (`DecodeError`);
  - "read REL1_43's revid of a hidden filter as None": `AbuseLog.byUser("ExampleVandal")` over
    `abuselog-rel143.json` gives `revid` `None` and `Some(31L)`, `filterId` `None` and `Some(…)`;
    an inline `"revid":"x"` fails the pager.
- [ ] `sbt "extWikimedia/testOnly *WikimediaBindingsSpec"`: the new tests FAIL (type mismatch on
  `details.obj`; the decode of `""`).
- [ ] **Implement.** `details`: `computed("details", Gate.anyOf("details"))` reading the key
  through `BindingSupport.answerObjectOf(value, "abuselog")` (a missing key fails as `required`
  does). `revid`: `BindingSupport.optionalBy("revid", Gate.anyOf("revid"), "revid")` reading
  `""` as `None` and anything else through `BindingSupport.wholeNumber` (which fails on a text
  that is not digits). Scaladocs: `details` "always an object: `{}` when the reader may not see the details
  (the server's `[]`)"; `revid` "`None` also for REL1_43's `\"\"` to a reader who may not see the
  filter's details".
- [ ] The spec passes, and the binding's oracle line and `BindingStyle` checks in the same spec
  stay green.
- [ ] Commit: `AbuseLog: details always an object, REL1_43's empty revid read as None`.

### Task 6: RevisionDelete — the hidden flag of a file version or a log entry

Found while planning; independent of the other tasks (drop it whole if the owner does not take it).

**Files:**
- Modify `core/src/main/scala/ua/org/wikimedia/mediawiki4s/modules/RevisionDelete.scala:59-64`
- Modify `core/src/main/scala/ua/org/wikimedia/mediawiki4s/model/RevisionDeleteResult.scala`
  (`textHidden`'s scaladoc)
- Create `core/src/test/resources/oversight/revisiondelete-oldimage.json` (one item, `id` a
  14-digit timestamp as a number, `status: "Success"`, `contenthidden`, `userhidden`,
  `commenthidden` `true`, no `texthidden`) and `revisiondelete-logging.json` (one log item with
  `actionhidden: true`)
- Test `core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/RevisionDeleteSpec.scala`

- [ ] **Tests:** "read a file version's hidden file as textHidden" (`Type.Oldimage`, target
  `File:Example.png`, ids `20261201000000`; the item is
  `RevDelItem(20261201000000L, true, Vector.empty, true, true, true)`); "read a log entry's
  hidden action as textHidden" (`Type.Logging`); "read no hidden flag of a refused item as false"
  (an item with `status: "Fail"`, an error code and no hidden key).
- [ ] `sbt "core/testOnly *RevisionDeleteSpec"`: the first two FAIL (`textHidden` false).
- [ ] **Implement:** `textHidden` is `flag(item, "texthidden") || flag(item, "contenthidden") || flag(item, "actionhidden")`,
  the three keys named constants of the object; scaladoc "the item's content is hidden now: a
  revision's text (`texthidden`), a file version's file (`contenthidden`) or a log entry's action
  (`actionhidden`)".
- [ ] `sbt "core/testOnly *RevisionDeleteSpec"` passes.
- [ ] Commit: `RevisionDelete: a file version's and a log entry's hidden content`.

### Task 7: The full checks and the pull request

- [ ] `sbt scalafmtAll scalafmtSbt`, then
  `sbt test "scalafixAll --check" scalafmtCheckAll scalafmtSbtCheck compatCheck`: all green.
- [ ] `git diff origin/main --stat` lists nothing under `snapshots/` or a `generated/` folder.
- [ ] Push the branch and open one pull request; its description lists the six items, says the
  oracle ran locally (36/36 twice on one container and once on a fresh one, as the
  CONTRIBUTING.md step asks for a change to the oracle), names the dropped item (the deleted
  revision with only its comment suppressed, already covered) and marks Task 6 as added while
  planning. Do not merge: report when the checks are green.
