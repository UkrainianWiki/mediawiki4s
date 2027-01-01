package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.IOException
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.{Random, Using}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.DumpError
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.item.{Calendar, TimePrecision, TimeValue}

import ItemLinks.{About, DateCounts, LeftOut, Progress}
import MadeClaims.*
import MadeItems.{dump, id}

class ItemDatesSpec extends AnyFlatSpec with Matchers:

  private val Birth = id("P569")
  private val Death = id("P570")

  private def make(
      root: Path,
      lines: Seq[String],
      told: Progress => Unit = _ => (),
      together: Int = 100
  ): (Path, About) =
    val from = Files.write(root.resolve("wikidata-20260102-all.json"), dump(lines.toVector))
    val folder = root.resolve("links")
    folder -> ItemLinks.make(ItemDump(from), folder, 2, told, together, dateBlock = 50)

  private def datesOf(root: Path, lines: Seq[String]): ItemDates =
    ItemLinks.open(make(root, lines)(0)).dates

  private def all(read: (ItemDate => Unit) => Unit): Vector[ItemDate] =
    val found = Vector.newBuilder[ItemDate]
    read(found += _)
    found.result()

  private def in(dates: ItemDates, property: EntityId, from: Long, to: Long): Vector[ItemDate] =
    all(dates.in(property, from, to))

  /** How Wikibase writes a year. */
  private def written(year: Long, rest: String = "-00-00"): String =
    f"${if year < 0 then '-' else '+'}${year.abs}%04d${rest}T00:00:00Z"

  private def inYear(year: Long): String = time(written(year), TimePrecision.Year)

  private def died(item: Int, snaks: String*): String =
    withClaims(item, Vector(570 -> snaks.map(statement(_))))

  private final case class Made(value: TimeValue, isPreferred: Boolean, isUncertain: Boolean)

  /** 2,000 items in no order, some with dates of two properties, different years in each. */
  private val random = Random(4)
  private val made: Vector[(Int, Map[Int, Vector[Made]])] =
    def one(): Made =
      val year = random.nextInt(2076) - 50
      val value = TimeValue(
        if year == 0 then 1 else year,
        1 + random.nextInt(12),
        1 + random.nextInt(28),
        TimePrecision.Century + random.nextInt(5),
        Calendar.fromOrdinal(random.nextInt(2))
      )
      Made(value, random.nextInt(4) == 0, random.nextInt(5) == 0)
    random
      .shuffle((1 to 2000).toVector)
      .map: item =>
        item -> Vector(569, 570)
          .filter(_ => random.nextInt(4) > 0)
          .map(_ -> Vector.fill(1 + random.nextInt(2))(one()).distinctBy(_.value.year))
          .toMap

  private val lines = made.map: (item, some) =>
    val claims = some.toVector.map: (property, dates) =>
      property -> dates.map: one =>
        val rest = f"-${one.value.month}%02d-${one.value.day}%02d"
        val snak = time(written(one.value.year, rest), one.value.precision, one.value.calendar)
        statement(
          snak,
          if one.isPreferred then "preferred" else "normal",
          if one.isUncertain then Uncertain else ""
        )
    withClaims(item, claims)

  /** The dates of a property by year and item. */
  private def expected(property: Int): Vector[ItemDate] =
    val found =
      for
        (item, some) <- made
        dates <- some.get(property).toVector
        one <- dates
        isBest = one.isPreferred || !dates.exists(_.isPreferred)
      yield ItemDate(item, one.value, isBest, one.isUncertain)
    found.sortBy(one => (one.value.year, one.item))

  "The dates of a dump" should "come out by year and item, each once, however many runs and blocks they take" in {
    for together <- Vector(100, 1000000) do
      temporary: root =>
        val (folder, about) = make(root, lines, together = together)
        val links = ItemLinks.open(folder)
        links.about shouldBe about
        links.dates.properties shouldBe Vector(Birth, Death)
        for (property, number) <- Vector(Birth -> 569, Death -> 570) do
          val known = expected(number)
          in(links.dates, property, Long.MinValue, Long.MaxValue) shouldBe
            known.filter(_.value.yearKnown)
          links.dates.count(property) shouldBe known.count(_.isBest)
          links.dates.count(property, others = true) shouldBe known.count(!_.isBest)
        about.dates shouldBe expected(569).size + expected(570).size
        about.datesLeftOut shouldBe DateCounts()
        links.check()
  }

  "A range of years" should "give the dates of its written years, also at a block's border" in {
    temporary: root =>
      val dates = datesOf(root, lines)
      val known = expected(570).filter(_.value.yearKnown)
      def within(from: Long, to: Long) =
        known.filter(one => one.value.year >= from && one.value.year <= to)
      for at <- expected(570).indices by 50 do
        val year = expected(570)(at).value.year
        withClue(s"$year: "):
          in(dates, Death, year, year) shouldBe within(year, year)
          in(dates, Death, year - 1, year + 1) shouldBe within(year - 1, year + 1)
      in(dates, Death, -10, 10) shouldBe within(-10, 10)
      within(-10, 10).exists(_.value.year < 0) shouldBe true
      in(dates, Death, 10, -10) shouldBe Vector.empty
      in(dates, Death, 3000, 4000) shouldBe Vector.empty
      in(dates, Death, -4000, -3000) shouldBe Vector.empty
  }

  it should "give a whole year that has many blocks" in {
    val years = Vector.fill(20)(1955L) ++ Vector.fill(230)(1956L) ++ Vector.fill(20)(1957L)
    temporary: root =>
      val dates = datesOf(root, years.zipWithIndex.map((year, at) => died(at + 1, inYear(year))))
      in(dates, Death, 1956, 1956).map(_.item) shouldBe (21 to 250).toVector
      in(dates, Death, 1955, 1955).map(_.item) shouldBe (1 to 20).toVector
      in(dates, Death, 1957, 1957).map(_.item) shouldBe (251 to 270).toVector
  }

  "A Julian date" should "stay in its written year" in {
    temporary: root =>
      val snak = time(written(1700, "-12-31"), TimePrecision.Day, Calendar.Julian)
      val dates = datesOf(root, Vector(died(1, snak)))
      in(dates, Death, 1701, 1701) shouldBe Vector.empty
      in(dates, Death, 1700, 1700) shouldBe Vector(
        ItemDate(1, TimeValue(1700, 12, 31, TimePrecision.Day, Calendar.Julian), true, false)
      )
  }

  "Years far from now" should "be sorted as numbers" in {
    val years = Vector(1L, -13798000000L, 1956L, -1L, 13798000000L, -44L)
    temporary: root =>
      val dates =
        datesOf(root, years.zipWithIndex.map((year, at) => died(at + 1, inYear(year))))
      in(dates, Death, Long.MinValue, Long.MaxValue).map(_.value.year) shouldBe years.sorted
      in(dates, Death, -44, 1).map(_.value.year) shouldBe Vector(-44, -1, 1)
  }

  "Vague dates" should "be given apart, of all years" in {
    temporary: root =>
      val dates = datesOf(root, lines)
      val vague = expected(570).filterNot(_.value.yearKnown)
      vague should not be empty
      all(dates.vague(Death)) shouldBe vague
  }

  "The dates of some items" should "be those of the items asked" in {
    temporary: root =>
      val dates = datesOf(root, lines)
      val asked = Vector(1, 7, 7, 500, 2000, 99999, Int.MaxValue)
      val numbers = ItemNumbers.of(asked)
      numbers.size shouldBe 6
      all(dates.of(Death, numbers)) shouldBe expected(570).filter(one => asked.contains(one.item))
      all(dates.of(Birth, ItemNumbers.of(1 to 2000))) shouldBe expected(569)
      for wrong <- Vector(0, -1) do
        an[IllegalArgumentException] should be thrownBy ItemNumbers.of(Vector(1, wrong))
  }

  "What is left out" should "be counted by property and for the dump" in {
    val claims = Vector(
      569 -> Seq(statement(without("somevalue", "time"))),
      570 -> Seq(
        statement(inYear(1956), "deprecated"),
        statement(time("soon", TimePrecision.Year)),
        statement(inYear(1957))
      )
    )
    temporary: root =>
      val (folder, about) = make(root, (1 to 300).map(withClaims(_, claims)))
      val dates = ItemLinks.open(folder).dates
      dates.leftOut(Death) shouldBe DateCounts(deprecated = 300, unreadable = 300)
      dates.leftOut(Birth) shouldBe DateCounts(unknown = 300)
      dates.leftOut(id("P577")) shouldBe DateCounts()
      // A property of which nothing was kept is not among those with dates
      dates.properties shouldBe Vector(Death)
      in(dates, Birth, 0, 3000) shouldBe Vector.empty
      about.datesLeftOut shouldBe DateCounts(deprecated = 300, unknown = 300, unreadable = 300)
      about.leftOut shouldBe LeftOut()
      about.dates shouldBe 300
  }

  "Links and dates" should "not mix" in {
    val line = withClaims(1, Vector(31 -> Seq(link(5)), 570 -> Seq(statement(inYear(1956)))))
    temporary: root =>
      val told = Vector.newBuilder[Progress]
      val (folder, about) = make(root, Vector(line), told += _)
      val links = ItemLinks.open(folder)
      links.properties shouldBe Vector(id("P31"))
      links.dates.properties shouldBe Vector(Death)
      links.count(Death) shouldBe 0
      links.dates.count(id("P31")) shouldBe 0
      (about.best, about.others, about.dates) shouldBe (1, 0, 1)
      told.result().collect { case one: Progress.Reading => (one.links, one.dates) } shouldBe
        Vector((1, 1))
  }

  "An item that the dump has twice" should "have the dates of its first line" in {
    val far =
      Vector.tabulate(4000)(n => withClaims(n + 10, Vector(18 -> Seq(statement(text("x" * 1000))))))
    for between <- Vector(Vector.empty, far) do
      temporary: root =>
        val dates =
          datesOf(root, (died(1, inYear(1956)) +: between) :+ died(1, inYear(1957), inYear(1958)))
        in(dates, Death, 0, 3000).map(_.value.year) shouldBe Vector(1956)
  }

  "What is no property" should "be refused, and a failure of the caller stay what it is" in {
    temporary: root =>
      val dates = datesOf(root, lines)
      an[IllegalArgumentException] should be thrownBy dates.count(id("Q5"))
      an[IllegalArgumentException] should be thrownBy in(dates, id("Q5"), 1, 2)
      val mine = IOException("no room")
      the[IOException] thrownBy dates.in(Death, 0, 3000)(_ =>
        throw mine
      ) should be theSameInstanceAs
        mine
  }

  "A damaged folder" should "be told for dates too" in {
    temporary: root =>
      val (folder, _) = make(root, lines)
      def read(): Unit =
        val dates = ItemLinks.open(folder).dates
        for property <- dates.properties do
          in(dates, property, Long.MinValue, Long.MaxValue): Unit
          all(dates.vague(property)): Unit
      val names = Using.resource(Files.list(folder)):
        _.iterator.asScala.map(_.getFileName.toString).filter(_.startsWith("T")).toSet
      names shouldBe Set("T569.bin", "T570.bin")
      for name <- names do
        val file = folder.resolve(name)
        val bytes = Files.readAllBytes(file)
        withClue(s"$name: "):
          Files.write(file, bytes.dropRight(1)): Unit
          a[DumpError.Damaged] should be thrownBy ItemLinks.open(folder)
          for at <- (0 until bytes.length by 1 + bytes.length / 15) :+ (bytes.length - 1) do
            Files.write(file, bytes.updated(at, (bytes(at) ^ 4).toByte)): Unit
            withClue(s"at $at: "):
              a[DumpError.Damaged] should be thrownBy read()
              a[DumpError.Damaged] should be thrownBy ItemLinks.open(folder).check()
          // In the table, whatever year is asked for
          Files.write(
            file,
            bytes.updated(bytes.length - 20, (bytes(bytes.length - 20) ^ 1).toByte)
          ): Unit
          val dates = ItemLinks.open(folder).dates
          for year <- Vector(-4000, 1, 1956, 3000) do
            a[DumpError.Damaged] should be thrownBy
              in(dates, id(name.replace("T", "P").dropRight(4)), year, year)
          Files.delete(file)
          a[DumpError.NoFile] should be thrownBy ItemLinks.open(folder)
          Files.write(file, bytes): Unit
      ItemLinks.open(folder).check()
      read()
  }

  "A folder of version 1" should "be refused" in {
    temporary: root =>
      val (folder, _) = make(root, lines)
      val head = folder.resolve("links.bin")
      val bytes = Files.readAllBytes(head)
      bytes(3) shouldBe 2
      Files.write(head, bytes.updated(3, 1.toByte)): Unit
      the[DumpError.Damaged].thrownBy(ItemLinks.open(folder)).what should include(
        "make the links again"
      )
  }
