# Dates in the Prepared Wikidata Facts Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** the dates of every property whose values are times, kept by the links' one pass over Wikidata's dump in the links' folder, so that "who died in 1956" is read in well under a second.

**Architecture:** `TimeValue` in `model` (package `item`) is a date as Wikibase writes it, shared by `dumps/wikidata` and `api/ext-wikibase`. `LineLinks` gives a line's dates beside its links; `ItemLinksWriter` sorts them in runs on the disk and writes `T{property}.bin`, blocks sorted by year then item, with a table of the blocks' first years at the end. `ItemLinks.open(folder).dates` reads them; `links.bin` becomes version 2.

**Tech Stack:** Scala 3.9.0, zstd-jni (in `dumpsWikidata` already), ScalaTest.

**Spec:** [dates in the prepared Wikidata facts](../specs/2026-12-31-wikidata-dates-design.md), approved 2026-12-31 with the answers of its "Decided by the owner".

**When:** after PR #260 (branch `wikidata-links`, the links' library) is merged. Execution starts with `git merge origin/main` on this branch once #260 is on `main`. The plan was written against #260 as it stood on 2026-12-31; a change it receives in review may move the line numbers named below. Task 5 also needs PR 1 of the public domain bot (branch `wikibase-statements`, `StatementValue.Time`) on `main`: merge `origin/main` again before it, and if that PR has not landed when tasks 1–4 are done, stop and ask the owner. The build goes on this branch, so PR #261 holds the design, the plan and the code, as #260 holds the links'.

Paths: `{main}` is `dumps/wikidata/src/main/scala/ua/org/wikimedia/mediawiki4s/dumps/wikidata`, `{test}` the same under `src/test`, `{perf}` is `$XDG_CACHE_HOME/mediawiki4s/perf/2026-12-31-wikidata-dates/` (else `~/.cache/…`), which already has the design's counts.

## Global Constraints

- The year is the one Wikibase writes, in the value's own calendar, 1 BCE is −1; nothing is converted to the Gregorian calendar, and a date coarser than a year keeps its written year and its precision.
- `TimeValue` is in `model`, which depends on no library; its tests live with the other `model` tests in `api/core/src/test` (package `item`).
- Which statements: the main value of statements whose property has the datatype `time`, of items only; best = what `wdt:` gives, others = normal beside a preferred; deprecated, "unknown value", "no value" are left out and counted by property; each date once per item and property.
- Only Gregorian and Julian are kept; another calendar is left out and counted, `before`, `after`, a `timezone` other than 0 are counted and the date kept without them.
- One qualifier bit: `uncertain`, the statement has a P1480. No other qualifier, no reference is read.
- Memory does not grow: dates are sorted in runs on the disk; links and dates together stay within the run size the links have (`ItemLinks.UsualRun`).
- `LinksHead.Version` is 2; a folder of version 1 is refused with "make the links again". The folder is whole or not there; a changed byte is `DumpError.Damaged`, which names files and never a value of the dump.
- Every time property is kept (no list of properties). Names `ItemLinks` and `wikidata-{day}-links` stay unless the owner asks for a rename before the pull request (Task 6).
- No pass over the whole dump without the owner's go (Task 7). Experiments only under `{perf}`. Made-up items in tests. CONTRIBUTING.md's code style; scalafmt and `scalafix --check` pass; decisions and gaps in `dumps/wikidata/DECISIONS.md`.

## Review Focus

- **A Julian date near the year's turn** (`+1700-12-31`, Julian): kept in 1700, given by `in(1700, 1700)` and not by `in(1701, 1701)`. Task 1 and Task 4 tests.
- **A year-precision date written `-01-01` and the same written `-00-00`** in one item: one date (the first statement's), `monthKnown` false. Task 1 (`sameDate`) and Task 2 tests.
- **Years far from now and around 0** (−13798000000, −1, 0, 1): sorted as signed numbers through runs, blocks and the table, a range over the turn of the era gives them in order. Task 3 and Task 4 tests.
- **A time the walk can go over but that is no date it keeps** (another calendar, precision 12, a text `parse` refuses, a value snak without `datavalue`): counted (`otherCalendar`, `unreadable`) and the pass goes on, never `Damaged`. Task 2 test.
- **A changed byte in the table of first years**, which would make `in` skip a block without a word: the table has its own checksum and each block read through it must begin with the table's year. Task 3 and Task 4 tests.

---

### Task 1: `TimeValue` in `model`

**Files:**
- Create: `model/src/main/scala/ua/org/wikimedia/mediawiki4s/item/TimeValue.scala` (`TimeValue`, `Calendar`, `TimePrecision`)
- Test: `api/core/src/test/scala/ua/org/wikimedia/mediawiki4s/item/TimeValueSpec.scala`
- Modify: `model/CLAUDE.md` (the `item` row: "`EntitySource`, the port for items; `TimeValue`, a date as Wikibase writes it")

**Interfaces:**
- Produces:

```scala
final case class TimeValue(year: Long, month: Int, day: Int, precision: Int, calendar: Calendar):
  def yearKnown: Boolean   // precision >= TimePrecision.Year
  def monthKnown: Boolean  // precision >= TimePrecision.Month
  def dayKnown: Boolean    // precision >= TimePrecision.Day
  def sameDate(other: TimeValue): Boolean // year, precision, calendar equal, month and day as far as the precision reaches
object TimeValue:
  val LongestYear: Long = 9999999999999999L // 16 digits, the most Wikibase writes
  def parse(time: String, precision: Int, calendarModel: String): Option[TimeValue]
enum Calendar(val model: String):
  case Gregorian extends Calendar("http://www.wikidata.org/entity/Q1985727")
  case Julian extends Calendar("http://www.wikidata.org/entity/Q1985786")
object Calendar:
  def of(model: String): Option[Calendar]
object TimePrecision: // Wikibase's names, 0 to 11
  BillionYears = 0, HundredMillionYears = 1, TenMillionYears = 2, MillionYears = 3,
  HundredThousandYears = 4, TenThousandYears = 5, Millennium = 6, Century = 7,
  Decade = 8, Year = 9, Month = 10, Day = 11
```

`parse` takes `[+-]` and 1 to 16 digits of year, `-MM-DD`, `THH:MM:SSZ`; month 0–12, day 0–31, day 0 when month is 0; the time of day must be two digits each and is not kept; precision 0–11; a calendar of the two. `-0000` and `+0000` are year 0, kept as written (Wikibase should not write it; the scaladoc says so). Everything else is `None`. The scaladoc of `TimeValue` says the year is in the value's own calendar with 1 BCE as −1, that the query service writes 1 BCE as 0 and moves Julian dates to the Gregorian calendar ([RDF dump format](https://www.mediawiki.org/wiki/Wikibase/Indexing/RDF_Dump_Format)), and that month and day are as written, 0 where "unknown or insignificant" ([Wikibase's JSON](https://doc.wikimedia.org/Wikibase/master/php/docs_topics_json.html)).

- [ ] **Step 1: Write the failing tests** in `TimeValueSpec`:
  - `"TimeValue.parse" should "read every precision from 0 to 11"`: `parse("+1956-11-25T00:00:00Z", p, Gregorian.model)` gives `precision == p` for each `p` in `0 to 11`; `-1`, `12` give `None`.
  - `it should "read years before the era as Wikibase writes them"`: `"-0001-00-00T00:00:00Z"`, 9 → year −1; `"-13798000000-00-00T00:00:00Z"`, 0 → year −13798000000; `"+0000-00-00T00:00:00Z"`, 7 → year 0; 17 digits → `None`.
  - `it should "keep month and day as written, known only to the precision"`: `"+1956-00-00T00:00:00Z"`, 9 → `TimeValue(1956, 0, 0, 9, Gregorian)`; `"+1956-01-01T00:00:00Z"`, 9 → month 1, `monthKnown` and `dayKnown` false, `sameDate` with the former true; `"+1956-11-25…"`, 11 → `dayKnown` true; `"+1900-00-00…"`, 7 → `yearKnown` false.
  - `it should "take a 30 February"`: `"+2001-02-30T00:00:00Z"`, 11 → day 30.
  - `it should "keep a Julian date in its own year"`: `"+1700-12-31T00:00:00Z"`, 11, Julian's model → `TimeValue(1700, 12, 31, 11, Julian)`.
  - `it should "give nothing for another calendar or a text that is no time"`: model `http://www.wikidata.org/entity/Q12138` → `None`, `Calendar.of` of it `None`; `"soon"`, `"1956-11-25T00:00:00Z"`, `"+1956-13-01T00:00:00Z"`, `"+1956-00-05T00:00:00Z"`, `"+1956-11-25"` → `None`.
  - `"sameDate" should "tell two calendars and two precisions apart"`: the same written day Gregorian and Julian → false; `+1956-00-00` at 9 and at 8 → false.
- [ ] **Step 2: Run** `sbt "core/testOnly ua.org.wikimedia.mediawiki4s.item.TimeValueSpec"`; expected: does not compile (no `TimeValue`).
- [ ] **Step 3: Implement** `TimeValue.scala` as the interface says.
- [ ] **Step 4: Run** the same; expected: all pass.
- [ ] **Step 5: Commit** `feat: TimeValue, a date as Wikibase writes it, in model`.

### Task 2: The dates in a line of the dump

**Files:**
- Modify: `{main}/LineLinks.scala:22-23` (`of`), `:33-147` (`Statements`); `{main}/JsonWalk.scala` (after `readNumber`, `:73-76`); `{main}/ItemLinks.scala:137-148` (beside `LeftOut`, the new `DateCounts`); `{main}/ItemLinksWriter.scala:24-33` (`LinksOfPart.add` uses the new `of`, dates ignored until Task 4)
- Test: `{test}/LineLinksSpec.scala`, `{test}/MadeClaims.scala`

**Interfaces:**
- Consumes: Task 1's `TimeValue.parse`, `Calendar.of`.
- Produces:

```scala
private[wikidata] trait LineFound:
  def link(property: Int, value: Int, isBest: Boolean): Unit
  def date(property: Int, value: TimeValue, isBest: Boolean, isUncertain: Boolean): Unit
  def datesLeftOut(property: Int, counts: DateCounts): Unit // once per property that has any
object LineLinks:
  def of(line: ItemLine, found: LineFound): LeftOut // replaces of(line)(use); the links as before
// in object ItemLinks, public:
final case class DateCounts(
    deprecated: Long = 0, unknown: Long = 0, noValue: Long = 0, // left out
    otherCalendar: Long = 0, unreadable: Long = 0,              // left out
    before: Long = 0, after: Long = 0, timezone: Long = 0       // kept, without that field
):
  private[wikidata] def and(more: DateCounts): DateCounts
// in JsonWalk:
def integer(): Option[Long] // goes over any value; its number when it is an integer that fits a Long
// in MadeClaims (tests):
def time(written: String, precision: Int, calendar: Calendar = Calendar.Gregorian, more: String = ""): String // a snak with "datatype":"time"
val Uncertain: String // ","qualifiers":{"P1480":[…]}", for `statement`'s `more`
```

A statement is a date's when its main snak's `datatype` is `time`. Of a `value` snak, the `datavalue` of type `time` gives `time`, `precision`, `calendarmodel`, `before`, `after`, `timezone`; whatever of it `parse` refuses, a missing `datavalue` or one of another type, is `unreadable`, or `otherCalendar` when only the calendar is another, and the walk goes on. JSON the walk cannot go over stays `DamagedLine`, as for links. The ranks are the links' rule: a preferred statement of any kind makes the normal ones others. Dates are distinct by `sameDate`, the first statement's kept; one of both ranks is a best one; the uncertain bit of the date kept is set when any statement of that date has P1480. A statement's `qualifiers` field is looked into for the key `P1480` alone; P1480 in a reference or a text is nothing.

- [ ] **Step 1: Write the failing tests** in `LineLinksSpec` (its `read` helper collects links and dates by a `LineFound`; the present specs keep their assertions on links):
  - `"The dates of an item" should "be the best where they are preferred, or where none is"`: a preferred and a normal P570 → `(570, 1956…, best)`, `(570, 1955…, not best)`; two preferred → both best.
  - `they should "be there once"`: the same date twice → once; `+1956-01-01` and `+1956-00-00` at precision 9 → one, month 1 (the first); the same day Gregorian and Julian → two.
  - `they should "have no best one beside a preferred unknown value"`: a normal date and a preferred `somevalue` → the date not best, `DateCounts(unknown = 1)` for 570.
  - `they should "say whether a P1480 makes them uncertain"`: P1480 in `qualifiers` → `isUncertain`; P1480 only in `references` → not.
  - `"What is no date" should "be counted by property"`: deprecated, `somevalue`, `novalue`, calendar Q12138, precision 12, time `"soon"`, a value snak without `datavalue` → no date; `DateCounts(deprecated = 1, unknown = 1, noValue = 1, otherCalendar = 1, unreadable = 3)`; a date with `"before":1,"after":2,"timezone":60` is given and counted `before = 1, after = 1, timezone = 1`; links' `LeftOut` stays all 0.
  - `"A datatype of time" should "mislead nobody inside a text or a reference"`: `"datatype":"time"` in a label and in a reference of a link statement → no date, no count, the link given.
  - `"The dates of 1,000 items" should "be those of a reader of the whole JSON"`: the 1,000-item spec draws times too (random year −2000…2026, precision 7–11, both calendars, P1480 sometimes) and `byTree` reads them by ujson with the same rule.
- [ ] **Step 2: Run** `sbt "dumpsWikidata/testOnly ua.org.wikimedia.mediawiki4s.dumps.wikidata.LineLinksSpec"`; expected: does not compile.
- [ ] **Step 3: Implement** `LineFound`, `DateCounts`, `JsonWalk.integer`, the date path of `Statements`; `LinksOfPart` implements `LineFound` with `date` and `datesLeftOut` doing nothing yet.
- [ ] **Step 4: Run** the spec, then `sbt dumpsWikidata/test`; expected: all pass.
- [ ] **Step 5: Time the walk on one frame** with `{perf}/src/LineTime.scala` (copied from the links' perf folder, counting dates too) and `{perf}/linetime.sh`, on the frame the links' ledger names, before and after the change, compiled the same way. Write MB/s of both into `{perf}/README.md` and the design's "Time" paragraph. If the walk with dates is more than a fifth slower, stop and report to the owner before Task 3.
- [ ] **Step 6: Commit** `feat: the dates of a line of Wikidata's dump, beside its links`.

### Task 3: Blocks of dates, and their runs on the disk

**Files:**
- Create: `{main}/DateBlocks.scala` (`DateRecord`, `DateWriter`, `DateReader`, `DateBlocks`), `{main}/DateRuns.scala`
- Modify: `{main}/SortedRuns.scala` (`held: Int` public to the package; `writing`, `Place`, `Run`, `FastLevel` shared with `DateRuns` by `private[wikidata]` in its companion)
- Test: `{test}/DateBlocksSpec.scala`, `{test}/DateRunsSpec.scala`

**Interfaces:**
- Consumes: Task 1's `TimeValue`, `TimePrecision`, `Calendar`.
- Produces:

```scala
private[wikidata] object DateRecord: // all of a date but its year, sorted as the item, then the rest
  def rest(item: Int, value: TimeValue, isBest: Boolean, isUncertain: Boolean): Long
  // item << 32 | month << 16 | day << 8 | flags; flags: precision (bits 0-3), Julian 4, best 5, uncertain 6
  def item(rest: Long): Int
  def value(year: Long, rest: Long): TimeValue
  def isBest(rest: Long): Boolean
  def isUncertain(rest: Long): Boolean
  def isValid(rest: Long): Boolean // item > 0, month <= 12, day <= 31, precision <= 11, no other bit
private[wikidata] final class DateWriter(out: BulkOutput, level: Int, together: Int = DateBlocks.Together):
  def add(year: Long, rest: Long): Unit // each (year, rest) more than the one before
  def end(): Unit
  def length: Long
  def starts: Vector[DateBlocks.Start] // the place and the first year of each block written
private[wikidata] final class DateReader(file: Path, open: RandomAccessFile, from: Long, until: Long):
  def next(): DateBlocks.Block // empty at `until`; an interrupt ends it
  def end: Long
private[wikidata] object DateBlocks:
  val Together: Int = 1 << 16
  final case class Start(place: Long, year: Long)
  final case class Block(years: Array[Long], rests: Array[Long])
  def writeTable(out: BulkOutput, starts: Vector[Start]): Unit
  def readTable(file: Path, open: RandomAccessFile, from: Long, until: Long): Vector[Start]
private[wikidata] final class DateRuns(folder: Path) extends AutoCloseable:
  def add(property: Int, year: Long, rest: Long): Unit
  def held: Int
  def end(): Unit // writes what waits to a run `dates-{n}`
  def properties: Vector[Int]
  def merged(property: Int)(use: (Long, Long) => Unit): Unit // sorted by year, then rest
```

A block is as a `PairWriter`'s: its count, its packed length, a zstd frame (`BlockFrame.packed`, with its checksum). In the frame, in columns: the first year (zigzag, seven bits a byte), the following years' differences, the items' differences (from 0 at each new year), then the months, the days and the flags, a byte each. The reader requires each (year, rest) more than the one before, also across blocks, `isValid`, and years within `TimeValue.LongestYear`; anything else is `DumpError.Damaged` naming the file and the byte where the block begins. The table, after the last block: each start's place and year, their number, and a CRC32 of these bytes; `readTable` requires its checksum, places rising from 0 to the end of the blocks, years not falling. `DateRuns` holds by property, by year, an `ArrayBuilder.ofLong` of rests, so a waiting date takes 8 bytes; its runs are written by a `DateWriter` at `FastLevel`, without a table.

- [ ] **Step 1: Write the failing tests**:
  - `DateBlocksSpec`: `"A block of dates" should "give back what was written, also over many blocks"` (blocks of 3; years −13798000000, −1, 0, 1, 1956, `TimeValue.LongestYear`; one year over a block's border; several dates of one item in one year); `"The table" should "find the blocks of each year"` (`starts` read back equal; their years the first of each block); `"A changed byte" should "be Damaged, in a block or in the table"` (each byte of a small file flipped: `DateReader` or `readTable` throws `DumpError.Damaged`, the message names the file); `"DateRecord" should "keep every field"` (round trip of `rest`/`value` for every precision, both calendars, both bits, item `Int.MaxValue`).
  - `DateRunsSpec`: `"Dates" should "come out of the runs sorted by property, year and item, however many runs they take"` (10,000 random dates of 3 properties, `end()` every 700, against the sorted input); `"A property" should "be told only when it has dates"`.
- [ ] **Step 2: Run** `sbt "dumpsWikidata/testOnly ua.org.wikimedia.mediawiki4s.dumps.wikidata.DateBlocksSpec ua.org.wikimedia.mediawiki4s.dumps.wikidata.DateRunsSpec"`; expected: does not compile.
- [ ] **Step 3: Implement** as the interface says.
- [ ] **Step 4: Run** the same, then `SortedRunsSpec`; expected: all pass.
- [ ] **Step 5: Commit** `feat: blocks of dates sorted by year, and their runs on the disk`.

### Task 4: The dates in the links' folder

**Files:**
- Create: `{main}/ItemDates.scala` (`ItemDates`, `ItemDate`)
- Modify: `{main}/ItemLinks.scala` (`About` `:119-126`, `Progress` `:151-159`, `make` `:180-209`, `open` `:218-221`, `ItemNumbers` `:224-227`, `LinksHead` `:230-338`); `{main}/ItemLinksWriter.scala` (`LinksOfPart` `:15-70`, `ItemLinksWriter` `:79-168`)
- Test: `{test}/ItemDatesSpec.scala`, `{test}/ItemLinksSpec.scala` (its `Progress.Reading` and version cases), `dumps/wikidata/src/test/scala/ua/org/wikimedia/caller/ReadDatesSpec.scala`

**Interfaces:**
- Consumes: Task 2's `LineFound`, `DateCounts`; Task 3's `DateRecord`, `DateWriter`, `DateReader`, `DateBlocks`, `DateRuns`, `SortedRuns.held`.
- Produces:

```scala
final class ItemLinks: def dates: ItemDates
final case class About(…, dates: Long, datesLeftOut: DateCounts, isWhole: Boolean) // dates: kept, both ranks; best and others stay the links'
enum Progress: case Reading(bytes: Long, size: Long, entities: Long, links: Long, dates: Long)
object ItemNumbers: def of(items: IterableOnce[Int]): ItemNumbers // a number below 1 is an IllegalArgumentException
final case class ItemDate(item: Int, value: TimeValue, isBest: Boolean, isUncertain: Boolean)
final class ItemDates: // any number of threads
  def properties: Vector[EntityId]                       // those with any date
  def count(property: EntityId, others: Boolean = false): Long
  def leftOut(property: EntityId): DateCounts
  def in(property: EntityId, from: Long, to: Long)(use: ItemDate => Unit): Unit // yearKnown dates, written year in [from, to], by year then item
  def vague(property: EntityId)(use: ItemDate => Unit): Unit                    // the others, of all years, same order
  def of(property: EntityId, items: ItemNumbers)(use: ItemDate => Unit): Unit   // the file read through
// private[wikidata]: make(dump, folder, threads, told, together, dateBlock: Int)
```

`ItemDate` carries the uncertain bit, which the design's `(Int, TimeValue, Boolean)` had no place for. An id that is no property's is an `IllegalArgumentException`, as in `ItemLinks.of`; a property without dates gives nothing, `from > to` nothing.

`links.bin` of version 2, in this order: version; day; entities; the links' four left-out counts; whole; the number of entries; each entry: property, kind (1 items, 2 times), best, others, then for kind 1 `othersFrom` and for kind 2 the place of the table and the eight `DateCounts`, then length and checksum of the file; the sites as now; the checksum. Another kind or version is refused ("make the links again"). `T{property}.bin` is the property's blocks (both ranks, the rank a flag) and the table; `in` reads the table, takes the blocks from the last whose first year is not above `from` until a year above `to`, and requires each block's first year to be the table's. The writer ends the runs of links and of dates together when `runs.held + dates.held` reaches `together`, so memory stays as it is. `About.best` and `others` count links alone.

- [ ] **Step 1: Write the failing tests** in `ItemDatesSpec` (made-up items as `ItemLinksSpec` makes them, with `together = 100`, `dateBlock = 50`):
  - `"The dates of a dump" should "come out by year and item, each once, however many runs and blocks they take"`: 2,000 items with random P569 and P570 (years −50…2026, precision 7–11, both ranks, both calendars, P1480 sometimes); `in(P570, Long.MinValue, Long.MaxValue)` equals the expected `yearKnown` ones sorted by (year, item, rest); `count` best and others.
  - `"A range of years" should "give the dates of its written years, also at a block's border"`: for the years at every 50th expected date, `in(y, y)` and `in(y - 1, y + 1)` equal the filter; `in(10, -10)` gives nothing; `in(-10, 10)` gives the dates around the era's turn in order.
  - `"A Julian date" should "stay in its written year"`: `+1700-12-31` Julian in `in(1700, 1700)`, not in `in(1701, 1701)`.
  - `"Vague dates" should "be given apart, of all years"`: `vague(P570)` equals the expected precision ≤ 8 ones.
  - `"The dates of some items" should "be those of the items asked"`: `of(P570, ItemNumbers.of(…))` equals the filter; `ItemNumbers.of(Vector(0))` throws.
  - `"What is left out" should "be counted by property and for the dump"`: `leftOut(P570)` and `about.datesLeftOut` equal the made-up counts.
  - `"Links and dates" should "not mix"`: an item with P31 links and P570 dates: `links.properties` has P31 alone, `dates.properties` P570 alone; `about.best` counts the link; `Progress.Reading(…, links = 1, dates = 1)`.
  - `"A damaged folder" should "be told for dates too"`: each `T*.bin` cut, a byte flipped at 15 places, deleted → `Damaged` or `NoFile` from `open`, `in`, `vague`, `of` or `check()`; a byte flipped inside the table → `in` of any year throws `Damaged`.
  - `"A folder of version 1" should "be refused"`: a `links.bin` that begins with 1 → `DumpError.Damaged` whose text has "make the links again".
  - `ReadDatesSpec` (package `ua.org.wikimedia.caller`, public names only): `"A program" should "list who died in a year"`: three made-up humans with P570 1956 (one Julian, one uncertain) and one 1957; `in(P570, 1956, 1956)` gives the three with their bits.
  - `ItemLinksSpec`: `"How far it is"` expects `Reading(…, dates = 0)`; the damage spec's file count is unchanged.
- [ ] **Step 2: Run** `sbt "dumpsWikidata/testOnly ua.org.wikimedia.mediawiki4s.dumps.wikidata.ItemDatesSpec ua.org.wikimedia.caller.ReadDatesSpec"`; expected: does not compile.
- [ ] **Step 3: Implement**: `LinksOfPart` keeps dates in three builders (property, year, rest) and the left-out counts by property; `ItemLinksWriter.add` passes those of items not seen before to `DateRuns` and sums the counts; `finish` writes `T{property}.bin` (`DateWriter` at `BlockFrame.UsualLevel`, then `DateBlocks.writeTable`); `LinksHead` version 2; `ItemDates` as the interface says.
- [ ] **Step 4: Run** `sbt dumpsWikidata/test`; expected: all pass.
- [ ] **Step 5: Commit** `feat: the dates of every time property in the links' folder`.

### Task 5: `StatementValue.Time` takes `TimeValue`

Needs `wikibase-statements` on `main` (see "When").

**Files:**
- Modify: `api/ext-wikibase/src/main/scala/ua/org/wikimedia/mediawiki4s/wikibase/model/Statements.scala` (as on `wikibase-statements`: `Time` `:15-19`, `TimePrecision` `:44-51` removed, `year` `:78-87` removed, `time` `:174-180`); `api/README.md` (the statements example); `examples/src/main/scala/ua/org/wikimedia/mediawiki4s/examples/Tiers.scala` (`statements()`, the same code); `api/ext-wikibase/CLAUDE.md` (the statements line)
- Test: `api/ext-wikibase/src/test/scala/ua/org/wikimedia/mediawiki4s/wikibase/model/StatementsSpec.scala`

**Interfaces:**
- Consumes: Task 1's `TimeValue.parse`, `TimePrecision`, `Calendar`.
- Produces: `case Time(value: TimeValue)`; `TimePrecision` is `ua.org.wikimedia.mediawiki4s.item.TimePrecision`; the year of a value is `time.value.year` where `time.value.yearKnown`. A time whose fields are there but that `parse` refuses (another calendar, a text that is no time) is `StatementValue.Other("time")`; one without `time`, `precision` or `calendarmodel` still fails the entity, as now.

- [ ] **Step 1: Change the tests**: `"read a time with its precision"` expects `Time(TimeValue(1956, 11, 25, TimePrecision.Day, Calendar.Gregorian))`; `"give no year for a decade"` becomes `value.yearKnown` false at 8, true at 9; `"read a BCE year"` → `value.year == -44`; `"give no year for a time it cannot read"` becomes `"call a time it cannot read Other"` (`"soon"` and calendar Q12138 → `Other("time")`); `"read qualifiers"` expects `Time(TimeValue(1937, 0, 0, 9, Gregorian))`.
- [ ] **Step 2: Run** `sbt "extWikibase/testOnly ua.org.wikimedia.mediawiki4s.wikibase.model.StatementsSpec"`; expected: does not compile.
- [ ] **Step 3: Implement**; the README example and `Tiers.statements()` give `time.value.year` for `time.value.yearKnown`, with `import ua.org.wikimedia.mediawiki4s.item.TimeValue` where needed and no import of `Statements.year`.
- [ ] **Step 4: Run** the spec, then `sbt "examples/testOnly ua.org.wikimedia.mediawiki4s.examples.DocSnippetsSpec"`; expected: all pass.
- [ ] **Step 5: Commit** `feat: StatementValue.Time is a TimeValue`.

**What follows in the public domain bot** (branch `public-domain-bot`; its code is not planned here, and it has none of it yet, only its plan): its Task 1 text (`case Time(time, precision, calendar)`, `TimePrecision`, `extension year: Option[Int]`) is what Task 5 replaces; its Task 2 (`Term`) compares precisions with `TimePrecision.Year`, now imported from `item`, and its `DeathDate(year: Int, precision: Int)` may become a `TimeValue` (a year is a `Long`); its Task 4 (`Facts.people`, the best P570 with its precision) reads `time.value` in place of `time.year`; its "Later steps" (the Wikidata candidates) read `ItemLinks.open(folder).dates.in(P570, Y − 71, Y − 71)` and `vague`, with `ItemDate.isUncertain` as a reason for review.

### Task 6: The same dates as a reader without our code, and the documents

**Files:**
- Create in `{perf}`: `truth.py` (the links' `truth.py` with times added), `frames.sh` (the links' `frames.sh` on the same 20 places), `src/Dates.scala` (dumps a folder's dates as text lines), `README.md` lines for each
- Modify: `dumps/wikidata/README.md` (a section "When an item's dates are", after the links' section), `examples/src/main/scala/ua/org/wikimedia/mediawiki4s/examples/WikidataStore.scala` (`dates(links)`, the README's code), `dumps/wikidata/DECISIONS.md` (a section "The dates"), `dumps/wikidata/CLAUDE.md` (the `ItemLinks` line names `ItemDates`, `DateRuns`), `docs/research/2026-12-29-wikitext-wikidata.md` (the figures of Task 2 step 5 and of this task)

- [ ] **Step 1: Compare on the 20 places** of 214,715 items that the links' review used, read from the packed dump by `pieces.py`, never the whole: `truth.py` writes each date as `property item year month day precision calendar best uncertain` and the counts by property; `frames.sh` makes a folder of those items with the branch's classes and dumps its dates and counts by `Dates.scala`; expected: `cmp` of the sorted lines is silent and the counts equal. A difference is explained in the ledger or fixed, with a spec for it.
- [ ] **Step 2: Write the documents**: the README section (one pass gives links and dates together; which dates; the year as written, the query service's two differences; `in`, `vague`, `of`; the folder made before is made again; sizes from Step 1, scaled with the design's caveat); `DECISIONS.md` (the year as written and not converted; a year a `Long`; only two calendars; the uncertain bit and no other qualifier; one file sorted by year, no second by item; the table's own checksum; unreadable and other calendars counted, never `Damaged`; dates and links share the run size; version 2 refuses version 1); `model/CLAUDE.md` is done in Task 1.
- [ ] **Step 3: Ask the owner** whether `ItemLinks` and `wikidata-{day}-links` are renamed in this pull request (the design leaves it open); without an answer they stay and the pull request says so.
- [ ] **Step 4: Run all checks**: `sbt scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check" test`, `sbt compatCheck`; expected: all pass. Then an independent review of the whole branch, its findings fixed.
- [ ] **Step 5: Commit and push** `docs: the dates in the prepared Wikidata facts`; PR #261's description gets the code's summary. Merging waits for the owner's approval.

### Task 7: The folder of the whole dump, and the query service (the owner's go)

A pass over the whole dump: 31 minutes on 3 threads on a quiet computer, some four hours on a busy one. **Run it only when the owner says so**, after Task 6, with `nice`, by a script in `{perf}` that can be started again.

- [ ] **Step 1: Make the folder** of the dump of 2026-12-21 (the packed `.blocks.json.zst`) on the second disk, `-Xmx4g`, 3 threads; record time, memory, the size of `T*.bin` all together and of P569, P570, P571, P577, and the times of `in(P570, 1956, 1956)`, `vague(P570)` and `of(P570, …)` for the items of ukwiki. Expected: the `P*.bin` and `*.items.bin` files equal those of the folder of version 1 byte for byte (the links' layout is unchanged); `links.bin` differs.
- [ ] **Step 2: Compare with the query service**: the humans (`wdt:P31 wd:Q5`) whose best P570 has a written year 1956 and a precision of a year or finer, from the folder, against the service's `wdt:P570` in 1956 (with the project's User-Agent; a contact only from `MEDIAWIKI4S_USER_AGENT` on the command). Each difference is explained by an edit after the dump's day (the item's history), by a Julian date near the year's turn, or written down as a fault in `DECISIONS.md`.
- [ ] **Step 3: Write the figures** in the README, the research note and the design's "How much it is"; commit and push. The old folder of version 1 is deleted only by the owner.
