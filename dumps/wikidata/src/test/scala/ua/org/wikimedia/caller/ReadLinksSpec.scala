package ua.org.wikimedia.caller

import java.nio.file.Files

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.dumps.wikidata.{ItemDump, ItemLinks, MadeClaims, MadeItems}
import ua.org.wikimedia.mediawiki4s.id.EntityId

/** Takes the links out of a dump and reads them as a program does that has the library's public
  * names alone.
  */
class ReadLinksSpec extends AnyFlatSpec with Matchers:

  "A program" should "count the articles of a wiki by what they are" in {
    val items = Vector(1 -> "ukwiki", 2 -> "ukwiki", 3 -> "dewiki").map: (number, site) =>
      MadeClaims.withClaims(number, Vector(31 -> Vector(MadeClaims.link(5))), Vector(site))
    temporary: root =>
      val file = root.resolve("wikidata-20260102-all.json")
      Files.write(file, MadeItems.dump(items)): Unit
      val told = Vector.newBuilder[ItemLinks.Progress]
      val about = ItemLinks.make(ItemDump(file), root.resolve("links"), 2, told += _)
      about.best shouldBe 3
      told.result().last shouldBe ItemLinks.Progress.Joining

      val links = ItemLinks.open(root.resolve("links"))
      val articles = links.itemsOn("ukwiki")
      val counts = Array.fill(6)(0)
      for property <- EntityId.parse("P31") do
        links.of(property)((item, value) => if articles.contains(item) then counts(value) += 1)
      counts(5) shouldBe 2
  }
