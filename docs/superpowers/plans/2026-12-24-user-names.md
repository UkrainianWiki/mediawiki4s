# User names and the user target Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A user name gets its own type (`UserName`), every form a `user` parameter takes gets a case of `UserTarget`, an answer's user reads as the `UserTarget.Actor` it is, and each generated `user` setter takes exactly the forms its parameter allows.

**Architecture:** Two pull requests. Part A (branch `user-names`) adds the types to `model`, reads the answers' users as actors, and moves the hand-written entry points, the session, `mwx` and the oversight bot onto the types; the generated setters stay `String` and nothing generated changes. Part B (branch `user-setters`, from `origin/main` after Part A lands) teaches the generator the `user` forms from `subtypes`, writes them into the docs resource, teaches `apidocs` to read them and `Snippet` to write a user value as its case, regenerates, and fixes the call sites the typed setters force (the owner's exception, recorded in CLAUDE.md).

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, upickle/ujson, scalatest; the generator in `codegen`.

**Spec:** `docs/superpowers/specs/2026-12-24-user-names-design.md`

## Global Constraints

- `UserName(name)` turns every `_` into a space and folds nothing else; two names are equal when their texts are, after that.
- `UserTarget` cases: `Name(name: UserName)`, `Temp(name: UserName)`, `Ip(address: String)`, `Interwiki(name: String)`, `Range(cidr: String)`, `Id(id: UserId)`; `Name`, `Temp`, `Ip` and `Interwiki` extend `UserTarget.Actor`. `wire`: a name's text, the address, the interwiki name, the range's text, `#{id}`.
- No validation in constructors; `UserTarget.Ip.parse(text): Option[UserTarget.Ip]` and `UserTarget.Range.parse(text): Option[UserTarget.Range]` exist.
- Actor by flags (`user`, `anon`, `temp`): no `user` → none; `temp` → `Temp`; else `anon` → `Interwiki` when the name holds `>`, else `Ip`; else `Name`.
- Actor by id (`user` with `userid`, `fromuser` with `fromuserid`): id 0 or absent → `Interwiki` when the name holds `>`, else `Ip`; any other id → `Name`. A temporary account reads as `Name` here (a known gap).
- Actor by address (AbuseLog's `user`, no flags, no id): `Ip.parse` → `Ip`; else `>` → `Interwiki`; else `Name`.
- Setter forms from `subtypes`: `name` → `UserName | UserTarget.Name`, `ip` → `UserTarget.Ip`, `temp` → `UserTarget.Temp`, `interwiki` → `UserTarget.Interwiki`, `cidr` → `UserTarget.Range`, `id` → `UserTarget.Id`; all four actor forms → `UserTarget.Actor` in place of those four; all six → `UserName | UserTarget`.
- As strict as ids: no `String` overload on a typed setter or entry point.
- No personal data in files: test names are `ExampleUser`, `ExampleBot`, addresses from RFC 5737 (`192.0.2.0/24`) and RFC 3849 (`2001:db8::/32`).
- Commits end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`; `python3 -I scripts/check-private-strings.py --staged` exits 0 before each commit.
- sbt runs as `timeout N sbt -J-Xmx6G -Dsbt.server.forcestart=false {tasks} > {log} 2>&1`, read by grepping the log.

## Review Focus

- An imported edit (`"user":"imported>Example","userid":0,"anon":true`) reads as `Interwiki`, and its `Contributor` as `Unregistered`, never as `Ip` (Task 2).
- A user hidden from the reader (`userhidden` set, no `user` key) reads as `None` in a row, and a slice holding only `anon` reads as `Some(None)`, never a decode failure (Task 2).
- `UserName("Example_User") == UserName("Example User")`, and both hash alike as map keys (Task 1).
- An IPv6 address in a flagless answer (`"user":"2001:db8::1"` in AbuseLog) reads as `Ip`; `Range.parse("192.0.2.0/33")` is `None` (Tasks 1, 2).
- A wire user value with `_` is written by `Snippet` through `.param(…)`, since `UserName` would change it (Task 7).

---

# Part A: the types, the answers and the entry points (pull request 1)

### Task 1: The `user` package of `model`

**Files:**
- Create: `model/src/main/scala/ua/org/wikimedia/mediawiki4s/user/UserName.scala` (the opaque `UserName`, `UserTarget` and its cases, in one file so the opaque type is transparent to `UserTarget.wire`)
- Delete: `model/src/main/scala/ua/org/wikimedia/mediawiki4s/title/UserName.scala`
- Modify: `model/src/main/scala/ua/org/wikimedia/mediawiki4s/record/Contributor.scala`
- Modify: `core/src/main/scala/ua/org/wikimedia/mediawiki4s/json/IdCodecs.scala` (a `ReadWriter[UserName]`, the string)
- Test: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/user/UserTargetSpec.scala`, `core/src/test/scala/ua/org/wikimedia/mediawiki4s/record/RecordsSpec.scala`, `core/src/test/scala/ua/org/wikimedia/mediawiki4s/title/TitleCodecSpec.scala` (move its `UserName.same` case to `UserTargetSpec`)

**Interfaces:**
- Produces, package `ua.org.wikimedia.mediawiki4s.user`:
  - `opaque type UserName = String`; `object UserName { def apply(name: String): UserName; given CanEqual[UserName, UserName]; given Ordering[UserName] }`; `extension (n: UserName) def value: String`.
  - `sealed trait UserTarget { def wire: String }`; `object UserTarget { sealed trait Actor extends UserTarget { def account: Option[UserName] }; final case class Name(name: UserName) extends Actor; final case class Temp(name: UserName) extends Actor; final case class Ip(address: String) extends Actor; final case class Interwiki(name: String) extends Actor; final case class Range(cidr: String) extends UserTarget; final case class Id(id: UserId) extends UserTarget; def wire(value: UserName | UserTarget): String }`, `Ip.parse(text: String): Option[Ip]`, `Range.parse(text: String): Option[Range]`.
  - `Actor.account`: `Some(name)` for `Name` and `Temp`, `None` for `Ip` and `Interwiki`.
  - `Contributor.Named(id: UserId, name: UserName)`, `Temporary(id: UserId, name: UserName)`, `Ip(address: String)`, `Unregistered(name: String)`, `Hidden`; `Contributor.from(user: Option[UserTarget.Actor], userId: Option[UserId], unregistered: Boolean, hidden: Boolean): Option[Contributor]`.
  - `json.IdCodecs`: `given ReadWriter[UserName]`.

- [ ] **Step 1: Write the failing tests** in `UserTargetSpec`:

```scala
"UserName" should "read an underscore as a space and fold nothing else" in {
  UserName("Example_User") shouldBe UserName("Example User")
  UserName("Example_User").value shouldBe "Example User"
  UserName("ExampleUser") should not be UserName("exampleUser")
  Map(UserName("Example_User") -> 1).get(UserName("Example User")) shouldBe Some(1)
}
"UserTarget.wire" should "write each form as a user parameter takes it" in {
  UserTarget.wire(UserName("Example_User")) shouldBe "Example User"
  UserTarget.Name(UserName("ExampleUser")).wire shouldBe "ExampleUser"
  UserTarget.Temp(UserName("~2026-12345-6")).wire shouldBe "~2026-12345-6"
  UserTarget.Ip("192.0.2.5").wire shouldBe "192.0.2.5"
  UserTarget.Interwiki("imported>Example").wire shouldBe "imported>Example"
  UserTarget.Range("192.0.2.0/24").wire shouldBe "192.0.2.0/24"
  UserTarget.Id(UserId(1001)).wire shouldBe "#1001"
}
"UserTarget.Ip.parse" should "take IPv4 and IPv6 addresses and nothing else" in {
  UserTarget.Ip.parse("192.0.2.5") shouldBe Some(UserTarget.Ip("192.0.2.5"))
  UserTarget.Ip.parse("2001:db8::1") shouldBe Some(UserTarget.Ip("2001:db8::1"))
  UserTarget.Ip.parse("2001:DB8:0:0:0:0:0:1").isDefined shouldBe true
  Seq("192.0.2.256", "192.0.2", "ExampleUser", "example.org", "2001:db8::1::2", "192.0.2.0/24", "")
    .map(UserTarget.Ip.parse) shouldBe Seq.fill(7)(None)
}
"UserTarget.Range.parse" should "take an address with a prefix within its size" in {
  UserTarget.Range.parse("192.0.2.0/24") shouldBe Some(UserTarget.Range("192.0.2.0/24"))
  UserTarget.Range.parse("2001:db8::/32").isDefined shouldBe true
  Seq("192.0.2.0/33", "2001:db8::/129", "192.0.2.0", "192.0.2.0/", "ExampleUser/24")
    .map(UserTarget.Range.parse) shouldBe Seq.fill(5)(None)
}
"Actor.account" should "give the name of an account only" in {
  UserTarget.Temp(UserName("~2026-12345-6")).account shouldBe Some(UserName("~2026-12345-6"))
  UserTarget.Ip("192.0.2.5").account shouldBe None
}
```

In `RecordsSpec`, the `Contributor.from` cases move to the new signature, plus: `Contributor.from(Some(UserTarget.Interwiki("imported>Example")), None, unregistered = true, hidden = false) shouldBe Some(Contributor.Unregistered("imported>Example"))`, and a hidden one gives `Some(Hidden)` whatever else is set.

- [ ] **Step 2: Run** `core/testOnly *UserTargetSpec *RecordsSpec` — Expected: compilation fails (no package `user`).

- [ ] **Step 3: Implement** the file and the codec; `Ip.parse` by hand, never through `InetAddress` (which may resolve a name): IPv4 is four decimal parts of one to three digits, each at most 255 (MediaWiki's `IPUtils::isIPv4`); IPv6 is one to eight groups of one to four hex digits (any case) with at most one `::` standing for at least one zero group, eight groups in all, no embedded IPv4 tail. `Range.parse`: an `Ip.parse` address, `/`, a decimal prefix at most 32 (IPv4) or 128 (IPv6). `Contributor.from`: `hidden` → `Hidden`; no user → `None`; `Temp(n)` → `userId.map(Temporary(_, n))`, else `Unregistered(n.value)` when `unregistered`; `Ip(a)` → `Ip(a)`; `Interwiki(n)` → `Unregistered(n)`; `Name(n)` → `Unregistered(n.value)` when `unregistered`, else `userId.map(Named(_, n))`. Each type's scaladoc names its MediaWiki counterpart (`User::getName()`, `actor_name`, `UserDef`'s `name`, `ip`, `temp`, `interwiki`, `cidr`, `id`). Callers of `title.UserName` and of the old `Contributor.from` are fixed by Tasks 2 and 4; until then compile `model` and the specs of this task only.

- [ ] **Step 4: Run** `model/compile` and `core/testOnly *UserTargetSpec` — Expected: PASS (core's main may not compile until Task 2; if so, run this task's specs after Task 2 and record the ruling).

- [ ] **Step 5: Commit** `git commit -m "model: UserName and UserTarget, the user package"`.

### Task 2: Answers read their user as an actor

**Files:**
- Modify: `core/src/main/scala/ua/org/wikimedia/mediawiki4s/query/Fields.scala` (`private[mediawiki4s] def keyed[T](label: String & Singleton, gate: Gate, keys: Vector[String])(read: ujson.Obj => T): Fields[label.type *: EmptyTuple, T *: EmptyTuple]`: a field read from the whole object that names its keys, so a slice reads it when one of them is present)
- Modify: `core/src/main/scala/ua/org/wikimedia/mediawiki4s/modules/BindingSupport.scala` (`actorByFlags`, `actorById`, `actorByAddress`)
- Modify: `modules/Revisions.scala`, `ImageInfo.scala`, `LogEvents.scala`, `RecentChanges.scala`, `UserContribs.scala`, `Compare.scala` (under `core/src/main/scala/ua/org/wikimedia/mediawiki4s/`), `ext-wikimedia/src/main/scala/ua/org/wikimedia/mediawiki4s/wikimedia/AbuseLog.scala`
- Modify: `apidocs/src/main/scala/ua/org/wikimedia/mediawiki4s/apidocs/TypedBindings.scala` (drop the `anon` and `temp` selections of `Revisions` and `ImageInfo`), `apidocs/src/test/.../TypedExamplesSpec.scala` if its minimal answer needs it
- Modify: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/IdKeyCheck.scala`, `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/OracleTable.scala` (entries naming the field `anon` or `temp` move to the field `user`, same key path and reason), `BindingsOracleSpec.scala`
- Test: `RevisionsSpec`, `SelectedListsSpec`, `ImageInfoSpec`, `CompareSpec` (modules), `RecordsSpec`, `IdKeyCheckSpec`, `WikimediaBindingsSpec`

**Interfaces:**
- Consumes: Task 1's `UserTarget`, `UserName`, `Contributor.from`.
- Produces:
  - `BindingSupport.actorByFlags(label: String & Singleton, gate: Gate): Fields[label.type *: EmptyTuple, Option[UserTarget.Actor] *: EmptyTuple]` (keys `user`, `anon`, `temp`)
  - `BindingSupport.actorById(label: String & Singleton, gate: Gate, idKey: String): Fields[label.type *: EmptyTuple, Option[UserTarget.Actor] *: EmptyTuple]` (keys `label`, `idKey`) and `requiredActorById(label, gate, idKey)` giving a plain `UserTarget.Actor` (fails decoding without the name)
  - `BindingSupport.actorByAddress(label, gate): Fields[label.type *: EmptyTuple, UserTarget.Actor *: EmptyTuple]` (key `label`, required)
  - `Revisions.user`, `ImageInfo.user`, `LogEvents.user`, `RecentChanges.user`: label `user`, `Option[UserTarget.Actor]`, gate as today's `user` field; their `anon` and `temp` fields are gone. `UserContribs.user`: `"userid" *: "user"`, `Option[UserId] *: UserTarget.Actor`. `Compare.user`: `fromuser: Option[UserTarget.Actor]`, `fromuserid`, `touser: Option[UserTarget.Actor]`, `touserid`. `AbuseLog.user`: `UserTarget.Actor`.
  - `IdKeyCheck.keyed`: a field of no kind may read several keys; it yields no `Keyed` for them, and fails naming the field when an id-like key among them (`idLike`) is read by no single-key field of the same module.

- [ ] **Step 1: Write the failing tests.**
  - `SelectedListsSpec` (log events, recent changes, user contributions) asserts the actor, e.g. `edit.user shouldBe Some(UserTarget.Name(UserName("ExampleUser")))`, an IP edit `Some(UserTarget.Ip("192.0.2.1"))`, a temporary account `Some(UserTarget.Temp(UserName("~2026-12345-6")))`, a hidden user `None`; for `UserContribs` an IP row `UserTarget.Ip("192.0.2.1")` from `"userid":0`, and a row of `"userid":200,"user":"~2026-12345-6"` reads `UserTarget.Name(...)` (the known gap, pinned).
  - `RevisionsSpec`: a revision of `"user":"imported>Example","userid":0,"anon":true` reads `Some(UserTarget.Interwiki("imported>Example"))` and its `toRecord` contributor `Unregistered("imported>Example")`; a found row whose revision has `"userhidden":true` and no `user` reads `user = None`. Through `fragments` (the slice row, `Option[Option[UserTarget.Actor]]`): a revision with none of `user`, `anon`, `temp` reads `None` (not carried), one with only `"anon":true` reads `Some(None)`, a named one `Some(Some(UserTarget.Name(…)))`.
  - `CompareSpec` (modules): `fromuser` of `"fromuser":"192.0.2.1","fromuserid":0` is `Some(UserTarget.Ip("192.0.2.1"))`, `touser` of a named author `Some(UserTarget.Name(UserName("ExampleUser")))`.
  - `WikimediaBindingsSpec`: AbuseLog `"user":"2001:db8::1"` reads `UserTarget.Ip("2001:db8::1")`, `"user":"ExampleUser"` reads `UserTarget.Name(UserName("ExampleUser"))`.
  - `IdKeyCheckSpec`: a binding whose field reads `user` and `userid` passes when another field reads `userid` as `UserId`, and `keyed` fails naming the field when none does.
  - Compile-time: `typeCheckErrors("Revisions.anon")` is non-empty.
- [ ] **Step 2: Run** `core/testOnly *SelectedListsSpec *RevisionsSpec *CompareSpec *IdKeyCheckSpec` — Expected: compilation fails on the new expectations.
- [ ] **Step 3: Implement** `Fields.keyed`, the three helpers (each reads its keys from the object; a value of `user` that is not a string fails with `field {label}: …` as other fields do), the bindings, `Revisions`' and `ImageInfo`'s `toRecord` through `Contributor.from`, `IdKeyCheck`, `TypedBindings`, `OracleTable`, `BindingsOracleSpec`; each changed field's scaladoc names the PHP that sets `anon` and `temp` (`ApiQueryRevisionsBase::extractGenericRevisionInfo`, `ApiQueryLogEvents::extractRowInfo`, `VocabFields::userType` for recent changes, `ApiQueryImageInfo::getInfo`) and, for the flagless forms, the gap.
- [ ] **Step 4: Run** `core/test`, `extWikimedia/test`, `apidocs/test` — Expected: PASS (the bot fails to compile until Task 4; `bots` is not in these runs).
- [ ] **Step 5: Commit** `git commit -m "Answers read their user as a UserTarget.Actor"`.

### Task 3: Account names, the session, mwx and the entry points

**Files:**
- Modify: `core/src/main/scala/ua/org/wikimedia/mediawiki4s/model/User.scala` (`UserBlock.by: Option[UserName]`, `UserLookup.MissingName(name: UserName)`), `modules/Users.scala` (`name: UserName` in `identity`; `byNames(names: Seq[UserName])` both forms; `toRecord`), `modules/AllUsers.scala` (follows `Users`' fields), `model/src/main/scala/ua/org/wikimedia/mediawiki4s/record/AccountRecord.scala` (`name: UserName`)
- Modify: `modules/UserContribs.scala` (`byUser(user: UserName | UserTarget.Actor)` and `byUser(user, fields)`), `modules/AllRevisions.scala` and `modules/AllDeletedRevisions.scala` (`byUser(user: UserName | UserTarget.Actor | UserTarget.Id, fields)`), `ext-wikimedia/.../wikimedia/AbuseLog.scala` (`byUser(user: UserName | UserTarget.Ip)` both forms), `ext-wikimedia/.../wikimedia/GlobalUserInfo.scala` (`byName(user: UserName)` both forms, `name: UserName`, `toRecord`), the pack's `model` rows where they hold an account's name. Each sends `UserTarget.wire(user)` to today's `String` setter.
- Modify: `core/src/main/scala/ua/org/wikimedia/mediawiki4s/session/UserInfo.scala` (`user: UserTarget.Actor` in place of `name` and `anonymous`, read by the flag rule from `name`, `anon`, `temp`), `session/SessionCore.scala` (`assertuser` from `user.wire`; the login's identity check compares `UserName` of the expected name with `user.account`), `cli/src/main/scala/ua/org/wikimedia/mediawiki4s/cli/mwx/WhoAmI.scala` (`name` the actor's wire, `anonymous` yes for `Ip` and `Interwiki`), `cli/.../mwx/Run.scala` and `ResumeToken.scala` (the account's text `user.wire`), `bots/common/.../Sites.scala` if it reads the name
- Test: `UserInfoSpec`, `SessionSpec`, `UsersSpec` (or the spec covering `Users`), `WhoAmISpec`, `RunSpec`, `DiagnoseSpec`, `ResumeTokenSpec`, `WikimediaBindingsSpec`, `PlannerSpec`'s `UserInfo` (Task 4 compiles it)

**Interfaces:**
- Consumes: Tasks 1 and 2.
- Produces: `session.UserInfo(id: Option[UserId], user: UserTarget.Actor, groups, rights, rateLimits)`; the entry-point signatures above.

- [ ] **Step 1: Write the failing tests.** `UserInfoSpec`: `{"id":0,"name":"127.0.0.1","anon":true}` decodes to `user = UserTarget.Ip("127.0.0.1")`; `{"id":1001,"name":"Example_User"}` to `UserTarget.Name(UserName("Example User"))`; `{"id":1002,"name":"~2026-12345-6","temp":true}` to `UserTarget.Temp(...)`. `SessionSpec`: after a bot-password login as `ExampleAdmin@bot` the request carries `assertuser=ExampleAdmin` (unchanged). `UsersSpec`: `Users.byNames(Seq(UserName("Example_User")))` sends `ususers=Example User`; a missing name reads `MissingName(UserName("Example User"))`. `WhoAmISpec`: an anonymous session prints `name 192.0.2.1` and `anonymous yes`. `WikimediaBindingsSpec`: `AbuseLog.byUser(UserTarget.Ip("192.0.2.5"))` sends `afluser=192.0.2.5`; `GlobalUserInfo.byName(UserName("Example_User"))` sends `guiuser=Example User`.
- [ ] **Step 2: Run** those specs — Expected: compilation fails.
- [ ] **Step 3: Implement**; `Credentials`' user stays `String`.
- [ ] **Step 4: Run** `core/test`, `extWikimedia/test`, `cli/test`, `examples/test` — Expected: PASS.
- [ ] **Step 5: Commit** `git commit -m "Account names as UserName; the session's user as an actor"`.

### Task 4: The oversight bot

**Files:**
- Modify: `bots/oversight/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/oversight/` `Ports.scala` (every `name: String` naming the account becomes `name: UserName`: `account`, `contributions`, `deletedContributions`, `logsBy`, `abuseLog`, `block`, `blockEntry`, `Central.account`, `lock`), `WikiSiteReader.scala`, `WikiSiteWriter.scala`, `WikiCentral.scala`, `Vocabulary.scala`, `PlannerSite.scala`, `Verifier.scala`, `FinderRun.scala`, `FinderItems.scala`, `NearMisses.scala`, `Finder.scala`, `Planner.scala`, `Run.scala`, `Options.scala` (the operator's account name read once into a `UserName`), and the rest the compiler names; `Display`'s masking keeps its text (`name.value`)
- Modify: the bot's tests (`FakeSite`, `PlannerSpec`, `FinderSpec`, `WikiPortsSpec`, `RunSpec`, others the compiler names)

**Interfaces:**
- Consumes: Tasks 1 to 3. A row's author is compared as `row.user.flatMap(_.account).contains(name)` where it called `UserName.same` on strings.

- [ ] **Step 1: Write the failing test** in `FinderSpec`: an edit of `UserTarget.Name(UserName("Example_Vandal"))` is found for the account `UserName("Example Vandal")`, and an edit of `UserTarget.Ip("192.0.2.5")` is not.
- [ ] **Step 2: Run** `botsOversight/testOnly *FinderSpec` — Expected: compilation fails.
- [ ] **Step 3: Implement**, mechanical; no behaviour change beyond the types.
- [ ] **Step 4: Run** `botsOversight/test`, `botsPopular/test` — Expected: PASS.
- [ ] **Step 5: Commit** `git commit -m "Oversight bot: the account as a UserName"`.

### Task 5: Docs, the whole build, pull request 1

**Files:**
- Modify: `CLAUDE.md` (model's packages `id`, `title`, `user` and `record`; the shared-model paragraph's `user` package and the four new id kinds left out since #82; the bindings' user fields as actors; `session.UserInfo.user`; a known gap: in `UserContribs`, `Compare` and `AbuseLog` answers a temporary account reads as `Name`), `docs/compatibility.md` if it lists the changed fields, `README.md` and `docs/migration-from-legacy.md` blocks that the compiler names
- Modify: `docs/superpowers/specs/2026-12-22-opaque-ids-design.md` ("Continuation": users step 3 in progress, Part A)

- [ ] **Step 1: Run** `scalafmtAll scalafmtSbt`, then `scalafmtCheckAll scalafmtSbtCheck Test/compile "scalafixAll --check" test compatCheck` — Expected: 7 `[success]`, 0 failed tests.
- [ ] **Step 2: Run** `generateModules` and `git status --porcelain` — Expected: nothing changed (Part A touches nothing generated).
- [ ] **Step 3: Commit** the docs; `python3 -I scripts/check-private-strings.py --range origin/main..HEAD` exits 0.
- [ ] **Step 4:** Final whole-branch review of Part A, its fix pass, push `user-names`, open pull request 1 ("User names and the user target, 1 of 2: the types and the answers"), reply to and resolve every thread, report it CLEAN and green, and merge with `gh pr merge --squash --match-head-commit` only once the owner has approved merging this pull request in the conversation (CLAUDE.md: an approval covers one pull request).

---

# Part B: the typed setters (pull request 2)

Start from `origin/main` after pull request 1 is squashed: `git worktree add .worktrees/user-setters -b user-setters origin/main`.

### Task 6: The generator types `user` setters

**Files:**
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/ApiModel.scala` (an `enum UserForm(val wire: String) { Name("name"), Ip("ip"), Temp("temp"), Interwiki("interwiki"), Cidr("cidr"), Id("id") }`; `ApiParam.userForms: Vector[UserForm]`, read from `subtypes` for a parameter of type `user`, empty otherwise; an unknown subtype fails with `GenerationError` naming the module and parameter)
- Modify: `codegen/.../ScalaParam.scala` (`valueType`, `single`, `multi`, `typeImports` and `sampleValue` for user forms; the union per the Global Constraints; `single(x)` = `UserTarget.wire(x)`, `multi(xs)` = `xs.map(UserTarget.wire)`; imports `ua.org.wikimedia.mediawiki4s.user.UserName` and `.UserTarget`; sample `UserName("x")`; a `user` parameter without `subtypes` stays `String`)
- Modify: `codegen/.../DocsResource.scala` (`"userTypes"`: the wire names of the forms, an empty array for no forms)
- Modify: `codegen/src/test/resources/golden/snapshots/sample/modules/query+samples.json` only if its user parameter lacks the cases to pin (it is a snapshot fixture, not a recorded one), and the golden files under `golden/expected/`
- Test: `ApiModelSpec`, `RendererSpec`, `GeneratorSpec`

- [ ] **Step 1: Write the failing tests.** `RendererSpec`: a parameter of subtypes `name, ip, temp, interwiki` renders `def user(value: UserName | UserTarget.Actor): …Params = withParam("…user", ParamValue.Single(UserTarget.wire(value)))`; of `name, id` renders `UserName | UserTarget.Name | UserTarget.Id`; of all six renders `UserName | UserTarget`; a multi one renders `@varargs def users(values: (UserName | UserTarget.Name | UserTarget.Ip | UserTarget.Temp | UserTarget.Range)*)`. `ApiModelSpec`: an unknown subtype `"robot"` fails with a `GenerationError` naming it.
- [ ] **Step 2: Run** `codegen/testOnly *RendererSpec *ApiModelSpec` — Expected: FAIL.
- [ ] **Step 3: Implement**; regenerate the golden files with the spec's own update path if it has one, else by hand from the renderer's output, and read their diff.
- [ ] **Step 4: Run** `codegen/test` — Expected: PASS.
- [ ] **Step 5: Commit** `git commit -m "Generator: user setters typed from subtypes"`.

### Task 7: `apidocs` reads the forms and `Snippet` writes a user value

**Files:**
- Modify: `apidocs/src/main/scala/ua/org/wikimedia/mediawiki4s/apidocs/ModuleDoc.scala` (`enum UserType { Name, Ip, Temp, Interwiki, Cidr, Id }` with `of(wire)`; `ParamDoc.userTypes: Vector[UserType]`), `ApiDocs.scala` (read `userTypes`, absent read as empty, an unknown name fails the read naming it), `Snippet.scala` (`one(…)` for `ParamKind.Text("user")` with forms), `TypedSnippet.scala` if it writes params itself
- Test: `ApiDocsSpec`, `SnippetSpec`

**Interfaces:**
- `Snippet` writes a user wire value `w`, among the parameter's forms: `#` then digits → `UserTarget.Id(UserId(n))`; `Range.parse` → `UserTarget.Range("…")`; `Ip.parse` → `UserTarget.Ip("…")`; holding `>` → `UserTarget.Interwiki("…")`; otherwise `UserName("…")` when `UserName(w).value == w`. A form the parameter does not take, or a name holding `_`, gives `None` (the `.param` fallback). Imports `ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}` (and `id.UserId`) once each.

- [ ] **Step 1: Write the failing tests.** `SnippetSpec`: `bkusers=192.0.2.5|ExampleUser` renders `.users(UserTarget.Ip("192.0.2.5"), UserName("ExampleUser"))`; `rvuser=Example_User` renders `.param("rvuser", …)`; `ucuser=#1001` (ucuser does not take `id`) renders `.param(…)`; `block`'s `user=192.0.2.0/24` renders `.user(UserTarget.Range("192.0.2.0/24"))`. `ApiDocsSpec`: an unknown user type fails naming it.
- [ ] **Step 2: Run** `apidocs/testOnly *SnippetSpec *ApiDocsSpec` — Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `apidocs/testOnly *SnippetSpec *ApiDocsSpec` — Expected: PASS (the generated examples compile after Task 8's regeneration).
- [ ] **Step 5: Commit** `git commit -m "apidocs: user forms in the docs, Snippet writes a user value as its case"`.

### Task 8: Regenerate, the forced call sites, pull request 2

**Files:**
- Regenerated: `core/src/main/scala/.../modules/generated/`, `core/src/test/scala/.../modules/generated/`, the packs' `generated/` folders, `apidocs/src/main/resources/.../{set}/docs.json`, `apidocs/src/test/scala/.../apidocs/generated/*Examples.scala`
- Modify: the call sites the typed setters force: the entry points of Task 3 pass the user to the typed setter in place of `UserTarget.wire(user)`; specs and bots that call a `user` setter with a `String` (`BindingsOracleSpec`, `WikiSiteReader`, others the compiler names); `CLAUDE.md` (generated setters: a `user` parameter takes the forms of its `subtypes`; `ParamDoc.userTypes`; `Snippet`'s user values), the opaque-ids design's "Continuation" (step 3 done)

- [ ] **Step 1: Run** `generateModules` on JDK 21, then a second time — Expected: the second run changes nothing.
- [ ] **Step 2: Run** `Test/compile` and fix each forced call site, mechanically.
- [ ] **Step 3: Run** `scalafmtCheckAll scalafmtSbtCheck Test/compile "scalafixAll --check" test compatCheck` — Expected: 7 `[success]`, 0 failed; `ExamplesSpec`, `TypedExamplesSpec` and `GeneratedParamsSpec` among them.
- [ ] **Step 4: Commit** the regenerated files and the call sites in separate commits; private strings clean over the range.
- [ ] **Step 5:** Final whole-branch review, its fix pass, push `user-setters`, open pull request 2 ("User names and the user target, 2 of 2: the typed setters"), threads answered and resolved, report it CLEAN and green, and squash-merge only once the owner has approved merging this pull request in the conversation.
