# Items of Wikidata's Dump Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Pages of a whole wiki are rendered with what they take from Wikidata and without any request: the items come from a store on this computer, made once from Wikidata's dump for the wikis that a person names.

**Architecture:** A new module of the group `dumps` reads the JSON dump, its bzip2 blocks unpacked by several threads, and writes the items that the named wikis use, whole, into a store of two files. The store finds an item by its number, or by its page, in one or two reads. The port `EntitySource` moves to `model`, where both the renderer and the store see it.

**Tech Stack:** Scala 3, ScalaTest, the JDK's `Deflater`, `dumpsCore`'s `Bzip2`. No new library.

**Spec:** [the design of Wikidata in the renderer](../specs/2026-12-29-wikitext-wikidata-design.md), its step 5. Two things differ from it, as the owner said on 2026-12-29: the dump is kept whole, not only streamed, and a store may be for several wikis.

## Global Constraints

- Nothing is missed in silence: the store tells an item that Wikidata does not have (`Missing`) from one that the store does not have (left out, the problem `ItemNotKnown`).
- Exact, never approximate: no item is cut, no language left out of a whole item, no cap on their number.
- A store is made whole or not at all: written beside its place and renamed at the end. A dump is only read.
- No item in the repository: they name people. Fixtures are made up; notes hold counts, sizes and times.
- No network in the module's tests. Downloads follow `dumpsCore`'s rules: one connection, checked sums.
- CONTRIBUTING.md's code style; warnings are fatal. Decisions and gaps go in a `DECISIONS.md` of the module.
- One pull request, after that of [the API source](2026-12-29-wikitext-wikidata-api.md). Never merge without the owner's word.

## What was measured (2026-12-29)

On the first 150 MB of [the dump of 2026-12-21](https://dumps.wikimedia.org/wikidatawiki/entities/20261221/) (104.6 GB packed) and 300 random items that two wikis use, asked of the API (the Ukrainian ones drawn from the first part of its table alone, so its average is a guess):

| | |
| --- | --- |
| the dump unpacked | ten times its packed size, about 1 TB |
| one core, in a script | 4 MB of packed dump a second: 7 to 8 hours for all of it |
| form | one stream, a line an item, each starting `{"type":"item","id":"Q31"`, in no order of numbers |
| an item packed, whole | 4.3 KB on average of the Ukrainian Wikipedia's, 7.5 KB of the Crimean Tatar's |
| the same cut to four languages and three wikis | 2.6 and 5.8 KB |
| its names in four languages and its page in one wiki | 0.25 KB |

So 2.7 million items for the Ukrainian Wikipedia come to 12 to 20 GB, and those of the Crimean Tatar one (68,000) to half a gigabyte. After the dump, 100 GB are free on the disk.

**The dump has no merged items**: Wikibase leaves redirects out (`JsonDumpGenerator`). They are in Wikidata's tables `redirect` (38 MB) and `page` (3.7 GB), which `dumps` reads already.

## Decisions

1. **Items are kept whole.** Cutting languages and other wikis' pages would save a quarter to a third, and a module that asks for a language that was cut would get nothing without a word.
2. **Beside each item stand its names** in chosen languages and its pages in the store's wikis, packed apart. A page asks for far more names than items; a question for another language reads the whole item.
3. **Which items:** those that a wiki's table `wbc_entity_usage` names, those with a page in the wiki, and every property. A store for more wikis is made in one pass over the dump.
4. **The store knows every number that the dump has,** as a set of bits (some 20 MB): so a deleted item is `Missing`, and one that exists but was not taken is left out.
5. **Without the two tables of merged items** a store can be made too; then a number that the dump lacks is left out, not `Missing`.
   **The tables may be older than the dump** (2026-12-01 and 2026-12-21 here): a number that the dump lacks and the older `page` table has as an item of its own was merged or deleted in between, which nothing tells. It is left out too, and counted.
6. **A dump that is still being downloaded can be read** up to its last whole block. Such a store says that it is a part, and leaves out every number that it does not have. It is for trying, and for tests on real items before the download ends.
7. **The port moves to `model`** (`ua.org.wikimedia.mediawiki4s.item`): `EntitySource`, `EntityAnswer`, `Summary`. They need only ids and titles, and `dumps` must not depend on `wikitext`, nor the other way round. `EntitySource.of`, which reads JSON, stays in the renderer's module as `EntityTexts.of`.
8. **Files of our own, no database.** An item is found by its number in a sorted list held in memory (12 bytes an item, 32 MB for the Ukrainian Wikipedia). SQLite would be one more native library, and nothing here is ever changed after it is written.

## Review Focus

- An item over several blocks of the dump, and the largest there are (megabytes): whole and right.
- A bzip2 mark inside compressed data by accident: the block is joined with the next, as `Block.joined` does for tables.
- A dump or a store cut short, a store of another version, a disk that is full while it is written: an error that names the file; no store that looks whole.
- A page title with quotes, codes (`\u0026`) or an apostrophe, found by its page.
- Many threads that read one store at once.

---

### Task 1: The port in the shared model

**Files:**
- Create: `model/src/main/scala/ua/org/wikimedia/mediawiki4s/item/EntitySource.scala`
- Modify: `wikitext/wikidata/…/EntitySource.scala` (→ `EntityTexts.scala`), its users in `wikitext`, `examples`, `smoke`
- Test: the module's specs unchanged but for names

- [ ] **Step 1: Move; the tests of `wikitextWikidata` and `wikitextApi` pass.**
- [ ] **Step 2: Commit** — "The source of Wikidata's items in the shared model".

### Task 2: The dump, line by line

**Files:**
- Create: `dumps/wikidata/` in `build.sbt` (`mediawiki4s-dumps-wikidata`, project `dumpsWikidata`, on `dumpsCore`; in the lists of published artifacts, `compatCheck` and `smoke/`); `ItemDump.scala`, `ItemLine.scala`
- Test: `ItemDumpSpec`, `ItemLineSpec`

**Interfaces — produces**, package `dumps.wikidata`:
- `final class ItemDump(file: Path)`; `def fold[A](threads: Int)(zero: => A)(add: (A, ItemLine) => A, join: (A, A) => A): DumpRead[A]`, the parts joined in the file's order; `DumpRead(value: A, entities: Long, isWhole: Boolean)`
- `final class ItemLine`: `id: EntityId`, `json: Array[Byte]` (without the comma at its end), `hasPageOn(site: String): Boolean`

- [ ] **Step 1: Write the failing tests:** a made-up dump of 5,000 items with one of 3 MB, packed as one stream and as many, read by 1 and by 4 threads: the same ids in the same order; a file cut in the middle of a block gives the items before it and `isWhole` `false`; the brackets `[` and `]` of the file are no items; `hasPageOn("ukwiki")` is not misled by a label with that text.
- [ ] **Step 2: See them fail; implement** on `Bzip2.Cutter`, with the threads of `dumpsPages` where they fit (moved to `dumpsCore` then, not copied). The id is read from the line's start; JSON is not parsed.
- [ ] **Step 3: See them pass; measure 1 GB of the real file with 4 and 8 threads,** and write the figures down.
- [ ] **Step 4: Commit** — "Wikidata's dump, item by item".

### Task 3: The store

**Files:**
- Create: `ItemStore.scala`, `ItemStoreWriter.scala`, `ItemIndex.scala`
- Test: `ItemStoreSpec`

**Interfaces — produces:**
- `ItemStore.open(folder: Path): ItemStore` (`AutoCloseable`, for many threads), an `EntitySource`; `about: ItemStore.About(dump: LocalDate, wikis: Vector[String], languages: Vector[String], entities: Long, isWhole: Boolean, knowsMerged: Boolean)`
- `ItemStore.writer(folder: Path, about: …): ItemStoreWriter` with `add(json: Array[Byte])`, `finish(all: EntityNumbers, merged: Map[EntityId, EntityId], unsettled: Set[EntityId])`

- [ ] **Step 1: Write the failing tests:** what `EntityTexts.of` answers for made-up items, the store answers too, for every method of the port (one table of questions, both sources); an item that was not taken is left out; a number that the dump lacks is `Missing`, but left out of a part or without the merged; a merged item gives `Redirect`; a question in a language that was not chosen gets no summary, so that the whole item is read; two pages whose titles have one hash; a property found by its label, also in a language that was not chosen, and a label that no property has; eight threads at once, with no common lock while an item is unpacked or parsed; the damaged files of Review Focus.
- [ ] **Step 2: See them fail; implement.** `items.bin`: for each item its summary and its JSON, each packed by `Deflater`, one after another. `index.bin`: the version, `about`, the sorted ids with their places, the bits of all numbers, the merged pairs, each wiki's titles as sorted hashes with their items (the title is compared in the summary), the labels of all properties in **every** language as sorted hashes of language and label with their numbers (the label is compared in the property's JSON), and an end mark.
- [ ] **Step 3: See them pass; commit** — "A store of Wikidata's items".

### Task 4: Making a store

**Files:**
- Create: `ItemExtract.scala`; `dumps/wikidata/README.md`, `DECISIONS.md`
- Modify: `dumpsCore`'s `DumpSource` layout for `wikidatawiki/entities/{date}/wikidata-{date}-all.json.bz2`
- Test: `ItemExtractSpec`

**Interfaces — produces:** `ItemExtract(dump: ItemDump, wikis: Vector[TableReader], names: Vector[String], merged: Option[TableReader]).write(folder: Path, languages: Vector[String], threads: Int, told: Progress => Unit): ItemStore.About`

- [ ] **Step 1: Write the failing test:** a made-up dump, two wikis' usage tables and Wikidata's `page` and `redirect` tables: the store has exactly the items used, those with a page there and all properties; a merged item leads to its target, one merged twice to the next only; an item with a data type and a wiki that nobody knows is stored as it is; an item that the older table has and the dump lacks is left out, one that neither has is `Missing`; the folder has no store after a failure or an interrupt.
- [ ] **Step 2: See it fail; implement:** the usage as bits by number, the merged pairs from `page` (redirects in the main namespace and `Property:`) and `redirect`, then one pass over the dump, packing in the reading threads.
- [ ] **Step 3: See it pass; commit** — "A store of the items that wikis use".

### Task 5: Real wikis

- [ ] **Step 1: A store from the part of the dump that is there,** for the Crimean Tatar Wikipedia: size, time, memory; 200 random items of it equal to the lines of the dump, byte for byte.
- [ ] **Step 2: When the dump is whole and its SHA-1 right:** one store for the Crimean Tatar and the Ukrainian Wikipedia, on the disk of the dumps, by at most 8 threads at the lowest priority. Expected: under 3 hours and 25 GB. How many items the usage names that neither the dump nor the merged ones have is told.
- [ ] **Step 3: The 200 articles from this store** in place of their saved items, against the saved answers of MediaWiki: the same words but for what changed in the items between the two days, each difference looked at and counted by its reason. The time of a page and how much of it is reading.
- [ ] **Step 4: 2,000 random articles of the Crimean Tatar Wikipedia** by the store alone: what is lacking, by its reason. No request is sent (the run has no network).
- [ ] **Step 5: The figures** go in `docs/research/2026-12-29-wikitext-wikidata.md`.

### Task 6: Documents and review

- [ ] **Step 1:** README, CLAUDE.md's module list, the design's status, `docs/compatibility.md` if the list of artifacts is there.
- [ ] **Step 2: The whole build,** one review by a fresh reviewer, fixes, then the pull request.
