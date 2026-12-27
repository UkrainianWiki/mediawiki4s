package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.time.LocalDate

import scala.util.Random

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Made-up workbooks, read into the lines of a project one after another. */
class MergeSpec extends AnyFlatSpec with Matchers:

  private val Main =
    Fund("main", "Example grant", "USD", LocalDate.of(2025, 1, 1), LocalDate.of(2027, 1, 1), true)

  private def source(id: String): Source =
    Source(SourceId(id), SourceOf.File(s"$id.xlsx"), None, LocalDate.of(2026, 3, 1))

  private def sum(of: Int): Option[BigDecimal] = Some(BigDecimal(of))

  /** A row of a workbook, `depth` headings below the top. */
  private final case class Row(
      depth: Int,
      number: String,
      name: String,
      budgeted: Option[BigDecimal],
      spent: Option[BigDecimal]
  )

  private def heading(depth: Int, number: String, name: String): Row =
    Row(depth, number, name, None, None)
  private def row(depth: Int, number: String, name: String, budgeted: Int): Row =
    Row(depth, number, name, sum(budgeted), None)
  private def spent(depth: Int, number: String, name: String, budgeted: Int, of: Int): Row =
    Row(depth, number, name, sum(budgeted), sum(of))

  private def fund(rows: Row*): ReadFund =
    val lines = rows.toVector.zipWithIndex.map { (row, at) =>
      ReadLine(
        at + 1,
        rows.take(at).lastIndexWhere(_.depth < row.depth) match
          case -1    => None
          case above => Some(above)
        ,
        Some(row.number).filter(_.nonEmpty),
        row.name,
        row.budgeted,
        row.spent,
        None
      )
    }
    ReadFund("Example grant", Some("USD"), None, None, Vector.empty, lines, None, None)

  private def merge(
      kept: Vector[Line],
      read: ReadFund,
      from: String,
      fills: Fills,
      named: String*
  ): Merged = mergeIn(2026, kept, read, from, fills, named*)

  private def mergeIn(
      year: Int,
      kept: Vector[Line],
      read: ReadFund,
      from: String,
      fills: Fills,
      named: String*
  ): Merged =
    val keys = named.flatMap(LineKey.read).toSet
    val merged = Merge.of(kept, read, source(from), Main, Some(year), fills, keys)
    // Whatever is read, the keys of a year are its own, and each line has its parent there.
    merged.lines.groupBy(line => (line.fund, line.year)).values.foreach { lines =>
      lines.map(_.key).distinct should have size lines.size.toLong
      lines.flatMap(_.under).toSet -- lines.map(_.key) shouldBe empty
    }
    merged

  private def unchanged(merged: Merged, kept: Vector[Line]) =
    merged shouldBe Merged(kept, Vector.empty, Vector.empty, Vector.empty)

  private def names(lines: Vector[Line]): Vector[String] = lines.map(_.name)

  private def one(lines: Vector[Line], key: String): Line =
    lines.find(_.key.value == key).getOrElse(fail(s"no $key in ${lines.map(_.key.value)}"))

  private def under(lines: Vector[Line], key: String): Option[String] =
    one(lines, key).under.map(_.value)

  private val Plan = fund(
    heading(0, "1", "Example contests"),
    heading(1, "", "Bridging gaps"),
    row(2, "1.1", "Example prizes", 400),
    row(2, "1.2", "Example postage", 100),
    heading(1, "", "Wider reach"),
    row(2, "1.3", "Example room", 50),
    row(1, "1.X", "Example reserve", 10),
    row(0, "2", "Example lessons", 300),
    row(1, "2.1", "Example prizes", 200),
    row(1, "2.X", "Example reserve", 20)
  ).copy(budgeted = sum(860))

  private val Report = fund(
    heading(0, "1", "Example  Contests"),
    spent(1, "1.1", "example prizes", 400, 390),
    spent(1, "1.2", "Example postage (by weight)", 100, 0),
    spent(1, "1.3", "Example room", 55, 45),
    spent(1, "1.X", "Example reserve", 10, 1),
    spent(0, "2", "Example lessons:", 300, 250),
    spent(1, "2.1", "Example prizes", 200, 180),
    spent(1, "2.X", "Example reserve", 20, 2)
  ).copy(budgeted = sum(860), spent = sum(700))

  private val Planned = merge(Vector.empty, Plan, "plan", Fills.Granted).lines

  "A first workbook" should "give its lines, keys, places, total and sources" in {
    val merged = merge(Vector.empty, Plan, "plan", Fills.Granted)
    merged.added shouldBe merged.lines
    (merged.changed, merged.gone) shouldBe (Vector.empty, Vector.empty)
    merged.lines.map(_.key.value) shouldBe Vector(
      "example-contests",
      "bridging-gaps",
      "example-prizes",
      "example-postage",
      "wider-reach",
      "example-room",
      "example-reserve",
      "example-lessons",
      "example-prizes-2",
      "example-reserve-2",
      "total"
    )
    under(merged.lines, "example-prizes") shouldBe Some("bridging-gaps")
    val prizes = one(merged.lines, "example-prizes")
    (prizes.number, prizes.granted, prizes.requested) shouldBe (Some("1.1"), sum(400), None)
    prizes.from shouldBe Origins(SourceId("plan"), None, Some(SourceId("plan")), None)
    one(merged.lines, "total").granted shouldBe sum(860)
  }

  "The same workbook read again" should "add, change and take away nothing" in {
    unchanged(merge(Planned, Plan, "again", Fills.Granted), Planned)
    val all = merge(Planned, Report, "report", Fills.Reported).lines
    unchanged(merge(all, Report, "again", Fills.Reported), all)
    unchanged(merge(all, Plan, "again", Fills.Granted), all)
  }

  it should "find its lines of one name, however they stand" in {
    val random = Random(1)
    def one(of: String*): String = of(random.nextInt(of.size))
    def line(name: String, depth: Int): Row =
      spent(depth, one("", "1.1", "1.2", "1.X"), name, random.nextInt(50), random.nextInt(50))
    def leaves(most: Int, depth: Int): Vector[Row] = Vector.fill(random.nextInt(most))(
      line(one("Prizes", "Prizes (more)", "prizes", "Reserve", "Travel"), depth)
    )
    // Programmes and headings have names of their own, and their lines may have the same ones.
    def workbook(most: Int): ReadFund = fund(
      random
        .shuffle(Vector("Contests", "Lessons", "Camps"))
        .take(1 + random.nextInt(3))
        .flatMap(programme =>
          (line(programme, 0) +: leaves(most, 1)) ++
            random
              .shuffle(Vector("Gaps", "Reach"))
              .take(random.nextInt(3))
              .flatMap(inner => (line(inner, 1) +: leaves(most, 2)) ++ leaves(2, 1))
        )*
    )
    (1 to 3000).foreach { round =>
      val rows = 1 + round % 5
      val books = Vector.fill(2)(workbook(rows) -> Fills.fromOrdinal(random.nextInt(3)))
      books.zipWithIndex.foldLeft(Vector.empty[Line]) { case (kept, ((read, fills), at)) =>
        val now = merge(kept, read, s"book-${at.toString}", fills).lines
        withClue(
          s"${kept.mkString("\n")}\n--${read.lines.mkString("\n")}\n$fills\n${now.mkString("\n")}\n"
        )(
          unchanged(merge(now, read, "again", fills), now)
        )
        now
      }
    }
  }

  "A plan, its application and its report" should "fill one line" in {
    val application = fund(
      heading(0, "1", "EXAMPLE CONTESTS"),
      heading(1, "", "Bridging gaps"),
      row(2, "1.1", "Example prizes", 500),
      row(0, "2", "Example lessons", 350)
    ).copy(budgeted = sum(850))
    val requested = merge(Vector.empty, application, "application", Fills.Requested).lines
    val granted = merge(requested, Plan, "plan", Fills.Granted)
    granted.gone shouldBe empty
    val all = merge(granted.lines, Report, "report", Fills.Reported)
    (all.added, all.gone) shouldBe (Vector.empty, Vector.empty)
    all.lines should have size 11
    val prizes = one(all.lines, "example-prizes")
    (prizes.requested, prizes.granted, prizes.reported) shouldBe (sum(500), sum(400), sum(390))
    prizes.from shouldBe Origins(
      SourceId("application"),
      Some(SourceId("application")),
      Some(SourceId("plan")),
      Some(SourceId("report"))
    )
    val total = one(all.lines, "total")
    (total.requested, total.granted, total.reported) shouldBe (sum(850), sum(860), sum(700))
  }

  "A report" should "keep the headings of the plan that it lacks, and the plan's names" in {
    val all = merge(Planned, Report, "report", Fills.Reported)
    names(all.lines) shouldBe names(Planned)
    all.lines.map(_.under) shouldBe Planned.map(_.under)
    all.changed.map((_, now) => now.key.value) should contain theSameElementsAs
      Planned.filter(_.granted.isDefined).map(_.key.value)
  }

  it should "find each of many lines, which programmes have by the same names" in {
    val programmes = Vector("contests", "lessons", "camps", "grants", "partners")
    def lines(of: Int, half: Int)(row: (String, Int) => Row): Vector[Row] =
      (1 to 10).toVector.map { at =>
        val part = (half * 10 + at).toString
        row(s"${of.toString}.$part", at)
      }
    val plan = fund(programmes.zipWithIndex.flatMap { (name, at) =>
      val of = at + 1
      Vector(heading(0, of.toString, s"Example $name")) ++
        Vector("Bridging gaps", "Wider reach").zipWithIndex.flatMap((inner, half) =>
          heading(1, "", inner) +: lines(of, half)((number, line) =>
            row(2, number, s"Example item ${line.toString} - $inner", line)
          )
        ) :+ row(1, s"${of.toString}.X", "Example reserve", of)
    }*)
    val report = fund(programmes.zipWithIndex.flatMap { (name, at) =>
      val of = at + 1
      Vector(heading(0, of.toString, s"EXAMPLE $name")) ++
        Vector("Bridging gaps", "Wider reach").zipWithIndex.flatMap((inner, half) =>
          lines(of, half)((number, line) =>
            spent(1, number, s"Example  item ${line.toString} – $inner (paid)", line, line + of)
          )
        ) :+ spent(1, s"${of.toString}.X", "Example reserve", of, 0)
    }*)
    val planned = merge(Vector.empty, plan, "plan", Fills.Granted).lines
    planned should have size 120
    val all = merge(planned, report, "report", Fills.Reported)
    (all.added, all.gone) shouldBe (Vector.empty, Vector.empty)
    all.lines.map(line => (line.key, line.under, line.granted)) should contain theSameElementsAs
      planned.map(line => (line.key, line.under, line.granted))
    all.lines.count(_.reported.isDefined) shouldBe 105
    unchanged(merge(all.lines, report, "again", Fills.Reported), all.lines)
  }

  it should "give its own places to the plan that has more headings" in {
    val first = merge(Vector.empty, Report, "report", Fills.Reported).lines
    under(first, "example-room") shouldBe Some("example-contests")
    val merged = merge(first, Plan, "plan", Fills.Granted)
    names(merged.added) shouldBe Vector("Bridging gaps", "Wider reach")
    merged.gone shouldBe empty
    under(merged.lines, "example-room") shouldBe Some("wider-reach")
    under(merged.lines, "wider-reach") shouldBe Some("example-contests")
  }

  it should "fill what was granted only where that is empty" in {
    val kept = Planned.map(line =>
      if line.key.value == "example-postage" then
        line.copy(granted = None, from = line.from.copy(granted = None))
      else line
    )
    val lines = merge(kept, Report, "report", Fills.Reported).lines
    val postage = one(lines, "example-postage")
    (postage.granted, postage.reported) shouldBe (sum(100), sum(0))
    postage.from.granted shouldBe Some(SourceId("report"))
    val room = one(lines, "example-room")
    (room.granted, room.from.granted) shouldBe (sum(50), Some(SourceId("plan")))
  }

  it should "have reported its only column of sums, and grant nothing by it" in {
    val lines = merge(Vector.empty, Plan, "final", Fills.Reported).lines
    lines.flatMap(_.granted) shouldBe empty
    one(lines, "example-prizes").reported shouldBe sum(400)
    one(lines, "total").reported shouldBe sum(860)
  }

  "Lines of one name under one parent" should "be told apart by their order" in {
    def two(first: Int, second: Int) =
      fund(row(0, "1", "Travel", first), row(0, "1", "Travel", second))
    val kept = merge(Vector.empty, two(10, 20), "one", Fills.Requested).lines
    kept.map(_.key.value) shouldBe Vector("travel", "travel-2")
    val merged = merge(kept, two(20, 30), "two", Fills.Granted)
    merged.added shouldBe empty
    merged.lines.map(_.granted) shouldBe Vector(sum(20), sum(30))
  }

  it should "be told apart by their numbers where one side has more of them" in {
    val kept = merge(
      Vector.empty,
      fund(row(0, "1", "Travel", 10), row(0, "2", "Travel", 20)),
      "one",
      Fills.Requested
    ).lines
    val merged =
      merge(kept, fund(row(0, "2", "Travel", 25)), "two", Fills.Granted)
    merged.lines.map(_.granted) shouldBe Vector(None, sum(25))
    val unclear = merge(kept, fund(row(0, "", "Travel", 25)), "two", Fills.Granted)
    unclear.added.map(_.granted) shouldBe Vector(sum(25))
    unclear.changed shouldBe empty
  }

  "A line that is not found for certain" should "be added, and put on no other" in {
    val other = fund(
      heading(0, "1", "Example contests"),
      // The number of the prizes.
      row(1, "1.1", "Example medals", 1),
      // A name that three lines have, two of them in the other programme or under a heading.
      heading(0, "3", "Example camps"),
      row(1, "3.X", "Example reserve", 2),
      row(0, "", "Example room", 3),
      heading(0, "2", "Example lessons")
    )
    val merged = merge(Planned, other, "other", Fills.Requested)
    names(merged.added) shouldBe
      Vector("Example medals", "Example camps", "Example reserve", "Example room")
    merged.changed shouldBe empty
    merged.gone shouldBe empty
  }

  it should "not be one with another remark, nor one of two with one" in {
    val kept = merge(
      Vector.empty,
      fund(
        row(0, "", "Prizes (home)", 1),
        row(0, "", "Room (big)", 2),
        row(0, "", "Room (small)", 3)
      ),
      "one",
      Fills.Requested
    ).lines
    val merged = merge(
      kept,
      fund(row(0, "", "Prizes (abroad)", 1), row(0, "", "Room", 2)),
      "two",
      Fills.Granted
    )
    names(merged.added) shouldBe Vector("Prizes (abroad)", "Room")
  }

  "Names" should "be one with other spaces, dashes and capitals, and a remark after one" in {
    val kept =
      merge(Vector.empty, fund(row(0, "", "Photo - prizes", 1)), "one", Fills.Requested).lines
    Vector("photo – prizes", "PHOTO—PRIZES", "Photo-prizes (ten)").foreach { name =>
      val merged = merge(kept, fund(row(0, "", name, 2)), "two", Fills.Granted)
      names(merged.lines) shouldBe Vector("Photo - prizes")
      merged.lines.map(_.from.name) shouldBe Vector(SourceId("one"))
      // A later workbook of the same sort corrects its own name.
      val again = merge(kept, fund(row(0, "", name, 1)), "two", Fills.Requested)
      names(again.lines) shouldBe Vector(name)
      again.lines.map(_.from) shouldBe
        Vector(Origins(SourceId("two"), Some(SourceId("one")), None, None))
    }
  }

  "A changed sum" should "have the source it was read in, and the others keep theirs" in {
    val later = fund(
      heading(0, "1", "Example contests"),
      heading(1, "", "Bridging gaps"),
      row(2, "1.1", "Example prizes", 450),
      row(2, "1.2", "Example postage", 100)
    )
    val merged = merge(Planned, later, "later", Fills.Granted)
    val prizes = one(merged.lines, "example-prizes")
    (prizes.granted, prizes.from.granted, prizes.from.name) shouldBe
      (sum(450), Some(SourceId("later")), SourceId("plan"))
    one(merged.lines, "example-postage").from.granted shouldBe Some(SourceId("plan"))
    merged.changed shouldBe Vector(one(Planned, "example-prizes") -> prizes)
    // The workbook tells no total, by which it is not gone.
    one(merged.lines, "total") shouldBe one(Planned, "total")
  }

  private val Shorter = fund(
    heading(0, "1", "Example contests"),
    row(1, "1.X", "Example reserve", 10)
  )

  "A line that is gone" should "stay while a move or a pair names it, with what it stands under" in {
    val merged = merge(Planned, Shorter, "later", Fills.Granted, "example-prizes")
    names(merged.gone) shouldBe Vector(
      "Bridging gaps",
      "Example prizes",
      "Example postage",
      "Wider reach",
      "Example room",
      "Example lessons",
      "Example prizes",
      "Example reserve"
    )
    names(merged.lines) shouldBe
      Vector("Example contests", "Bridging gaps", "Example prizes", "Example reserve", "Total")
    one(merged.lines, "example-prizes") shouldBe one(Planned, "example-prizes")
    merged.changed shouldBe empty
  }

  it should "stay without this workbook's sum while another gave one" in {
    val all = merge(Planned, Report, "report", Fills.Reported).lines
    val merged = merge(all, Shorter, "later", Fills.Granted)
    names(merged.gone) shouldBe Vector("Bridging gaps", "Wider reach").filter(name =>
      !merged.lines.exists(_.name == name)
    )
    val prizes = one(merged.lines, "example-prizes")
    (prizes.granted, prizes.from.granted, prizes.reported) shouldBe (None, None, sum(390))
    merged.changed.map((_, now) => now) should contain(prizes)
  }

  "The year after" should "take over what lines pay for by names, never by number" in {
    val paired = Planned.map(line =>
      line.key.value match
        case "example-prizes" =>
          line.copy(of = LineOf.Programmes(Vector("photos")), activity = Some("week"))
        case "example-postage" => line.copy(of = LineOf.Direction("contests"))
        case "example-reserve" => line.copy(of = LineOf.Programmes(Vector("reserve")))
        case _                 => line
    )
    val next = fund(
      heading(0, "2", "Example contests"),
      heading(1, "", "Bridging gaps"),
      row(2, "2.1", "Example medals", 5),
      row(2, "2.3", "Example prizes", 6),
      row(1, "2.X", "Example reserve", 7),
      heading(0, "1", "Example lessons"),
      row(1, "1.1", "Example prizes", 8),
      row(1, "1.2", "Example postage", 9)
    )
    val merged = mergeIn(2027, paired, next, "next", Fills.Granted)
    merged.lines.take(paired.size) shouldBe paired
    merged.added.map(line => (line.year, line.of, line.activity)) shouldBe Vector(
      LineOf.Nothing -> None,
      LineOf.Nothing -> None,
      LineOf.Nothing -> None,
      LineOf.Programmes(Vector("photos")) -> Some("week"),
      LineOf.Programmes(Vector("reserve")) -> None,
      LineOf.Nothing -> None,
      LineOf.Nothing -> None,
      LineOf.Nothing -> None
    ).map((of, activity) => (Some(2027), of, activity))
    merged.added.map(_.requested) shouldBe Vector.fill(8)(None)
    // What a person pairs or unpairs in the year is not taken over again.
    val unpaired = merged.lines.map(line => line.copy(of = LineOf.Nothing, activity = None))
    unchanged(mergeIn(2027, unpaired, next, "next", Fills.Granted), unpaired)
  }

  "A total asked for twice" should "be the later one, the earlier in its note" in {
    val first = merge(Vector.empty, Plan, "proposal", Fills.Requested).lines
    val year = Plan.copy(budgeted = sum(500))
    val lines = merge(first, year, "year", Fills.Requested).lines
    val total = one(lines, "total")
    (total.requested, total.note) shouldBe (sum(500), Some("requested before: 860"))
    unchanged(merge(lines, year, "year", Fills.Requested), lines)
  }

  "A person's note, and what a line pays for" should "stay when the workbook is read again" in {
    val noted = Planned.map(line =>
      line.copy(note = Some("Example note"), of = LineOf.Programmes(Vector("photos")))
    )
    val read = Plan.copy(lines = Plan.lines.map(_.copy(note = Some("By\nweight"))))
    unchanged(merge(noted, read, "again", Fills.Granted), noted)
    merge(Planned, read, "again", Fills.Granted).lines.flatMap(_.note).distinct shouldBe
      Vector("By weight")
  }

  "The revenues" should "be no lines" in {
    val read = Plan.copy(revenues = Vector(ReadLine(1, None, None, "Fees", sum(5), None, None)))
    merge(Vector.empty, read, "plan", Fills.Granted).lines shouldBe Planned
  }

  "A fund that is not looked at by year" should "have lines without one, others left alone" in {
    val small = Main.copy(id = "small", byYear = false)
    val merged = Merge.of(Planned, Plan, source("s"), small, None, Fills.Granted, Set.empty)
    merged.lines.take(Planned.size) shouldBe Planned
    merged.added.map(line => line.fund -> line.year).distinct shouldBe Vector("small" -> None)
    merged.added should have size Planned.size.toLong
  }
