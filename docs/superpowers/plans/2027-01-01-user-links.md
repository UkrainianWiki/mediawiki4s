# Users in the Link Graph Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** An answer's user feeds the user parameters of the next request, in `apidocs`' `Links`, `mwx`'s help and its chains.

**Architecture:** `id-keys.tsv` takes two kinds, `UserName` (an account's name) and `Actor` (whoever did something). `Links` joins them with the parameters of type `user` by their `userTypes`, and with six `string` parameters by a table. A new link condition holds the forms of user a parameter takes, and `mwx` applies it to each row.

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, ujson and upickle, scalatest FlatSpec.

**Spec:** `docs/superpowers/specs/2027-01-01-user-links-design.md`

## Global Constraints

- Two pull requests. PR 1 (Task 1, branch `user-links`): the kinds, the table's lines and the regenerated files. PR 2 (Tasks 2–4, branch `user-links-chains`, stacked on PR 1). Each is merged only when the owner approves it.
- The work starts from a `main` that has "Decoders declare the ids and titles they read" (#312).
- The generated classes and their setters do not change; of the generated files only `docs.json` may differ.
- No link for timestamps, tags, a user's id into a user parameter, or a user's page.
- What a typed selection reads does not change.
- Warnings are fatal; scalafix and scalafmt must pass. `SBT_OPTS=-Xmx5g`.

## Review Focus

- **A change by an IP address** fed to a parameter for accounts only is left out and counted, never sent. Task 3.
- **A hidden user** (`userhidden`, no `user` key) leaves its row out and does not stop the chain. Task 3.
- **An imported author** (`en>Example`) goes to `ucuser`, which takes one, and not to `ususers`. Task 3.
- **A name with a space, `|` or a colon** is sent whole, in a batch of several too. Task 3.
- **A raw answer without `anon` or `temp`** (`usercontribs`, `abuselog`): an IP address is told by its text, a temporary account reads as a name. Task 3.

---

## PR 1

### Task 1: the kinds and the lines

**Files:**
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/NameFiles.scala` (`IdKeys.Kinds`), its specs, the header line of `codegen/src/main/resources/id-keys.tsv`
- Modify: `codegen/src/main/resources/id-keys.tsv`
- Modify: `api/core/src/main/scala/ua/org/wikimedia/mediawiki4s/query/ValueKind.scala` (`Names`, two givens), `Fields.scala` (`keyed`), `modules/BindingSupport.scala` (the actor readers)
- Modify: `api/apidocs/…/ModuleDoc.scala` (`AnswerKind.UserName`, `AnswerKind.Actor`)
- Modify: `IdKeyCheck.scala`, and the bindings that read a name by hand (`Users`: `blockedby`; `session/UserInfo`: `name`), through `DeclaredKey`
- Regenerated: `docs.json` of the sets, by `sbt generateModules coverageReport`

**Interfaces:**
- Produces: kinds named `UserName` and `Actor` in `ValueKind`, `IdKeys.Kinds` and `AnswerKind`; `Fields.keyed(label, gate, keys)(read)(using ValueKind[…])` or a kind argument, so that an actor's field records `Actor` under the first of its keys.

- [x] **Step 1: Write the failing tests:** `IdKeys` takes a line of each new kind; `AnswerKind.of("Actor")` and `of("UserName")`; `ValueKind` of `UserName` and of `UserTarget.Actor`; `IdKeyCheck` reports a field of several keys (`user`, `anon`, `temp`) by its first key, and one without a line.
- [x] **Step 2: See them fail; Step 3: implement.** `DeclaredKey` reads the two kinds from a JSON string only, as it does titles.
- [x] **Step 4: Add the lines** that `IdKeyCheck` then asks for, among them `user` (`Actor`) of `query+recentchanges`, `query+revisions`, `query+logevents`, `query+usercontribs`, `query+imageinfo` and `query+abuselog`, `fromuser` and `touser` of `compare`, and `name` (`UserName`) of `query+users`, `query+allusers`, `query+userinfo` (an `Actor`: an anonymous reader's name is an address) and `query+globaluserinfo`. `blockedby` of `query+users` and `query+allusers` is an `Actor`: CentralAuth's suppression blocks by a user of another wiki (`CentralAuthUser::doLocalSuppression`, `UserIdentityValue::newExternal`). `UserBlock.by` stays a `UserName`.
- [x] **Step 5: Add the lines without a binding,** each checked in MediaWiki's source (REL1_43 and master) and named in `ReadOutside`: `query+blocks user` and `by`, `query+watchlist user`, `query+allimages user`, `query+filearchive user`, `query+protectedtitles user` (a `UserName`: it is read from the `user` table), and `revisions[].user` of `query+allrevisions` and `query+alldeletedrevisions` if no binding declares it. `blocks`' `user` may be a range: an `Actor` that is a range is left out by every condition and by Task 3's rule. A key found to differ is corrected here and in the design.
- [x] **Step 6: Regenerate and run:** `sbt generateModules coverageReport`, then the specs of `codegen`, `core`, `apidocs`, `cli`, the packs and `examples`. Expected: PASS, and `git diff --stat` shows no generated file but `docs.json`. `Links` gives the new kinds no link yet. In `mwx` only the design's refusals come already: a known `{user}` or `{name}` alone in a title's or an id's parameter, so its `kindName` says "a user" and "a user's name" here.
- [x] **Step 7: Commit:** `feat(codegen): users among the answer keys`

---

## PR 2

### Task 2: the join

**Files:**
- Modify: `api/apidocs/…/Links.scala`
- Test: `api/apidocs/…/LinksSpec.scala`

**Interfaces:**
- Produces: `LinkCondition.UserForms(takes: Set[UserType])`; a private table `UserStrings: Map[(String, String), Set[UserType]]` by module path and wire name.

```scala
// wire names as the docs have them
"query+users" -> "ususers"                -> Set(Name, Temp)
"query+globalusers" -> "gususers"         -> Set(Name, Temp)
"query+abuselog" -> "afluser"             -> Set(Name, Temp, Ip)
"createlocalaccount" -> "username"        -> Set(Name, Temp) // any global account (CentralAuthForcedLocalCreationService)
"deleteglobalaccount" -> "user"           -> Set(Name, Temp) // any global account (CentralAuthUser::adminDelete)
"setglobalaccountstatus" -> "user"        -> Set(Name)       // no temporary one on master (CentralAuthUser::applyLock)
```

- [x] **Step 1: Write the failing tests:**
  - `fedBy("query+usercontribs", "ucuser")` holds `query+recentchanges user` without a condition (it takes name, IP, temporary and interwiki) and `query+users name`;
  - `fedBy("userrights", "user")` holds `query+recentchanges user` with `UserForms(Set(Name))`, and `query+users name` without a condition;
  - `fedBy("query+users", "ususers")` holds `query+recentchanges user` with `UserForms(Set(Name, Temp))`;
  - no user field feeds a title's or an id's parameter, and no title or id a user's;
  - every entry of `UserStrings` names a parameter of the docs of type `string`.
- [x] **Step 2: See them fail; Step 3: implement.** `UserForms` holds the forms of the parameter that an actor can have (`Name`, `Ip`, `Temp`, `Interwiki`); there is no condition when it has all four. The forms of the six are checked in the extensions' and MediaWiki's source; one found to differ is corrected, with the source in the table's comment.
- [x] **Step 4: See them pass. Step 5: Commit:** `feat(apidocs): users in the link graph`

### Task 3: `mwx`

**Files:**
- Modify: `api/cli/…/mwx/Conditions.scala`, `StepTemplate.scala`, `Help.scala`
- Test: `ConditionsSpec` (or the spec that covers it), `StepTemplateSpec.scala`, the chain's spec, `HelpSpec.scala`

**Interfaces:**
- Consumes: `LinkCondition.UserForms`, `AnswerKind.UserName`, `AnswerKind.Actor`.
- Produces: `Conditions` takes what stands beside the value (the `ns` of a title, the `temp` of a user), as one value or two, at the builder's choice.

- [x] **Step 1: List what every bare parameter takes now.** A throwaway spec, added with sbt's `set cli / Test / unmanagedSources += file(…)` from a folder outside the repository, runs `StepTemplate.of` for every source (each `query+` module as a list, a generator and a prop) and every parameter that `Links` or a user type marks, and writes what it takes or that it is refused. Keep the output of PR 1's code to compare with.
- [x] **Step 2: Write the failing tests:**
  - after `list=recentchanges`, a bare `ucuser` takes `user`; of rows with `ExampleUser`, `192.0.2.1` with `anon`, `en>Example` with `anon`, and one without `user`, the first three are sent and the last is left out;
  - after the same, a bare `ususers` sends `ExampleUser` alone, and a name with `temp`;
  - after `list=usercontribs`, whose rows have no `anon`, a bare `ususers` leaves out `192.0.2.1`;
  - after `list=users`, a bare `ucuser` takes `name`, not `blockedby`; after `list=blocks`, `user`, and a range is left out of `ucuser`;
  - after `prop=revisions`, a bare `ucuser` takes `revisions[].user`, each revision's `temp` read beside its own `user`;
  - `Example|User` is sent as one value, in a batch too;
  - `ucuser={title}` and `titles={user}` are refused, naming the kind ("it holds a user"); `titles=User:{user}` and `rcuser=#{userid}` are not.
- [x] **Step 3: See them fail; Step 4: implement.** The form is read by `UserTarget.parse`, with `temp` of the row first; a range or an id is no actor and is left out. For a user parameter `name` counts as named like it beside `user`; if a row's source has both, the line is refused as today.
- [x] **Step 5: The help** words the condition, as "a name or a temporary account only", and names the kinds "a user's name" and "a user".
- [x] **Step 6: Run the list of Step 1 again and compare.** Expected: only parameters that take a user differ, and lines refused for a kind. Put the counts into the report; every other difference is a finding.
- [x] **Step 7: Run** `sbt cli/test apidocs/test`. **Commit:** `feat(mwx): a bare user parameter takes the step before's user`

### Task 4: the rule and the documents

**Files:**
- Modify: `scalafix-rules/NoHandReadId.scala` (the names `UserName`, and an actor's parse of a key), `api/apidocs/DECISIONS.md` (the gap "users feed nothing" closes; timestamps and tags stay, with the design's reasons), `api/cli/README.md` and `DECISIONS.md` (the forms, the temporary account without `temp`), `api/core/CLAUDE.md` and `codegen/CLAUDE.md` where they list the kinds, `Links`' scaladoc

- [x] **Step 1: Extend the rule** to `UserName(x("…").str)` and its other forms; move each hit to a field or a `DeclaredKey`, or mark it with its true reason.
- [x] **Step 2: Write the documents,** within `DocumentsSpec`'s sizes.
- [x] **Step 3: Check:** `sbt scalafmtAll scalafmtSbt "scalafixAll --check" compatCheck` and the specs of `core`, `apidocs`, `cli`, the packs, `codegen` and `examples`; `sbt generateModules coverageReport` leaves no difference. Expected: all pass. CI runs the full suite.
- [x] **Step 4: Commit:** `docs: users in the link graph`

### Task 5: a page's title for a user (the owner's decision, 2027-01-02)

- [x] **Step 1: Write the failing tests** in `StepTemplateSpec`: `ususers={title}` after `list=embeddedin`; rows of namespaces 0, 2 and 3, a subpage, a range and an address; a localised prefix; a batch; `{links[].title}`; `{redirecttitle}` refused; a bare parameter unchanged.
- [x] **Step 2: Implement:** `Fill.UserPage`, chosen in `StepTemplate.checked` for a `PageTitle` in a parameter that an `Actor` feeds, and judged by `Conditions.userOfPage`.
- [x] **Step 3: Compare the list of Task 3 again:** only the written `{title}` cells of user parameters differ.
- [x] **Step 4: Write it down** in the design, `api/cli/README.md` and `api/cli/DECISIONS.md`.

### Before each pull request

A fresh reviewer reads the branch; then it is pushed and opened, and reported when its checks are green.
