# Typed snippets Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `Snippet` writes a request as a whole read or write over `core`'s typed bindings (`wiki.query….pages.all`, `wiki.pager(…).all`, `wiki.call(…)`) when a binding expresses all of it, else today's raw form; every `core` example that can be typed is generated as such, run on a scripted wiki and compared with its query; `mwx --print-code` prints the typed form.

**Architecture:** A hand-kept table in `apidocs` (`TypedBindings`) names each typed `core` binding with its call shape, entry forms, selections (real `Fields` values), declared additions, refused parameters and read conditions. `TypedSnippet` maps a request's `Layout` onto the table and writes the call, reusing `Snippet`'s writing of a module's params class. `apidocsGen` writes `CoreTypedExamples.scala`; `TypedExamplesSpec` runs each entry against a recording backend.

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, sttp client4 (its stub backend in the tests), ujson, scalatest, decline 2.6.2 (mwx).

**Spec:** `docs/superpowers/specs/2026-12-18-typed-snippets-design.md`

## Global Constraints

- `apidocs` main code depends on `core` alone; no binding gains a member for snippets; `core` main code does not change.
- Packs' requests are never typed in this version.
- A typed snippet never drops or changes a parameter the request sets, except the library's own: `token` (the session fills it) and `format`, `formatversion`, `errorformat`, `assert`, `assertuser`, `maxlag`, `continue` (`Typed.LibraryParams`).
- A typed call must decode the real answer: a request outside its binding's read conditions is raw.
- Allowed differences, and only these: a parameter the request does not set that the binding adds by itself (generic: the module's `{prefix}limit=max`; the prop parameter with the default selection's values when the request has none and those values equal the recorded default; declared per entry: such as `{prefix}slots=main` with content, `UserInfo`'s `uiprop`, `SiteInfo`'s `siprop`), the prop parameter's value order, the library's parameters, continuation keys after the first request, the engine's split of a page set.
- `SnippetOptions(comments)`, `SnippetOptions(comments, redactSecrets)` and `SnippetOptions.Default` keep compiling and mean what they mean today (`typed = false`).
- Secrets: the typed form redacts exactly as the raw form; with `redactSecrets = false` a secret other than the session's `token` makes the request raw (`NotTyped.Secret`).
- Snippet text is not promised (docs/compatibility.md): no compat promise is added.
- Generated files: written only by `sbt generateModules`, never by hand; `linguist-generated` in `.gitattributes`; a second run writes nothing.
- Project rules of CLAUDE.md hold: scalafix (`.scalafix.conf` main, `.scalafix-test.conf` tests), fatal warnings, scalafmt 3.11.5 at 100 columns, no default arguments in public API, named constants, no tuple accessors, neutral test data (`example.org`, `ExampleUser`).
- Ruling: one pull request. `CoreTypedExamples.scala` is output of `apidocsGen`, not of the snapshot generator; it lands in a commit of its own beside the spec that checks it, as `{Set}Examples.scala` did.

## Review Focus

1. A prop value no selection carries, or an unknown value (`rvprop=ids|nosuchprop`): raw with `NoSelection`, never typed with the value dropped. (Task 2 test.)
2. A generator beside an explicit page set (`generator=links&titles=Main%20Page`): raw with `PageSetWithGenerator`, never typed without the titles. (Task 2 test.)
3. A write carrying a real-looking secret (`token=s3cr3t`, `lgpassword=…`) under every option: the secret's value never appears in the typed text. (Task 3 test.)
4. `redirects=` on a query without a page set (`list=allpages&redirects=`): raw with `QueryParameter("redirects")`. (Task 2 test.)
5. `mwx --print-code` for a pack module or an action the docs lack: the raw form, exit status as today. (Task 5 test.)

---

### Task 1: The table and its check

**Files:**
- Modify: `build.sbt` (apidocs: `core % "compile->compile;test->test"` beside the packs' `% Test`)
- Create: `apidocs/src/main/scala/ua/org/wikimedia/mediawiki4s/apidocs/TypedBindings.scala`
- Test: `apidocs/src/test/scala/ua/org/wikimedia/mediawiki4s/apidocs/TypedBindingsSpec.scala`

**Interfaces:**
- Produces (all `private[apidocs]`):
  - `enum Shape { case Prop, List, ListGenerator, Call, Write }`: `Prop` is `.prop(B(…))`; `List` is `wiki.pager(B(…)).all`; `ListGenerator` is `List` and `.generator(B(…))`; `Call` and `Write` are `wiki.call(B(…))`.
  - `enum EntryForm { case Empty, Fields, Params, FieldsParams, Named(method: String) }`: the forms the binding has, `B()`, `B(fields)`, `B(params)`, `B(fields, params)`, or `B.{method}(params)` (`Upload.publish`, `Links.generator`).
  - `final case class Selection(member: String, values: Set[String])`, built by `Selection.of(member: String, fields: Fields[?, ?])` from `fields.values`.
  - `final case class Addition(wire: String, value: String, whenSelected: Option[String])`: the unprefixed name, its value, and the prop value that must be selected for it to be sent.
  - `final case class Condition(wire: String, required: Set[String])`: the request must set the unprefixed `wire` holding every value of `required`, or not set it at all when `required` is empty and the entry names the parameter in `absentOnly`; the builder may shape this type differently as long as `SiteInfo`'s rule ("`siprop` absent, or holding `general` and `namespaces`") and `Upload.publish`'s ("`filekey` set, no `url`, no `file`") are expressible.
  - `final case class TypedBinding(path: String, binding: String, shape: Shape, forms: Set[EntryForm], generatorForm: Option[EntryForm], selections: Vector[Selection], default: Option[String], additions: Vector[Addition], refused: Set[String], reads: Vector[Condition])`
  - `object TypedBindings { val all: Vector[TypedBinding]; def byPath(path: String): Option[TypedBinding] }`, one entry per typed `core` binding (36 files today, `Response tier: fixed` or `selected`), the import of the binding being `ua.org.wikimedia.mediawiki4s.modules.{binding}`.

- [ ] **Step 1: Write the failing tests** in `TypedBindingsSpec` (FlatSpec):
  - `"TypedBindings" should "have an entry for every typed core binding"`: the binding files of `core/src/main/scala/ua/org/wikimedia/mediawiki4s/modules/` with tier `fixed` or `selected` (find them as `BindingStyleSpec` does, through `BindingStyle` from core's tests) equal `TypedBindings.all.map(_.binding).toSet`.
  - `it should "name only modules the core docs know"`: every `path` is `ApiDocs().module(path).map(_.set) == Some("core")`.
  - `it should "list every public selection of a selection binding"`: for each entry, the binding object's public members of type `Fields` (by reflection, as `BindingStyle` reads members) minus `NotSelections` (a map in the spec, binding to member to reason: `recordFields` is a composite of other selections; `default` is named by `default`) equal `selections.map(_.member)`.
  - `it should "compute each selection's values from the binding"`: `TypedBindings.byPath("query+revisions").get.selections.find(_.member == "content").get.values == Revisions.content.values`.
  - `it should "keep refused parameters the binding refuses"`: `byPath("query+revisions").get.refused` contains `limit`, `dir`, `start`; `byPath("query+backlinks").get.refused` contains `redirect`.

- [ ] **Step 2: Run** `sbt "apidocs/testOnly *TypedBindingsSpec"`. Expected: compile failure, `TypedBindings` not found.

- [ ] **Step 3: Implement** the types above and `TypedBindings.all` in `TypedBindings.scala`. Selections are written as `Selection.of("ids", Revisions.ids)`. `refused` comes from the binding's own constant where it is public (`Revisions.EnumerationOnly`) and is listed otherwise, with a one-line comment naming the CLAUDE.md "Refused inside `F`" rule it follows. `additions` and `reads` follow each binding's source (`UserInfo` adds `uiprop=groups|rights|ratelimits`; `SiteInfo` its fixed `siprop`; `Revisions`, `AllRevisions`, `AllDeletedRevisions` add `slots=main` when `content` is selected). Scaladoc on `TypedBindings` says why it is hand-kept (design, approach 1) and that `TypedBindingsSpec` checks it.

- [ ] **Step 4: Run** `sbt "apidocs/testOnly *TypedBindingsSpec"`. Expected: PASS.

- [ ] **Step 5: Commit** `apidocs: the table of the typed core bindings`.

### Task 2: Typed reads

**Files:**
- Modify: `apidocs/src/main/scala/ua/org/wikimedia/mediawiki4s/apidocs/Snippet.scala` (`SnippetOptions.typed`, `Snippet.typed`, `Snippet.NotTyped`; expose what `TypedSnippet` reuses as `private[apidocs]`)
- Create: `apidocs/src/main/scala/ua/org/wikimedia/mediawiki4s/apidocs/TypedSnippet.scala`
- Test: `apidocs/src/test/scala/ua/org/wikimedia/mediawiki4s/apidocs/TypedSnippetSpec.scala`

**Interfaces:**
- Consumes: `TypedBindings`, `Selection`, `Shape`, `EntryForm` (Task 1); `Layout`, `Owner` (existing).
- Produces:
  - `final case class SnippetOptions(comments: Boolean, redactSecrets: Boolean, typed: Boolean)`, with `SnippetOptions.apply(comments: Boolean, redactSecrets: Boolean)` and `apply(comments: Boolean)` giving `typed = false`.
  - `Snippet.typed(request: ApiRequest, docs: ApiDocs, options: SnippetOptions): Either[Snippet.NotTyped, String]` (public), and `Snippet.render` writing the typed form when `options.typed` and `typed` gives `Right`.
  - `enum Snippet.NotTyped` (public, each case with a one-line `summary: String`): `UnknownAction(action)`, `NoBinding(path)`, `Mixed` (a list, a meta or a prop module beside a kind the shape does not join, or two lists), `QueryParameter(wire)`, `PageSetWithGenerator`, `NoSelection(path, values: Set[String])`, `NoDefault(path)`, `Refused(path, wire)`, `Changed(path, wire)`, `Unreadable(path)`, `NotBuildable(path)`, `Templated(wire)`, `Secret(wire)`.
  - `object Typed { val LibraryParams: Set[String] }`, `private[apidocs]`, the Global Constraints' list.
  - A typed snippet: the `// import` lines (each binding used, then what the params classes need beyond `Snippet.Prelude`), then one expression over a `wiki: Wiki[Identity]` in scope.

- [ ] **Step 1: Write the failing tests** in `TypedSnippetSpec`, each building its request with `Query.request(query, ApiDocs()).get` and calling `Snippet.typed(request, docs, SnippetOptions(comments = false, redactSecrets = true, typed = true))`:
  - a list: `action=query&list=categorymembers&cmtitle=Category:Physics` gives `Right` whose last line is `wiki.pager(CategoryMembers(CategoryMembersParams().title("Category:Physics"))).all` and whose header holds `// import ua.org.wikimedia.mediawiki4s.modules.CategoryMembers`;
  - a page set with a selection: `action=query&prop=revisions&titles=API|Main%20Page&rvslots=*&rvprop=timestamp|user|comment|content` gives `wiki.query.titles(Seq("API", "Main Page")).prop(Revisions(Revisions.timestamp ++ Revisions.user ++ Revisions.comment ++ Revisions.content, RevisionsParams().slotsAll())).pages.all`;
  - a generator with a prop: `action=query&generator=categorymembers&gcmtitle=Category:Physics&prop=info` gives `wiki.query.generator(CategoryMembers(CategoryMembersParams().title("Category:Physics"))).prop(Info()).pages.all`;
  - `.redirects()`: `action=query&prop=langlinks&titles=Main%20Page&redirects=` ends `.prop(LangLinks()).redirects().pages.all`;
  - refused: `action=query&prop=revisions&titles=Main%20Page&rvlimit=5&rvprop=timestamp|user|comment` gives `Left(NotTyped.Refused("query+revisions", "rvlimit"))`;
  - Review Focus 1: `…&prop=revisions&titles=X&rvprop=ids|nosuchprop` gives `Left(NotTyped.NoSelection("query+revisions", Set("ids", "nosuchprop")))`;
  - Review Focus 2: `action=query&generator=links&titles=Main%20Page&prop=info` gives `Left(NotTyped.PageSetWithGenerator)`;
  - Review Focus 4: `action=query&list=allpages&redirects=` gives `Left(NotTyped.QueryParameter("redirects"))`;
  - mixed: `action=query&prop=revisions&meta=siteinfo&titles=Main%20Page&rvprop=user|comment` gives `Left(NotTyped.Mixed)`;
  - unreadable: `action=query&meta=siteinfo&siprop=interwikimap` gives `Left(NotTyped.Unreadable("query+siteinfo"))`;
  - a pack module (`action=wbgetentities&ids=Q42`) gives `Left(NotTyped.NoBinding("wbgetentities"))`, and an unknown action `Left(NotTyped.UnknownAction(…))`;
  - `Snippet.render(request, docs, options)` with `typed = false` is byte-for-byte what it is today for every test above (compare with `SnippetOptions(comments = false)`);
  - with `typed = true` and a `Left`, `render` gives the raw form.
  If a fact these expectations rest on is wrong (a binding's default selection, whether a form exists), the test follows the binding's real behaviour and the report says which.

- [ ] **Step 2: Run** `sbt "apidocs/testOnly *TypedSnippetSpec"`. Expected: compile failure, `Snippet.typed` not found.

- [ ] **Step 3: Implement** in `TypedSnippet.scala` (`private[apidocs] object TypedSnippet`, `def apply(action, pairs, docs, options): Either[Snippet.NotTyped, String]`), with `Snippet.typed` and `render` delegating to it. The rules:
  - Drop `Typed.LibraryParams` first. Then the query shapes: a page set (`titles`, `pageids`, `revids` → `titles(Seq(…))`, `pageIds(Seq(…L))`, `revIds(Seq(…L))`) or a generator whose entry is `ListGenerator`, or one with a `generatorForm`, plus `Prop` entries in the order `prop=` names them, plus `.redirects()` → `….pages.all`; one `list=` module of a `List` or `ListGenerator` entry alone → `wiki.pager(…).all`; one `meta=` module of a `Call` entry alone → `wiki.call(…)`. Any other `query` parameter is `QueryParameter`.
  - A selection: the prop parameter's values in request order; for each value, the first selection in table order whose values contain it and are a subset of the requested ones; the selections whose `values` are empty are always included; the union must equal the requested set, else `NoSelection`. Without the prop parameter: the `default` selection when its values equal the parameter's recorded default (`ParamDoc`'s default), else `NoDefault`.
  - The params: the module's pairs without its prop parameter, written by `Snippet`'s own segment code (exposed as `private[apidocs]`, never copied); a `Segment.Raw` result is `NotBuildable`; a pair in `refused` is `Refused`; a templated parameter is `Templated`; a pair that sets an `Addition`'s parameter to another value is `Changed`.
  - The entry form: the shortest of the entry's `forms` that carries what is needed (`Empty` when no params and the default selection, `Fields` when no params, `Params` for a fixed binding, else `FieldsParams`).
  - Conditions (`reads`) not met: `Unreadable`.
  - With `comments`, each `.prop(…)`, `.generator(…)` and the call on a line of its own followed by the module's first help sentence, as the raw form writes them (reuse `comment`).

- [ ] **Step 4: Run** `sbt "apidocs/testOnly *TypedSnippetSpec *SnippetSpec"`. Expected: PASS, `SnippetSpec` unchanged.

- [ ] **Step 5: Commit** `apidocs: typed snippets of reads`.

### Task 3: Typed calls and writes

**Files:**
- Modify: `apidocs/src/main/scala/ua/org/wikimedia/mediawiki4s/apidocs/TypedSnippet.scala`
- Test: `apidocs/src/test/scala/ua/org/wikimedia/mediawiki4s/apidocs/TypedSnippetSpec.scala`

**Interfaces:**
- Consumes: Task 2's `TypedSnippet`, `NotTyped`.
- Produces: the `Call` and `Write` shapes for an action of an entry (`parse`, `compare`, `expandtemplates`, `paraminfo` and the nine typed writes): `wiki.call(B(…))`; a parameter whose `ParamDoc.role` is `ParamRole.Session` (the `token`) is left out.

- [ ] **Step 1: Write the failing tests:**
  - `action=edit&title=Test&summary=test%20summary&text=article%20content&baserevid=1234567&token=123ABC` gives `wiki.call(Edit(EditParams().title("Test").summary("test summary").text("article content").baserevid(1234567L)))` (the setters in the request's order);
  - `action=purge&titles=Main%20Page|API` gives `wiki.call(Purge(PurgeParams().titles("Main Page", "API")))` (the `@varargs` setter, as the raw form writes it); `action=purge&generator=allpages&gapnamespace=0&gaplimit=10` gives `Left(NotTyped.Mixed)`;
  - `action=upload&filename=Wiki.png&filekey=filekey&ignorewarnings=1&token=123ABC` gives a call of `Upload.publish(…)`; `action=upload&filename=Wiki.png&url=http%3A//upload.example.org/Wiki.png&token=123ABC` gives `Left(NotTyped.Unreadable("upload"))`;
  - `action=query&meta=userinfo` gives `wiki.call(UserInfo())`; `action=query&meta=userinfo&uiprop=blockinfo|groups|rights|hasmsg` gives `Left(NotTyped.Changed("query+userinfo", "uiprop"))`;
  - Review Focus 3: for `action=edit&title=Test&text=x&token=s3cr3t` and `action=login&lgname=ExampleUser&lgpassword=s3cr3t&lgtoken=s3cr3t`, under `redactSecrets` true and false, with and without comments, `render` with `typed = true` never contains `s3cr3t`; the login is `Left(NotTyped.NoBinding("login"))` and its raw form redacts as today when `redactSecrets` is true, and with `redactSecrets = false` the edit is still typed (its token is the session's) while a secret of another name makes the request `Left(NotTyped.Secret(…))`.

- [ ] **Step 2: Run** `sbt "apidocs/testOnly *TypedSnippetSpec"`. Expected: the new cases FAIL.

- [ ] **Step 3: Implement** the call shapes in `TypedSnippet`, with the same params writing, conditions and secret rule as Task 2.

- [ ] **Step 4: Run** `sbt "apidocs/testOnly *TypedSnippetSpec *SnippetSpec *ExamplesSpec"`. Expected: PASS.

- [ ] **Step 5: Commit** `apidocs: typed snippets of calls and writes`.

### Task 4: The examples as typed code, run and compared

**Files:**
- Modify: `apidocs/gen/src/main/scala/ua/org/wikimedia/mediawiki4s/apidocs/gen/WriteExamples.scala`
- Create (generated): `apidocs/src/test/scala/ua/org/wikimedia/mediawiki4s/apidocs/generated/CoreTypedExamples.scala`
- Create: `apidocs/src/test/scala/ua/org/wikimedia/mediawiki4s/apidocs/TypedExamplesSpec.scala`
- Modify: `apidocs/gen/src/test/scala/ua/org/wikimedia/mediawiki4s/apidocs/gen/WriteExamplesSpec.scala`
  (`.gitattributes` already marks `apidocs/src/test/scala/…/apidocs/generated/**`)

**Interfaces:**
- Consumes: `Snippet.typed` (Tasks 2–3), `TypedBindings` (Task 1).
- Produces: `object CoreTypedExamples { val all: Vector[(String, Int, String, Wiki[Identity] => Any)] }` (path, index, query, the snippet as a function of `wiki`), only the examples of the `core` set that `Snippet.typed` writes, with options `comments = false, redactSecrets = false, typed = true`; `WriteExamples.typedSource(docs: ApiDocs): String`; `removeStale` keeps the file.

- [ ] **Step 1: Write the failing generator test** in the generator's spec: `WriteExamples.typedSource(ApiDocs())` contains `"query+categorymembers"`, `wiki.pager(CategoryMembers(` and no example whose `Snippet.typed` is `Left`; a second `main` run writes nothing (as the existing test checks for `{Set}Examples`).

- [ ] **Step 2: Run** `sbt "apidocsGen/testOnly *"`. Expected: FAIL, `typedSource` not found.

- [ ] **Step 3: Implement** `typedSource` and write `CoreTypedExamples.scala` from `main` (same header, package, import grouping and `sameCode` rewrite rule as `source`; the snippet's code inside `wiki => …`; `@nowarn("cat=deprecation")` when non-empty).

- [ ] **Step 4: Run** `sbt generateModules`, then `git status`: the only new or changed generated file is `CoreTypedExamples.scala`; run `sbt generateModules` again: nothing written. Commit the generator change, then the generated file in a commit of its own: `apidocsGen: write the typed examples` and `apidocs: generated typed examples`.

- [ ] **Step 5: Write `TypedExamplesSpec`:**
  - A recording backend (sttp's synchronous stub backend; the request's parameters read from its query string or its form body, as `ScriptedBackend` reads them) that records every request and answers with a minimal body by shape: a query of a page set or generator `{"batchcomplete":true,"query":{"pages":[]}}`; a list `{"batchcomplete":true,"query":{"{list}":[]}}`; a call a body from `MinimalAnswers`, a map in the spec keyed by path (`query+siteinfo` with `general` and `namespaces`, `query+userinfo`, `parse`, `compare`, `expandtemplates`, `paraminfo`).
  - Writes run on a `WikiConfig` with `dryRun = true` and an `onDryRun` that records the request (no credentials needed for a dry run).
  - For each entry of `CoreTypedExamples.all`: the function runs without throwing (it decodes the minimal answer), and the first request's parameters, without `Typed.LibraryParams`, equal the example's (`Query.request`) without them, but for the allowed differences of the Global Constraints, each checked against the entry's `additions` and the generic rules; a failure names the example (`path#index`) and the parameter.
  - `RawOnly`: a map from `path#index` to the `NotTyped` reason, for every example of a module that has an entry in `TypedBindings` and is not in `CoreTypedExamples` (from the example list in docs, as the design describes); it equals what `Snippet.typed` gives, so a stale or missing entry fails, and an addition no example uses fails as stale.

- [ ] **Step 6: Run** `sbt "apidocs/testOnly *TypedExamplesSpec *ExamplesSpec *ExplainSpec"`. Expected: PASS. Fill `RawOnly` from the spec's failure output only after reading each reason; a reason that looks wrong is a bug of Tasks 2–3, fixed there, not tabled.

- [ ] **Step 7: Commit** `apidocs: run the typed examples against a scripted wiki`.

### Task 5: mwx and the documents

**Files:**
- Modify: `cli/src/main/scala/ua/org/wikimedia/mediawiki4s/cli/mwx/Options.scala`, `CommandLine.scala`, `Help.scala`, `Run.scala`
- Modify: their specs under `cli/src/test/scala/ua/org/wikimedia/mediawiki4s/cli/mwx/` (`CommandLineSpec`, `RunSpec`, `HelpSpec`)
- Modify: `README.md` (the `mwx` section), `CLAUDE.md` (`apidocs`, `apidocsGen`, `cli` paragraphs; the known gap that packs stay raw), `docs/superpowers/specs/2026-12-18-typed-snippets-design.md` only if a ruling changed it

**Interfaces:**
- Consumes: `SnippetOptions(comments, redactSecrets, typed)`, `Snippet.render`.
- Produces: the tool option `--print-code[=raw]`: `--print-code` writes the typed form when there is one, `--print-code=raw` always the raw form; `Help.CodeOptions` becomes the typed options and a `Help.RawCodeOptions` the raw ones; `examples --print-code` likewise.

- [ ] **Step 1: Write the failing tests:**
  - `CommandLineSpec`: `--print-code` and `--print-code=raw` parse, `--print-code=other` is a usage error naming the allowed value;
  - `RunSpec`: `mwx --print-code query list=categorymembers cmtitle=Category:Physics` prints a text holding `wiki.pager(CategoryMembers(`; with `--print-code=raw` it holds `QueryParams.meta.request(`;
  - Review Focus 5: `mwx --print-code wbgetentities ids=Q42` prints the raw form and exits 0, as today;
  - `HelpSpec`: `mwx examples query+categorymembers --print-code` shows the typed form.

- [ ] **Step 2: Run** `sbt "cli/testOnly *CommandLineSpec *RunSpec *HelpSpec"`. Expected: the new cases FAIL.

- [ ] **Step 3: Implement** the option with decline's flag-with-optional-value, its help line (`print the request as Scala code, typed where a binding can (=raw: over the params classes); send nothing`) and its use in `Run` and `Help`.

- [ ] **Step 4: Update** the README's `mwx` section (one example line of the typed output and the `=raw` form) and run `sbt "examples/testOnly *MwxReadmeSpec *DocSnippetsSpec"`. Expected: PASS. Update CLAUDE.md as listed.

- [ ] **Step 5: Run the whole check:** `sbt -J-Xmx6G test`, `sbt scalafmtCheckAll scalafmtSbtCheck`, `sbt "scalafixAll --check"`, `sbt compatCheck`, `python3 scripts/check-private-strings.py --staged` on the staged change. Expected: all pass.

- [ ] **Step 6: Commit** `mwx: --print-code prints typed snippets` and `docs: typed snippets`.
