# Links Between Wikidata's Items Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** which item has which item as the value of which property, for all of Wikidata, from one pass over a dump; and the topics tool working from it.

**Architecture:** a folder with a file of links for each property and a file of items for each wiki, sorted and packed in blocks, written by one pass over an `ItemDump`. The topics tool's `StatementSource` becomes one of two answers to the same question.

**Tech Stack:** Scala 3, zstd-jni (already in `dumpsWikidata` by then), ScalaTest.

**Spec:** [the links between Wikidata's items](../specs/2026-12-31-wikidata-facts-design.md), approved 2026-12-31.

**When:** after tasks 1–6 of [the indexed dump](2026-12-31-wikidata-dump-index.md) are merged. It needs its reading of zstd, and not the whole dump packed anew. Two pull requests: tasks 1–3 (the library), 4–5 (the topics tool).

## Global Constraints

- Best links are what the query service calls `wdt:`: the preferred ones, or the normal ones when none is preferred. Deprecated ones, "unknown value" and "no value" are never links; they are counted.
- Memory does not grow with the dump: links are sorted in runs on the disk and joined. `-Xmx4g` with six threads is enough for the whole.
- The folder is there whole or not at all; a damaged file is `DumpError.Damaged`; another version is refused.
- The tool's rules, lists and exit codes stay as they are; without the new option nothing changes.
- Made-up items in tests. CONTRIBUTING.md's code style; decisions and gaps in the `DECISIONS.md` of the module.

## Review Focus

- An item with a preferred and a normal statement of one property; two preferred ones; the same value twice; a preferred "unknown value", which leaves no link at all, as with `wdt:`.
- A value given without `numeric-id`, or without `id`; a value that is a property, a lexeme or an entity schema, which is no link.
- `"rank":"preferred"` inside a text, a qualifier or a reference.
- A dump cut short: the folder says so, and the tool warns.
- A statements' file of the same day from the other source.

---

### Task 1: The links in a line of the dump

**Files:**
- Create: `dumps/wikidata/…/LineLinks.scala`
- Test: `LineLinksSpec`

**Interfaces:**
- Consumes: `ItemLine`
- Produces: `LineLinks.of(line: ItemLine)(use: (property: Int, value: Int, isBest: Boolean) => Unit): Unit`, `LineLinks.sites(line)(use: String => Unit): Unit`; it walks the bytes and builds no tree

- [x] Specs: each case of the Review Focus; the links of 1,000 made-up items are those of a reader that parses the JSON whole
- [x] A line that is no JSON where it is walked is `Damaged`, which names the file and no value of the dump, not even the item's id
- [x] Time it on one frame of the real dump by a script in the cache folder: at least as fast as it unpacks on the threads used; the figure goes into the ledger; commit

### Task 2: The folder

**Files:**
- Create: `dumps/wikidata/…/{ItemLinks,ItemLinksWriter,SortedRuns}.scala`
- Test: `ItemLinksSpec`, `SortedRunsSpec`, `caller/ReadLinksSpec`

**Interfaces:**

```scala
object ItemLinks:
  def make(dump: ItemDump, folder: Path, threads: Int, told: Progress => Unit): About
  def open(folder: Path): ItemLinks
final class ItemLinks:
  def about: About                 // day, entities, whether the dump was whole, what was left out by its reason
  def properties: Vector[EntityId]
  def count(property: EntityId): Long
  def of(property: EntityId, others: Boolean = false)(use: (Int, Int) => Unit): Unit  // sorted by item, then value
  def sites: Vector[String]
  def itemsOn(site: String): ItemNumbers
final class ItemNumbers: def contains(item: Int): Boolean; def size: Int
```

- [x] Specs: what was put in comes out, sorted and each once, for runs so small that many are joined; a property without links; a wiki that is not there
- [x] Damage: a file cut, a changed byte, one missing; an interrupted `make` leaves nothing
- [x] Write; commit

### Task 3: The whole dump, and the documents

- [x] By a script in the cache folder, on the newest dump there is as zstd: time, memory, size of each of the ten largest properties; how long P31 and P279 take to read
- [x] A script without our code on 100,000 real items at ten places: the same links and counts (90,610 items: some of the places had fewer than 10,000)
- [ ] README and `DECISIONS.md` of `dumps/wikidata`, a section in `docs/research/2026-12-29-wikitext-wikidata.md`; all checks; independent review; pull request

### Task 4: The topics tool takes statements from the folder

**Files:**
- Create: `bots/topics/core/…/{StatementAnswers,DumpStatements}.scala`: `trait StatementAnswers`, which `StatementSource` and `DumpStatements` implement, with the present `fetch(wiki, wanted, today, report): Statements`
- Modify: `Prepared.scala`, `StatementsFile.scala`, `CommandLine.scala`, `Main.scala`, `Texts.scala`, `build.sbt` (`botsTopics` depends on `dumpsWikidata`)
- Test: `DumpStatementsSpec`, `StatementsSpec`, `PreparedSpec`, `CommandLineSpec`, `MainSpec`

- [x] `DumpStatements` answers the three scopes: every item; items with a page on the wiki (`uk.wikipedia` to `ukwiki` as `DatabaseDumps` does it); items that the wiki's categories name by P301, P971 or P4224. Its day is the dump's
- [x] The first line of a statements' file tells the source and its version is 3; one of version 2 is read as the service's; one of the other source is not taken as kept
- [x] `prepare --wikidata {folder}`, which asks nothing of the service (checked by a wiring whose service throws); a folder of a cut dump, or one more than 45 days from the run, is warned of as today
- [x] One rule for which statements a command takes: the file that `--statements` names, else the one of the newest day, whatever its source; `prepare` keeps one file a day and does not take one of the other source for its own. When `prepare --wikidata` keeps a file that is older than another, it says that commands will take the newer one, and gives the `--statements` option that takes its own. Spec: a file of the service of a newer day is kept, an older dump is prepared, a command without `--statements` takes the service's, and one with it the dump's
- [x] `status` tells the source and the day of the one that commands take; write; commit

### Task 5: The same lists from both

- [ ] The statements of `uk.wikipedia` from the folder against the kept file of 2026-12-24: for each set the share that both have; 50 differences drawn by a seed and looked up in the items' histories, each explained by an edit after the dump or written down as a fault. The query service gives a node of its own for an unknown value (`somevalue`), where the folder has only a count: such rows of the service are no difference
- [ ] The lists of "Фізика" and two other topics from both: articles in one and not in the other, with the links that caused it
- [ ] P361 in a rulebook of a test
- [ ] README ("Statements can only be fetched as they are today" and "P361 is not fetched" change), `DECISIONS.md`; all checks; independent review; pull request
