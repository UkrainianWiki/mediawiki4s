# Wikidata's items from its dump

`mediawiki4s-dumps-wikidata` (package `dumps.wikidata`) makes a **store** of the items and properties that chosen wikis use, once, from Wikidata's dump. Pages of
these wikis are then rendered with what they take from Wikidata and without any request. [Its decisions and known gaps](DECISIONS.md) are a list of their own.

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

val items = ItemStore.open(folder).of("ukwiki") // an EntitySource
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
4. **Time.** Nearly all of it goes into unpacking bzip2: some five hours with seven threads. Unpacked by another program into a pipe, from a copy packed with zstd, the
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
