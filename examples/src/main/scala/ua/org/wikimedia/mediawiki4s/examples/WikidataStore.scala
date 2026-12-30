package ua.org.wikimedia.mediawiki4s.examples

import ua.org.wikimedia.mediawiki4s.dumps.DatabaseDumps
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaExtension

/** The README's snippets of the store of Wikidata's items. Compiled, never run. */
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
