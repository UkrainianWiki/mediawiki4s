package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Path
import java.time.{Instant, LocalDate}

import scala.util.Using

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.Messages
import ua.org.wikimedia.mediawiki4s.id.PageId

/** The report of a made-up year, counted on its 182nd day. The numbers of the golden files are
  * worked out by hand, as the comments here say.
  */
class ReportSpec extends AnyFlatSpec with Matchers with EitherValues with InputFiles:

  import Example.{Commons, Wikipedia}

  private val Today = LocalDate.of(2025, 7, 1)
  private val YearsEnd = LocalDate.of(2026, 1, 10)

  private val Content = Direction("content", "Content", 0.9, 0.5, 0.5, 10)
  private val Learning = Direction("learning", "Learning", 1, 1, 1, 10)

  private val Articles = Metric.PagesCreated("wikipedia")
  private val Everyone =
    Target(Metric.Participants, None, 1000, Basis.Method)

  private val Made = Affiliate(
    Vector(
      Programme("contests", "Contests", "content", BigDecimal("0.80")),
      Programme("community", "Community", "content", 1),
      Programme("education", "Education", "learning", 1),
      Programme("talks", "Talks", "learning", 1)
    ),
    Vector(Content, Learning),
    Vector(
      Everyone,
      Target(Metric.NewEditors, None, 200, Basis.Exact),
      Target(Articles, Some("community"), 100, Basis.Method),
      Target(Metric.Editors, Some("contests"), 150, Basis.Method),
      Target(Metric.Partnerships, Some("contests"), 5, Basis.Method),
      Target(Metric.Organisers, None, 20, Basis.Method)
    )
  )

  private def activity(id: String, name: String, programme: String, start: String, end: String)(
      readings: (String, Reading)*
  ): Activity =
    Example
      .activity(readings*)
      .copy(
        id = id,
        name = name,
        programme = programme,
        start = LocalDate.parse(start),
        end = LocalDate.parse(end)
      )

  private val Photos = Commons -> Reading.Category("Example photos", Listed.Auto)
  private val SignUp = Wikipedia -> Reading.PeoplePage("Example sign-up")

  private val Contest =
    activity("photos", "Example photo contest", "contests", "2025-03-01", "2025-03-31")(Photos)
  private val National =
    activity("national", "National part", "community", "2025-03-01", "2025-03-31")(Photos)
      .copy(within = Some("photos"))
  private val Marathon =
    activity("marathon", "Example marathon", "community", "2025-01-25", "2025-01-31")(
      Wikipedia -> Reading.Template("Example marathon", Listed.Auto),
      SignUp
    )
  private val Training =
    activity("training", "Example training", "education", "2025-04-12", "2025-04-12")()
  private val Summer =
    activity("summer", "Example summer week", "community", "2025-06-28", "2025-07-05")(
      Wikipedia -> Reading.Category("Example summer", Listed.Improved)
    )
  private val Lost =
    activity("lost", "Example lost contest", "contests", "2025-05-01", "2025-05-31")(Photos)
  private val Autumn =
    activity("autumn", "Example autumn contest", "contests", "2025-09-01", "2025-09-30")(Photos)

  /** The accounts by their numbers. */
  private def accounts(numbers: Int*): Set[String] = numbers.map(n => s"ExampleUser$n").toSet

  private def photos(n: Int): Set[FileKey] =
    (1 to n).map(at => FileKey(Commons, s"File:$at.jpg")).toSet

  private def pages(numbers: Int*): Set[PageKey] =
    numbers.map(n => PageKey(Wikipedia, PageId(n))).toSet

  /** The register's rows that type the numbers. */
  private def typedRows(typed: Map[Metric, Long]): Vector[Source] =
    typed.toVector.map((metric, n) => Source(2, "", Reading.Typed(metric, n)))

  private def count(
      activity: Activity,
      editors: Set[String] = Set.empty,
      newEditors: Set[String] = Set.empty,
      typed: Map[Metric, Long] = Map.empty
  ): ActivityCount = ActivityCount(
    activity.copy(sources = activity.sources ++ typedRows(typed)),
    editors,
    newEditors,
    Set.empty,
    Set.empty,
    Set.empty,
    Set.empty,
    false,
    Set.empty,
    0,
    typed,
    Vector.empty,
    Vector.empty,
    0,
    0,
    Vector.empty,
    Set.empty
  )

  /** One of the decisions leaves an uploader out of the photos, so the rule alone gives 101 and the
    * activity has 100 editors; the other is on who is new.
    */
  private val OfContest = count(Contest, accounts(1 to 100*), accounts(1 to 40*)).copy(
    files = photos(400),
    comparisons = Vector(Comparison(RuleName.PhotoPerson, "uploader", "author", 101, 99)),
    decisionsApplied = 2,
    decisionsIdle = 1
  )

  /** Its people and files are in the contest's too. */
  private val OfNational =
    count(National, accounts(1 to 30*), accounts(1 to 10*)).copy(files = photos(120))

  /** Ten of its 70 editors are in the contest too; one who signed up edited. */
  private val OfMarathon = count(Marathon, accounts(91 to 160*), accounts(141 to 160*)).copy(
    signedUp = accounts(141 +: (201 to 230)*),
    created = pages(1 to 50*),
    improved = pages(51 to 80*),
    decisionsApplied = 1
  )

  private val OfTraining = count(
    Training,
    typed = Map(
      Metric.Editors -> 15,
      Metric.NonEditors -> 200,
      Metric.Organisers -> 13,
      Metric.Partnerships -> 12,
      Metric.Other("course_completed") -> 18
    )
  )

  /** Page 50 was created in the marathon, so for the year it is created and not improved. */
  private val OfSummer =
    count(Summer, accounts((1 to 5) ++ (161 to 165)*), accounts(161 to 165*))
      .copy(improved = pages(50 +: (81 to 89)*))

  private val Counts = Vector(OfContest, OfNational, OfMarathon, OfTraining, OfSummer)

  private val Rules: RuleBook =
    val file = write(
      folder().resolve("rules.tsv"),
      Seq(
        "rule\tscope\tvalue\tcompare",
        "photo-person\t\tuploader\tauthor",
        "new\tmarathon\twiki:2\t"
      )
    )
    RuleBook.read(file, Set("marathon"), Set.empty, Map.empty).value

  private def counted(counts: ActivityCount*): Counted = Counted(
    2025,
    Some(Example.Zone),
    counts.toVector,
    Vector.empty,
    Vector.empty,
    Vector.empty,
    Map.empty,
    0,
    0,
    Rules.used,
    Instant.parse("2025-07-01T09:00:00Z"),
    Some(Instant.parse("2025-06-30T09:00:00Z")),
    None,
    Set.empty,
    Map.empty,
    Cohorts.Nobody
  )

  private val Whole: Counted = counted(Counts*).copy(
    failed = Vector(Lost -> "IOException"),
    notBegun = Vector(Autumn),
    notFinal = Map("summer" -> None)
  )

  private def yearOf(of: Counted, affiliate: Affiliate): YearCount =
    val register = Register(
      of.counts.map(_.activity) ++ of.failed.map((activity, _) => activity) ++ of.notBegun
    )
    Year.count(of.counts, affiliate, of.incomplete, register)

  private def wiki(
      of: Counted,
      affiliate: Affiliate = Made,
      labels: Messages = Labels.English,
      today: LocalDate = YearsEnd
  ): String = Report.wiki(yearOf(of, affiliate), of, Rules, labels, today)

  /** What a text has where the bot gave no value, or where it could not be read. */
  private val LeftOver = """\$[0-9]|\{\{(?!formatnum:)|⧼""".r

  private def golden(name: String): String =
    Using.resource(classOf[ReportSpec].getResourceAsStream(name))(in =>
      String(in.readAllBytes, UTF_8)
    )

  /** A section's table: its header and its rows, each a vector of cells. */
  private def table(text: String, heading: String): (Vector[String], Vector[Vector[String]]) =
    val lines = text.linesIterator.dropWhile(_ != s"== $heading ==").drop(1).toVector
    val own = lines.takeWhile(line => !line.startsWith("=="))
    val header = own.find(_.startsWith("! ")).get.stripPrefix("! ").split(" !! ", -1).toVector
    val rows = own
      .filter(_.startsWith("| "))
      .map(_.stripPrefix("| ").split(""" \|\|(?: |$)""", -1).toVector)
    (header, rows)

  // The sums: 100 + 70 + 15 + 10 = 195 editors, 40 + 20 + 5 = 65 of them new, 30 + 200 = 230 more
  // people; the national part is in the contest.
  // Contests: 100 × 0.8 = 80 editors, less 40 new. Community: 70 + 10 editors, 25 new.
  // The method: content returning (40 + 55) × 0.9 = 85.5 -> 90, new (40 + 25) × 0.9 = 58.5 -> 60,
  // others 30 × 0.9 = 27 -> 30; learning returning 15 -> 20, others 200; organisers 13 -> 10 and
  // partnerships 12 -> 10. So 110 + 60 + 230 = 400.
  // Exactly: the accounts 1 to 165, of them 1 to 40 and 141 to 165 new, and 201 to 230; with the
  // typed 15 and 200.
  // Improved: 51 to 80 and 81 to 89.
  "report.wiki" should "be the golden report of the made-up year" in {
    wiki(Whole, today = Today) shouldBe golden("report.wiki")
  }

  "totals.tsv" should "have the same year as data" in {
    Report.totals(yearOf(Whole, Made)) shouldBe golden("totals.tsv")
  }

  "The report" should "hold no account name and no mark left to fill in, in any language" in {
    for language <- Labels.Languages do
      val text = wiki(Whole, labels = Labels.of(language).value, today = Today)
      text should not include "ExampleUser"
      withClue(s"$language: ")(LeftOver.findFirstIn(text) shouldBe None)
    Report.totals(yearOf(Whole, Made)) should not include "ExampleUser"
  }

  it should "show the day of the year and the shares only before the year's end" in {
    val during = wiki(Whole, today = LocalDate.of(2025, 12, 31))
    during should include("day 365 of 365")
    during should include("Share of the target")
    val after = wiki(Whole, today = LocalDate.of(2026, 1, 1))
    for gone <- Vector("The year is not over", "Share", "%") do after should not include gone
    after should include("| Participants || whole affiliate || 1000 || 400 ||")
  }

  it should "round a share down, and give none of a target of 0" in {
    def shareOf(target: Long) =
      val text = wiki(
        counted(OfContest),
        Made.copy(targets = Vector(Target(Metric.Files, None, target, Basis.Method))),
        today = Today
      )
      table(text, "Totals against targets") match
        case (header, rows) => rows.head(header.indexOf("Share of the target"))
    shareOf(401) shouldBe "99%"
    shareOf(300) shouldBe "133%"
    shareOf(0) shouldBe "–"
  }

  it should "round up the share of a figure that is at most so much" in {
    val returning = Target(Metric.ReturningEditors, None, 90, Basis.Method)
    val text =
      wiki(counted(OfContest, OfTraining), Made.copy(targets = Vector(returning)), today = Today)
    val (header, rows) = table(text, "Totals against targets")
    // 40 × 0.9 = 36 -> 40 and 15 -> 20: 60 of 90 are 66.7%.
    rows.head(header.indexOf("Reached")) shouldBe "at most 60"
    rows.head(header.indexOf("Share of the target")) shouldBe "at most 67%"
    text should include("* Shares are rounded down; those marked “at most” are rounded up.")
  }

  it should "say of a year that has not begun that it has not" in {
    val before = counted().copy(notBegun = Vector(Autumn))
    val text = wiki(before, today = LocalDate.of(2024, 12, 31))
    text should include("* The year has not begun")
    for of <- Vector(Today, YearsEnd) do
      wiki(before, today = of) should not include "The year has not begun"
  }

  it should "say incomplete beside every total that lacks an activity" in {
    val of = Whole.copy(notBegun = Vector.empty, notFinal = Map.empty)
    val text = wiki(of)
    for heading <- Vector("Totals against targets", "People, counted in three ways") do
      val (header, rows) = table(text, heading)
      header.last shouldBe "Remarks"
      for row <- rows if !row.contains("Community") do
        withClue(row)(row.last should include("incomplete"))
    val (_, programmes) = table(text, "Programmes")
    programmes.filter(_.last.contains("incomplete")).map(_.head) shouldBe Vector("Contests")
    text should include("(incomplete)")
    val totals = Report.totals(yearOf(of, Made)).linesIterator.toVector
    totals.head shouldBe "# incomplete: not counted: lost"
    totals.filter(_.startsWith("\t")).foreach(_ should include("\tyes\t"))
  }

  it should "say incomplete beside the people and files that lack a contest's own photos" in {
    val wlx = Contest.copy(sources =
      Vector("" -> Reading.Wlx(Path.of("wlx"), "example")).map(Source(2, _, _))
    )
    val of = counted(count(wlx), OfMarathon, OfTraining)
    val text = wiki(of)
    text should include("stands beside numbers of people, files and objects that leave out")
    text should include("This concerns: “Example photo contest”.")
    val Lacking = Vector(
      "Participants",
      "Editors",
      "New editors",
      "Returning editors",
      "Participants who did not edit",
      "Files"
    )
    val (header, totals) = table(text, "Totals against targets")
    val whole = totals.filter(row => row(1) == "whole affiliate")
    whole.filter(_.last == "incomplete").map(_.head) should contain theSameElementsAs Lacking
    whole.filter(_.head == "Files").head(header.indexOf("Reached")) shouldBe "not known"
    table(text, "People, counted in three ways") match
      case (_, rows) => rows.map(_.last).distinct shouldBe Vector("incomplete")
    for (heading, marked) <- Vector(
        "Programmes" -> Vector("Contests"),
        "Directions" -> Vector("Content"),
        "Activities" -> Vector("Example photo contest")
      )
    do
      val (_, rows) = table(text, heading)
      rows.filter(_.last.contains("incomplete")).map(_.head) shouldBe marked
    val data =
      Report.totals(yearOf(of, Made)).linesIterator.map(_.split("\t", -1).toVector).toVector
    data.head(6) shouldBe "incomplete"
    data.filter(row => row.head.isEmpty && row(6) == "yes").map(_(1)).distinct shouldBe Vector(
      "participants",
      "editors",
      "new_editors",
      "returning_editors",
      "non_editors",
      "files"
    )
    data.filter(row => row.head == "contests" && row(1) == "partnerships").map(_(6)) shouldBe
      Vector("no")
  }

  it should "say incomplete beside the objects typed for one contest where another lacks its own" in {
    val wlx = Contest.copy(sources = Vector(Source(2, "", Reading.Wlx(Path.of("wlx"), "example"))))
    val objects = Vector(Metric.Objects, Metric.ObjectsFirst)
    val other = count(
      Marathon.copy(programme = "contests"),
      typed = Map(Metric.Objects -> 50, Metric.ObjectsFirst -> 5)
    )
    def marked(of: ActivityCount*): Vector[String] =
      Report
        .totals(yearOf(counted(of*), Made))
        .linesIterator
        .map(_.split("\t", -1).toVector)
        .filter(row => row.head.isEmpty && row(6) == "yes")
        .map(_(1))
        .toVector
    marked(count(wlx), other) should contain allElementsOf objects.map(_.id)
    marked(other) should contain noElementsOf objects.map(_.id)
    table(wiki(counted(count(wlx), other)), "Totals against targets") match
      case (_, rows) =>
        rows.filter(_.head.startsWith("Objects")).map(_.last).distinct shouldBe Vector("incomplete")
  }

  it should "say that an activity not counted shows no typed number either, only where one is" in {
    val said = "* An activity that was not counted or has not begun shows no figures"
    wiki(counted(OfContest)) should not include said
    wiki(counted(OfContest).copy(failed = Vector(Lost -> "IOException"))) should include(said)
    wiki(counted(OfContest).copy(notBegun = Vector(Autumn))) should include(said)
  }

  it should "have no mark, nor the words for one, where nothing is wrong" in {
    val text = wiki(counted(OfContest))
    for mark <- Vector("incomplete", "so far", "see the notes", "at least", "at most", "typed in")
    do text should not include s"“$mark”"
    val (header, _) = table(text, "People, counted in three ways")
    header should not contain "Remarks"
    Report.totals(yearOf(counted(OfContest), Made)) should startWith("programme\tmetric")
  }

  it should "show the edits with a hashtag for its activity alone, never added up" in {
    val tag = Wikipedia -> Reading.Hashtag(Hashtag.of("#ExampleWeek").get)
    val week = activity("week", "Example week", "community", "2025-02-01", "2025-02-07")(tag)
    val of = counted(count(week, accounts(1 to 3*)).copy(taggedEdits = 12), OfContest)
    val text = wiki(of)
    val (header, rows) = table(text, "Activities")
    rows.map(_(header.indexOf("Edits with the hashtag"))) shouldBe Vector("12", "")
    text should include("never added up: Edits with the hashtag.")
    table(text, "Totals against targets") match
      case (_, totals) => totals.map(_.head) should not contain "Edits with the hashtag"
    val lines = Report.activities(of).linesIterator.map(_.split("\t", -1).toVector).toVector
    lines.tail.map(_(lines.head.indexOf("edits"))) shouldBe Vector("12", "")
    Report.totals(yearOf(of, Made)) should not include "edits"
    Report.activities(counted(OfContest)) should not include "edits"
    // Its editors are not those of the rule `improved`, which the table of the rules has.
    text should include(
      "* Activities with a hashtag (“Example week”): whoever made an edit with the hashtag is an " +
        "editor, however small the edit, unless it was reverted or undoes another. Whether they " +
        "improved an article is not asked. Some participants may be missing"
    )
    wiki(of, labels = Labels.of("uk").value) should include("* Заходи з гештегом («Example week»)")
    wiki(counted(OfContest)) should not include "with a hashtag"
  }

  it should "say of whom the rule improved is not asked where the register names the editors" in {
    val results = Wikipedia ->
      Reading.Accounts(Path.of("results.txt"), accounts(1).toVector, PeopleAs.Editors)
    val contest =
      activity("results", "Example results", "community", "2025-02-01", "2025-02-07")(results)
    val of = counted(count(contest, accounts(1)), OfMarathon)
    wiki(of) should include(
      "* Activities whose editors are taken from a list of participants (“Example results”): " +
        "whoever the list names is an editor. Whether they improved an article is not asked.\n"
    )
    wiki(of, labels = Labels.of("uk").value) should include("(«Example results»)")
    wiki(counted(OfMarathon)) should not include "from a list of participants"
  }

  it should "have the metrics in one order, in the table of the activities and in the data" in {
    val typed = Map[Metric, Long](
      Metric.Organisers -> 1,
      Metric.Partnerships -> 1,
      Metric.Files -> 1,
      Metric.Objects -> 1,
      Metric.Other("course_completed") -> 1
    )
    val of = counted(OfMarathon, count(Training, typed = typed))
    val (header, _) = table(wiki(of), "Activities")
    val shown = header.dropWhile(_ != "Participants").takeWhile(!_.startsWith("Of these"))
    val data = Report.activities(of).linesIterator.next().split("\t").toVector
    val ids = data.dropWhile(_ != "participants").takeWhile(_ != "typed")
    ids shouldBe Vector(
      "participants",
      "editors",
      "new_editors",
      "returning_editors",
      "non_editors",
      "organisers",
      "partnerships",
      "pages_created:wikipedia",
      "pages_improved:wikipedia",
      "files",
      "objects",
      "course_completed"
    )
    shown should have size ids.size
    Vector("organisers", "pages_created:wikipedia", "files").map(ids.indexOf(_)) shouldBe
      Vector("Organisers", "Pages created, Wikipedia", "Files").map(shown.indexOf(_))
  }

  it should "give the totals alone where there are no targets" in {
    val text = wiki(counted(OfContest), Made.copy(targets = Vector.empty), today = Today)
    val (header, rows) = table(text, "Totals")
    header shouldBe
      Vector("Figure", "Programme", "Total", "How it is counted", "Exact count of people")
    rows.head shouldBe
      Vector("Participants", "whole affiliate", "80", "affiliate’s method", "100")
    // 100 × 0.8 = 80 editors, of them 40 new: 40 × 0.9 = 36 -> 40, and the same returning.
  }

  it should "say what a typed total is made of" in {
    val typed = count(Training, typed = Map(Metric.Files -> 5, Articles -> 3))
    val (header, rows) = table(wiki(counted(OfContest, typed)), "Totals against targets")
    val by = rows.map(row => row.head -> row(header.indexOf("How it is counted"))).toMap
    by("Files") shouldBe "count and numbers typed in"
    by("Pages created, Wikipedia") shouldBe "numbers typed in"
  }

  it should "say so by the numbers that are in the total, not by those left out of it" in {
    def filesBy(counts: ActivityCount*) =
      val (header, rows) = table(wiki(counted(counts*)), "Totals against targets")
      val row = rows.filter(row => row.head == "Files" && row(1) == "whole affiliate").head
      (row(header.indexOf("Reached")), row(header.indexOf("How it is counted")))
    val typed = count(Contest.copy(sources = Vector.empty), typed = Map(Metric.Files -> 400))
    filesBy(typed, OfNational) shouldBe ("400", "numbers typed in")
    filesBy(OfContest, OfNational.copy(typed = Map(Metric.Files -> 50))) shouldBe
      ("400", "count")
  }

  it should "explain a small typed number that the method rounds to 0" in {
    val few = count(Training, typed = Map(Metric.Organisers -> 4))
    val text = wiki(counted(few))
    val (header, rows) = table(text, "Totals against targets")
    val organisers = rows.filter(_.head == "Organisers").head
    organisers(header.indexOf("Reached")) shouldBe "0"
    val totals = text.linesIterator.takeWhile(_ != "== People, counted in three ways ==")
    totals.mkString should include("so a small number can become 0")
  }

  it should "not call the new editors at least so many where they are not known" in {
    val text = wiki(counted(OfTraining))
    val (_, rows) = table(text, "People, counted in three ways")
    rows.filter(_.head == "New editors").head.slice(1, 4).distinct shouldBe Vector("not known")
    text should not include "at least as many as shown"
    text should include("How many editors are new is not known.")
    wiki(counted(OfContest, OfTraining)) should include("at least as many as shown")
  }

  it should "leave a cell empty for what an activity does not count" in {
    val (header, rows) = table(wiki(Whole), "Activities")
    def cells(activity: String) = header.zip(rows.filter(_.head == activity).head).toMap
    val contest = cells("Example photo contest")
    for empty <- Vector("Partnerships", "Organisers", "Pages created, Wikipedia") do
      contest(empty) shouldBe ""
    // Its editors were typed without the new ones.
    val training = cells("Example training")
    training("New editors") shouldBe "not known"
    training("Returning editors") shouldBe "not known"
    training("Files") shouldBe ""
    // It was to count these, and could not.
    val lost = cells("Example lost contest")
    for sought <- Vector("Participants", "Editors", "New editors", "Files") do
      lost(sought) shouldBe "not known"
    lost("Partnerships") shouldBe ""
    wiki(Whole) should include("* An empty cell under a figure")
  }

  it should "give what the method is worked out from, by hand to the same total" in {
    val text = wiki(Whole)
    val (header, rows) = table(text, "Directions")
    header.take(6) shouldBe Vector(
      "Direction",
      "Programmes",
      "Coefficient for people",
      "Coefficient for organisers",
      "Coefficient for partnerships",
      "Partnerships rounded to"
    )
    rows.map(_.take(6)) shouldBe Vector(
      Vector("Content", "Contests, Community", "0.9", "0.5", "0.5", "10"),
      Vector("Learning", "Education, Talks", "1", "1", "1", "10")
    )
    def of(column: String) = rows.map(_(header.indexOf(column)))
    of("Participants") shouldBe Vector("180", "220")
    of("Returning editors") shouldBe Vector("90", "at most 20")
    of("New editors") shouldBe Vector("60", "not known")
    of("Participants who did not edit") shouldBe Vector("30", "200")
    of("Organisers") shouldBe Vector("not known", "10")
    of("Remarks") shouldBe Vector("incomplete, so far", "")
  }

  it should "say that the comparison is before the decisions, whose numbers it has not" in {
    val text = wiki(counted(OfContest))
    val (header, rows) = table(text, "Activities")
    rows.head(header.indexOf("Editors")) shouldBe "100"
    val (_, compared) = table(text, "What another rule would give")
    compared.head(3) should startWith("101:")
    text should include("before what people decided on the rule compared")
    text should include("The totals follow the rule used and all the decisions.")
  }

  it should "tell what the row of a part's programme lacks, and what its exact count has" in {
    val editors = Target(Metric.Editors, Some("community"), 100, Basis.Method)
    val text = wiki(Whole, Made.copy(targets = Vector(editors)))
    val (_, rows) = table(text, "Totals against targets")
    rows.head.slice(3, 6) shouldBe Vector("80", "affiliate’s method", "105")
    text should include(
      "* “National part” is a part of “Example photo contest”, which is in the programme " +
        "“Contests”. So the row of its own programme has neither its people nor the numbers " +
        "typed in for it, though an exact count for its own programme has its accounts."
    )
  }

  it should "write a measure's own name so that it cannot change the page" in {
    val odd = Map[Metric, Long](Metric.Other("a__notoc__") -> 1)
    wiki(counted(count(Training, typed = odd))) should include(
      "never added up: <nowiki>a__notoc__</nowiki>."
    )
  }

  it should "tell a part that brings its own figures, and by which name" in {
    wiki(counted(OfNational).copy(failed = Vector(Contest -> "IOException"))) should (include(
      "* “National part” is a part of “Example photo contest”, which is not among the activities " +
        "counted. So its own figures are in the totals."
    ) and not include "not added to the totals again")
  }

  it should "tell a number typed for a part that is in no total, and mark the figure" in {
    val part = OfNational.copy(typed = Map(Metric.Organisers -> 4))
    val text = wiki(counted(OfContest, part, OfTraining))
    text should include(
      "* Organisers: the number typed in for “National part” (4) is in no total, as the activity " +
        "it is a part of has no such figure, or a smaller one."
    )
    val (_, rows) = table(text, "Totals against targets")
    rows.filter(_.last == "see the notes").map(_.head) shouldBe Vector("Organisers")
    // Contests has none of the four, so nothing may say that it does.
    text should not include "in the figures of that programme"
    val (_, programmes) = table(text, "Programmes")
    programmes.map(row => row.head -> row.last).toMap.get("Contests") shouldBe
      Some("see the notes")
  }

  it should "tell the people of a part whom its whole lacks, and mark the figures" in {
    val month = Contest.copy(sources = Vector.empty)
    val whole = count(month).copy(signedUp = accounts(1))
    val of = counted(whole, OfNational)
    val text = wiki(of)
    text should include(
      "* Editors: 30 people were counted for the parts of “Example photo contest” (“National " +
        "part”), but not for “Example photo contest” itself. So the sum of the activities and the " +
        "affiliate’s method do not count them for this activity, while the exact count does."
    )
    text should include("* New editors: 10 people were counted for the parts")
    text should include("* “see the notes”:")
    // Account 1 signed up for the whole and edited in the part.
    val (_, rows) = table(text, "People, counted in three ways")
    rows.filter(_.last == "see the notes").map(_.head) shouldBe
      Vector("Participants", "Editors", "New editors", "Returning editors")
    val totals = Report.totals(yearOf(of, Made)).linesIterator.map(_.split("\t", -1).toVector)
    totals.filter(row => row.take(2) == Vector("", "participants")).map(_.last).toSet shouldBe
      Set("yes")
    text should not include "ExampleUser"
    wiki(counted(OfContest, OfNational)) should not include "were counted for the parts"
  }

  it should "tell of a programme the signers of a part who edited in another programme" in {
    val signed = count(National.copy(programme = "contests")).copy(signedUp = accounts(1, 2))
    val beside = count(Summer, accounts(1))
    val text = wiki(counted(count(Contest, accounts(3)), signed, beside))
    val programmes = table(text, "Programmes") match
      case (_, rows) => rows.map(row => row.head -> row.last).toMap
    programmes("Contests") shouldBe "see the notes"
    text should include(
      "* Participants who did not edit, the programme “Contests”: 2 people were counted for the " +
        "parts of “Example photo contest” (“National part”), but not for “Example photo contest” " +
        "itself. So the row of the programme does not count them for this activity, while an exact " +
        "count for the programme does. Whoever of them edited in another programme is an editor in " +
        "the exact count of the year.\n"
    )
    text should include("* Participants who did not edit: 1 person was counted for the parts")
    // Where the year lacks the same people, it is told once.
    val same = wiki(counted(count(Contest, accounts(3)), signed))
    same should not include "the programme “Contests”:"
    same should include("* Participants who did not edit: 2 people were counted for the parts")
  }

  it should "mark the content that a programme lacks of its part's typed numbers" in {
    val part = OfNational.copy(typed = Map(Metric.Files -> 50))
    val files = Target(Metric.Files, Some("community"), 200, Basis.Method)
    val of = counted(OfContest, part)
    val affiliate = Made.copy(targets = Vector(files))
    val (_, rows) = table(wiki(of, affiliate), "Totals against targets")
    rows.head.head shouldBe "Files"
    rows.head.last shouldBe "see the notes"
    val totals = Report.totals(yearOf(of, affiliate)).linesIterator.toVector
    totals.filter(_.startsWith("community\tfiles")).map(_.split('\t').last) shouldBe Vector("yes")
    totals.filter(_.startsWith("contests\tfiles")).map(_.split('\t').last) shouldBe Vector("no")
  }

  it should "tell a typed number too low for its parts, and mark what is made of it" in {
    val whole = count(Contest, typed = Map(Metric.Editors -> 3, Metric.NewEditors -> 0))
    val text = wiki(counted(whole, OfNational))
    text should include(
      "* Editors: the number typed in for “Example photo contest” is lower than what was counted " +
        "for its parts."
    )
    val (_, rows) = table(text, "People, counted in three ways")
    rows.filter(_.last == "see the notes").map(_.head) shouldBe
      Vector("Participants", "Editors", "New editors", "Returning editors")
  }

  it should "tell a coefficient that is too low, and mark the programme" in {
    val low = Made.copy(programmes =
      Vector(Programme("contests", "Contests", "content", BigDecimal("0.3")))
    )
    val text = wiki(counted(OfContest), low.copy(targets = Vector.empty))
    text should include("fewer editors than the new ones alone: “Contests”.")
    val (_, rows) = table(text, "Programmes")
    rows.map(_.last) shouldBe Vector("see the notes")
    rows.head.take(6) shouldBe Vector("Contests", "0.3", "40", "40", "40", "0")
  }

  it should "write a name so that it cannot change the page" in {
    val odd = "A [[B]] | <b>C</b>"
    val named = Made.copy(programmes = Made.programmes.map(_.copy(name = odd)))
    val text = wiki(counted(OfContest, OfNational), named.copy(targets = Vector.empty))
    val safe = "<nowiki>A [[B]] &#124; &lt;b>C&lt;/b></nowiki>"
    text should not include odd
    text should include(s"| $safe || 0.8 ||")
    text should include(s"in the programme “$safe”")
  }

  it should "say what each value of a rule means" in {
    val values = Vector("author", "wiki:0", "global:3", "no-edits-before:0", "net:5", "edits:2")
    def compared(rule: RuleName, value: String) = Comparison(rule, value, value, 1, 1)
    val comparisons = values.map(value =>
      val rule = RuleName.values.find(rule => RuleText.of(rule, value, Labels.English).nonEmpty)
      compared(rule.get, value)
    )
    val (_, rows) = table(
      wiki(counted(OfContest.copy(comparisons = comparisons))),
      "What another rule would give"
    )
    rows.map(_.last) shouldBe Vector(
      "1: the account named as the author on the file’s page, or else the one that uploaded it",
      "1: registered on the activity’s wiki on its first day or later",
      "1: registered their account, one for all wikis, no earlier than 3 days before the " +
        "activity’s first day",
      "1: made no edit on any wiki before the activity’s first day",
      "1: whoever made it longer by at least 5 bytes",
      "1: whoever edited it at least 2 times"
    )
    rows.map(row => row(2)).distinct shouldBe Vector("Editors", "New editors")
  }

  private val Followed =
    Vector(1 -> Kept.Of(3), 3 -> Kept.Of(0), 6 -> Kept.NotYet, 12 -> Kept.NotYet)

  private def cohorts(of: Cohort*): Cohorts =
    Cohorts.Nobody.copy(followed = of.toVector)

  private val Still = "Who still edits"

  "The section on retention" should "show a group of the least size, and hide a smaller one" in {
    val cohort = Cohort(Marathon, CohortGroup(9, Followed), CohortGroup(10, Followed), 10, 0, 0)
    val text = wiki(counted(OfMarathon).copy(retention = cohorts(cohort)), today = Today)
    val (header, rows) = table(text, Still)
    header shouldBe Vector(
      "Activity",
      "Days",
      "Group",
      "People",
      "After 1 month",
      "After 3 months",
      "After 6 months",
      "After 12 months"
    )
    val of = Vector("Example marathon", "2025-01-25 – 2025-01-31")
    rows shouldBe Vector(
      of ++ Vector("New editors", "fewer than 10", "–", "–", "–", "–"),
      of ++ Vector("Returning editors", "10", "3", "0", "not yet", "not yet")
    )
    text should include("30 days that begin that many months after the activity’s last day")
    text should include("as of 2025-07-01")
    text should include("* “not yet”: these 30 days were not over on that day.")
    text should include("* The numbers of a small group are not shown")
  }

  it should "explain only what it shows" in {
    val over = Retention.Months.map(_ -> Kept.Of(1))
    val cohort = Cohort(Marathon, CohortGroup(10, over), CohortGroup(10, over), 10, 0, 0)
    val text = wiki(counted(OfMarathon).copy(retention = cohorts(cohort)))
    text should include(Still)
    for word <- Vector(
        "not yet",
        "small group",
        "in neither group",
        "could not be followed",
        "those who took them",
        "these numbers may still change"
      )
    do text should not include word
    text.linesIterator.find(_.startsWith("! Activity !! Days !! Group")).get should
      not include "Remarks"
  }

  it should "say of whom it is not known whether they are new, and what may still change" in {
    val wlx =
      Contest.copy(sources = Vector(Source(2, "", Reading.Wlx(Path.of("cache"), "example"))))
    val of = Vector(
      Cohort(wlx, CohortGroup(10, Followed), CohortGroup(10, Followed), 10, 4, 0),
      Cohort(Summer, CohortGroup(10, Followed), CohortGroup(10, Followed), 10, 0, 45)
    )
    val all = cohorts(of*).copy(
      failed = Vector(Lost -> "IOException"),
      open = Set("summer")
    )
    val text = wiki(counted(OfMarathon).copy(retention = all))
    val (_, rows) = table(text, Still)
    rows.map(_.last) shouldBe Vector("incomplete", "incomplete", "so far", "so far")
    text should include(
      "* Editors of “Example photo contest” in neither group, as it is not known whether they " +
        "are new: 4.\n"
    )
    text should include(
      s"* Editors of “${Summer.name}” in neither group, as they were typed in only as a number " +
        "and the bot does not know who they are: 45.\n"
    )
    val section = text.drop(text.indexOf(Still))
    section should include(
      "* “incomplete”: the photos of a contest are not counted yet, so those who took them are " +
        "not among these people. This concerns: “Example photo contest”.\n"
    )
    section should include(
      "* “so far”: these numbers may still change, since these activities were not over when " +
        s"they were counted: “${Summer.name}”.\n"
    )
    text should include(
      "* The editors of these activities could not be followed: “Example lost contest”."
    )
  }

  it should "be written in Ukrainian too" in {
    val cohort = Cohort(Marathon, CohortGroup(9, Followed), CohortGroup(10, Followed), 10, 2, 45)
    val text = wiki(
      counted(OfMarathon).copy(retention = cohorts(cohort)),
      labels = Labels.of("uk").value
    )
    val (header, rows) = table(text, "Хто редагує й далі")
    header.drop(4) shouldBe
      Vector("Через 1 місяць", "Через 3 місяці", "Через 6 місяців", "Через 12 місяців")
    rows.map(_(3)) shouldBe Vector("менше ніж 10", "10")
    text should include("* У стовпцях «Через …» показано, скільки людей станом на ")
    text should include("бо невідомо, чи вони нові: 2.\n")
    text should include("і бот не знає, хто вони: 45.\n")
    LeftOver.findFirstIn(text) shouldBe None
  }
