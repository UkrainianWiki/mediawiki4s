# API Help Text Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Record `paraminfo`'s help text (descriptions, per-value text, notes, examples, licence)
beside the snapshots, carry it into the scaladoc of the generated classes, and publish
`mediawiki4s-apidocs` with the text, the code names, a snippet emitter, MediaWiki's examples as
code and an explainer of request errors.

**Architecture:** The crawler records help in the same run as the modules
(`snapshots/{set}/help/{path}.json`). `codegen` converts the recorded wikitext once into a small
text model, renders it into scaladoc and writes it, with the code names and parameter facts, as a
JSON resource per set into the new project `apidocs`. The runtime reads that resource lazily and
never sees wikitext. A separate unpublished project, `apidocsGen`, runs the emitter over every
example and writes the snippets as test sources, which compile and are checked against the
examples' queries.

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, ujson/upickle 4.4.1, sttp client4 4.0.22 (crawler),
scalatest 3.2.20, the MediaWiki container (`scripts/mediawiki-container.sh`).

**Spec:** [docs/superpowers/specs/2026-12-17-api-help-text-design.md](../specs/2026-12-17-api-help-text-design.md)

## Global Constraints

- Licence: **GPL-3.0-or-later** for the repository and every artifact; Task 1 lands before any
  recorded text.
- Every text English: help passes send `uselang=en`.
- Modules and help are always recorded together in one run of `snapshotParamInfo`; there is no
  help-only mode. The module pass keeps `helpformat=none`.
- `codegen` depends on no project of the build. `mediawiki4s-apidocs` depends on `core` only;
  `core`, `ParamMeta` and `ModuleMeta` gain no help text.
- No wikitext at run time: the runtime reads only the text model (Task 6's JSON contract).
- The error explainer never reads the text of a server's error message.
- No person's account name and no value people define on a wiki in a recorded file; a recorded file
  is never edited by hand (filters at recording, Task 5).
- The generated-code rule (CLAUDE.md, "Pull requests"): the inputs and regenerated files (Part B)
  land before the hand-written code that uses them (Part D).
- Wikimedia sets (`wikibase`, `wikimedia`) are recorded by hand, only when the owner asks, one
  wiki at a time, at least 60 s apart, never by a workflow (Task 10). The crawl's User-Agent names
  the project page as its contact (`codegen.Main.ProjectAgent`); a person's contact never goes in a
  file. `core` is recorded from the container, anonymously; never `eval` the container's `env` for
  a crawl.
- `CrawlLimits.Default` (100 requests, 5,000 modules, 32 MiB a body) bounds the whole run, help
  passes included.
- Regeneration on Temurin 21; CI's `generated` job must show no difference.
- Code style of CONTRIBUTING.md: for-comprehensions, no tuple accessors, named constants, imports
  instead of fully qualified names, no default arguments in public API, overloads instead. Every
  new project (`apidocs`, `apidocsGen`) takes `styleChecks` (fatal warnings, SemanticDB, the
  scalafix configs); `sbt "scalafixAll --check"` passes on main and test code, generated files
  included, so generated scaladoc and snippets obey the same rules (a snippet imports what it
  names).
- Privacy rules of CLAUDE.md: test data uses `ExampleUser`, `ExampleBot`, `example.org`; no local
  path, name or address in any file, commit or pull request; never print a credential.
- Every commit ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`; every pull
  request description ends with `🤖 Generated with [Claude Code](https://claude.com/claude-code)`.
- No merge without the owner's explicit approval of that pull request; squash merges only.

## Review Focus

1. **A message whose wikitext holds a blank line** (a multi-paragraph description), so the joined
   `wikitext` string cannot be split by position: the parameter keeps its whole text as its
   description, its values get no text of their own, and the manifest lists it under
   `unpairedHelp`; nothing is ever paired with the wrong value. Test in Task 4.
2. **Text that could break generated code**: `*/`, `/*`, `@param`, `$name`, a backtick, a
   backslash, an unknown or unbalanced tag, an entity such as `&lt;/code&gt;`: the generated file
   compiles and the scaladoc is inert. Test in Task 7.
3. **An example query the typed setters cannot express exactly**: percent-encoding, `+` for a
   space, a multi value with `|`, a multi value that itself holds `|` (the `\x1f` form), a flag
   given as `=` or `=1`, a value outside a closed enumeration, a templated parameter, a parameter
   the snapshot lacks: the snippet falls back to `param(wireName, …)` and gives back the same
   parameters. Tests in Tasks 12 and 13.
4. **A set recorded without help** (a pack before the owner's recording, or the golden sample's
   older form): generation still succeeds, scaladoc keeps today's lines, the resource has the code
   names and facts without text, lookup answers `None` for text, and the explainer still checks.
   Tests in Tasks 4, 8 and 14.
5. **Private data in help**: a `user`-type parameter in an example given a real-looking account,
   per-value text of an `enumsAsString` parameter, and a module whose licence is incompatible:
   dropped at recording and listed in the manifest. Test in Task 5.

---

## Part A: relicensing (branch `gpl-relicense`, pull request 1)

### Task 1: Relicense the project under GPL-3.0-or-later

**Files:**
- Modify: `LICENSE` (replace with the text of the GNU GPL version 3, from
  `https://www.gnu.org/licenses/gpl-3.0.txt`)
- Modify: `build.sbt:8` (`licenses`)
- Modify: `README.md`, `CLAUDE.md`, `docs/releasing.md`, `docs/mediawiki-client-code-entry.md`
  (every mention of Apache-2.0 as this project's licence)
- Leave unchanged: `docs/superpowers/plans/*`, `docs/superpowers/specs/*` except this plan's spec,
  `docs/research/*` (records), and any mention of a dependency's own Apache licence.

**Interfaces:** none.

- [ ] **Step 1: Branch from `main`**: `git switch -c gpl-relicense origin/main`.
- [ ] **Step 2: Find every mention**

Run: `grep -rniE 'apache|License\.Apache2' --include=*.md --include=*.sbt --include=*.scala --include=*.yml . | grep -v -e '^./target' -e '^./.worktrees' -e 'docs/superpowers/' -e 'docs/research/'`
Expected: the lines in the files listed above (and any other this project's licence appears in).

- [ ] **Step 3: Change them**: `licenses := List(License.GPL3_or_later)` in `build.sbt`. If sbt's
  `License` has no such member, use
  `"GPL-3.0-or-later" -> url("https://www.gnu.org/licenses/gpl-3.0.html")`. In the documents, name
  the licence as "GPL-3.0-or-later" and add, in README's licence section, one sentence: a program
  that includes the library and is distributed must be under a GPL-compatible licence; a program
  that is only run is not affected.
- [ ] **Step 4: Verify**

Run: `sbt "show core/licenses" scalafmtSbtCheck test`
Expected: the licence printed as GPL-3.0-or-later; all tests pass.

Run: `sbt core/makePom && grep -A3 '<license>' core/target/scala-3.9.0/*.pom`
Expected: `GPL-3.0-or-later` with the gnu.org URL.

- [ ] **Step 5: Commit, push, open the pull request**

```bash
git add LICENSE build.sbt README.md CLAUDE.md docs/releasing.md docs/mediawiki-client-code-entry.md
git commit -m "Relicense under GPL-3.0-or-later"
git push -u origin gpl-relicense
gh pr create --title "Relicense under GPL-3.0-or-later" --body "…"
```

Report when checks are green; wait for the owner's approval before anything merges.

---

## Part B: recording and generation (branch `api-help-text`, pull request 2)

Branch from `main` after Task 1 has landed: `git switch -c api-help-text origin/main`.

### Task 2: Spike: how a value's text is paired with its value

Throwaway except for its fixtures and the finding written into this plan.

**Files:**
- Create: `codegen/src/test/resources/help/raw.json`, `codegen/src/test/resources/help/wikitext.json`
  (the two `paraminfo` replies for `modules=query+categorymembers|query+revisions|edit`)
- Modify: this plan: the section "Spike finding" below

- [ ] **Step 1: Start the container** (Rancher Desktop: `rdctl start`, then poll `docker info`),
  then `scripts/mediawiki-container.sh up`. Do not run `env`.
- [ ] **Step 2: Record the two replies**

```bash
base='http://localhost:8080/api.php?action=paraminfo&format=json&formatversion=2&uselang=en&modules=query%2Bcategorymembers%7Cquery%2Brevisions%7Cedit'
curl -s "$base&helpformat=raw" | python3 -m json.tool --sort-keys > codegen/src/test/resources/help/raw.json
curl -s "$base&helpformat=wikitext" | python3 -m json.tool --sort-keys > codegen/src/test/resources/help/wikitext.json
```

- [ ] **Step 3: Check the pairing.** For every parameter of the three modules, compare the length
  of the `raw` `description` list with the number of parts of the `wikitext` `description` split on
  `"\n\n"`. Record: how many parameters match exactly; whether every message with `forvalue` names
  a value of the parameter's `type`; whether `info` and `examples` pair one to one; the exact
  wikitext shape of a value's message (expected `;<kbd>value</kbd>:text`).
- [ ] **Step 4: Decide and write "Spike finding"** below: either **position pairing** (the default
  this plan is written for: two passes, `raw` and `wikitext`, paired by position when the part
  count equals the message count, else the whole text kept for the parameter and the parameter
  listed under `unpairedHelp`), or, if most parameters fail to pair, the alternative the finding
  names, with the changes it makes to Tasks 3 and 4.
- [ ] **Step 5: Stop the container** (`scripts/mediawiki-container.sh down`, `rdctl shutdown`),
  run `python3 scripts/check-private-strings.py --all`, and commit the fixtures and the finding.

```bash
git add codegen/src/test/resources/help docs/superpowers/plans/2026-12-17-api-help-text.md
git commit -m "Help text: paraminfo replies of three modules, and how values pair with their text"
```

#### Spike finding

Recorded from MediaWiki 1.43.13 (container, anonymous, `uselang=en`), `modules=query+categorymembers|query+revisions|edit`:
68 parameters (categorymembers 17, revisions 20, edit 31), 24 messages with `forvalue` in 3 parameters.

- **Position pairing (raw message count == wikitext parts split on `"\n\n"`) holds for 63 of 68**
  (categorymembers 16/17, revisions 18/20, edit 29/31) and fails for 5:
  - the 3 parameters with value messages (`categorymembers` `prop`: 7 messages, 2 parts;
    `revisions` `prop`: 17, 2; `revisions` `dir`: 3, 2): wikitext joins a parameter's value messages
    into **one block**, each on its own line (`"\n"`, not `"\n\n"`), after the plain messages;
  - 2 plain messages that hold paragraph breaks themselves (`edit` `summary`: 1 message, 3 parts;
    `appendtext`: 1, 2).
  So position pairing is unsafe: it gives wrong counts exactly where value text lives, and it cannot
  tell a message with several paragraphs from several messages.
- Every `forvalue` (24/24) names a value of the parameter's `type` (an array of strings in all 3
  parameters), but the raw order is the message order, not the `type` order (`prop`: `ids`, `title`,
  `sortkey`, ... against `type` `ids`, `sortkey`, ...): pair by name, never by index.
- Exact wikitext shape of a value's message (24/24; its names equal the `forvalue`s, in raw order):
  `;<span dir="ltr" lang="en">ids</span>:Adds the page ID.`
  (not `<kbd>`; the span carries the language and direction of `uselang`; the name is the wire value;
  the text after the first `</span>:` runs to the end of the line.)
  The block follows the plain text by `"\n\n"`: `Which pieces of information to include:\n\n;<span ...>ids</span>:...\n;<span ...>title</span>:...`.
  Plain messages of a value parameter: parts == plain messages + 1 (the block) in 3/3.
- Parameters without value messages: 63 of 65 split into as many parts as messages (the 2 above do not).
- Module `description`: 2 raw messages (`-summary`, `-extended-description`) and 2 parts in 3/3.
  Examples: 11 raw (`description` a message, `query`) against 11 wikitext (`description` a string), one to
  one by position, in all 3 modules (2, 6, 3). Parameter `info` (only `revisions`, 8 parameters): a list of
  `{name, text}` in both formats, `text` a one-message list in raw and a string in wikitext, same length and
  names. The modules have no module-level `info` key.
- Both replies carry the same parameters in the same order (matched by `name`).

**Decision: pair by value name, not by position.** Two passes (`raw`, `wikitext`) still; the pairing rule
changes:
1. A parameter without `forvalue` messages: if raw messages == wikitext parts, pair by position; else keep
   the whole wikitext text for the parameter as one text and list the parameter under `unpairedHelp`
   (2 of 65 here).
2. A parameter with `forvalue` messages: the wikitext block is the lines that match
   `^;<span dir="ltr" lang="en">(.+?)</span>:(.*)$`; pair each with its raw `forvalue` by name. If the
   names differ from the raw `forvalue`s (as a set) or a line does not match, keep the whole text and list
   the parameter under `unpairedHelp`. The plain part is the text before the block (parts of the plain
   messages, or whole).
3. Module description, `info` texts and examples pair by position (counts equal in every case here; on a
   count mismatch keep the whole text and list it as unpaired).
Changes to the plan: Task 3 (crawler) parses the value lines by the pattern above instead of splitting on
`"\n\n"` only; Task 4 (help files) emits the plain text and each value's text keyed by value, and
`unpairedHelp` is for a mismatch of rule 1, 2 or 3.

### Task 3: Crawler: help passes in the same run

**Files:**
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/Crawler.scala`
- Test: `codegen/src/test/scala/ua/org/wikimedia/mediawiki4s/codegen/CrawlerSpec.scala`

**Interfaces:**
- Produces:
  - `final case class HelpReply(raw: ujson.Value, wikitext: ujson.Value)`: the two module objects
    of one path.
  - `Crawl(mediawiki: String, modules: Vector[ujson.Value], help: Map[String, HelpReply])`.
  - `Crawler.crawl(endpoint, userAgent, backend, limits)`: unchanged signature; after the module
    pass it asks, for every held path in sorted batches of `BatchSize`, `paraminfo` with
    `helpformat=raw&uselang=en` and then `helpformat=wikitext&uselang=en`. The module pass
    requests are unchanged (`helpformat=none`, no `uselang`). An overload
    `Crawler.crawl(endpoint, userAgent, backend, limits, helpFor: ujson.Value => Boolean)` asks
    help only for the held modules `helpFor` keeps; the command passes
    `Snapshot.keeps(config.moduleSources)`, the predicate `Snapshot.write` keeps modules by, so a
    module outside the set's sources costs no help request and cannot stop the crawl.

- [ ] **Step 1: Write the failing tests** in `CrawlerSpec`:

```scala
"crawl" should "ask raw and wikitext help, in English, for every module it holds" in {
  // FakeWiki answering the module pass as today and each help pass with the asked paths
  val crawl = Crawler.crawl(Endpoint, Agent, wiki.backend)
  crawl.help.keySet shouldBe crawl.modules.map(_("path").str).toSet
  val help = wiki.recorded.filter(_.get("helpformat").exists(_ != "none"))
  help.map(_("helpformat")).distinct shouldBe Vector("raw", "wikitext")
  help.foreach(_("uselang") shouldBe "en")
  wiki.recorded.filter(_.get("helpformat").contains("none")).foreach(_.contains("uselang") shouldBe false)
}

it should "fail, writing nothing, when a help pass leaves out a module" in {
  // the wikitext pass omits one asked path
  the[CrawlError] thrownBy Crawler.crawl(Endpoint, Agent, wiki.backend) should have message
    "help (wikitext) did not return \"query+samples\""
}

it should "count the help passes against maxRequests" in {
  // three modules, BatchSize 50: module pass 1 request + 2 help requests + siteinfo
  the[CrawlError] thrownBy
    Crawler.crawl(Endpoint, Agent, wiki.backend, CrawlLimits(2, 5000, 1 << 20)) should
    have message ("the crawl needs more than 2 paraminfo requests (cap maxRequests = 2); " +
      "the wiki keeps naming modules")
}
```

- [ ] **Step 2: Run them and see them fail**

Run: `sbt "codegen/testOnly *CrawlerSpec"`
Expected: FAIL (`help` is not a member of `Crawl`).

- [ ] **Step 3: Implement** in `Crawler.scala`: one request counter shared by the module pass and
  the help passes. Help replies are keyed by `path`; a path asked and not returned fails with
  `CrawlError(s"help ($format) did not return ${Shown.list(missing)}")`. If Task 2's finding chose
  another method, follow the finding here.
- [ ] **Step 4: Run the codegen tests**

Run: `sbt "codegen/test"`
Expected: PASS.

- [ ] **Step 5: Commit**: `git commit -am "Crawler: help in raw and wikitext, in English, in the same run as the modules"`.

### Task 4: Help files: write, read and agree with the module files

**Files:**
- Create: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/Help.scala`
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/Snapshot.scala`,
  `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/Main.scala` (pass `crawl.help` to
  `Snapshot.write`; print the help counts)
- Test: `codegen/src/test/scala/ua/org/wikimedia/mediawiki4s/codegen/HelpSpec.scala`,
  `SnapshotSpec.scala`

**Interfaces:**
- Consumes: `HelpReply` (Task 3).
- Produces (in `Help.scala`):

```scala
final case class HelpMessage(key: String, params: ujson.Value)
final case class HelpEntry(text: String, messages: Vector[HelpMessage])
final case class HelpExample(query: String, description: HelpEntry)
final case class ParamHelp(
    description: Option[HelpEntry],
    info: Vector[HelpEntry],
    values: Vector[(String, HelpEntry)] // in the order of the parameter's type list
)
final case class ModuleHelp(
    path: String,
    licenseTag: Option[String],
    licenseLink: Option[String],
    helpUrls: Vector[String],
    description: Option[HelpEntry],
    examples: Vector[HelpExample],
    parameters: Vector[(String, ParamHelp)] // unprefixed name, module file order
)
object Help:
  /** One module's help from its two replies; `unpaired` gets `{path}:{param}` for each
    * parameter whose text could not be split by position. A value keeps its text only when
    * `written`, the module object as the set writes it, lists it (Task 5's `enumsAsString`).
    */
  def fromReply(reply: HelpReply, written: ujson.Value): (ModuleHelp, Vector[String])
  def toJson(help: ModuleHelp): ujson.Obj
  def fromJson(json: ujson.Value): ModuleHelp
```

- `SnapshotSet` gains `help: Map[String, ModuleHelp]`; empty when the set has no `help/`
  directory.
- `Manifest` gains `help: Boolean`, `unpairedHelp: Vector[String]`,
  `droppedExamples: Vector[String]` (Task 5 fills the last). `Snapshot.read` treats a missing key
  as `false` or empty.
- `Snapshot.write(directory, config, mediawiki, modules, help: Map[String, HelpReply], today)`:
  writes `help/{path}.json` for every written module file, removes stale help files and sets
  `help: true`. `Snapshot.write` with an empty `help` map refuses: "a recording needs help for
  every module". Old callers in tests pass the map.

On-disk layout of `snapshots/{set}/help/{path}.json` (keys sorted by `Snapshot.render`):

```json
{
  "description": {"messages": [{"key": "apihelp-query+categorymembers-summary", "params": []}], "text": "…"},
  "examples": [{"description": {"messages": […], "text": "…"}, "query": "action=query&list=categorymembers&cmtitle=Category:Physics"}],
  "helpurls": ["https://www.mediawiki.org/wiki/Special:MyLanguage/API:Categorymembers"],
  "licenselink": "…",
  "licensetag": "GPL-2.0-or-later",
  "parameters": [{"description": {…}, "info": [{…}], "name": "prop", "values": [{"text": {…}, "value": "ids"}]}],
  "path": "query+categorymembers"
}
```

- [ ] **Step 1: Write the failing tests** in `HelpSpec` from Task 2's fixtures:

```scala
"fromReply" should "pair each value of cmprop with its own text" in {
  val (help, unpaired) = fromRaw(replyOf("query+categorymembers")) // Help.fromReply(reply, reply.raw)
  val prop = help.parameters.toMap("prop")
  prop.values.map(_._1) shouldBe Vector("ids", "title", "sortkey", "sortkeyprefix", "type", "timestamp")
  prop.values.toMap("ids").messages.map(_.key) shouldBe
    Vector("apihelp-query+categorymembers-paramvalue-prop-ids")
  prop.description.get.text should not include "paramvalue"
  unpaired shouldBe empty
}

it should "keep the whole text and give no value text when the parts do not pair" in {
  // a reply whose wikitext description has one more "\n\n" than its raw message list
  val (help, unpaired) = fromRaw(replyWithBlankLineIn("query+samples", "prop"))
  help.parameters.toMap("prop").values shouldBe empty
  help.parameters.toMap("prop").description.get.text should include("\n\n")
  unpaired shouldBe Vector("query+samples:prop")
}

it should "keep examples, help URLs and the licence" in {
  val (help, _) = fromRaw(replyOf("edit"))
  help.examples should not be empty
  help.examples.foreach(_.query should startWith("action=edit"))
  help.licenseTag shouldBe Some("GPL-2.0-or-later")
}

"toJson and fromJson" should "round-trip" in {
  val (help, _) = fromRaw(replyOf("query+revisions"))
  Help.fromJson(Help.toJson(help)) shouldBe help
}
```

  And in `SnapshotSpec`:

```scala
"read" should "fail when a help file has no module file" in { … message should include("help/query+gone.json: no module file") }
it should "fail when a help file names a parameter the module file lacks" in { … include("parameter \"nosuch\" is not in modules/query+samples.json") }
it should "fail when a help file names a value the parameter lacks" in { … include("value \"nosuch\" of \"prop\"") }
it should "fail when the manifest says help and a module has no help file" in { … }
it should "read a set without help/ as a set without text" in { Snapshot.read(old).help shouldBe empty }
"write" should "write a help file per module file and remove stale ones" in { … }
```

- [ ] **Step 2: Run them and see them fail**

Run: `sbt "codegen/testOnly *HelpSpec *SnapshotSpec"`
Expected: FAIL (`Help` not found).

- [ ] **Step 3: Implement `Help.fromReply`.** Pair by position (Task 2's finding): the parameter's
  `raw` `description` list against its `wikitext` `description` split on `"\n\n"`. Messages with
  `forvalue` become `values`, the rest the description. Do the same for the module `description`,
  `info` items and `examples[i].description`. Then implement the read and write checks in
  `Snapshot.scala` and the manifest keys. One check (`checkHelp`) serves both: a help file names
  each parameter once, only the module file's parameters and only the values it records. `read`
  runs it on every help file, and `write` runs it on the help it is about to write against the
  module as written, so replies of the help passes that differ from the module pass (a deploy
  between them) are refused before anything is written.
- [ ] **Step 4: Run the codegen tests**

Run: `sbt codegen/test`
Expected: PASS. The golden sample has no `help/` yet, so `GeneratorSpec` is unchanged.

- [ ] **Step 5: Commit**: `git commit -am "Snapshot: help files beside the module files, written and read together"`.

### Task 5: Filters at recording: accounts, values people define, licence

**Files:**
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/Help.scala` (the
  `HelpFilter` object), `Snapshot.scala` (`SetConfig.excludedExamples`; apply the filter in
  `write`)
- Test: `codegen/src/test/scala/ua/org/wikimedia/mediawiki4s/codegen/HelpSpec.scala`

**Interfaces:**
- Produces:

```scala
object HelpFilter:
  val PlaceholderAccounts: Set[String] = Set("Example", "ExampleUser", "Alice", "Bob", "FooBot", "WikiSysop")
  /** RFC 5737 and RFC 3849 documentation addresses and ranges. */
  def isDocumentationAddress(value: String): Boolean
  val CompatibleLicences: Set[String] // "GPL-2.0-or-later", "GPL-3.0-or-later", "GPL-2.0+", "GPL-3.0+",
                                      // "LGPL-2.1-or-later", "MIT", "Apache-2.0", "BSD-2-Clause", "BSD-3-Clause",
                                      // "ISC", "WTFPL", "CC0-1.0", "Unlicense"
  /** The kept help, and the dropped examples as `{path}#{index}` and the dropped modules' text as
    * `{path}#licence`.
    */
  def apply(module: ujson.Obj, help: ModuleHelp, config: SetConfig): (ModuleHelp, Vector[String])
```

- `SetConfig.excludedExamples: Vector[String]` (`{path}#{index}`, optional key in `set.json`).

Rules, in order:

1. An example is dropped when any of its query's parameters is of type `user` in the module file
   (multi values split on `|`) and has a value that is neither in `PlaceholderAccounts` nor a
   documentation address. It is also dropped when its `{path}#{index}` is in `excludedExamples`.
   The index is the example's position in the reply. An entry of `excludedExamples` that names no
   example (a module the set does not keep, an index out of range, no `#{index}`) fails the
   recording, naming the entry, so an upstream reorder cannot move an exclusion silently.
2. Per-value text of a parameter in `config.enumsAsString` is dropped. Recording that parameter as a
   string already removes its values, and the read check of Task 4 must still pass.
3. A module whose `licensetag` is absent or not in `CompatibleLicences` keeps only `path`,
   `helpurls`, `licensetag` and `licenselink`.

All drops go to `droppedExamples` in the manifest. An unpaired parameter stays in `unpairedHelp`.

- [ ] **Step 1: Write the failing tests:**

```scala
"HelpFilter" should "drop an example that names an account outside the placeholders" in {
  val (kept, dropped) = HelpFilter(usersModule, helpWithExamples(
    "action=query&list=users&ususers=Example", "action=query&list=users&ususers=Example|SomeRealName"), config)
  kept.examples.map(_.query) shouldBe Vector("action=query&list=users&ususers=Example")
  dropped shouldBe Vector("query+users#1")
}
it should "keep a documentation address and an article title" in { … "ususers=192.0.2.1" … "titles=Albert_Einstein" … }
it should "drop a listed example" in { … excludedExamples = Vector("query+users#0") … }
it should "drop value text of an enumsAsString parameter" in { … }
it should "keep only the URLs of a module under an incompatible or missing licence" in {
  kept.description shouldBe None; kept.examples shouldBe empty; dropped shouldBe Vector("query+x#licence")
}
```

- [ ] **Step 2: Run them and see them fail**

Run: `sbt "codegen/testOnly *HelpSpec"`. Expected: FAIL.

- [ ] **Step 3: Implement** `HelpFilter`, the `excludedExamples` key and its use in `Snapshot.write`.
- [ ] **Step 4: Run the codegen tests**

Run: `sbt codegen/test`. Expected: PASS.

- [ ] **Step 5: Commit**: `git commit -am "Help: drop examples naming accounts, values people define and text under other licences"`.

### Task 6: The text model: wikitext to `DocText`, its JSON and its scaladoc

**Files:**
- Create: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/HelpText.scala`
- Test: `codegen/src/test/scala/ua/org/wikimedia/mediawiki4s/codegen/HelpTextSpec.scala`

**Interfaces:**
- Produces:

```scala
enum Inline:
  case Text(text: String)
  case Code(text: String)
  case ModuleLink(path: String, label: String)
  case Link(target: String, label: String) // an external URL, or a wiki page as "{site}:{page}"
  case Emphasis(parts: Vector[Inline])
enum DocBlock:
  case Paragraph(parts: Vector[Inline])
  case Item(parts: Vector[Inline]) // one item of a list
final case class DocText(blocks: Vector[DocBlock])

object HelpText:
  def parse(wikitext: String): DocText
  /** The JSON contract read by mediawiki4s-apidocs (below). */
  def toJson(text: DocText): ujson.Arr
  /** Scaladoc body text, safe for a comment: every piece through ScalaText.comment or code. */
  def scaladoc(text: DocText, classOf: String => Option[String]): String
```

**JSON contract (also Task 11's input):** a `DocText` is an array of blocks. A block is
`{"p": [inline…]}` or `{"li": [inline…]}`. An inline is `{"t": text}`, `{"c": code}`,
`{"m": path, "l": label}`, `{"u": target, "l": label}` or `{"e": [inline…]}`.

Conversion rules:

- `<var>`, `<kbd>`, `<code>`, `<samp>` and `<tt>` become `Code`.
- `[[Special:ApiHelp/{path}|label]]` and `[[Special:ApiHelp/{path}]]` become `ModuleLink`.
- `[[mw:X|label]]`, `[[X|label]]` and `[http://… label]` become `Link`.
- `''…''` and `'''…'''` become `Emphasis`.
- A line starting with `*` or `#` becomes an `Item`. A blank line ends a paragraph.
- `;term:definition` becomes `Paragraph(Code(term), Text(": "), definition…)`.
- Entities are decoded. Any other tag is dropped and its inner text kept.

In `scaladoc`:

- A `ModuleLink` becomes `[[{class}]]` when `classOf(path)` gives the class, else `` `path` ``.
- A `Link` becomes `[[{url} {label}]]` for an http(s) URL. A wiki page `mw:X` becomes
  `https://www.mediawiki.org/wiki/X`.
- An `Item` becomes `- …`.
- `Emphasis` becomes `''…''`.

- [ ] **Step 1: Write the failing tests:**

```scala
"parse" should "read code, module links, wiki links, lists and definitions" in {
  HelpText.parse("Which <var>cmprop</var>; see [[Special:ApiHelp/query+info|info]].\n* one\n* two") shouldBe
    DocText(Vector(
      DocBlock.Paragraph(Vector(Inline.Text("Which "), Inline.Code("cmprop"), Inline.Text("; see "),
        Inline.ModuleLink("query+info", "info"), Inline.Text("."))),
      DocBlock.Item(Vector(Inline.Text("one"))), DocBlock.Item(Vector(Inline.Text("two")))))
}
it should "drop unknown tags and keep their text, and decode entities" in {
  HelpText.parse("<span class=\"x\">a &lt;b&gt;</span>") shouldBe
    DocText(Vector(DocBlock.Paragraph(Vector(Inline.Text("a <b>")))))
}
"toJson" should "write the contract" in {
  ujson.write(HelpText.toJson(HelpText.parse("<var>x</var> [[Special:ApiHelp/edit|e]]"))) shouldBe
    """[{"p":[{"c":"x"},{"t":" "},{"m":"edit","l":"e"}]}]"""
}
"scaladoc" should "make every dangerous character inert" in {
  val s = HelpText.scaladoc(HelpText.parse("end */ @param $x `y` \\n /* z"), _ => None)
  s should not include "*/"; s should not include "/*"; s should not include "@param"; s should not include "$x"
}
it should "link a module of the set to its class" in {
  HelpText.scaladoc(HelpText.parse("[[Special:ApiHelp/edit|edit]]"), Map("edit" -> "EditParams").get) shouldBe "[[EditParams]]"
}
```

- [ ] **Step 2: Run them and see them fail**

Run: `sbt "codegen/testOnly *HelpTextSpec"`. Expected: FAIL.

- [ ] **Step 3: Implement** `HelpText`: a small hand-written scanner, no parser library. Apply the
  conversion to every recorded text of Task 2's fixtures in a further test, which must not throw.
- [ ] **Step 4: Run the codegen tests**

Run: `sbt codegen/test`. Expected: PASS.

- [ ] **Step 5: Commit**: `git commit -am "Help text: wikitext read once into a text model, with its JSON and scaladoc"`.

### Task 7: Scaladoc of the generated classes

**Files:**
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/ApiModel.scala`. Give
  `ApiModule` the fields `description: Option[DocText]`, `licenseTag` and `licenseLink`
  (`Option[String]`), `helpUrls: Vector[String]` and `examples: Vector[ApiExample]` (its query and
  its text, `description: Option[DocText]`), and `ApiParam` the fields
  `description: Option[DocText]`, `info: Vector[ApiInfo]` (each note by its name,
  `ApiInfo(name, text: DocText)`) and `valueText: Map[String, DocText]`; the docs resource (Task 8)
  also reads `ApiParam`'s `internalValues` and `submoduleParamPrefix`.
  `ApiModel.module(module, open, help: Option[ModuleHelp])`: the old two-argument form stays as an
  overload with `None`.
- Modify: `Renderer.scala` (class scaladoc), `ScalaParam.scala` (`describe` and the setters'
  docs), `ScalaEnum.scala` (case docs), `Generator.scala` (pass `set.help.get(path)` and a
  `classOf` from the set's own rendered classes)
- Modify: `codegen/src/test/resources/golden/snapshots/sample/`. Add `help/` for each module,
  with: a module and parameter description, an `info` note, per-value text on
  `query+samples`' enumeration, an example, a link to `sampleedit`, a list, and one text holding
  `*/ @x $y`. Set `help: true` in its manifest.
- Modify: `codegen/src/test/resources/golden/expected/*.scala.txt` (regenerated by the spec's
  rewrite step, then read)
- Test: `GeneratorSpec.scala`, `RendererSpec.scala`, and a new compile check

Layout of the scaladoc:

- **Class:** the description, a blank scaladoc line, `Parameters of `path` (prefix `x`).`, then
  `@see [[url]]` for each help URL, then `Examples:` with each query as a code span.
- **Setter:** the description, then the existing type line (`` `cmtitle`: string. ``), then each
  `info` note as its own paragraph.
- **Enum case:** the value's text, where there is one.
- **Without help:** exactly today's text.

- [ ] **Step 1: Write the failing tests:**

```scala
"generate" should "put the module's description, URLs and examples in the class scaladoc" in {
  g.main("SamplesParams.scala") should include("/** Lists samples")       // from the golden help
  g.main("SamplesParams.scala") should include("@see [[https://www.mediawiki.org/wiki/API:Samples]]")
}
it should "put a value's text on its enum case" in { g.main("SamplesParams.scala") should include regex "/\\*\\* Only the id\\. \\*/\\n\\s+case Ids" }
it should "render a set without help exactly as before" in { /* old sample copy without help/ */ generated shouldBe goldenWithoutHelp }
it should "keep dangerous text inert" in { g.main("SampleeditParams.scala") should include("&#47;") }
```

  Plus `RendererSpec`'s compile check: compile the generated golden files with the Scala 3
  compiler that the tests already use for golden files. If there is none, add the files to
  `codegen`'s test sources through `Test / unmanagedSourceDirectories`, as text compiled against
  stubs.

- [ ] **Step 2: Run them and see them fail**

Run: `sbt "codegen/testOnly *GeneratorSpec *RendererSpec"`. Expected: FAIL.

- [ ] **Step 3: Implement**, then rewrite the golden files (the spec's documented way) and read
  every changed golden file in full.
- [ ] **Step 4: Run all codegen tests**

Run: `sbt codegen/test`. Expected: PASS.

- [ ] **Step 5: Commit**: `git commit -am "Generator: scaladoc from the recorded help on classes, setters and enum cases"`.

### Task 8: The docs resource and the `apidocs` project

**Files:**
- Create: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/DocsResource.scala`
- Modify: `Snapshot.scala` (`SetConfig.docsOutput: Option[String]`), `Generator.scala` (`Generated`
  gains `docs: Option[String]`), `Main.scala` (`generate` plans the resource with the Scala files,
  all before writing, and checks `docsOutput` with `inside`), `Output.scala` (add
  `planResource(file: Path, content: String): Plan`: the same symbolic-link and directory checks;
  the content must start with `{"generatedBy":`)
- Modify: `snapshots/{core,wikibase,wikimedia}/set.json`. Set `"docsOutput"` to
  `apidocs/src/main/resources/ua/org/wikimedia/mediawiki4s/apidocs/{set}`.
- Create: `apidocs/src/main/resources/ua/org/wikimedia/mediawiki4s/apidocs/{set}/docs.json` (generated)
- Modify: `build.sbt`. Add project `apidocs` (`file("apidocs")`, `dependsOn(core)`,
  `name := "mediawiki4s-apidocs"`, `styleChecks`, `publish / skip := true` and
  `compatNotPublished` until Task 15). Add it to `root`'s aggregate.
- Modify: `.github/workflows/snapshot-refresh.yml`. Stage each set's `docsOutput` beside its
  `output` and `testOutput`.
- Test: `codegen/src/test/scala/ua/org/wikimedia/mediawiki4s/codegen/DocsResourceSpec.scala`,
  `GeneratorSpec.scala`

**Interfaces:**
- Consumes: `ModuleHelp` (Task 4), `HelpText.toJson` (Task 6), the `ScalaParam` and `ScalaEnum`
  instances that `Renderer` built. Take the names from them; never derive them again.
- Produces: `DocsResource.render(set: SnapshotSet, models: Vector[ApiModule], rendered:
  Vector[Rendered]): String`, written to `{docsOutput}/docs.json`, where `set.json`'s
  `docsOutput` is `apidocs/src/main/resources/ua/org/wikimedia/mediawiki4s/apidocs/{set}`. Its
  **resource contract**, also Task 11's input (keys written sorted):

```json
{"generatedBy": "sbt generateModules from snapshots/{set}/manifest.json",
 "set": "core", "mediawiki": "1.43.13", "package": "ua.org.wikimedia.mediawiki4s.modules.generated",
 "modules": [{
   "path": "query+categorymembers", "name": "categorymembers", "prefix": "cm", "group": "list",
   "generator": true, "dynamicParameters": false, "className": "CategoryMembersParams",
   "licenseTag": "GPL-2.0-or-later", "licenseLink": "…", "helpUrls": ["…"],
   "description": [DocText] | null,
   "examples": [{"query": "…", "description": [DocText] | null}],
   "parameters": [{
     "name": "prop", "wireName": "cmprop", "kind": "string|text|user|title|password|raw|integer|namespace|limit|boolean|timestamp|expiry|upload|enum|{unknown type name}",
     "role": "argument|setter|session", "argumentPosition": 0 | null,
     "setter": "prop", "maxSetter": "limitMax" | null, "allSetter": "propAll" | null,
     "required": false, "multi": true, "deprecated": false, "sensitive": false,
     "templateVars": [], "allSpecifier": null, "default": "ids|title",
     "lowLimit": 50, "highLimit": 500, "min": null, "max": null, "highMax": null,
     "maxBytes": null, "maxChars": null, "submodules": false, "submoduleParamPrefix": null,
     "enum": {"type": "Prop", "open": false, "internalValues": [],
              "values": [{"wire": "ids", "case": "Ids", "deprecated": false, "description": [DocText] | null}]} | null,
     "description": [DocText] | null, "info": [{"name": "singlepageonly", "text": [DocText]}]
   }]
 }]}
```

  - `kind` is the paraminfo type name: a text-like type keeps its own name (`string`, `text`,
    `user`, `title`, `password`, `raw`), a list of values is `enum`, and a type the generator does
    not know is written as its name; a consumer maps a kind it does not list to `Unknown(kind)`.
  - `setter` is the name of the main setter, or for a required argument (`role` `argument`) the
    name of its argument of `apply`.
  - `dynamicParameters` is the module file's `dynamicparameters` (`clientlogin`, `createaccount`,
    `linkaccount`, `changeauthenticationdata` in the core recording): the module takes parameters
    its metadata does not list. `maxBytes` and `maxChars` are the module file's `maxbytes` and
    `maxchars` (a number or `null`). `submodules` says whether the parameter selects submodules,
    and `submoduleParamPrefix` is the prefix their parameters take (`g` for a `generator`), `null`
    when the module file gives none.
  - `enum.values` lists the cases of the generated enum; a value of an open enumeration that the
    class leaves out of its cases (several values that would share one case name) has no entry.
    `enum.internalValues` lists the internal values of the type list, which are never cases.
  - The code names (`className`, `setter`, `maxSetter`, `allSetter`, `enum.type`, a value's
    `case`) are written bare, never in backticks: a consumer that writes code puts a Scala hard
    keyword (`type`, `export`) in backticks, and `using` too for an argument of `apply`.

  A set without help writes the same file with `description: null`, no examples and no `info`.

- [ ] **Step 1: Write the failing tests:**

```scala
"DocsResource" should "write the contract for the sample set" in {
  val json = ujson.read(g.docs.get)
  json("generatedBy").str shouldBe "sbt generateModules from snapshots/sample/manifest.json"
  val samples = json("modules").arr.find(_("path").str == "query+samples").get
  samples("className").str shouldBe "SamplesParams"
  val prop = samples("parameters").arr.find(_("name").str == "prop").get
  prop("setter").str shouldBe "prop"
  prop("enum")("values").arr.map(_("case").str) shouldBe /* the cases SamplesParams.scala has */ casesOf("SamplesParams", "Prop")
}
it should "carry the facts of a parameter without help" in { /* sample without help/: description null, limits present */ }
"generate" should "refuse a docsOutput outside the repository or through a link" in { … }
it should "leave every file as it was when the resource cannot be written" in { … }
```

- [ ] **Step 2: Run them and see them fail**

Run: `sbt "codegen/testOnly *DocsResourceSpec *GeneratorSpec"`. Expected: FAIL.

- [ ] **Step 3: Implement**, add the project and the `set.json` keys, then regenerate:

Run: `sbt generateModules`
Expected: three `docs.json` files under `apidocs/src/main/resources/…`. Core's has no text yet,
since `snapshots/core/` has no `help/` until Task 9. The `.scala` diff is empty.

- [ ] **Step 4: Run the build's checks**

Run: `sbt test scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check"`
Expected: PASS.

- [ ] **Step 5: Commit**: `git add -A apidocs build.sbt snapshots/*/set.json codegen .github/workflows/snapshot-refresh.yml && git commit -m "Generator: a docs resource per set in the new project apidocs"`.

### Task 9: Record `core` with its help and regenerate

**Files:**
- Modify: `snapshots/core/**` (recorded), `core/src/main/scala/…/modules/generated/*` and
  `core/src/test/scala/…/modules/generated/*` (regenerated),
  `apidocs/src/main/resources/…/core/docs.json`, `docs/coverage.md`
- Modify:
  `core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/GeneratedSetBehaviours.scala`. Add a
  case: when `/{set}/help/` exists on the test classpath, every generated module has a help file.

- [ ] **Step 1: Write the failing case** in `GeneratedSetBehaviours`:

```scala
it should "have a help file for every module of the set when the set has help" in {
  if snapshot.hasHelp then snapshot.paths.foreach(p => snapshot.help(p)("path").str shouldBe p)
}
```

  Add `hasHelp: Boolean` (manifest `help`) and `help(path): ujson.Value` to `SetSnapshot`.

- [ ] **Step 2: Record from the container** (Docker as in Task 2):

```bash
scripts/mediawiki-container.sh up
MEDIAWIKI4S_CONTAINER=1 sbt "snapshotParamInfo core"
sbt generateModules coverageReport
scripts/mediawiki-container.sh down
```

Expected: `snapshots/core/help/*.json` for every module and `"help": true`.
`unpairedHelp` and `droppedExamples` are listed in the printed line. Module files change only
where the container's image differs, and the line names its version.

- [ ] **Step 3: Read the help files for names.** Run
  `python3 scripts/check-private-strings.py --all`. Look through `droppedExamples` and
  `unpairedHelp`. Any account name that is not a placeholder is a bug in Task 5: fix the filter,
  never the file.
- [ ] **Step 4: Run the build**

Run: `sbt test scalafmtCheckAll "scalafixAll --check"`
Expected: PASS. A generated setter shows its description, for example
`grep -n 'Which properties' core/src/main/scala/ua/org/wikimedia/mediawiki4s/modules/generated/CategoryMembersParams.scala`.

- [ ] **Step 5: Commit, push, open pull request 2.** Write the body of the pull request with the
  counts: modules, help files, unpaired parameters, dropped examples.

```bash
git add -A snapshots/core core apidocs docs/coverage.md
git commit -m "snapshots/core: help recorded with the modules; scaladoc and docs resource regenerated"
git push -u origin api-help-text
gh pr create --title "Help text: recorded with the snapshots, in scaladoc and a docs resource" --body "…"
```

Report when checks are green. Every review thread gets a reply and is resolved. Nothing merges
without the owner's approval.

---

## Part C: the Wikimedia sets (on the owner's request, pull request 2 or 3)

### Task 10: Record `wikibase` and `wikimedia` by hand

**Files:** `snapshots/wikibase/**`, `snapshots/wikimedia/**`, the packs' generated folders and
`docs.json` files, the packs' `WriteActions` tables
(`ext-wikibase/src/test/scala/…/WikibaseGeneratedSpec.scala`,
`ext-wikimedia/src/test/scala/…/WikimediaGeneratedSpec.scala`), and `docs/coverage.md`.

- [ ] **Step 1: Run, only once the owner has asked for this crawl**, by hand from a terminal
  (never a workflow), from a branch off `api-help-text` or off `main` after pull request 2 lands.
  The User-Agent is the project's (`codegen.Main.ProjectAgent`); set no `MEDIAWIKI4S_USER_AGENT`
  unless the owner gives one on the command:

```bash
sbt "snapshotParamInfo wikibase https://www.wikidata.org/w/api.php"
sleep 60
sbt "snapshotParamInfo wikimedia https://commons.wikimedia.org/w/api.php"
sbt generateModules coverageReport
```

- [ ] **Step 2: Update the `WriteActions` tables** wherever `GeneratedSetBehaviours` reports a
  changed write action. Run `sbt test`. Expected: PASS, except where a hand-written binding broke.
  A broken binding is fixed in a pull request of its own after this one lands.
- [ ] **Step 3: Read the help and module diffs for names**, and run
  `python3 scripts/check-private-strings.py --all`. A name the filter missed is added to the
  set's `excludedExamples`, then the set is recorded again.
- [ ] **Step 4: Commit and open the pull request** (or add the commit to pull request 2 if it is
  still open).

---

## Part D: the artifact (branch `apidocs`, pull request 4, after pull request 2 lands)

`git switch -c apidocs origin/main`

### Task 11: Reading the resource, and rendering text

**Files:**
- Create: `apidocs/src/main/scala/ua/org/wikimedia/mediawiki4s/apidocs/DocText.scala`,
  `ApiDocs.scala`, `ModuleDoc.scala`
- Test: `apidocs/src/test/scala/ua/org/wikimedia/mediawiki4s/apidocs/ApiDocsSpec.scala`,
  `DocTextSpec.scala`
- Modify: `build.sbt` (`apidocs` gets scalatest in `Test` and `core % "compile->compile;test->test"`)

**Interfaces:**
- Consumes: the resource contract (Task 8) and the `DocText` JSON contract (Task 6).
- Produces:

```scala
enum Inline:   // same cases as codegen's, read from the JSON
  case Text(text: String); case Code(text: String); case ModuleLink(path: String, label: String)
  case Link(target: String, label: String); case Emphasis(parts: Vector[Inline])
enum DocBlock:
  case Paragraph(parts: Vector[Inline]); case Item(parts: Vector[Inline])
final case class DocText(blocks: Vector[DocBlock]):
  def plain: String    // paragraphs separated by a blank line, items as "- ", code as is, links as "label (target)"
  def markdown: String // code in backticks, links as [label](url), module links as `path`

enum ParamKind:
  case Text(typeName: String); case Integer; case Namespace; case Limit; case Bool; case Timestamp
  case Expiry; case Upload; case Enumeration; case Unknown(typeName: String)
// kind: "string", "text", "user", "title", "password" and "raw" are Text(kind); a kind not listed here is Unknown(kind)
final case class ValueDoc(wire: String, caseName: String, deprecated: Boolean, description: Option[DocText])
final case class EnumDoc(typeName: String, open: Boolean, values: Vector[ValueDoc], internalValues: Vector[String])
final case class InfoDoc(name: String, text: DocText)
final case class ParamDoc(
    name: String, wireName: String, kind: ParamKind, role: String, argumentPosition: Option[Int],
    setter: String, maxSetter: Option[String], allSetter: Option[String], // bare names: backtick a keyword
    required: Boolean, multi: Boolean, deprecated: Boolean, sensitive: Boolean,
    templateVars: Vector[String], allSpecifier: Option[String], default: Option[String],
    lowLimit: Option[Int], highLimit: Option[Int], min: Option[Long], max: Option[Long], highMax: Option[Long],
    maxBytes: Option[Int], maxChars: Option[Int], submodules: Boolean, submoduleParamPrefix: Option[String],
    enumeration: Option[EnumDoc], description: Option[DocText], info: Vector[InfoDoc])
final case class ExampleDoc(query: String, description: Option[DocText])
final case class ModuleDoc(
    set: String, path: String, name: String, prefix: String, group: String, generator: Boolean,
    dynamicParameters: Boolean,
    packageName: String, className: String, licenseTag: Option[String], licenseLink: Option[String],
    helpUrls: Vector[String], description: Option[DocText], examples: Vector[ExampleDoc],
    parameters: Vector[ParamDoc]):
  def parameter(wireName: String): Option[ParamDoc]

final class ApiDocs private (sets: Vector[String]):
  def module(path: String): Option[ModuleDoc] // first set in the order given that has it
  def modules: Vector[ModuleDoc]
object ApiDocs:
  val Sets: Vector[String] = Vector("core", "wikibase", "wikimedia")
  def apply(): ApiDocs                         // all of Sets
  def apply(sets: Vector[String]): ApiDocs     // each read lazily, once, on first use
```

  A missing resource for a named set is an `IllegalArgumentException` naming the set, raised on
  first use.

- [ ] **Step 1: Write the failing tests:**

```scala
"ApiDocs" should "find a core module, its parameter and a value's case" in {
  val m = ApiDocs().module("query+categorymembers").get
  m.className shouldBe "CategoryMembersParams"
  m.parameter("cmtype").get.enumeration.get.values.map(_.caseName) should contain("Page")
  m.parameter("cmlimit").get.maxSetter shouldBe Some("limitMax")
}
it should "give text in plain form" in { ApiDocs().module("edit").get.description.get.plain should not include "<" }
it should "find a pack module by path" in { ApiDocs().module("wbgetentities").map(_.set) shouldBe Some("wikibase") }
it should "answer None for text of a set without help" in { /* a test resource set "bare" with description null */ }
"DocText" should "render plain and markdown" in {
  val t = DocText(Vector(DocBlock.Paragraph(Vector(Inline.Text("See "), Inline.Code("x"), Inline.Link("https://example.org", "here")))))
  t.plain shouldBe "See x here (https://example.org)"
  t.markdown shouldBe "See `x` [here](https://example.org)"
}
```

- [ ] **Step 2: Run them and see them fail**

Run: `sbt "apidocs/testOnly *ApiDocsSpec *DocTextSpec"`. Expected: FAIL.

- [ ] **Step 3: Implement** with ujson. Cache each set in a `lazy val` per instance; nothing is
  read at construction.
- [ ] **Step 4: Run the tests**

Run: `sbt apidocs/test`. Expected: PASS.

- [ ] **Step 5: Commit**: `git commit -am "apidocs: read the docs resource lazily; text as plain and Markdown"`.

### Task 12: The snippet emitter

**Files:**
- Create: `apidocs/src/main/scala/ua/org/wikimedia/mediawiki4s/apidocs/Snippet.scala`,
  `Query.scala`
- Test: `apidocs/src/test/scala/ua/org/wikimedia/mediawiki4s/apidocs/SnippetSpec.scala`

**Interfaces:**
- Consumes: `ApiDocs`, `ModuleDoc`, `ParamDoc` (Task 11); `ApiRequest`, `ParamValue`,
  `Pipeline.encodeValue` from `core`.
- Produces:

```scala
object Query:
  /** A query string ("action=query&list=…") as parameters: percent and + decoded; a value split on
    * "|" (or the "\u001f" form) only for a parameter the docs know as multi; "" or "1" of a boolean
    * as ParamValue.Flag.
    */
  def parse(query: String, docs: ApiDocs): Vector[(String, ParamValue)]

final case class SnippetOptions(comments: Boolean)
object Snippet:
  /** Scala source of one expression of type ApiRequest that builds this request over the
    * generated classes.
    */
  def render(request: ApiRequest, docs: ApiDocs, options: SnippetOptions): String
  def render(action: String, params: Vector[(String, ParamValue)], docs: ApiDocs, options: SnippetOptions): String
```

Rules:

- **One module (no submodule parameters):** `{Class}({arguments in argumentPosition order}).{setter}(…)….toRequest`.
- **Submodules** (`list`, `prop`, `meta` or `generator` naming modules the docs know): wire names
  are assigned to their owner by prefix. The action owns the unprefixed names. A list or prop
  module owns names with its prefix. The generator owns its selecting parameter's
  `submoduleParamPrefix` (`g`) + its prefix and contributes
  `.toGeneratorParams`, and the action's own `.generator(…)` is not called. The result is
  `ApiRequest("{action}", ({action class}….toParams ++ {module class}….toParams ++ …)*)`.
- **Values:**
  - a string becomes a literal;
  - integer `7L`, namespace `0`, limit `20`;
  - `max` of a limit becomes `{maxSetter}()`;
  - the all specifier becomes `{allSetter}()`;
  - a timestamp becomes `Instant.parse("…")`, with `import java.time.Instant`;
  - a flag becomes `{setter}()`;
  - an enumeration value becomes `{Class}.{EnumType}.{Case}`;
  - an open enumeration's unknown value becomes a string literal;
  - a templated parameter becomes `{setter}({variables from the wire name}, value)`.
- **Fallback:** `.param("{wire}", ParamValue.Single(…) | ParamValue.Multi(Seq(…)) | ParamValue.Flag)`.
  It is used for a closed enumeration's unknown value, an internal value (`internalValues`, no
  case), an unknown parameter, a dynamic parameter (a module with `dynamicParameters`), and a value
  that does not parse as its kind.
- **Names:** setters and argument names are written as the resource gives them, a Scala hard
  keyword (and `using` as an argument) in backticks.
- **Imports** are written as a header comment line `// import …`, listing what the snippet needs.
  The writer of Task 13 turns them into real imports.
- `options.comments`: each setter on its own line, followed by `// {first sentence of plain}`.

- [ ] **Step 1: Write the failing tests:**

```scala
"render" should "write a one-module action" in {
  Snippet.render("opensearch", Vector("search" -> Single("Example"), "limit" -> Single("5")), docs, off) shouldBe
    "OpenSearchParams(\"Example\").limit(5).toRequest"
}
it should "combine a query with a list and a prop module" in {
  Snippet.render("query", Query.parse("list=categorymembers&cmtitle=Category:Physics&cmlimit=max&prop=info", docs), docs, off) shouldBe
    "ApiRequest(\"query\", (QueryParams().list(QueryParams.List.Categorymembers).prop(QueryParams.Prop.Info).toParams ++ " +
    "CategoryMembersParams().title(\"Category:Physics\").limitMax().toParams)*)"
}
it should "use toGeneratorParams for a generator and not call generator(...)" in { … should include("toGeneratorParams") … should not include(".generator(") }
it should "fall back to param for a value outside a closed enumeration" in { … should include(".param(\"cmtype\", ParamValue.Multi(Seq(\"bogus\")))") }
it should "parse percent-encoding, +, | and \u001f, and flags" in {
  Query.parse("action=query&titles=A%20B|C+D&redirects=&indexpageids=1", docs) shouldBe
    Vector("action" -> Single("query"), "titles" -> Multi(Seq("A B", "C D")), "redirects" -> Flag, "indexpageids" -> Flag)
  Query.parse("action=query&titles=%1FA|B%1FC", docs)(1) shouldBe ("titles" -> Multi(Seq("A|B", "C")))
}
it should "comment each setter with its description" in { Snippet.render(…, SnippetOptions(comments = true)) should include("// ") }
```

- [ ] **Step 2: Run them and see them fail**

Run: `sbt "apidocs/testOnly *SnippetSpec"`. Expected: FAIL.

- [ ] **Step 3: Implement** `Query` and `Snippet`.
- [ ] **Step 4: Run the tests**

Run: `sbt apidocs/test`. Expected: PASS.

- [ ] **Step 5: Commit**: `git commit -am "apidocs: a request rendered as Scala over the generated classes"`.

### Task 13: MediaWiki's examples as code, compiled and checked

**Files:**
- Create: project `apidocsGen` in `build.sbt` (`file("apidocs/gen")`, `dependsOn(apidocs)`,
  unpublished, `styleChecks`, `compatNotPublished`, `Compile / run / fork := true`,
  `Compile / run / baseDirectory := (ThisBuild / baseDirectory).value`)
- Create: `apidocs/gen/src/main/scala/ua/org/wikimedia/mediawiki4s/apidocs/gen/WriteExamples.scala`
- Create (generated): `apidocs/src/test/scala/ua/org/wikimedia/mediawiki4s/apidocs/generated/{Core,Wikibase,Wikimedia}Examples.scala`
- Create: `apidocs/src/test/scala/ua/org/wikimedia/mediawiki4s/apidocs/ExamplesSpec.scala`
- Modify: `build.sbt`. Change the `generateModules` alias to
  `"codegen/run generate; apidocsGen/run; scalafmtAll"`. Give `apidocs` the test-scope
  dependencies `extWikibase % Test` and `extWikimedia % Test`.

**Interfaces:**
- Consumes: `Snippet.render`, `Query.parse`, `ApiDocs` (Tasks 11 and 12).
- Produces: per set an object `{Set}Examples` with
  `val all: Vector[(String, Int, String, () => ApiRequest)]`, holding the path, the example's
  index, its query and its snippet as a thunk. Each file starts with `Output.Header`'s text
  (`// Generated by \`sbt generateModules\` from …`) and carries the snippets' imports.
  `WriteExamples.main` writes the three files, each only if it changed, and removes none other.

- [ ] **Step 1: Write the failing spec**:

```scala
class ExamplesSpec extends AnyFlatSpec with Matchers:
  private val docs = ApiDocs()
  private val all = CoreExamples.all ++ WikibaseExamples.all ++ WikimediaExamples.all

  /** Examples the typed setters cannot reproduce exactly, with the reason. Kept by hand. */
  private val Unreproducible: Map[(String, Int), String] = Map()

  "every recorded example" should "be in the generated files" in {
    all.map((p, i, _, _) => (p, i)).toSet shouldBe
      docs.modules.flatMap(m => m.examples.indices.map(i => (m.path, i))).toSet
  }
  it should "give back exactly its query's parameters" in {
    all.filterNot((p, i, _, _) => Unreproducible.contains((p, i))).foreach { (path, i, query, build) =>
      withClue(s"$path #$i: $query") {
        val request = build()
        val expected = Query.parse(query, docs)
        (("action" -> request.action) +: request.params.map((n, v) => n -> Pipeline.encodeValue(v))).toMap shouldBe
          expected.map((n, v) => n -> Pipeline.encodeValue(v)).toMap
      }
    }
  }
  it should "list no example in Unreproducible that now reproduces" in { … }
```

- [ ] **Step 2: Run it and see it fail**

Run: `sbt "apidocs/testOnly *ExamplesSpec"`. Expected: FAIL (`CoreExamples` not found).

- [ ] **Step 3: Implement `WriteExamples`** and run `sbt generateModules`. Where an example cannot
  be reproduced because of a real limit of the setters, add it to `Unreproducible` with the
  reason. Fix the emitter for anything else.
- [ ] **Step 4: Run the build's checks**

Run: `sbt generateModules && git status --porcelain && sbt test scalafmtCheckAll "scalafixAll --check"`
Expected: `generateModules` run twice gives no further change, and the tests pass.

- [ ] **Step 5: Commit**: `git add -A apidocs build.sbt && git commit -m "apidocs: MediaWiki's examples as generated code, checked against their queries"`.

### Task 14: The explainer and the check before sending

**Files:**
- Create: `apidocs/src/main/scala/ua/org/wikimedia/mediawiki4s/apidocs/Explain.scala`
- Test: `apidocs/src/test/scala/ua/org/wikimedia/mediawiki4s/apidocs/ExplainSpec.scala`

**Interfaces:**
- Consumes: `ApiDocs`, `ParamDoc` (Task 11); `ApiError`, `ApiRequest` from `core`.
- Produces:

```scala
enum Finding:
  case UnknownParameter(wireName: String, suggestions: Vector[String]) // nearest wire names of the request's modules
  case NotAllowed(param: ParamDoc, values: Vector[String])             // values outside a closed enumeration
  case MissingRequired(param: ParamDoc)
  case TooManyValues(param: ParamDoc, given: Int, limit: Int)          // limit: lowLimit (highLimit is for apihighlimits)
  case OutOfRange(param: ParamDoc, value: String)                      // min, max of an integer or limit; not a whole number
object Explain:
  /** Error codes of parameter validation in MediaWiki 1.43 (ParamValidator and ApiParamValidator). */
  val ValidationCodes: Set[String]
  def check(request: ApiRequest, docs: ApiDocs): Vector[Finding]                     // before sending
  def apply(error: ApiError, request: ApiRequest, docs: ApiDocs): Vector[Finding]   // empty unless error.code is in ValidationCodes or starts with "unknown_"
```

- `ValidationCodes` lists the codes of MediaWiki REL1_43 `includes/libs/ParamValidator/**` and
  `includes/api/Validator/ApiParamValidator.php`. The implementer reads those files and writes the
  list with a comment naming them. It includes at least `badvalue`, `missingparam`, `paramempty`,
  `toomanyvalues`, `badinteger`, `outofrange`, `badtimestamp`, `badexpiry`, `baduser`, `notmulti`
  and `maxbytes`.
- A request's modules are the action and the submodules named by `list`, `prop`, `meta` and
  `generator`, as in Task 12 (the parameters that select them have `submodules`).
- An internal value (`internalValues`) is one the server accepts: it is never `NotAllowed`. A
  module with `dynamicParameters` takes parameters its docs do not list: a name it does not know
  is not `UnknownParameter`. `maxBytes` and `maxChars` bound a value's length where the resource
  gives them: a longer value is `OutOfRange` (`maxbytes` and `maxchars` among the codes).

- [ ] **Step 1: Write the failing tests** (made-up values only):

```scala
"check" should "find a value outside a closed enumeration" in {
  Explain.check(ApiRequest("query", Vector("list" -> Single("categorymembers"), "cmtitle" -> Single("Category:X"), "cmtype" -> Multi(Seq("page", "bogus")))), docs) shouldBe
    Vector(Finding.NotAllowed(param("query+categorymembers", "cmtype"), Vector("bogus")))
}
it should "find an unknown parameter and suggest the nearest" in { … "cmtitel" … suggestions should contain("cmtitle") }
it should "find a missing required parameter" in { … "action=opensearch" without search … }
it should "find too many values" in { … 51 titles … TooManyValues(…, 51, 50) }
it should "accept a valid request" in { Explain.check(valid, docs) shouldBe empty }
"apply" should "explain a badvalue error" in { Explain(ApiError("badvalue", "…"), bad, docs) should not be empty }
it should "say nothing for an error that is not about parameters" in { Explain(ApiError("permissiondenied", "…"), bad, docs) shouldBe empty }
it should "never read the error's text" in { Explain(ApiError("badvalue", "cmtitle"), valid, docs) shouldBe empty }
it should "check a module of a set without text" in { /* the "bare" test set of Task 11 */ }
```

- [ ] **Step 2: Run them and see them fail**

Run: `sbt "apidocs/testOnly *ExplainSpec"`. Expected: FAIL.

- [ ] **Step 3: Implement** `Explain`. Suggestions use the edit distance between wire names: at most
  3 of them, each within distance 2.
- [ ] **Step 4: Run the tests**

Run: `sbt apidocs/test`. Expected: PASS.

- [ ] **Step 5: Commit**: `git commit -am "apidocs: explain a request error from the recorded parameters, and check before sending"`.

### Task 15: Publish `mediawiki4s-apidocs` and document it

**Files:**
- Modify: `build.sbt`. For `apidocs`: `compatSettings` in place of `compatNotPublished`, drop
  `publish / skip`, and set `description := "Help text, code names, snippets and error explanations for the MediaWiki API modules of mediawiki4s"`.
- Modify: `docs/compatibility.md`:
  - add the artifact to the list (nine artifacts become ten);
  - add, under "Scheme", the sentence "Before 1.0, breaking changes are expected: a `0.(y+1).0`
    release makes them whenever they are needed.";
  - add to "Not promised": the layout of the docs resource, the exact text a snippet is written
    in, the text of help (it follows the wiki's messages) and the findings' order.
- Modify: `README.md` (the module table; one short section with `ApiDocs().module(...)`,
  `Snippet.render` and `Explain.check`, as compiled examples in `examples/`), `CLAUDE.md`
  (architecture: `apidocs` and `apidocsGen` modules, the help files in `snapshots/`, the alias
  change, Known gaps: English only, unpaired parameters, `Unreproducible` examples),
  `docs/releasing.md` (the artifact list), `CONTRIBUTING.md` ("Generated code": help files,
  `docsOutput`, `excludedExamples`), and `examples/` with its `DocSnippetsSpec` block.
- Test: `examples` (`DocSnippetsSpec`), `sbt compatCheck`

- [ ] **Step 1: Add the README section and its compiled example**, then run
  `sbt "examples/testOnly *DocSnippetsSpec"`. Expected: PASS.
- [ ] **Step 2: Publish-check locally**

Run: `sbt 'set ThisBuild / version := "0.0.0-SMOKE"' apidocs/publishLocal && ls ~/.ivy2/local/ua.org.wikimedia/mediawiki4s-apidocs_3`
Expected: the artifact is present, and its POM names GPL-3.0-or-later. Afterwards remove
`~/.ivy2/local/ua.org.wikimedia`.

- [ ] **Step 3: Run everything CI runs**

Run: `sbt test compatCheck scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check" && python3 scripts/check-private-strings.py --all`
Expected: PASS.

- [ ] **Step 4: Commit, push, open pull request 4**

```bash
git add -A build.sbt docs README.md CLAUDE.md CONTRIBUTING.md examples
git commit -m "apidocs: published, with the pre-1.0 compatibility statement"
git push -u origin apidocs
gh pr create --title "mediawiki4s-apidocs: help text, snippets, examples as code and error explanations" --body "…"
```

Report when checks are green. Every review thread gets a reply and is resolved. Nothing merges
without the owner's approval.
