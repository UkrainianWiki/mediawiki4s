package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.time.LocalDate

import scala.collection.mutable
import scala.util.Random

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Made-up workbooks, read into the lines of a project one after another. */
class MergeSpec extends AnyFlatSpec with Matchers:

  private val Main =
    Fund("main", "Example grant", "USD", LocalDate.of(2025, 1, 1), LocalDate.of(2027, 1, 1), true)

  private def source(id: String, fills: Fills): Source =
    val of =
      if id.startsWith(Public) then SourceOf.Address(s"https://example.org/$id")
      else SourceOf.File(s"$id.xlsx")
    Source(SourceId(id), of, None, LocalDate.of(2026, 3, 1), Some(fills))

  /** The ids of the sources that anybody may see begin so. */
  private val Public = "public"

  /** What was read in a test by now, as `sources.tsv` would have it. */
  private val sources = mutable.Map.empty[String, Source]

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
    val before = sources.values.toVector.filter(_.id.value != from)
    val now = source(from, fills)
    sources.update(from, now)
    val merged = Merge.of(kept, before, read, now, Main, Some(year), fills, keys)
    // Whatever is read, the keys of a year are its own, and each line has its parent there.
    merged.lines.groupBy(line => (line.fund, line.year)).values.foreach { lines =>
      lines.map(_.key).distinct should have size lines.size.toLong
      lines.flatMap(_.under).toSet -- lines.map(_.key) shouldBe empty
    }
    merged

  private def unchanged(merged: Merged, kept: Vector[Line]) =
    merged.copy(leavesGranted = false, grantedDiffers = Vector.empty) shouldBe
      Merged(kept, Vector.empty, Vector.empty, 0, Vector.empty, Vector.empty, false, Vector.empty)

  /** So many that the random test takes a few seconds. */
  private val Rounds = 20000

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
    def line(name: String, depth: Int, most: Int): Row =
      def sum = Option.when(random.nextInt(5) > 0)(BigDecimal(random.nextInt(most)))
      Row(depth, one("", "1.1", "1.2", "1.X"), name, sum, sum)
    // Programmes, headings and lines may all have the same names.
    val names = Vector("Reserve", "Travel", "Prizes", "Prizes (more)", "prizes", "Prize")
    def rows(count: Int, sums: Int): Vector[Row] =
      Vector
        .fill(count)((one(names*), random.nextInt(4)))
        .scanLeft(line("Contests", 0, sums)) { case (before, (name, depth)) =>
          line(name, depth.min(before.depth + 1), sums)
        }
    (1 to Rounds).foreach { round =>
      val sums = if round % 2 == 0 then 3 else 50
      val books = Vector.fill(3)(
        fund(rows(round % 11, sums)*).copy(budgeted = sum(random.nextInt(sums))) ->
          Fills.fromOrdinal(random.nextInt(3))
      )
      books.zipWithIndex.foldLeft(Vector.empty[Line]) { case (kept, ((read, fills), at)) =>
        val now = merge(kept, read, s"book-${at.toString}", fills).lines
        withClue(
          s"${kept.mkString("\n")}\n--${read.lines.mkString("\n")}\n$fills\n${now.mkString("\n")}\n"
        ) {
          unchanged(merge(now, read, "again", fills), now)
          if round % 4 == 0 then
            val public = merge(now, read, "public", fills)
            (public.added, public.changed, public.gone, public.reworded) shouldBe
              (Vector.empty, Vector.empty, Vector.empty, Vector.empty)
            public.lines.map(_.copy(from = Nowhere)) shouldBe now.map(_.copy(from = Nowhere))
            unchanged(merge(public.lines, read, "public-again", fills), public.lines)
            unchanged(merge(public.lines, read, "again", fills), public.lines)
        }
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

  it should "leave what was granted to the grant's workbook in all lines, added ones too" in {
    val more = Report.copy(lines =
      Report.lines :+ ReadLine(9, Some(5), Some("2.3"), "Example snacks", sum(7), sum(6), None)
    )
    val kept = Planned.map(line =>
      if line.key.value == "example-postage" then
        line.copy(granted = None, from = line.from.copy(granted = None))
      else line
    )
    val merged = merge(kept, more, "report", Fills.Reported)
    merged.leavesGranted shouldBe true
    merged.lines.flatMap(_.from.granted).distinct shouldBe Vector(SourceId("plan"))
    merged.added.map(line => (line.name, line.granted, line.reported)) shouldBe
      Vector(("Example snacks", None, sum(6)))
    one(merged.lines, "example-postage").granted shouldBe None
  }

  it should "leave it to a person's typed sums too" in {
    val typed = Source(SourceId("me"), SourceOf.Typed, None, LocalDate.of(2026, 3, 1), None)
    val kept = Planned.map(line =>
      if line.granted.isEmpty then line
      else line.copy(from = line.from.copy(granted = Some(typed.id)))
    )
    val merged = Merge.of(
      kept,
      Vector(source("plan", Fills.Granted), typed),
      Report,
      source("report", Fills.Reported),
      Main,
      Some(2026),
      Fills.Reported,
      Set.empty
    )
    merged.leavesGranted shouldBe true
    merged.lines.map(_.granted) shouldBe kept.map(_.granted)
  }

  it should "tell which of the budgeted sums that it leaves out are not those granted" in {
    val report = Report.copy(
      lines = Report.lines.map(line =>
        if line.name == "Example postage (by weight)" then line.copy(budgeted = sum(101)) else line
      ),
      budgeted = sum(5000)
    )
    def told(of: ReadFund) =
      val merged = merge(Planned, of, "report", Fills.Reported)
      merged.leavesGranted shouldBe true
      merged.grantedDiffers.map((line, sum) => (line.name, line.granted, sum))
    told(report).filterNot(told(Report).contains) shouldBe Vector(
      ("Example postage", sum(100), BigDecimal(101)),
      (one(Planned, "total").name, sum(860), BigDecimal(5000))
    )
    merge(Vector.empty, report, "report", Fills.Reported).grantedDiffers shouldBe empty
  }

  it should "tell what was granted where nothing else does, until a later one does" in {
    val first = merge(Vector.empty, Report, "report", Fills.Reported)
    first.leavesGranted shouldBe false
    one(first.lines, "example-room").granted shouldBe sum(55)
    val corrected = fund(
      heading(0, "1", "Example contests"),
      spent(1, "1.1", "Example prizes", 420, 390),
      Row(1, "1.2", "Example postage", None, sum(0))
    )
    val second = merge(first.lines, corrected, "corrected", Fills.Reported).lines
    val prizes = one(second, "example-prizes")
    (prizes.granted, prizes.from.granted) shouldBe (sum(420), Some(SourceId("corrected")))
    one(first.lines, "example-postage-by-weight").granted shouldBe sum(100)
    one(second, "example-postage-by-weight").granted shouldBe None
    // The grant's workbook is the only source of the column from now on.
    val planned = merge(first.lines, Plan, "plan", Fills.Granted).lines
    planned.flatMap(_.from.granted).distinct shouldBe Vector(SourceId("plan"))
    one(planned, "example-room").granted shouldBe sum(50)
  }

  it should "find lines of one name by its budgeted sums, and double nothing" in {
    val plan = fund(
      heading(0, "1", "Example contests"),
      heading(1, "", "Bridging gaps"),
      row(2, "1.1", "Example prizes", 10),
      row(2, "1.X", "Other", 1),
      heading(1, "", "Wider reach"),
      row(2, "1.2", "Example prizes", 20),
      row(2, "1.X", "Other", 2)
    )
    val report = fund(
      heading(0, "1", "Example contests"),
      spent(1, "1.2", "Example prizes", 20, 19),
      spent(1, "1.1", "Example prizes", 10, 9),
      spent(1, "1.X", "Other", 2, 5),
      spent(1, "1.X", "Other", 1, 4)
    )
    val kept = merge(Vector.empty, plan, "plan", Fills.Granted).lines
    val merged = merge(kept, report, "report", Fills.Reported)
    (merged.added, merged.gone) shouldBe (Vector.empty, Vector.empty)
    merged.lines.filter(_.granted.isDefined).map(line => line.granted -> line.reported) should
      contain theSameElementsAs Vector(10 -> 9, 1 -> 4, 20 -> 19, 2 -> 5).map((a, b) =>
        sum(a) -> sum(b)
      )
  }

  it should "have reported its only column of sums, and grant nothing by it" in {
    val lines = merge(Vector.empty, Plan, "final", Fills.Reported).lines
    lines.flatMap(_.granted) shouldBe empty
    one(lines, "example-prizes").reported shouldBe sum(400)
    one(lines, "total").reported shouldBe sum(860)
  }

  "Lines of one name under one parent" should "be told apart by order where nothing else does" in {
    def two(first: Int, second: Int) =
      fund(row(0, "1", "Travel", first), row(0, "1", "Travel", second))
    val kept = merge(Vector.empty, two(10, 20), "one", Fills.Requested).lines
    kept.map(_.key.value) shouldBe Vector("travel", "travel-2")
    val merged = merge(kept, two(30, 40), "two", Fills.Granted)
    merged.added shouldBe empty
    merged.lines.map(_.granted) shouldBe Vector(sum(30), sum(40))
    // A sum tells more than the order.
    val bySum = merge(kept, two(20, 30), "two", Fills.Granted).lines
    bySum.map(line => line.key.value -> line.granted).toMap shouldBe
      Map("travel" -> sum(30), "travel-2" -> sum(20))
  }

  it should "be told apart by their numbers, and never by order against them" in {
    val kept = merge(
      Vector.empty,
      fund(row(0, "1", "Travel", 10), row(0, "2", "Travel", 20)),
      "plan",
      Fills.Granted
    ).lines
    def reported(rows: Row*) =
      val merged = merge(kept, fund(rows*), "report", Fills.Reported)
      merged.lines.map(line => line.number.getOrElse("") -> line.reported).toMap ->
        merged.added.map(_.number)
    reported(spent(0, "2", "Travel", 20, 19), spent(0, "1", "Travel", 10, 9)) shouldBe
      Map("1" -> sum(9), "2" -> sum(19)) -> Vector.empty
    reported(spent(0, "2", "Travel", 20, 19), spent(0, "3", "Travel", 7, 6)) shouldBe
      Map("1" -> None, "2" -> sum(19), "3" -> sum(6)) -> Vector(Some("3"))
    // The sums contradict the numbers of the one, and agree with none.
    reported(spent(0, "2", "Travel", 10, 19), spent(0, "1", "Travel", 20, 9)) shouldBe
      Map("1" -> sum(9), "2" -> sum(19)) -> Vector.empty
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

  "A line that was reworded" should "be found by its number and sum, and its lines by names" in {
    val inner = Vector("Room", "Postage", "Prizes", "Snacks")
    def book(name: String, depth: Int)(line: (Int, String, String, Int) => Row): Vector[Row] =
      line(depth, "1.3", name, 100) +: inner.zipWithIndex.map((of, at) =>
        line(depth + 1, s"1.3.${(at + 1).toString}", of, 25)
      )
    val plan = fund(
      Vector(
        heading(0, "1", "Example programme"),
        row(1, "1.1", "Example contest [EC]", 40),
        row(1, "1.2", "Events for undrepresented groups", 30),
        row(1, "1.4", "Community survey", 0),
        row(1, "1.5", "Other expenses (IT, translation, legal)", 12),
        row(1, "1.6", "Content campaigns", 13)
      ) ++ book("Raising motivation", 1)(row(_, _, _, _))*
    )
    val changed = Vector(
      spent(1, "1.1", "Example contest", 40, 39),
      spent(1, "1.2", "Events for underrepresented groups", 30, 29),
      spent(1, "1.4", "Community surveys", 0, 0),
      spent(1, "1.5", "Other expenses (IT, subscriptions, translation)", 12, 11),
      spent(1, "1.6", "Events, presentations", 13, 14)
    )
    val report = fund(
      (heading(0, "1", "Example programme") +: changed) ++
        book("Raising motivation & resilience", 1)((depth, number, name, sum) =>
          spent(depth, number, name, sum, sum - 1)
        )*
    )
    Vector(Fills.Requested, Fills.Granted).foreach { fills =>
      val kept = merge(Vector.empty, plan, "plan", fills).lines
      val merged = merge(kept, report, "report", Fills.Reported)
      (merged.added, merged.gone) shouldBe (Vector.empty, Vector.empty)
      names(merged.lines) shouldBe names(kept)
      merged.lines.flatMap(_.reported) should have size 10
      merged.reworded shouldBe Vector(
        "Example contest [EC]" -> "Example contest",
        "Events for undrepresented groups" -> "Events for underrepresented groups",
        "Community survey" -> "Community surveys",
        "Other expenses (IT, translation, legal)" ->
          "Other expenses (IT, subscriptions, translation)",
        "Content campaigns" -> "Events, presentations",
        "Raising motivation" -> "Raising motivation & resilience"
      ).map((name, now) => kept.find(_.name == name).getOrElse(fail(name)) -> now)
      unchanged(merge(merged.lines, report, "again", Fills.Reported), merged.lines)
    }
  }

  it should "be added where the number, the sum or the words do not tell it" in {
    val kept = merge(
      Vector.empty,
      fund(
        heading(0, "1", "Example programme"),
        row(1, "1.1", "Example contest", 40),
        row(1, "1.2", "Room and snacks", 0),
        row(1, "1.3", "Postage", 5),
        row(1, "1.3", "Postcards", 5),
        row(1, "", "Example lessons", 7),
        row(1, "1.4", "Travel of the jury", 0)
      ),
      "plan",
      Fills.Granted
    ).lines
    def added(line: Row): Boolean =
      val report = fund(heading(0, "1", "Example programme"), line)
      merge(kept, report, "report", Fills.Reported).added.nonEmpty
    // The number alone, the sum alone, zeros beside other words, one of two, and no number.
    added(spent(1, "1.1", "Example contests of ours", 41, 40)) shouldBe true
    added(spent(1, "1.9", "Example contests of ours", 40, 40)) shouldBe true
    // Two of the three words are the same, but the short one tells nothing.
    added(spent(1, "1.2", "Room and tickets", 0, 3)) shouldBe true
    added(spent(1, "1.2", "Rooms with snaks", 0, 3)) shouldBe false
    added(spent(1, "1.2", "Prizes and tickets", 0, 3)) shouldBe true
    added(spent(1, "1.4", "Visas of the jury", 0, 3)) shouldBe true
    added(spent(1, "1.3", "Letters", 5, 5)) shouldBe true
    added(spent(1, "", "Example courses", 7, 7)) shouldBe true
    added(spent(0, "1.1", "Contest of ours", 40, 40)) shouldBe true
  }

  it should "be told also where it is a heading without a sum, which itself stays as it was" in {
    val plan = fund(heading(0, "1", "Raising motivation"), row(1, "1.1", "Room", 10))
    val report = fund(
      heading(0, "1", "Raising motivation & resilience"),
      spent(1, "1.1", "Room", 10, 9)
    )
    val kept = merge(Vector.empty, plan, "plan", Fills.Granted).lines
    val merged = merge(kept, report, "report", Fills.Reported)
    merged.changed.map((_, now) => now.name) shouldBe Vector("Room")
    merged.reworded shouldBe Vector(one(kept, "raising-motivation") -> report.lines.head.name)
    unchanged(merge(merged.lines, report, "again", Fills.Reported), merged.lines)
    // Another total alone is a change too.
    val more = report.copy(spent = sum(9))
    merge(merged.lines, more, "later", Fills.Reported).reworded shouldBe merged.reworded
  }

  it should "have the sum that was granted, and the one asked for only where that is not known" in {
    val asked = merge(
      Vector.empty,
      fund(row(0, "1.1", "Prizes", 40)),
      "application",
      Fills.Requested
    ).lines
    val granted =
      merge(asked, fund(row(0, "1.1", "Prizes", 30)), "plan", Fills.Granted).lines
    def added(kept: Vector[Line], budgeted: Int): Vector[String] =
      val report = fund(spent(0, "1.1", "Snacks", budgeted, 3))
      names(merge(kept, report, "report", Fills.Reported).added)
    added(asked, 40) shouldBe empty
    added(granted, 40) shouldBe Vector("Snacks")
    added(granted, 30) shouldBe empty
  }

  it should "be no line of another year" in {
    val paired = Planned.map(_.copy(of = LineOf.Programmes(Vector("photos"))))
    val next = fund(heading(0, "1", "Example contests"), row(1, "1.X", "Example buffer", 10))
    val merged = mergeIn(2027, paired, next, "next", Fills.Granted)
    merged.added.map(_.of) shouldBe Vector(LineOf.Programmes(Vector("photos")), LineOf.Nothing)
    merged.reworded shouldBe empty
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

  it should "be told whatever its sums' sources became" in {
    val old = fund(heading(0, "9", "Old heading"), row(1, "9.1", "Old line", 5))
    val both = Plan.copy(lines =
      Plan.lines ++ old.lines.map(line => line.copy(under = line.under.map(_ + Plan.lines.size)))
    )
    val raised =
      both.copy(lines = both.lines.map(line => line.copy(budgeted = line.budgeted.map(_ + 1))))
    val first = merge(Vector.empty, both, "first", Fills.Granted).lines
    val second = merge(first, raised, "second", Fills.Granted).lines
    val third = merge(second, Plan, "third", Fills.Granted)
    names(third.gone) shouldBe Vector("Old heading", "Old line")
    names(third.lines) shouldBe names(Planned)

    val report = fund(spent(0, "1", "Travel", 10, 9), spent(0, "2", "Room", 5, 5))
    val later = fund(spent(0, "1", "Travel", 10, 8), spent(0, "2", "Room", 5, 5))
    val last = fund(spent(0, "2", "Room", 5, 5))
    val before = merge(Vector.empty, report, "first", Fills.Reported).lines
    val corrected = merge(before, later, "second", Fills.Reported).lines
    names(merge(corrected, last, "third", Fills.Reported).gone) shouldBe Vector("Travel")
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

  private val Nowhere = Origins(SourceId("nowhere"), None, None, None)

  "A workbook read again at a public address" should "be the source of what is the same" in {
    val open = SourceId("public")
    val merged = merge(Planned, Plan, "public", Fills.Granted)
    (merged.added, merged.changed, merged.gone, merged.reworded) shouldBe
      (Vector.empty, Vector.empty, Vector.empty, Vector.empty)
    merged.sourcesOnly shouldBe Planned.size
    merged.lines.filterNot(_.isTotal).map(_.from.name).distinct shouldBe Vector(open)
    merged.lines.flatMap(_.from.granted).distinct shouldBe Vector(open)
    merged.lines.map(_.copy(from = Nowhere)) shouldBe Planned.map(_.copy(from = Nowhere))
    unchanged(merge(merged.lines, Plan, "public-2", Fills.Granted), merged.lines)
    unchanged(merge(merged.lines, Plan, "file", Fills.Granted), merged.lines)
  }

  it should "not be that of other sums, nor of those that it only repeats" in {
    val other = Plan.copy(lines =
      Plan.lines.map(line =>
        if line.name == "Example postage" then line.copy(budgeted = sum(101)) else line
      )
    )
    val merged = merge(Planned, other, "public", Fills.Granted)
    merged.changed.map((before, now) => before.name -> now.granted) shouldBe
      Vector("Example postage" -> sum(101))
    merged.sourcesOnly shouldBe Planned.size - 1
    // A name is not without its number, which would be another at the next reading.
    val asked = merge(Vector.empty, Plan, "asked", Fills.Requested).lines
    val renumbered = Plan.copy(lines =
      Plan.lines.map(line =>
        if line.name == "Example postage" then line.copy(number = Some("9.9")) else line
      )
    )
    val granted = merge(asked, renumbered, "public", Fills.Granted).lines
    one(granted, "example-postage").from.name shouldBe SourceId("asked")
    one(granted, "example-prizes").from.name shouldBe SourceId("public")
    unchanged(merge(granted, renumbered, "public", Fills.Granted), granted)
    // What a report repeats of the grant stays the grant's.
    val report = merge(Planned, Report, "public-report", Fills.Reported)
    report.lines.flatMap(_.from.granted).distinct shouldBe Vector(SourceId("plan"))
    val prizes = one(report.lines, "example-prizes")
    // Another spelling is not the same name.
    prizes.from.name shouldBe SourceId("plan")
    one(report.lines, "example-room").from.name shouldBe SourceId("public-report")
  }

  it should "take the place of what a person typed" in {
    val typed = SourceId("typed")
    sources.update(
      "typed",
      Source(typed, SourceOf.Typed, None, LocalDate.of(2026, 3, 1), None)
    )
    val byHand = Planned.map(line =>
      line.copy(from = line.from.copy(name = typed, granted = line.granted.map(_ => typed)))
    )
    val merged = merge(byHand, Plan, "public", Fills.Granted)
    merged.lines.flatMap(_.from.granted).distinct shouldBe Vector(SourceId("public"))
    merged.sourcesOnly shouldBe Planned.size
    unchanged(merge(byHand, Plan, "file", Fills.Granted), byHand)
  }

  "A total asked for twice" should "be the later one, the earlier in its note" in {
    val first = merge(Vector.empty, Plan, "proposal", Fills.Requested).lines
    val year = Plan.copy(budgeted = sum(500))
    val lines = merge(first, year, "year", Fills.Requested).lines
    val total = one(lines, "total")
    (total.requested, total.note) shouldBe (sum(500), Some("requested before: 860"))
    unchanged(merge(lines, year, "year", Fills.Requested), lines)
    // Each earlier sum once, and never the one there is.
    def after(sums: Int*) = sums.zipWithIndex.foldLeft(Vector.empty[Line]) {
      case (kept, (asked, at)) =>
        val book = Plan.copy(budgeted = sum(asked))
        merge(kept, book, s"book-${at.toString}", Fills.Requested).lines
    }
    one(after(860, 500, 860), "total").note shouldBe Some("requested before: 500")
    one(after(860, 500, 860, 400), "total").note shouldBe
      Some("requested before: 500; requested before: 860")
    val noted = after(860).map(_.copy(note = Some("By hand")))
    one(merge(noted, year, "year", Fills.Requested).lines, "total").note shouldBe
      Some("By hand; requested before: 860")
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
    val merged = Merge.of(
      Planned,
      Vector.empty,
      Plan,
      source("s", Fills.Granted),
      small,
      None,
      Fills.Granted,
      Set.empty
    )
    merged.lines.take(Planned.size) shouldBe Planned
    merged.added.map(line => line.fund -> line.year).distinct shouldBe Vector("small" -> None)
    merged.added should have size Planned.size.toLong
  }
