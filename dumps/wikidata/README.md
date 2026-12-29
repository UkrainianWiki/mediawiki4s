# Wikidata's items from its dump

`mediawiki4s-dumps-wikidata` (package `dumps.wikidata`) makes a **store** of the items and properties that chosen wikis use, once, from Wikidata's dump. Pages of
these wikis are then rendered with what they take from Wikidata and without any request. [Its decisions and known gaps](DECISIONS.md) are a list of their own.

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
   merged items: the dump leaves them out. `mediawiki4s-dumps` finds and downloads all three.

## Making a store

```scala
import java.nio.file.Path
import java.time.LocalDate

import sttp.client4.DefaultSyncBackend
import ua.org.wikimedia.mediawiki4s.dumps.tables.*
import ua.org.wikimedia.mediawiki4s.dumps.wikidata.{ItemDump, ItemExtract, ItemStore}
import ua.org.wikimedia.mediawiki4s.dumps.{DatabaseDumps, DumpSource, Http}

val dumps = DatabaseDumps(Http(DefaultSyncBackend()), DumpSource.fromEnv())
val wiki = dumps.latest("crh.wikipedia", Vector(WbcEntityUsageTable))
val wikidata = dumps.latest("www.wikidata", Vector(PageTable, RedirectTable))

val dump = ItemDump.in(Path.of("/data/dumps"), LocalDate.of(2026, 12, 21))
val extract = ItemExtract(dump, Vector(wiki), Vector("crhwiki"), Some(wikidata))
val languages = Vector("crh", "crh-latn", "tr", "mul", "en")
extract.write(Path.of("/data/items"), languages, threads = 8, println(_))

val store = ItemStore.open(Path.of("/data/items"))
println(store.about)
val items = store.of("crhwiki") // an EntitySource, for the renderer
```

- **Several wikis** go into one store, in one pass over the dump; `store.of` gives the pages of each.
- **The languages** are those in which names can be read without the whole item: the wiki's own, those that it falls back to
  ([MediaWiki's list](https://www.mediawiki.org/wiki/Manual:Language#Fallback_languages)), `mul` and `en`. Any other works too, but then each item asked for is
  read whole, so a language that is missing here costs time and no answer.
- **A dump that is still being downloaded** can be read as well, for trying: `ItemDump(path)` takes any file with the day in its name. `store.about.isWhole` then
  says `false`.
- What a page asks and the store cannot know is never told as missing: the call stays as it is written, with the problem `ItemNotKnown`.
