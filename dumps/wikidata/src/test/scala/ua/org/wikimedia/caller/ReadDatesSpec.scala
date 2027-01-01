package ua.org.wikimedia.caller

import java.nio.file.Files

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.dumps.wikidata.{
  ItemDate,
  ItemDump,
  ItemLinks,
  MadeClaims,
  MadeItems
}
import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.item.{Calendar, TimePrecision}

/** Asks a dump who died in a year, as a program does that has the library's public names alone. */
class ReadDatesSpec extends AnyFlatSpec with Matchers:

  private def died(item: Int, written: String, calendar: Calendar, more: String = ""): String =
    val date = MadeClaims.time(written, TimePrecision.Day, calendar)
    MadeClaims.withClaims(item, Vector(570 -> Vector(MadeClaims.statement(date, more = more))))

  "A program" should "list who died in a year" in {
    val humans = Vector(
      died(4, "+1957-01-01T00:00:00Z", Calendar.Gregorian),
      died(3, "+1956-02-03T00:00:00Z", Calendar.Gregorian, MadeClaims.Uncertain),
      died(2, "+1956-12-31T00:00:00Z", Calendar.Julian),
      died(1, "+1956-11-25T00:00:00Z", Calendar.Gregorian)
    )
    temporary: root =>
      val file = root.resolve("wikidata-20260102-all.json")
      Files.write(file, MadeItems.dump(humans)): Unit
      ItemLinks.make(ItemDump(file), root.resolve("links"), 2, _ => ()).dates shouldBe 4
      val dates = ItemLinks.open(root.resolve("links")).dates
      val found = Vector.newBuilder[ItemDate]
      for death <- EntityId.parse("P570") do dates.in(death, 1956, 1956)(found += _)
      found
        .result()
        .map(one => (one.item, one.value.month, one.value.calendar, one.isUncertain)) shouldBe
        Vector(
          (1, 11, Calendar.Gregorian, false),
          (2, 12, Calendar.Julian, false),
          (3, 2, Calendar.Gregorian, true)
        )
  }
