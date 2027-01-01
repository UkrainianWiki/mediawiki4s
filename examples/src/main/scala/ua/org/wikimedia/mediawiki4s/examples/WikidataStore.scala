package ua.org.wikimedia.mediawiki4s.examples

import java.nio.file.Path

import ua.org.wikimedia.mediawiki4s.dumps.wikidata.{IndexedDump, ItemDump, ItemLinks}
import ua.org.wikimedia.mediawiki4s.dumps.{DatabaseDumps, TableReader}
import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.item.EntitySource
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaExtension

/** The snippets of `dumps/wikidata/README.md`. Compiled, never run. */
object WikidataStore:

  def make(dumps: DatabaseDumps)(render: LuaExtension => Unit): Unit =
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
    try render(wikidata)
    finally store.close()

  def index(dumps: DatabaseDumps, dump: ItemDump)(render: EntitySource => Unit): Unit =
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

  def again(packed: Path, tables: Option[TableReader]): Unit =
    println(IndexedDump.index(packed, tables, threads = 8, println(_)))

  def together(folder: Path, packed: Path)(render: EntitySource => Unit): Unit =
    import scala.util.Using
    import ua.org.wikimedia.mediawiki4s.dumps.wikidata.{IndexedDump, ItemStore}

    Using.resources(ItemStore.open(folder), IndexedDump.open(packed)): (store, all) =>
      render(store.of("ukwiki").orElse(all.of("ukwiki")))

  def links(dump: ItemDump): Unit =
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

  def dates(links: ItemLinks): Unit =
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

  def warm(all: IndexedDump, ids: Vector[EntityId]): Unit =
    all.warm(ids, languages = Vector("uk", "mul", "en"), wikis = Vector("ukwiki"))
