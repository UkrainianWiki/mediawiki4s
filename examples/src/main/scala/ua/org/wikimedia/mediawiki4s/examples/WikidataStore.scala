package ua.org.wikimedia.mediawiki4s.examples

import java.nio.file.Path

import ua.org.wikimedia.mediawiki4s.dumps.wikidata.{IndexedDump, ItemDump}
import ua.org.wikimedia.mediawiki4s.dumps.{DatabaseDumps, TableReader}
import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.item.EntitySource
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaExtension

/** The snippets of `dumps/wikidata/README.md`. Compiled, never run. */
object WikidataStore:

  def make(dumps: DatabaseDumps): LuaExtension =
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
    wikidata

  def index(dump: ItemDump, wikidata: TableReader): EntitySource =
    import java.nio.file.Path
    import ua.org.wikimedia.mediawiki4s.dumps.wikidata.IndexedDump

    val packed = Path.of("wikidata-20261221-all.blocks.json.zst")
    // dump and wikidata as above; the index is made beside the packed file
    println(IndexedDump.make(dump.file, packed, Some(wikidata), threads = 8, println(_)))

    val all = IndexedDump.open(packed)
    val items = all.of("trwiki") // any wiki, an EntitySource as that of a store
    items

  def again(packed: Path, wikidata: TableReader): Unit =
    println(IndexedDump.index(packed, Some(wikidata), threads = 8, println(_)))

  def together(folder: Path, packed: Path): EntitySource =
    import ua.org.wikimedia.mediawiki4s.dumps.wikidata.{IndexedDump, ItemStore}

    val store = ItemStore.open(folder)
    val all = IndexedDump.open(packed)
    val items = store.of("ukwiki").orElse(all.of("ukwiki"))
    items

  def warm(all: IndexedDump, ids: Vector[EntityId]): Unit =
    all.warm(ids, languages = Vector("uk", "mul", "en"), wikis = Vector("ukwiki"))
