package ua.org.wikimedia.caller

import java.nio.file.Files

import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.dumps.wikidata.{IndexedDump, ItemDump, MadeItems}
import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.item.EntityAnswer
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** Packs a dump and reads from it as a program does that has the library's public names alone. */
class ReadIndexedDumpSpec extends AnyFlatSpec with Matchers:

  "A program" should "pack a dump and read any item of it" in {
    val item = MadeItems.item("Q2", Map("uk" -> "Зразок"), Map("ukwiki" -> "Сторінка"))
    temporary: root =>
      val from =
        Files.write(root.resolve("wikidata-20260102-all.json"), MadeItems.dump(Vector(item)))
      val to = root.resolve("wikidata-20260102-all.json.zst")
      val told = Vector.newBuilder[IndexedDump.Progress]
      val about =
        IndexedDump.make(from, to, None, 2, told += _, blockSize = IndexedDump.SmallestBlock)
      about.wikis shouldBe Vector("ukwiki")
      told.result().last shouldBe IndexedDump.Progress.Indexing

      Using.resource(IndexedDump.open(to, IndexedDump.Settings(threads = 1))): dump =>
        dump.about shouldBe about
        val used = dump.itemsOn("ukwiki").toVector
        used shouldBe EntityId.parse("Q2").toVector
        dump.warm(used, languages = Vector("uk"), wikis = Vector("ukwiki"))
        val source = dump.of("ukwiki")
        val page = PageTitle("Сторінка")
        val found = source.itemsOf(Vector(page))(page)
        found shouldBe EntityId.parse("Q2")
        source.entities(found.toVector).values.toVector shouldBe Vector(EntityAnswer.Found(item))
        dump.check()

      ItemDump(to).fold(1)(0)((count, _) => count + 1, _ + _).entities shouldBe 1
  }
