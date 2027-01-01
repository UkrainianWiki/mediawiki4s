# The link graph Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `apidocs` tells which answer field of a module feeds which request parameter, and `mwx help` shows it.

**Architecture:** The generator writes `id-keys.tsv`'s lines into each set's `docs.json`: each module gets `answerKeys`, and the file gets `sharedAnswerKeys`. `apidocs` reads them into `ModuleDoc.answerKeys` and `ApiDocs.sharedAnswerKeys`. A new `Links` joins them with the request side's kinds: `ParamDoc.idType`, the `namespace` kind, `ParamDoc.titleForm`, and a sum case's `SendDoc.Field.kind`. `mwx`'s `Help.forLine` prints the links.

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, ujson, scalatest FlatSpec.

**Spec:** `docs/superpowers/specs/2027-01-01-link-graph-design.md`

## Global Constraints

- Two pull requests, by the root `CLAUDE.md`'s rule of generated code in a pull request of its own. PR 1 is Task 1: the generator and the regenerated resources. PR 2 is Tasks 2–4, on a branch from `main` after PR 1 lands.
- `apidocs` never depends on `codegen`. The resource's layout is a contract of `DocsResource` and `DocsReader`.
- An absent section is read as none, as `groups` and `sums` are. An unknown kind fails the read, naming it.
- Every link is on the answer's wiki, except one from a `GlobalUserId`, which holds across the farm.
- No user links: an answer's user is no kind of `id-keys.tsv`.
- Warnings are fatal. Scalafix runs on main code (no tuple accessors, no nested `flatMap`, no magic numbers) and its lighter rules on tests. Use `SBT_OPTS=-Xmx5g`.
- CI's `generated` job fails on any difference: commit what `sbt generateModules coverageReport` writes.

## Review Focus

- **A key of one name and another kind.** The shared `logid` is a `LogId`, and `abusefiltercheckmatch`'s `logid` takes an `AbuseLogId`: no link. Test in Task 3.
- **A target reached twice for one field.** A sum member with an `idType` whose case also sends a kind, or the `*` lines present in all five sets, gives each target once per field. Test in Task 3.
- **A resource written before this step,** with no `answerKeys` or `sharedAnswerKeys`, reads as no keys. Test in Task 2.
- **A generator's parameters in `mwx`:** `help query generator=categorymembers` shows `gcmtitle`, with the generator prefix, fed by the title keys. Test in Task 4.
- **A long list of targets** (`revid` feeds many parameters) is cut to a count in `mwx`, within the width. Test in Task 4.

---

## PR 1 (branch `link-graph`, which holds the design and this plan)

### Task 1: the generator writes the answer keys

**Files:**
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/NameFiles.scala` (`IdKeys`: its scaladoc, `Empty`, `moduleProblems`)
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/Generator.scala` (the full `generate` takes `answerKeys`)
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/DocsResource.scala` (the new sections, and the layout in its scaladoc)
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/Main.scala` (`generate` loads and checks `id-keys.tsv`)
- Modify: `codegen/CLAUDE.md` (the `id-keys.tsv` row: read by the generator for `docs.json` and by core's `IdKeyCheck`)
- Modify: `docs/superpowers/specs/2027-01-01-link-graph-design.md` (see Step 7)
- Test: `codegen/src/test/scala/ua/org/wikimedia/mediawiki4s/codegen/DocsResourceSpec.scala`
- Test: `codegen/src/test/scala/ua/org/wikimedia/mediawiki4s/codegen/NameFilesSpec.scala`
- Regenerated: the five `api/apidocs/src/main/resources/ua/org/wikimedia/mediawiki4s/apidocs/{set}/docs.json`

**Interfaces:**
- Produces:
  - `IdKeys.Empty: IdKeys`
  - `IdKeys#moduleProblems(sets: Seq[SnapshotSet]): Vector[String]`
  - `Generator.generate(set, names, open, ids, titles, sums, answerKeys: IdKeys, linked): Generated`
  - `DocsResource.render(set, models, rendered, table: SumParams, answerKeys: IdKeys): String`
  - The resource layout that Task 2 reads:
    - on each module, `"answerKeys": [{"kind": "PageTitle", "path": "title"}, …]`: its lines in the table's order, `[]` when it has none;
    - at the top, `"sharedAnswerKeys": [{"kind": "PageId", "path": "pageid"}, …]`: the `*` lines, in every set.

- [ ] **Step 1: Write the failing tests**

In `DocsResourceSpec`:

```scala
it should "carry each module's answer keys, and those of every answer at the top" in {
  val keys = IdKeys.parse("*\tpageid\tPageId\nquery+samples\ttitle\tPageTitle\n")
  val json = docs(
    Generator.generate(sample, names, open, sampleIds, sampleTitles, sampleSums, keys, Map.empty)
  )
  def pairs(v: ujson.Value) = v.arr.toVector.map(k => k("path").str -> k("kind").str)
  pairs(json("sharedAnswerKeys")) shouldBe Vector("pageid" -> "PageId")
  pairs(moduleOf(json, "query+samples")("answerKeys")) shouldBe Vector("title" -> "PageTitle")
  moduleOf(json, "sampleedit")("answerKeys").arr shouldBe empty
}
```

In `NameFilesSpec`, beside the other `IdKeys` tests:

```scala
it should "name a line whose module no set generates" in {
  IdKeys.parse("nosuch\tid\tPageId\n*\tns\tNamespace\n").moduleProblems(Vector(TestModules.sample)) shouldBe
    Vector("nosuch\tid\tPageId: no set generates nosuch")
}

it should "name only modules that the repository's sets generate" in {
  IdKeys.load().moduleProblems(allSets) shouldBe empty
}
```

- [ ] **Step 2: Run them to see them fail**

Run: `sbt "codegen/testOnly *DocsResourceSpec *NameFilesSpec"`
Expected: a compile error, since `generate` has no `answerKeys` and `IdKeys` has no `moduleProblems`.

- [ ] **Step 3: Implement**

- `IdKeys.Empty = IdKeys(Vector.empty)`.
- `moduleProblems`: for each rule whose module is not `AnyModule` and that no set lists among its generated modules (`ApiModel.isGenerated`), `s"${rule.line}: no set generates ${rule.module}"`.
- `Generator.generate`: the 7-argument overload delegates with `IdKeys.Empty`, and the new full one passes `answerKeys` to `DocsResource.render`. The 4-argument `render` delegates with `IdKeys.Empty`.
- `Main.generate`: after `TitleParams`, `val keys = IdKeys.load()`, then throw `GenerationError(problems.mkString("id-keys.tsv: ", "; ", ""))` as `ids` does. Pass `keys` to every set's `generate`; the table names modules by path, and no two sets share one.
- `IdKeys`' scaladoc no longer says "The generator does not read it".

- [ ] **Step 4: Run them to see them pass**

Run: `sbt "codegen/testOnly *DocsResourceSpec *NameFilesSpec"`
Expected: PASS.

- [ ] **Step 5: Regenerate, and run codegen's tests**

Run: `sbt generateModules coverageReport`, then `sbt codegen/test`.
Expected:
- The five `docs.json` files gain `sharedAnswerKeys` (the seven `*` lines) and an `answerKeys` on each module. `compare` has 12; `query+globaluserinfo`'s are in `wikimedia`; `wbgetentities`' are in `wikibase`.
- No other file changes.
- The tests pass, with `GeneratorSpec`'s golden text unchanged: it compares only the Scala files.

- [ ] **Step 6: The whole suite**

Run: `sbt scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check" test`
Expected: all pass. `apidocs` and `mwx` skip the new keys, because the reader names the keys it reads.

- [ ] **Step 7: Correct the design, and commit**

In the design's "The answer side in the resource", "The generator already reads `id-keys.tsv` (`IdKeys`)" becomes "codegen's `IdKeys` loads `id-keys.tsv`; until now only core's `IdKeyCheck` read it".

```bash
git add codegen docs/superpowers api/apidocs/src/main/resources
git commit -m "feat(codegen): the answer keys of id-keys.tsv in the docs resources"
```

Open PR 1. Its merge needs the owner's approval.

---

## PR 2 (branch `link-graph-apidocs`, from `main` after PR 1 lands)

### Task 2: `apidocs` reads the answer keys

**Files:**
- Modify: `api/apidocs/src/main/scala/ua/org/wikimedia/mediawiki4s/apidocs/ModuleDoc.scala` (`AnswerKind`, `AnswerKey`, `ModuleDoc.answerKeys`)
- Modify: `api/apidocs/src/main/scala/ua/org/wikimedia/mediawiki4s/apidocs/ApiDocs.scala` (`DocsReader`, `ApiDocs.sharedAnswerKeys`)
- Test: `api/apidocs/src/test/scala/ua/org/wikimedia/mediawiki4s/apidocs/ApiDocsSpec.scala`

**Interfaces:**
- Consumes: the layout of Task 1.
- Produces:
  - `enum AnswerKind`, with:
    - `case Id(idType: IdType)`;
    - `case Namespace`;
    - `case PageTitle, FileTitle, CategoryTitle, FileName, CategoryName, TitleText`.
  - `AnswerKind.of(name: String): AnswerKind`, `private[apidocs]`. It reads an `IdType`'s name, `Namespace` or a title type's name, and throws `IllegalArgumentException` naming any other.
  - `final case class AnswerKey(path: String, kind: AnswerKind)`.
  - `ModuleDoc.answerKeys: Vector[AnswerKey]`, the last field.
  - `ApiDocs#sharedAnswerKeys: Vector[AnswerKey]`: the distinct `*` keys of every set, in the first set's order.
  - `private[apidocs] final case class SetDocs(modules: Vector[ModuleDoc], sharedAnswerKeys: Vector[AnswerKey])`.
  - `DocsReader.set(set: String, json: ujson.Value): SetDocs`. `DocsReader.resource` stays, as `set(…).modules`.
  - `ApiDocs.read(set, open): SetDocs`.

- [ ] **Step 1: Write the failing tests**

In `ApiDocsSpec`:
- `"The docs" should "read a module's answer keys and the keys of every answer"`:
  - `ApiDocs(Vector("core"))` gives `module("compare").get.answerKeys` containing `AnswerKey("fromrevid", AnswerKind.Id(IdType.RevisionId))` and `AnswerKey("fromtitle", AnswerKind.PageTitle)`;
  - its `sharedAnswerKeys.map(_.path)` is `Vector("lastrevid", "logid", "ns", "pageid", "parentid", "revid", "userid")`;
  - `ApiDocs().sharedAnswerKeys` has the same seven, once each.
- `it should "read a resource without answer keys as none"`: the spec's hand-built resource (`Bare`) gives every module empty `answerKeys`, and `DocsReader.set(Bare, json).sharedAnswerKeys` is empty.
- `it should "refuse an answer key of unknown kind, naming it"`: a module with `"answerKeys": [{"kind": "Nonsense", "path": "x"}]` fails with a message containing `Nonsense`.

- [ ] **Step 2: Run them to see them fail**

Run: `sbt "apidocs/testOnly *ApiDocsSpec"`
Expected: a compile error, since there is no `answerKeys`, `AnswerKey` or `sharedAnswerKeys`.

- [ ] **Step 3: Implement**

- The reader: `absentAsNone(m, "answerKeys")` and `absentAsNone(file, "sharedAnswerKeys")`, each entry through `AnswerKind.of`.
- `LoadedSet` keeps a `SetDocs`.
- `sharedAnswerKeys` reads every set.
- `apidocs/CLAUDE.md`, "The docs resource": the reader takes the answer keys, and an absent section is none.

- [ ] **Step 4: Run them to see them pass**

Run: `sbt "apidocs/testOnly *ApiDocsSpec"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add api/apidocs
git commit -m "feat(apidocs): read the answer keys of the docs resource"
```

### Task 3: `Links`

**Files:**
- Create: `api/apidocs/src/main/scala/ua/org/wikimedia/mediawiki4s/apidocs/Links.scala`
- Test: `api/apidocs/src/test/scala/ua/org/wikimedia/mediawiki4s/apidocs/LinksSpec.scala`
- Modify: `api/apidocs/README.md` (a short section with one example), `api/apidocs/DECISIONS.md` (the gaps: users, modules without a binding beyond the shared keys, strings without a kind)

**Interfaces:**
- Consumes: Task 2's types.
- Produces:
  - `enum AnswerSource`, with `case Module(path: String)` and `case Shared`.
  - `final case class AnswerField(source: AnswerSource, key: AnswerKey)`.
  - `final case class CaseRef(setter: String, name: String, fixed: Vector[(String, String)])`: the sum's setter, the case, and the wire names and values the case always sends.
  - `final case class LinkTarget(module: String, wireName: String, inCase: Option[CaseRef])`.
  - `enum LinkCondition`, with `case FileNamespace`, `case CategoryNamespace` and `case RequestNamespace`.
  - `final case class Link(from: AnswerField, to: LinkTarget, condition: Option[LinkCondition], acrossWikis: Boolean)`.
  - `final class Links(modules: Vector[ModuleDoc], shared: Vector[AnswerKey])`, with:
    - `def all: Vector[Link]`, in the order from-module path, key path, target module path, target wire name;
    - `def feeds(module: String, key: String): Vector[Link]`: the links from that module's own key of that path, or from the shared key of that path;
    - `def fedBy(module: String, wireName: String): Vector[Link]`: the links whose target is that parameter, with a case or without.
  - `object Links`, with `def apply(docs: ApiDocs): Links` over `docs.modules` and `docs.sharedAnswerKeys`.

The join, which the tests below fix:

| Answer kind | Targets, with the condition the link carries |
|---|---|
| `Id(t)` | every parameter with `idType == Some(t)`; every sum case's `SendDoc.Field` with `kind == Some(t.toString)`, with its `CaseRef` (`fixed` from the case's `SendDoc.Fixed`s); `acrossWikis` only for `GlobalUserId` |
| `Namespace` | every parameter of `ParamKind.Namespace` |
| `PageTitle` | form `page`; `file-title` and `file-name` with `FileNamespace`; `category-title` and `category-name` with `CategoryNamespace` |
| `FileTitle`, `FileName` | forms `page`, `file-title`, `file-name` |
| `CategoryTitle`, `CategoryName` | forms `page`, `category-title`, `category-name` |
| `TitleText` | form `text`, with `RequestNamespace` |

A field gives each target once.

- [ ] **Step 1: Write the failing tests**

In `LinksSpec`, over `Links(ApiDocs())`, with `targets(links) = links.map(l => (l.to.module, l.to.wireName))`:
- `"A revision id" should "feed the parameters that take one, in a sum's case too"`:
  - `feeds("query+revisions", "parentid")`'s targets contain `("query", "revids")`, `("compare", "fromrev")` and `("compare", "torev")`;
  - the link to `("revisiondelete", "ids")` has `inCase` `Some(CaseRef("items", "Revisions", Vector("type" -> "revision")))`.
- `"A log id" should "feed revisiondelete's ids only in its Logging case, and not an abuse log's logid"`:
  - `feeds("query+logevents", "logid")` has the `revisiondelete` target with case `Logging` and `fixed` `Vector("type" -> "logging")`;
  - it has the target `("tag", "logid")`;
  - it has no target `("abusefiltercheckmatch", "logid")`.
- `"A title" should "feed page parameters, and a category's only in the Category namespace"`: `feeds("compare", "fromtitle")` has `("query", "titles")` with no condition, and `("query+categorymembers", "cmtitle")` with `Some(LinkCondition.CategoryNamespace)`.
- `"A global user id" should "be the one link across wikis"`:
  - every link of `feeds("query+globaluserinfo", key)`, for its `GlobalUserId` key, has `acrossWikis`, and its targets contain `("query+globalusers", "guscentralids")`;
  - every other link of `all` has `acrossWikis` false.
- `"A field" should "give each target once, though every set has the shared keys"`: for every `(source, key)` pair in `all`, the targets of its links are distinct.
- `"fedBy" should "give the fields that feed a parameter"`: `fedBy("query", "revids").map(_.from.key.path)` contains `"revid"`, `"parentid"` and `"lastrevid"`, and `fedBy("query", "revids")` contains a link from `AnswerSource.Module("compare")`.
- `"A namespace" should "feed the namespace parameters"`: `feeds("compare", "fromns")`'s targets contain `("query+allpages", "apnamespace")`.

- [ ] **Step 2: Run them to see them fail**

Run: `sbt "apidocs/testOnly *LinksSpec"`
Expected: a compile error, since there is no `Links`.

- [ ] **Step 3: Implement `Links` in `Links.scala`**

Build `all` once, lazily: for every answer field, the targets of the table above over every module's parameters and sums, distinct per field. `feeds` and `fedBy` filter it. Write the README section and the DECISIONS lines.

- [ ] **Step 4: Run them to see them pass**

Run: `sbt "apidocs/testOnly *LinksSpec"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add api/apidocs
git commit -m "feat(apidocs): Links, which answer fields feed which parameters"
```

### Task 4: `mwx help` shows the links

**Files:**
- Modify: `api/cli/src/main/scala/ua/org/wikimedia/mediawiki4s/cli/mwx/Facts.scala` (`lazy val links: Links = Links(docs)`)
- Modify: `api/cli/src/main/scala/ua/org/wikimedia/mediawiki4s/cli/mwx/Help.scala` (`forLine`)
- Modify: `api/cli/README.md` (the help's new lines, in a sentence)
- Modify: `docs/superpowers/specs/2027-01-01-link-graph-design.md`, "`mwx`" (see Step 3)
- Test: `api/cli/src/test/scala/ua/org/wikimedia/mediawiki4s/cli/mwx/HelpSpec.scala`

**Interfaces:**
- Consumes: `Links#feeds`, `Links#fedBy`, `Link`, `LinkTarget`, `LinkCondition`, `ApiDocs#sharedAnswerKeys`.

`mwx` has no `help {module} {parameter}` form: its help is `help {action} {selecting words}`. So, as the plan's ruling:
- Each owner's section ends with the owner's own answer keys that feed other requests, under the heading `answer fields that feed other requests`. Each row is `{path} ({Kind})` in the first column, and its targets in the second.
- Each parameter line gets the fact `fed by: {keys}`. A shared key is written as its path, another module's key as `{module} {path}`.
- The help of a line ends with one section, `fields of every answer`, for the shared keys, whatever the owners.
- A target is written as:
  - `{wire}` in the same module, `{module} {wire}` in another;
  - with ` ({wire}={value}, …)` for a case's fixed sends;
  - with ` when its namespace is File` (`Category`), or ` in the namespace the request names`, for a condition;
  - with ` (on any wiki)` for one across wikis.
- A list of more than 6 targets or keys shows the first 6, then `and {n} more`.

- [ ] **Step 1: Write the failing tests**

In `HelpSpec`, under `"Help.forLine"`:
- `it should "list the answer fields of a module that feed other requests"`: the help of `compare` has the line `answer fields that feed other requests`, a row starting `fromrevid (RevisionId)` that contains `query revids`, and a row starting `fromtitle (PageTitle)` that contains `query+categorymembers cmtitle when its namespace is Category`.
- `it should "say which answer fields feed a parameter"`: in the help of `query`, the line of `revids=` contains `fed by:`, `revid` and `parentid`.
- `it should "show a generator's parameter with its prefix, fed by the title keys"`: in the help of `query generator=categorymembers`, the line of `gcmtitle=` contains `fed by:`.
- `it should "end with the fields of every answer, once"`: the help of `query list=categorymembers` has `fields of every answer` exactly once, followed by a row starting `pageid (PageId)`.
- `it should "cut a long list to six and a count, within the width"`: the row of `revid (RevisionId)` in the help of `query` contains `and ` followed by a number and ` more`, and every line is within the width, as the existing width test checks.

- [ ] **Step 2: Run them to see them fail**

Run: `sbt "cli/testOnly *HelpSpec"`
Expected: FAIL, since no help line has these words.

- [ ] **Step 3: Implement, and correct the design's `mwx` section**

- Build the rows with `HelpLayout.section` and `HelpLayout.columns`, as the parameters are, within `width`.
- The parameter's fact goes after the facts `describe` lists, before the description's sentence.
- In the design's "`mwx`", replace "`help {module} {parameter}` ends with the answer fields that feed the parameter" with "each parameter's line says which answer fields feed it, and the help ends with the fields of every answer", and the sketch's heading with the one above.

- [ ] **Step 4: Run them to see them pass, then the whole suite**

Run: `sbt "cli/testOnly *HelpSpec"`, then `sbt scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check" test`.
Expected: PASS. `MwxReadmeSpec` passes with the README's new sentence.

- [ ] **Step 5: Commit**

```bash
git add api/cli docs/superpowers
git commit -m "feat(mwx): help shows which answer fields feed which parameters"
```

Open PR 2. Its merge needs the owner's approval.
