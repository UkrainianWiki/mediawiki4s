# Wikidata's items from its dump

`mediawiki4s-dumps-wikidata` (package `dumps.wikidata`) makes a **store** of the items and properties that chosen wikis use, once, from Wikidata's dump. Pages of
these wikis are then rendered with what they take from Wikidata and without any request. It also packs the dump so that [any item](#any-item-the-dump-with-an-index) is
found in it, for any wiki, and takes [the links between all items](#which-item-has-which-item-as-a-value) and [their dates](#when-who-died-in-a-year) out of it, for analysis. [Its decisions and known gaps](DECISIONS.md) are a list of their own.

## Wikidata's items

`mediawiki4s-dumps-wikidata` (package `dumps.wikidata`) makes a store of the items and properties that chosen wikis use, in one pass over [Wikidata's dump](https://dumps.wikimedia.org/wikidatawiki/entities/), so that pages with what they take from Wikidata are rendered [without asking it](../../wikitext/lua/README.md#running-lua-modules). With the `dumps` of [Database dumps](../README.md#database-dumps):

```scala
import java.nio.file.Path
import java.time.LocalDate
import ua.org.wikimedia.mediawiki4s.dumps.tables.*
import ua.org.wikimedia.mediawiki4s.dumps.wikidata.{ItemDump, ItemExtract, ItemStore}
import ua.org.wikimedia.mediawiki4s.wikitext.wikidata.{Wikidata, WikidataSettings}

val dump = ItemDump.in(Path.of("dumps"), LocalDate.of(2026, 12, 21))
val folder = Path.of("items")
for
  wiki <- dumps.latest("uk.wikipedia", Set(WbcEntityUsageTable))
  // tells which items were merged, which the dump leaves out
  wikidata <- dumps.latest("www.wikidata", Set(PageTable, RedirectTable))
do
  val extract = ItemExtract(dump, Vector(wiki), Vector("ukwiki"), Some(wikidata))
  println(extract.write(folder, Vector("uk", "mul", "en"), 8, println(_)))

val store = ItemStore.open(folder) // close it after the last page
val items = store.of("ukwiki") // an EntitySource
val wikidata = Wikidata(items, WikidataSettings.wikimedia("ukwiki")) // for the Lua modules
```

The dump has over 100 GB, and you download it yourself. How, which languages to name and what a store cannot tell is [below](#what-you-need).

## What you need

1. **The dump**: `wikidata-{yyyyMMdd}-all.json.bz2` from a folder of <https://dumps.wikimedia.org/wikidatawiki/entities/>, over 100 GB. This library does not
   download it. By hand, over one connection and going on where it was cut:

   ```bash
   mkdir -p "$DUMPS/wikidatawiki/entities/20261221" && cd "$DUMPS/wikidatawiki/entities/20261221"
   curl -C - -O https://dumps.wikimedia.org/wikidatawiki/entities/20261221/wikidata-20261221-all.json.bz2
   curl -s https://dumps.wikimedia.org/wikidatawiki/entities/20261221/wikidata-20261221-sha1sums.txt | grep 'all.json.bz2$' | sha1sum -c
   ```

   On Toolforge the dumps are mounted: `DumpSource.Mounted`.
2. **The table `wbc_entity_usage` of each wiki**, which names the items that its pages use, and **Wikidata's own tables `page` and `redirect`**, which tell the
   merged items: the dump leaves them out. `DatabaseDumps` of `mediawiki4s-dumps` finds and downloads all three.

3. **Memory and room.** With the usage of Ukrainian Wikipedia (2.7 million entities) and 5 million merged ones, seven threads were enough with `-Xmx4g`; the process
   took 3.4 GB at most. The store of the whole dump has 10.3 GB, and an open one holds its index, 118 MB.
4. **Time.** Nearly all of it goes into unpacking bzip2: some five hours with seven threads. A dump packed with zstd is read as well. Unpacked by another program into a pipe, from a copy packed with zstd, the
   whole dump took 26 minutes ([the measurement](../../docs/research/2026-12-29-wikitext-wikidata.md)).

## Making a store

The code is [above](#wikidatas-items). `ItemExtract.write` makes the store and tells how far it is; `ItemStore.open` opens it, and
`store.about` tells what it has.

- **Several wikis** go into one store, in one pass over the dump; `store.of` gives the pages of each.
- **The languages** are those in which names can be read without the whole item: the wiki's own, those that it falls back to
  ([MediaWiki's list](https://www.mediawiki.org/wiki/Manual:Language#Fallback_languages)), `mul` and `en`. Any other works too, but then each item asked for is
  read whole, so a language that is missing here costs time and no answer.
- **A dump that is still being downloaded** can be read as well, for trying: `ItemDump(path)` takes any file with the day in its name. `store.about.isWhole` then
  says `false`.
- **Look at what is told**: `Progress.Linked` with no items for a wiki is a sign that Wikidata calls it otherwise.
- What a page asks and the store cannot know is never told as missing: the call stays as it is written, with the problem `ItemNotKnown`.

## Any item: the dump with an index

A store has what some wikis use. `IndexedDump` keeps **the whole dump** on your disk and finds any item, property, or page of any wiki in it, by an index beside it:

```scala
import java.nio.file.Path
import scala.util.Using
import ua.org.wikimedia.mediawiki4s.dumps.tables.*
import ua.org.wikimedia.mediawiki4s.dumps.wikidata.IndexedDump

// dump and dumps as above; these tables tell which items were merged
val tables = dumps.latest("www.wikidata", Set(PageTable, RedirectTable))
val packed = Path.of("wikidata-20261221-all.blocks.json.zst")
// the index is made beside the packed file
println(IndexedDump.make(dump.file, packed, tables, threads = 8, println(_)))

Using.resource(IndexedDump.open(packed)): all =>
  render(all.of("trwiki")) // any wiki, an EntitySource as that of a store
```

`make` packs the text of the dump anew with zstd, in blocks of whole lines, and to the byte: any program for zstd unpacks the file, `ItemDump` reads it, and the
published dump need not be kept. It reads the dump as it is published, one packed with zstd, or one that is not packed.

| | a store | the dump with an index |
|---|---|---|
| has | what the wikis that you named use | everything |
| for | pages of these wikis | a wiki that you did not think of, items that no page uses yet, analysis |
| room | 10 GB for two wikis | 105 GB, and 1.9 GB of index |
| an item | some 0.1 ms | a block has to be unpacked, [below](#the-size-of-a-block) |

**Both together** are best for pages: the store answers what it has, and only the rest is asked of the dump:

```scala
Using.resources(ItemStore.open(folder), IndexedDump.open(packed)): (store, all) =>
  render(store.of("ukwiki").orElse(all.of("ukwiki")))
```

- **Many pages at once:** tell the dump beforehand which items they will ask for, as the table `wbc_entity_usage` names them. Each block is then unpacked once for all of
  them, and what was read stays in memory up to the bounds of `IndexedDump.Settings`:

  ```scala
  all.warm(ids, languages = Vector("uk", "mul", "en"), wikis = Vector("ukwiki"))
  ```

- **All items of a wiki** are `all.itemsOn("ukwiki")`. To read every item of the dump use `ItemDump.fold`, which unpacks nothing twice.
- `all.check()` reads the whole index and compares its checksums, such as after it was copied. Blocks are compared whenever they are read.

### An index made again

An index that is damaged, lost, or of an older version of this library, as `open` or `check` tells, is made again from the packed file alone, which stays as it is:

```scala
println(IndexedDump.index(packed, tables, threads = 8, println(_)))
```

That took 10 minutes for the whole dump on 3 threads, where packing took nearly 2 hours; the disk must read 105 GB for it. The old index stays until the new one is whole. A file that `make` did not pack, such as the published one or one that the program `zstd` packed, is
refused: `make` a packed dump of it. Without the tables of merged entities (`None`) the index says less of what the dump lacks, as with `make`.

### What it needs

- **Memory:** 4 bytes for each number up to the highest of an item, some 600 MB for the whole dump, and besides some blocks for each thread; blocks of 256 MiB on many threads
  take gigabytes. `-Xmx2g` was enough to make the index of the whole dump again on 3 threads with blocks of 1 MiB; packing it was run with `-Xmx4g`, and had 1 GB in use. With the tables of merged entities, memory that is too small for the numbers is told before the dump is read.
- **Disk:** beside the packed file its index, and until that is done the titles once more, some 1.2 GB. The published dump is read meanwhile, so both files need room.

### The size of a block

To read one item, the whole block that has it is unpacked. Small blocks are faster to read from, large ones take less room. `blockSize` of `make` chooses, 1 MiB when it is not
named:

| `blockSize` | the whole dump takes, about | one item | the 125 items of a typical page, together |
|---|---:|---:|---:|
| 256 KiB | 121 GB | 0.6 ms | 60 ms |
| 1 MiB | 105 GB | 1.2 ms | 130 ms |
| 4 MiB | 98 GB | 4.3 ms | 500 ms |

The times are those of one processor core for items that were not read before; the disk comes to that, and `Settings.threads` divides what is asked for together. An item
that is still in memory takes 0.02 ms. The line for 1 MiB was measured with the whole dump of 21 December 2026, whose text has 1.9 TB; the
others were worked out from the first 20 GB of it ([the measurement](../../docs/research/2026-12-29-wikitext-wikidata.md)). To take another size later, `make` the packed file anew from itself.

## Which item has which item as a value

`ItemLinks` answers questions about all items at once: what is an instance of what (P31), a subclass of what (P279), or in which country (P17). One pass over the dump writes
the links of **every property** whose values are items into a folder, and any of them is then read by itself:

```scala
import java.nio.file.Path
import ua.org.wikimedia.mediawiki4s.dumps.wikidata.ItemLinks
import ua.org.wikimedia.mediawiki4s.id.EntityId

val folder = Path.of("wikidata-20261221-links")
println(ItemLinks.make(dump, folder, threads = 6, println(_)))

val links = ItemLinks.open(folder)
val here = links.itemsOn("ukwiki")
// what each item with a page on the wiki is, of any namespace: Q42 has the value Q5
for instanceOf <- EntityId.parse("P31") do
  links.of(instanceOf): (item, value) =>
    if here.contains(item) then println(s"Q$item Q$value")
```

- **The dump** may be the published one or a packed one. With zstd it is far faster to read.
- **Which values:** the best ones, as the query service gives them for `wdt:P31`: the preferred ones, or the normal ones where none is preferred. `others = true` gives the
  normal ones beside a preferred one instead, of which there are few. Deprecated ones, "unknown value" and "no value" are left out, and `links.about.leftOut` counts them: the query service gives a node of its own for an unknown value.
- **In which order:** by the item, then by the value, each link once.
- **What it takes:** the whole dump of 21 December 2026, packed in blocks, took 32 minutes on 3 threads with `-Xmx4g` (the process had 2.7 GB at most), with [the dates](#when-who-died-in-a-year). Its folder has 2.1 GB for 888 million links of
  1,718 properties and the items of 960 wikis, and 0.12 GB for the dates; until the end the links wait beside it in runs, which take about twice as much as the folder, by a small part of the dump, so there must be room for some three times the folder. All 126 million values of P31 are then read in 2.5 seconds, the 5 million of P279 in 0.1.
- `links.properties`, `links.count(property)` and `links.sites` tell what there is, and `links.check()` compares every file with its checksum.

## When: who died in a year

The same pass keeps the dates of **every property** whose values are dates, such as birth (P569), death (P570) or foundation (P571), sorted by their years. With the `links` of above:

```scala
import ua.org.wikimedia.mediawiki4s.dumps.wikidata.ItemNumbers
import ua.org.wikimedia.mediawiki4s.id.EntityId

val dates = links.dates
for died <- EntityId.parse("P570") do
  // everything that died in 1956, people and others, by the item
  dates.in(died, from = 1956, to = 1956): date =>
    if date.isBest then println(s"Q${date.item} ${date.value.month} ${date.isUncertain}")
  // those no more exact than "20th century" or "1950s"
  dates.vague(died)(date => println(s"Q${date.item} ${date.value.precision}"))
  // the dates of these items
  dates.of(died, ItemNumbers.of(Vector(42, 80)))(date => println(date.value.year))
```

- **Which dates:** of a statement its value and whether it is one of the best, as with links; here both ranks are given, and `isBest` tells them apart. `isUncertain` says that the
  statement tells its circumstances (P1480): "circa", "disputed". Other qualifiers are not kept.
- **The year is the written one**, in the date's own calendar, and 1 BCE is -1. Wikidata's query service says another year in two cases: it writes 1 BCE as 0, and moves Julian dates
  to the Gregorian calendar, where one of late December may be in the next year ([its format](https://www.mediawiki.org/wiki/Wikibase/Indexing/RDF_Dump_Format)).
- **A date may be coarse.** `value.precision` says how exact it is. `in` gives dates of a known year only, `vague` the coarser ones, and `monthKnown` and `dayKnown` tell whether the month and the
  day mean anything: a year alone is often written as 1 January.
- **What is not there is not "no date".** `dates.leftOut(property)` counts the statements that gave none: deprecated ones, "unknown value", "no value", other calendars than the
  Gregorian and the Julian, and what is no date.
- **What it takes:** a year is found by reading only the blocks that have it; `vague` and `of` read all dates of the property. The whole dump has 77 million dates of 69 properties in 122 MB. Of the 4.2 million of P570, those
  of 1956 are read in 5 to 90 ms, and the 121,000 vague ones in 0.3 to 0.4 seconds.
- **A folder made before there were dates is refused**: make it again.
