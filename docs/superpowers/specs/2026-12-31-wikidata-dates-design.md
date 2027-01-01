# Dates in the prepared Wikidata facts

Status: approved 2026-12-31, built 2027-01-01 ([the plan](../plans/2026-12-31-wikidata-dates.md)); the whole dump was read on 2027-01-01 ([what was measured](../../research/2026-12-29-wikitext-wikidata.md)). It follows [the links between Wikidata's items](2026-12-31-wikidata-facts-design.md), whose "Open, for the owner" left dates for when a report needs them. The public domain lists bot (branch `public-domain-bot`, its design's "Later steps") is that report.

## Why

The public domain lists bot asks for every human whose date of death (P570) is in a year, with the precision of each date. The topics and metrics bots will ask the like of births (P569) and foundations (P571). Wikidata's query service answers it, but cuts long answers and knows only today. A pass over the whole dump answers it from the dump's day, but one pass takes 31 minutes on 3 threads on a quiet computer, and was going at about four hours when the computer was busy (2.1 of 105 GB in five minutes, load 35). The owner does not want that for each run (2026-12-31).

The links' folder is already made in one pass per dump, and that pass already walks every statement of every item. **Goal:** the dates of every property whose values are times, kept by that same pass in the same folder, so that "who died in 1956" is read in well under a second, for any year, by any bot.

**Not goals:** a conversion between calendars; qualifiers but one bit (below); references; spans of years for dates coarser than a year; a fresher state than the dump's.

**What would make it a failure:** a date put in another year than Wikidata writes it, without a word (a Julian date moved to the Gregorian calendar, a century read as a year); a date the dump has and an answer leaves out without counting it.

## How much it is

Counted on the links work's sample (90,610 real items at ten places of the dump of 2026-12-21, scripts in `$XDG_CACHE_HOME/mediawiki4s/perf/2026-12-31-wikidata-dates/`). The places are not drawn at random and scholarly articles weigh much in them, so the counts of the whole, the sample's times 1,356, are rough:

| | sample | whole, about |
| --- | ---: | ---: |
| humans (P31 = Q5) | 9,572 | 13 million |
| statements of P569, P570 | 4,905, 3,146 | 6.6 and 4.3 million |
| of P577 (publication) | 45,970 | 62 million |
| all statements whose value is a time, of 31 properties | 58,121 | 79 million |

Of P570's values: 53% have the precision of a year, 45% of a day, 1% of a month and 0.6% coarser (decade, century). 1.4% are Julian. 21 of 3,146 are "unknown value", 6 deprecated. 387 items have two or more P570 that are not deprecated, a seventh of the humans with one. 21 carry P1480 (sourcing circumstances: "circa", "disputed"), 26 the bounds P1319/P1326. `before` and `after` are 0 everywhere, `timezone` in 16 values of 58,121; no year needed more than 8 digits, but Wikibase allows the age of the universe (13.8 thousand million years), so a year is a `Long`.

**Size**, reckoned by packing made-up dates in the layout below (the sample's values, items spread over the whole dump's numbers, blocks of 65,536, zstd level 3): 2.64 bytes a date, 11 MB for P570 and 18 MB for P569; all time properties some 200 to 300 MB, if P577's days pack as these do, a tenth of the links' 2.1 GB.

**Time** added to the pass: the walk reaches each time value already and skips it; reading one is a short text and three numbers, 79 million of them beside 888 million links. Measured on 2027-01-01 on 150 MB from ten places of the sample (8,016 items, 4,529 dates), one thread, in turns with the walk without dates on a computer with other work: 543 to 684 MB/s with dates and 607 to 670 without, which is no difference that can be told.

## Approaches

| | For | Against |
| --- | --- | --- |
| **1. Dates in the links' pass and folder** (chosen) | no pass of its own: the 31 minutes, or four hours on a busy computer, are paid once per dump for links and dates together; one folder to make and keep; the format has the slot | the links' format changes (version 2), and a folder made before is made again |
| 2. A pass of its own, `ItemDates.make` | the links' code stays as it is | the whole pass again for each dump; two folders of one dump to keep in step |
| 3. P569 and P570 only, in a small file for the bot | least code | the next property is another pass; useless to the other bots |
| 4. The query service, cached by the bot | no pass | its cut answers and today's state, which the bot is to be checked against, not built on |

A pass of its own (2) costs nothing to the links, but every dump then needs two passes over 105 GB, and the slow one decides when a bot can run: on a busy computer that is half a day. The rule for which properties is that of the links: every property whose values are of the type `time`, so a bot that asks for P571 or P585 next finds it there.

## The design

**Which statements.** The main value of each statement of an item whose property has the datatype `time`. Ranks as in the links: the *best* ones are those of `wdt:` (the preferred ones, or the normal ones where none is preferred), the *others* are the normal ones beside a preferred one. Deprecated ones, "unknown value" and "no value" are left out and counted by property, as the links count theirs. A value is kept once per item and property, as a link is. Only items' statements, as with links.

**What a date keeps** (a new type `TimeValue` in `model`, package `item`, beside `EntitySource`, so that `dumps/wikidata` and `api/ext-wikibase` share it without a JSON library):

```scala
final case class TimeValue(year: Long, month: Int, day: Int, precision: Int, calendar: Calendar)
enum Calendar { case Gregorian, Julian }
object TimeValue:
  def parse(time: String, precision: Int, calendarModel: String): Option[TimeValue]
```

- **The year as Wikibase writes it**, in the value's own calendar and with the historical numbering: 1 BCE is −1, there is no year 0. The query service writes 1 BCE as 0 and converts Julian dates to the proleptic Gregorian calendar ([RDF dump format](https://www.mediawiki.org/wiki/Wikibase/Indexing/RDF_Dump_Format)), so a Julian date in the last days of a year may be in the next year there. That is said in the scaladoc and the README, and nothing is converted: a caller that wants the service's year converts, knowingly.
- **Month and day** as written, 0 where they are "unknown or insignificant" ([Wikibase's JSON](https://doc.wikimedia.org/Wikibase/master/php/docs_topics_json.html)). `TimeValue` gives them only to the precision: `monthKnown` and `dayKnown` say whether the precision reaches them, so a year-precision `+1956-01-01` is not read as 1 January.
- **Precision** 0 to 11, as written, with named constants (`TimePrecision`, which moves from `api/ext-wikibase` to `model`). A date coarser than a year keeps its written year and its precision, and says no more: "+1900, century" is written for the 19th and for the 20th century alike, so a span of years is not the library's to choose.
- **Calendar** Gregorian or Julian, the two that Wikibase supports; the enumeration is closed, as a date of another calendar is not kept. Another calendar item, `before`, `after` and a `timezone` other than 0 are counted (`About.dates`); a date with another calendar is left out, the others are kept without their unused fields.
- **One qualifier bit:** `uncertain`, when the statement has any P1480 (sourcing circumstances). A death "circa 1956" is then a reason for review in the bot, not a fact. Other qualifiers are not read.

**The file** `T{property}.bin` beside the links' `P{property}.bin`: the dates of one property sorted by year, then item, then the rest, in blocks of 65,536, each block in columns (the years' differences, the items' differences within a year, then a byte for month, day, and precision with calendar, rank and the bit), packed with zstd and its checksum, as the links' blocks are. The first year of each block stands at the end of the file, so a year is found by unpacking only the blocks that hold it. In `links.bin` such a property has the kind 2, "times", in the slot that now always says 1 (`ValuesAreItems`), with its counts of best and others; the left-out counts get their own by property. `LinksHead.Version` becomes 2: a folder of version 1 is refused with "make the links again", as now.

**The pass** is `ItemLinks.make` as it is: `LineLinks` gives times too, the writer sorts them in runs on the disk as it sorts links (16 bytes a date in a run, so a run of dates holds half as many as one of links, and memory stays as it is), and `Progress.Reading` counts dates beside links.

**The lookups**, on the same folder, items as their numbers as in the links:

```scala
val dates = ItemLinks.open(folder).dates
dates.properties                                   // those with a time value
dates.count(property)
dates.in(property, from = 1956L, to = 1956L)(use: (Int, TimeValue, Boolean) => Unit)
dates.vague(property)(use)                         // the dates coarser than a year
dates.of(property, items: ItemNumbers)(use)        // the dates of these items
```

- `in` gives the dates of a precision of a year or finer whose written year is in the range, sorted by year and item, both ranks, with whether the date is one of the best (as `LineLinks` tells it); a caller that wants `wdt:` takes those. A range of one year reads one or two blocks: milliseconds.
- `vague` gives those coarser than a year, of all years: for P570 some 25 thousand. The bot shows them as "death date too vague" if their written year is near; how near is the bot's.
- `of` reads the property's file through and keeps those of the items asked: P570 is some 70 blocks, well under a second. A second file sorted by item was weighed and left out: it would double the size for a question that is fast enough.
- What the folder does not know is left out of the answers, never told as "no date": an item without P570 in the dump has nothing in `of`, and the bot says "no death date in the dump of {day}".

**`api/ext-wikibase`.** PR 1 of the public domain work (branch `wikibase-statements`, being built) has `StatementValue.Time(time: String, precision: Int, calendar: String)`. It takes `TimeValue` in this design's pull request: `Time(value: TimeValue)`, read by the same `TimeValue.parse`, and `Statements.year` becomes `value.year`. The compatibility baseline is empty until the first release, so it breaks no promise. The bot then reads a date from the API and from the folder as one type.

**Places' countries** need nothing new: P17, P19, P20 and P27 are links already.

## Order

After #260 (the links' library) is merged. It need not wait for the second links pull request (the topics tool): that one makes its folders from made-up items in its tests, and only meets this one in `README.md` and `DECISIONS.md`. One pull request: `TimeValue` in `model`, the dates in `dumps/wikidata`, `ext-wikibase`'s `Time` taking the type, and the documents. The bot's use of it is the bot's own pull request. A folder of the dump of 2026-12-21 made before then is made once more, 31 minutes on a quiet computer.

## How it is checked

- `TimeValue.parse`: every precision 0 to 11, BCE (−0001, −13798000000), month and day 00, a day 30 of February (Wikibase allows it), Julian, another calendar, a text that is no time.
- `LineLinks` on made-up items: a preferred and a normal date of one property; two preferred; the same date twice; the same day in both calendars, which are two dates; a preferred "unknown value"; a deprecated one; a P1480 qualifier; `"datatype":"time"` inside a text or a reference.
- The folder: dates come out sorted, each once; a year at a block's border; a range over many blocks; damage as for links.
- A script without our code (the sample's `truth.py` with times added) on the 214,715 items of 20 places that the links' review used: the same dates and counts.
- Against the query service: the humans who died in 1956 (P570 year 1956), with what differs explained by edits after the dump's day, by Julian dates near the year's turn, or written down as a fault.

## Decided by the owner (2026-12-31)

The design was approved with these answers:

- **Every time property** is kept, as the links keep every property: 200 to 300 MB is affordable, and a list would be an arbitrary cut.
- **The P1480 bit is kept now.** The bounds P1319 and P1326 of an "unknown value" date wait until a list asks for them.
- **`TimeValue` comes with this pull request,** which then changes `StatementValue.Time` of `api/ext-wikibase` to use it: the bot is being built on the first form, and nothing is released yet.
- **The names `ItemLinks` and `wikidata-{day}-links` stay for now;** a rename is settled in this pull request if it is wanted.
