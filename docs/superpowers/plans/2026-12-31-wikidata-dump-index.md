# The Whole Wikidata Dump With an Index Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** any item, property or page title of any wiki, read from a local copy of Wikidata's dump in about a millisecond, as an `EntitySource`.

**Architecture:** the dump packed anew as zstd frames of whole lines, and a folder beside it that tells which frame has which item, title and label. What `ItemStore` already has (numbers, merged entities, hashed names, the meaning of "missing") is used, not written again.

**Tech Stack:** Scala 3, [zstd-jni](https://github.com/luben/zstd-jni) 1.6.0-3 (BSD-2), ScalaTest.

**Spec:** [the whole Wikidata dump with an index](../specs/2026-12-31-wikidata-dump-index-design.md), approved 2026-12-31.

**When:** at once; it touches `dumps/core` and `dumps/wikidata` only. One pull request, tasks 1–6. Task 7 packs the real dump, and needs the owner's word to delete the bzip2 file first.

## Global Constraints

- The packed file is an ordinary zstd file: `zstd -dc` gives the dump back, byte for byte.
- A block is from 64 KiB to 256 MiB of text, 1 MiB when nothing is said; a line longer than a block is a block alone.
- Nothing is told as missing that the source cannot know to be missing: the rules of `dumps/wikidata/DECISIONS.md`, "What is left out", word for word.
- The whole is there or not: folders `.mediawiki4s-*`, renamed at the end, checksums, versions, `DumpError.Damaged` and `NoFile` as the store has them.
- Safe for any number of threads. No thread is left when `make` fails or is interrupted.
- Made-up items in the tests (`MadeItems`); no text of a real item in the repository.
- CONTRIBUTING.md's code style, warnings fatal; decisions and gaps in `dumps/wikidata/DECISIONS.md`.

## Decided here, for the owner to look at

1. **`ItemDump` reads any zstd file**, not only ours: one of a single frame is unpacked on one thread, which is still faster than its lines are read.
2. **The index is mapped from the disk**, not read into the heap: 2.2 GB of which a run touches little. Its checksums are compared by `IndexedDump.check()`, which reads all of it, and not at each opening; what opening compares is the version, the lengths, and the size and last bytes of the dump's file. A block has zstd's own checksum, compared at each read.
3. **Titles of all wikis are sorted wiki by wiki** from raw files on the disk, so that memory holds one wiki at a time.
4. **`orElse` is of `EntitySource`**, in `model`, so that it serves any two sources, the store and the API too.

## Review Focus

- A line that is longer than a block, or as long as the whole block; a dump whose last line has no line end; one that ends in the middle of a line, a frame, or before `]`.
- An index beside another day's dump, or beside one that was packed anew with other blocks.
- Two titles with one hash; a title in a wiki that the dump does not name; an item merged into one that was merged itself.
- 100 threads asking for the same item, which is read once; one that fails while others wait for it.
- The disk full while packing: nothing is left, and the failure says what is wrong.
- `warm` for more than the memory holds: it ends, and the pages are still right.

---

### Task 1: Dumps packed with zstd are read

**Files:**
- Modify: `build.sbt` (zstd-jni for `dumpsCore`'s tests and `dumpsWikidata`), `dumps/core/…/TextParts.scala`, `dumps/wikidata/…/ItemDump.scala`
- Create: `dumps/wikidata/…/ZstdText.scala`
- Test: `ItemDumpSpec`

**Interfaces:**
- `TextParts.ofFile` gets a parameter for other packings, so that `dumpsCore` needs no new library: `packings: Vector[Packing]`, `Packing(start: Array[Byte], open: (InputStream, String, ReadThreads) => TextParts)`
- Produces: `ZstdText.packing: Packing`

- [x] Specs: a dump in one frame, in many, and with a frame cut short gives what the same dump unpacked gives; `isWhole` is `false` for the cut one; bytes that do not unpack in the middle are `Damaged`
- [x] See them fail; write; the specs of bzip2 and of plain text still pass; commit

### Task 2: The dump packed in blocks

**Files:**
- Create: `dumps/wikidata/…/{BlockWriter,Blocks}.scala`
- Test: `BlocksSpec`

**Interfaces:**
- Produces: `BlockWriter(channel, blockSize, level = 9)`, fed with whole lines, packs on the threads and writes in order; `Blocks.read(block: Int): Array[Byte]` from any thread; `Blocks.starts: IArray[Long]`

- [x] Specs: for blocks of 64 KiB and 1 MiB the frames, unpacked one after another, are the text to the byte; each ends with a line; each has its checksum; a line of 3 MiB is a block alone
- [x] A test that runs `zstd -dc` where the program is there, else is cancelled
- [x] Write; commit

### Task 3: The index

**Files:**
- Create: `dumps/wikidata/…/{DumpIndex,DumpIndexWriter,TitlesOfWikis}.scala`
- Test: `DumpIndexSpec`

**Interfaces:**
- Consumes: `EntityCode`, `NameHash`, `EntityNumbers`, `EntityPairs`, `LastNumbers`, `MergedEntities`
- Produces: `DumpIndex.blockOf(code: Int): Option[Int]`, `.titles(site: String): Option[HashedCodes]`, `.labels: HashedCodes`, `.sites: Vector[String]`, `.mergedInto`, `.isMissing`; `HashedCodes.get(hash: Long): Iterator[Int]` over a mapped file

- [x] Specs: every made-up item, title and label is found; what is not there is told by the rules of the store, by the cases of `ItemStoreSpec` run against both
- [x] Damage: a file of the index cut, another version, another dump's index; a changed byte is found by `check()`
- [x] Write; the sites are taken from the lines as they come, without a list; commit

### Task 4: `IndexedDump`

**Files:**
- Create: `dumps/wikidata/…/{IndexedDump,KeptItems}.scala`
- Test: `IndexedDumpSpec`, `caller/ReadIndexedDumpSpec`

**Interfaces:**

```scala
object IndexedDump:
  val UsualBlock: Int = 1 << 20
  final case class Settings(namesKept: Long = 64L << 20, itemsKept: Long = 64L << 20, threads: Int = 4)
  def make(from: Path, to: Path, merged: Option[TableReader], threads: Int,
      told: Progress => Unit, blockSize: Int = UsualBlock): About
  def open(file: Path, settings: Settings = Settings()): IndexedDump
final class IndexedDump extends AutoCloseable:
  def about: About
  def of(site: String): EntitySource
  def warm(ids: Iterable[EntityId]): Unit
  def itemsOn(site: String): Iterator[EntityId]
  def check(): Unit
```

- [x] Specs: the answers are those of an `ItemStore` made from the same dump, for every question of `EntitySource`; a wiki that the dump does not name is an `IllegalArgumentException`
- [x] Items asked for together: those of one block unpack it once (counted), the blocks are read in the file's order
- [x] What is kept: an item asked for twice is read once; the bounds hold; two threads that ask for one item at once read it once, seen by a gate and not by a sleep
- [x] Interrupting `make` leaves no thread and no file; write; commit

### Task 5: One source before another

**Files:**
- Modify: `model/…/item/EntitySource.scala`
- Test: `EntitySourceSpec`, `ItemStoreSpec`

**Interfaces:**
- Produces: `EntitySource.orElse(other: EntitySource): EntitySource`

- [x] Specs: the second is asked only for what the first leaves out, in one question; `Missing` and `None` of the first are answers; a title is asked of the second where the first does not know
- [x] Write; the README of `dumps/wikidata` shows the store before the dump; commit

### Task 6: A part of the real dump, and the documents

- [x] By a script in the cache folder: the first 20 GB of text, packed in blocks of 256 KiB, 1 MiB and 4 MiB (8 GB free on the disk are enough for one at a time): size, time to make, time of an item cold and warm, on 1 and 6 threads; these are the README's table
- [x] The 200 Ukrainian articles and 2,000 random ones, the store before the part: the same HTML as by the store alone; the share of the items in the time, alone and as a batch. When it is over a tenth for a batch, names get a file of their own, by a task that is added here
- [x] README (what it is for, the choice of a block, the store or the dump), `DECISIONS.md`, `CLAUDE.md`, the coverage lists, the note `docs/research/2026-12-29-wikitext-wikidata.md`
- [ ] All tests of `dumps/` and `model`, `examples`, scalafmt, scalafix, `compatCheck`, private strings; independent review; pull request

### Task 7: The whole dump

- [x] **Ask the owner** to delete `wikidata-20261221-all.json.bz2`; until then nothing here is done
- [x] Name the packed file `wikidata-20261221-all.blocks.json.zst`, whose index is the folder `wikidata-20261221-all.blocks.json.zst.index`: beside the published file lies its copy `wikidata-20261221-all.json.zst`, with a file `….json.zst.index` of its own that has nothing to do with ours
- [x] Pack in blocks of 1 MiB, by a script that can be run again, since the power may fail; the text's checksum is the dump's (the text was compared byte by byte with that of the older copy)
- [x] `check()`; 1,000 random items by a script without our code; every item and title of the store against the dump; 200 pages of the Turkish Wikipedia, for which no store was made
- [ ] The figures go into the note and the README; then ask the owner about the older copy (98 GB)
