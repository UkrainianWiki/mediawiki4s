# Each Folder Describes Itself Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The text of the root's `README.md`, `CLAUDE.md` and `CONTRIBUTING.md` that is about one module stands in that module's folder, and tests keep the root's files short.

**Architecture:** First the checks (links, sizes, the map), with today's sizes as the limits. Then the text moves, file by file, without being rewritten, and each move lowers a limit. A script outside the repository compares the sentences before and after.

**Tech Stack:** Markdown; ScalaTest in the project `examples`; Python 3 for the comparison.

**Spec:** [the design](../specs/2026-12-30-docs-per-folder-design.md). This plan is its first pull request, "The text moves". The pull requests that shorten the text get a short plan each once this one is on `main`, because what is worth cutting shows only then.

## Global Constraints

- Begin when `wikitext-coordinates` is on `main`: `git fetch && git merge origin/main` first, and take the text as it is then.
- Sentences are moved, not rewritten. What may change: links, a path relative to a new folder, headings, and the words that join a text to its new place ("above", "below", a bullet's opening name).
- The root's `CLAUDE.md` is at most 20,000 bytes, its `README.md` at most 15,000, any other `CLAUDE.md` at most 20,000 but for those in the table of the spec `DocumentsSpec`.
- The dated documents under `docs/superpowers`, `docs/research`, `docs/version-scan` and `reports/` are not touched.
- CLAUDE.md's rules on privacy and pull requests hold: no names, no local paths; one pull request; never merge without the owner's word.
- Warnings are fatal in the tests too; format with `sbt scalafmtAll`.

## Review Focus

- A rule that holds everywhere and that went to one folder, so that nobody sees it elsewhere. Task 5, step 2 lists what stays.
- A link that is right in the root and wrong from a folder. Task 1's link check.
- A heading that others link to and that is gone. The same check covers the repository; task 3 keeps the headings that dated documents link to.
- A secret or a contact in a README that moved out of the reach of the old check. Task 1, step 4.
- A new module without a line in the map. Task 1's map check.

## Files

`README.md` (R), `CLAUDE.md` (C) and `DECISIONS.md` (D) by folder; a file that exists already gets the text added.

| Folder | R | C | D |
|---|---|---|---|
| `model` | | new | new |
| `api` | new | new | new |
| `api/core` | new | new | new |
| `api/apidocs`, `api/cli`, `api/cache` | new | new | new |
| `api/integrations` | new | new | |
| `api/ext-wikibase`, `api/ext-wikisource` | | new | |
| `api/ext-wikimedia` | | new | new |
| `codegen` | | new | new |
| `tables` | | new | |
| `database` | new | new | |
| `dumps` | new | new | |
| `dumps/categories` | | new | |
| `dumps/history`, `dumps/pageviews` | new | new | |
| `dumps/pages` | new | new | new |
| `dumps/wikidata` | exists | new | exists |
| `wikitext` | | new | |
| `wikitext/core`, `expand`, `lua`, `html`, `api` | new | new | exists |
| `wikitext/wikidata`, `wikitext/server` | | new | exists |
| `wikitext/tools` | | new | |
| `bots` | exists | new | |
| `bots/oversight` | | new | new |
| `bots/metrics` | exists | new | new |
| `bots/metrics/ui` | | new | |
| `bots/popular`, `bots/topics` | exists | new | |
| `apps/popular-desktop`, `apps/monument-lists` | exists | new | |

Beside them: `codegen/CONTRIBUTING.md`, `database/CONTRIBUTING.md`, `wikitext/CONTRIBUTING.md`, `api/cli/CONTRIBUTING.md`, `docs/version-scan/README.md`, `docker/README.md`.

---

### Task 1: The checks

**Files:**
- Create: `examples/src/test/scala/ua/org/wikimedia/mediawiki4s/examples/Documents.scala`, `DocumentsSpec.scala` beside it
- Modify: `DocSnippetsSpec.scala` there

**Interfaces:**
- Produces, in `private[examples] object Documents`:
  - `def markdown: Vector[Path]`: the repository's `.md` files by `git ls-files -co --exclude-standard`, without the dated ones (`docs/version-scan/README.md` is a living one)
  - `def links(text: String): Vector[String]`: the targets of Markdown links outside code fences and code spans, without those with a scheme (`https:`, `mailto:`)
  - `def anchors(text: String): Set[String]`: the headings' ids as GitHub makes them: lower case, all but letters, digits, `_`, `-` and spaces dropped, a space as `-`, a repeated one with `-1`, `-2`; and the ids of `<a id="…">`
  - `def mapped(text: String): Set[Path]`: the `CLAUDE.md` files that the links of a text name
- Produces, in `DocumentsSpec`: `Limits: Map[String, Int]`, the largest size in bytes by path, and `Default = 20_000` for a `CLAUDE.md` that is not in it

- [ ] **Step 1: Write the tests of `Documents` on made-up texts**

```scala
"links" should "leave out code, and addresses with a scheme" in {
  val text = "[a](x.md#one) `[b](y.md)` [c](https://example.org) [d](#two)\n```\n[e](z.md)\n```\n"
  Documents.links(text) shouldBe Vector("x.md#one", "#two")
}
"anchors" should "be GitHub's" in {
  Documents.anchors("# A b\n## `mwx`, the command line\n## A b\n```\n# no\n```\n") shouldBe
    Set("a-b", "mwx-the-command-line", "a-b-1")
}
"mapped" should "be the CLAUDE.md files that are linked" in {
  Documents.mapped("[x](api/core/CLAUDE.md) [y](api/README.md)") shouldBe
    Set(Path.of("api/core/CLAUDE.md"))
}
```

- [ ] **Step 2: Write the tests of the repository**

- `"every link of the living documents" should "lead to something"`: collects `"{file}: {target}"` for each link whose file or folder is not there, or whose heading is not among the `anchors` of that file, and expects none.
- `"CLAUDE.md" should "stay short"`: expects none of `CLAUDE.md`, `README.md` and the folders' `CLAUDE.md` over its limit; the message says `{path} has {size} bytes, more than {limit}: move or shorten, and never raise a limit`. For now `Limits = Map("CLAUDE.md" -> 280_000, "README.md" -> 75_000)`.
- `it should "name every folder's CLAUDE.md, and only those that are there"`: `mapped` of the root's text equals the `CLAUDE.md` files of `Documents.markdown` but the root's. `GEMINI.md` and `QWEN.md` are links and are left out.

- [ ] **Step 3: Run them, implement `Documents`, run them again**

Run: `sbt "examples/testOnly *DocumentsSpec"`
Expected: first a failure to compile, `Not found: Documents`; then all pass. All 432 links of today's documents lead somewhere, by a trial of the same rules in Python on 2026-12-30. Then see the check fail: change one letter of a link in `docs/releasing.md`, run, read its name in the message, change it back.

- [ ] **Step 4: Let `DocSnippetsSpec` read the folders' READMEs**

`Readmes: Vector[Path]` is the root's and every `README.md` of `Documents.markdown` under `api/`, `dumps/`, `database/`, `wikitext/`, `model/` and `tables/`. "Every Scala block … should be compiled example code" runs for each of them (only the root's must have a block), and "name no secret and no real contact" for `Readmes` with the two documents it has now.

Run: `sbt "examples/test"`
Expected: pass. If a block of `dumps/wikidata/README.md`, read here for the first time, is not in the examples' sources, add it to `WikidataStore.scala`.

- [ ] **Step 5: Commit**

`sbt scalafmtAll "examples/scalafixAll --check"`, then commit: `Tests hold the links, the sizes and the map of the documents`.

---

### Task 2: The README

**Files:**
- Modify: `README.md`, `DocSnippetsSpec.scala`, `MwxReadmeSpec.scala`, `DocumentsSpec.scala`, the comments of `examples/src/main/scala/**` that say "README's", `docs/migration-from-legacy.md`, `dumps/wikidata/README.md` and `CONTRIBUTING.md` (their links to sections that move)
- Create: the files R of the table, as below

**Interfaces:**
- Consumes: `Documents`, `Limits` of task 1
- Produces: `~/.cache/mediawiki4s/perf/2026-12-30-docs-per-folder/base.txt`, the commit that `sentences.py` there compares with

- [ ] **Step 1: Keep the base**

```bash
git log -1 --format=%H origin/main > ~/.cache/mediawiki4s/perf/2026-12-30-docs-per-folder/base.txt
python3 ~/.cache/mediawiki4s/perf/2026-12-30-docs-per-folder/sentences.py "$(cat ~/.cache/mediawiki4s/perf/2026-12-30-docs-per-folder/base.txt)" | tail -1
```
Expected: `0 missing, 0 new`.

- [ ] **Step 2: Change the tests to what the README becomes**

In `DocSnippetsSpec` the root's sections are `Install`, `Quick start`, `Bots and apps`, `Etiquette defaults`, `Compatibility`, `Not in scope`, `Licence`, and a row of the table of artifacts is ``^\| \[`mediawiki4s-[a-z-]+`\]\([a-z/-]+\) \|.*``. `MwxReadmeSpec` reads all of `api/cli/README.md`. In `DocumentsSpec`, `"README.md" -> 15_000`.

Run: `sbt "examples/test"`
Expected: these fail, and only these.

- [ ] **Step 3: Move the sections**

Each new file begins `# mediawiki4s-{artifact}` (`# The API client` for `api`, `# Effect libraries` for `api/integrations`, `# Wikimedia's dumps` for `dumps`, `# The wiki replicas` for `database`) and a line with the artifact to depend on, linking to the root's Install. Then the sections, their headings one level up where they were `###`:

| Section | To |
|---|---|
| Streaming | `api/integrations/README.md` |
| Logging in and editing; Three response tiers | `api/core/README.md` |
| Extension packs | `api/README.md` |
| Keeping answers | `api/cache/README.md` |
| API help and request checks | `api/apidocs/README.md` |
| mwx, the command line | `api/cli/README.md` |
| Reading wikitext | `wikitext/core/README.md` |
| Expanding templates (without its last part) | `wikitext/expand/README.md` |
| Running Lua modules | `wikitext/lua/README.md` |
| Rendering pages | `wikitext/html/README.md` |
| Answering as the API | `wikitext/api/README.md` |
| Page views | `dumps/pageviews/README.md` |
| Database dumps; The site or a folder | `dumps/README.md` |
| Edit history files | `dumps/history/README.md` |
| Page texts | `dumps/pages/README.md` |
| Wikidata's items | the top of `dumps/wikidata/README.md` |
| The wiki replicas; A tool's own database | `database/README.md` |

- [ ] **Step 4: Finish the root's README**

Each artifact of the table is a link to its folder, by the folders in `build.sbt`. After Quick start a new section, all of it:

```markdown
## Bots and apps

Programs built on the library, not published as artifacts; [bots/README.md](bots/README.md) is the guide for who runs them.

- [The popular bot](bots/popular/README.md) lists the most read articles of a wiki, with [a desktop app](apps/popular-desktop/README.md).
- [The metrics bot](bots/metrics/README.md) counts a year's activities of an affiliate.
- [The topics tool](bots/topics/README.md) tells which articles belong to a topic.
- [The oversight bot](bots/README.md) hides what a vandal left on several wikis.
- [The monument lists editor](apps/monument-lists/README.md) shows the lists of the photo contests as tables.
```

- [ ] **Step 5: Correct the links and the comments, and check**

The link check names every link to correct. A comment in `examples/src/main/scala` that says "the README's section X" names the new file.

Run: `sbt "examples/test"`, then `sentences.py` as in step 1
Expected: all pass. The script shows as new only the first lines of the new files, the table's rows and "Bots and apps", and as missing only the table's old rows, and joining words. Anything else missing is a loss: put it back.

- [ ] **Step 6: Commit**

`The README says what the project is; each module's README how to use it`.

---

### Task 3: CONTRIBUTING.md

**Files:**
- Modify: `CONTRIBUTING.md`, the comments in `scripts/wikitext-truth.sh`, `scripts/lua-truth.sh`, `scripts/php-dates.sh` and `.github/workflows/snapshot-refresh.yml` that name a section that moves, the links in `wikitext/*/DECISIONS.md`
- Create: `codegen/CONTRIBUTING.md`, `database/CONTRIBUTING.md`, `wikitext/CONTRIBUTING.md`, `api/cli/CONTRIBUTING.md`, `docs/version-scan/README.md`

- [ ] **Step 1: Move the sections**

| Section, with its subsections | To |
|---|---|
| Generated code (but The wiki replicas' views); Extension packs | `codegen/CONTRIBUTING.md` |
| Generated code, The wiki replicas' views | `database/CONTRIBUTING.md` |
| The mwx command line | `api/cli/CONTRIBUTING.md` |
| The version scan | `docs/version-scan/README.md` |
| The wikitext parser | `wikitext/CONTRIBUTING.md` |

In the root's file each of the five headings of level 2 stays, with one line below it: `In [{path}]({path}).`, for Generated code the views' file too. Dated documents link to these headings.

- [ ] **Step 2: Correct the links and the comments, check, commit**

Run: `sbt "examples/test"` and `sentences.py`
Expected: pass; as new only the headings of the new files and the five lines. `git grep -n 'CONTRIBUTING.md' -- scripts .github wikitext` names no section that is elsewhere now.

Commit: `The long procedures stand beside what they are about`.

---

### Task 4: The known gaps

**Files:**
- Modify: `CLAUDE.md`
- Create: the files D of the table

- [ ] **Step 1: Move each gap**

A new `DECISIONS.md` begins as [wikitext/core/DECISIONS.md](../../../wikitext/core/DECISIONS.md) does, with "Decisions" left out while there are none. By the words a gap begins with:

| Gaps | To |
|---|---|
| "`mediawiki4s-cache` is for" | `api/cache` |
| "`mediawiki4s-dumps-pages` reads" | `dumps/pages` |
| "`mwx`: its command line" | `api/cli` |
| "A pack describes", "The typed writes are", "The `prop` setter", "Closed enumerations", "`Users.byNames` and `WbGetEntities.byIds`", "Of the Wikibase pack's modules", "In the answers that carry no flag" | `api` |
| "`SetGlobalAccountStatus` on a wiki", "`GlobalUserInfo` does not read" | `api/ext-wikimedia` |
| "`mediawiki4s-apidocs` has the help", "Of MediaWiki's examples", "A typed snippet", both of "`Explain`" | `api/apidocs` |
| "A set's registry", "Regeneration must run" | `codegen` |
| "`TitleCodec` leaves" | `model` |
| "The oversight bot", with its list | `bots/oversight` |
| "The metrics bot", with its list | `bots/metrics` |
| "`mediawiki4s-wikitext`: where it reads" | stays for task 5, in `wikitext/CLAUDE.md` |
| "JVM only" | stays for task 5, in the root's `CLAUDE.md` |
| every other | `api/core` |

- [ ] **Step 2: Check and commit**

Run: `sbt "examples/test"` and `sentences.py`
Expected: pass; nothing missing but the heading `Known gaps`.

Commit: `Known gaps stand in the DECISIONS.md of their module`.

---

### Task 5: CLAUDE.md

**Files:**
- Modify: `CLAUDE.md`, `DocumentsSpec.scala`, the comments that name `CLAUDE.md` in `TypedBindings.scala` (`api/apidocs`), `RunSpec.scala` (`api/cli`), `OracleTable.scala` (`api/core`), and `bots/README.md` if it names a gap's old place
- Create: the files C of the table, `docker/README.md`

- [ ] **Step 1: Move the architecture**

Each file begins `# {folder}`. By the design's table; what it leaves open:

- "Layering": items 1 to 9 and 11 go to `api/core`, 10 to `model`, the three paragraphs on the packs' bindings each to its pack. `api/core` keeps the numbers, with "10. The shared model: [model/CLAUDE.md]" in place.
- "Adding a New API Action" and the rule for response types: `api/core`, and `api/CLAUDE.md` links to them, since they hold for the packs too.
- "Testing": the bullets on fixtures, scripts, compile-time tests, sessions, the caller's package, ids, generated code, the oracle and concurrency to `api/core`; `UnpairedHelpSpec` and the generator to `codegen`; the parser to `wikitext`; the bots to `bots`; `ContainerWiki` to `api/core`; the specs tagged `Replica` to `database`; the version scan to `codegen`; `DocSnippetsSpec`, with `DocumentsSpec` added, and the line on live tests to the root.
- "Build & Development Commands": the npm projects to `bots/metrics/ui` and `apps/monument-lists`; the containers to `docker/README.md`; the generator, `snapshots/` and the version scan to `codegen`; `smoke/` and releases stay as they are.
- An entry of a group is cut at its sentences: the entry `dumps` begins a new module at "`dumpsCategories` (", "`dumpsHistory` (", "`dumpsPages` (" and "`dumpsWikidata` ("; the entry `wikitext` is `wikitext/core`'s but for its first half sentence; `tables`' three modules stay together. `botsMetrics` and `botsMetricsCli` stay together in `bots/metrics`.
- `codegen/CLAUDE.md` says in its first lines that the generator serves both the API client and the dump tables, which is why it is in the root (the owner's decision of 2026-12-30).
- "Roadmap" is deleted, but for its sentence on the design's "Cross-project contract", which goes to `api/core`.

- [ ] **Step 2: Write the root's file**

In this order: Privacy rules, Pull requests, Experiments and measurements (all three as they are); Commands (the first block of today's, format, style, `compatCheck`, a line on tests tagged `Integration`, `Container` and `Replica` with a link to `docker/README.md`, npm in one line, `smoke/`, releases); Code style (today's two paragraphs, whole: bots use bindings is among them); the line "JVM only"; Where things are (below); Looking Up Library Sources.

```markdown
## Where things are

Before you plan or change something in a folder, read its `CLAUDE.md`, and that of the folder of each module you use: a search does not load them.

A new sentence goes in the lowest folder that holds all it is about: how to use a module in its `README.md`, what the code does not say by itself in its `CLAUDE.md`, a decision or a known gap in its `DECISIONS.md`. This file has only what holds everywhere, and `DocumentsSpec` holds its size: never raise a limit.

| Folder | What it is | Read |
|---|---|---|
| `model` | ids, titles, users, records, without a library | [CLAUDE.md](model/CLAUDE.md) |
```

The table goes on with a row for each file C, in the order of the table "Files", then rows without a link for `snapshots`, `benchmarks`, `examples`, `smoke`, `parser-features`, `scripts` and `docs`.

- [ ] **Step 3: Set the limits**

In `DocumentsSpec`: `"CLAUDE.md" -> 20_000`, and an entry for each folder's `CLAUDE.md` over 20,000 bytes, its size rounded up to the next thousand. `api/core` and `bots/metrics` are expected; `codegen` perhaps. A comment says that the pull requests that shorten the text take these entries out.

If the root's file is over its limit, the longest paragraph of "Pull requests" is the list of exceptions granted so far: move that list, unchanged, to `CONTRIBUTING.md`, "Pull requests", and link to it.

- [ ] **Step 4: Correct the comments in the code**

`git grep -n 'CLAUDE.md' -- '*.scala'`: each names the file that has the text now.

- [ ] **Step 5: Check and commit**

Run: `sbt "examples/test"` and `sentences.py`
Expected: pass; missing are the Roadmap's sentences, headings and joining words, new are the headings, the map and its two paragraphs. Read every line that the script prints.

Then `wc -c CLAUDE.md`, and read the root's file once from the top as somebody who has never seen the project.

Commit: `CLAUDE.md has what holds everywhere; each folder's has the rest`.

---

### Task 6: The whole, and the pull request

- [ ] **Step 1: Run what CI runs on these files**

Run: `sbt scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check" Test/compile "examples/test" "apidocs/test" "cli/test"` and `(cd bots/metrics/web && npm ci --ignore-scripts && npm test)`, whose page links to a README
Expected: all pass.

- [ ] **Step 2: See the files load**

In a new session in this worktree, ask "Read api/core/src/main/scala/ua/org/wikimedia/mediawiki4s/Wiki.scala. Which CLAUDE.md files do you have?"
Expected: the root's, `api/CLAUDE.md` and `api/core/CLAUDE.md`, and not the bots'. If `api/CLAUDE.md` is not there, the line on reading in the root's file names the parent folder too.

- [ ] **Step 3: Take the newest `main`**

`git fetch && git diff "$(cat ~/.cache/mediawiki4s/perf/2026-12-30-docs-per-folder/base.txt)" origin/main -- README.md CLAUDE.md CONTRIBUTING.md` shows what others changed meanwhile. Merge, put each change into its new file, write the new base into `base.txt` and run `sentences.py` again.

- [ ] **Step 4: Open the pull request**

Title: "Each folder describes itself". Its text: the sizes of the three files before and after; the tables of where the text went, by a link to the design; the whole output of `sentences.py`, folded in `<details>`; for a branch that is open, that a change of the old files goes to the folder's file when it merges `main`. Follow it until its checks are green, answer and resolve every thread, report to the owner, and wait for the word to merge.
