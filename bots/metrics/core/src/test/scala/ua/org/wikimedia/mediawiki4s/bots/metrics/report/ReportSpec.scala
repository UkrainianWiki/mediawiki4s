package ua.org.wikimedia.mediawiki4s.bots.metrics.report

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Path
import java.time.LocalDate

import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.Messages
import ua.org.wikimedia.mediawiki4s.bots.metrics.count.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.{Example, MadeUpYear}
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}

/** The report of a made-up year, counted on its 182nd day. The numbers of the golden files are
  * worked out by hand, as the comments here say.
  */
class ReportSpec extends AnyFlatSpec with Matchers with MadeUpYear:

  import Example.Wikipedia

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
        Made.copy(targets =
          Vector(Target(2025, TargetMetric.Counted(Metric.Files), None, target, Basis.Method))
        ),
        today = Today
      )
      table(text, "Totals against targets") match
        case (header, rows) => rows.head(header.indexOf("Share of the target"))
    shareOf(401) shouldBe "99%"
    shareOf(300) shouldBe "133%"
    shareOf(0) shouldBe "–"
  }

  it should "show a target of pages created and improved together beside both" in {
    val pages = Target(2025, TargetMetric.Pages("wikipedia"), None, 100, Basis.Method)
    val affiliate = Made.copy(targets = Vector(pages))
    val summer = OfSummer.copy(typed = Map(Metric.PagesImproved("wikipedia") -> 21))
    val of = counted(OfMarathon, summer)
    val (_, rows) = table(wiki(of, affiliate, today = Today), "Totals against targets")
    val shown = rows.filter(_.head.startsWith("Pages")).map(_.take(6))
    shown shouldBe Vector(
      Vector(
        "Pages created and improved, Wikipedia",
        "whole affiliate",
        "100",
        "110",
        "110%",
        "count and numbers typed in"
      ),
      Vector("Pages created, Wikipedia", "whole affiliate", "–", "50", "–", "count"),
      Vector(
        "Pages improved, Wikipedia",
        "whole affiliate",
        "–",
        "60",
        "–",
        "count and numbers typed in"
      )
    )
    val totals = Report.totals(yearOf(of, affiliate)).linesIterator.map(_.split("\t", -1).toVector)
    totals.filter(_(1) == "pages:wikipedia").map(_.slice(1, 6)).toVector shouldBe
      Vector(Vector("pages:wikipedia", "count", "110", "", "100"))
    wiki(of, affiliate, labels = Labels.of("uk").value) should include(
      "Створені й поліпшені сторінки, Вікіпедія"
    )
  }

  it should "round up the share of a figure that is at most so much" in {
    val returning =
      Target(2025, TargetMetric.Counted(Metric.ReturningEditors), None, 90, Basis.Method)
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

  private val WithObjects =
    Contest.copy(sources = Vector(Source(2, "commons.wikimedia", Reading.Wlx("Example"))))
  private val OnPage = ContestKey("commons.wikimedia", PageId(1), 2026)
  private def shot(n: Long) = Some(Set(ContestNumber(OnPage, RevisionId(7001), n)))
  private val OfPhotos = Pictured(shot(3), shot(1), None)

  it should "say incomplete beside the objects pictured first alone, where they are not known" in {
    val other = count(
      Marathon.copy(programme = "contests"),
      typed = Map(Metric.Objects -> 50, Metric.ObjectsFirst -> 5)
    )
    val known = count(WithObjects).copy(pictured = OfPhotos)
    val unknown = known.copy(pictured = OfPhotos.copy(first = None))
    def marked(of: ActivityCount*): Vector[Vector[String]] =
      Report
        .totals(yearOf(counted(of*), Made))
        .linesIterator
        .map(_.split("\t", -1).toVector)
        .filter(row => row.head.isEmpty && row(7) == "yes")
        .map(row => Vector(row(1), row(3)))
        .toVector
    marked(known, other) shouldBe empty
    marked(unknown) shouldBe Vector(Vector("objects_first", ""))
    marked(unknown, other) shouldBe Vector(Vector("objects_first", "5"))
    val (_, rows) = table(wiki(counted(unknown, other)), "Totals against targets")
    rows.filter(_.last == "incomplete").map(_.head) shouldBe
      Vector("Objects pictured for the first time")
    wiki(counted(unknown)) should include(
      "found no such total on the contest’s page: “Example photo contest”."
    )
    wiki(counted(known)) should not include "incomplete"
  }

  it should "say incomplete beside the objects of a contest whose page does not tell them" in {
    val none = count(WithObjects).copy(pictured = Pictured(None, None, None))
    val text = wiki(counted(none))
    val (_, rows) = table(text, "Totals against targets")
    rows.filter(_.last == "incomplete").map(_.head) shouldBe
      Vector("Objects pictured", "Objects pictured for the first time")
    text should include(
      "found no total of the objects on the contest’s page: “Example photo contest”."
    )
    text should not include "found no such total"
  }

  it should "say that an activity not counted shows no typed number either, only where one is" in {
    val said = "* An activity that was not counted or has not begun shows no figures"
    wiki(counted(OfContest)) should not include said
    wiki(counted(OfContest).copy(failed = Vector(Lost -> NotRead))) should include(said)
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
    rows.map(_(header.indexOf("Edits with the hashtag"))) shouldBe Vector("", "12")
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

  it should "tell in the notes what the figures of the sources leave out" in {
    val notes = Vector(
      Note.SourcesUnread(2),
      Note.SourcesOfNew(3, 7),
      Note.SourcesCitedAgain(4),
      Note.OnlyLinks(5),
      Note.OnlyFootnotes(Vector("de.wikipedia", "fr.wikipedia"))
    )
    Report.notesOf(counted(OfContest), OfContest.copy(notes = notes)) should contain allOf (
      "Edits with a hashtag of which it is not known whether they added a source, as a text of " +
        "the article is hidden or was deleted: 2",
      "Articles begun with a tagged edit, in neither figure of the sources added: 3, with 7 sources",
      "Edits, among those that added a source, that only cite one the article had already: 4",
      "Edits that added an external link and no source, not among those that added one: 5",
      "Sources are found only in footnotes on de.wikipedia, fr.wikipedia: what its articles call " +
        "their lists of literature and sources is not known to the bot"
    )
  }

  it should "show the sources added for its activity, and the rule on them only there" in {
    val tag = Wikipedia -> Reading.Hashtag(Hashtag.of("#ExampleWeek").get, sources = true)
    val week = activity("week", "Example week", "community", "2025-02-01", "2025-02-07")(tag)
    val of = counted(
      count(week, accounts(1 to 3*)).copy(taggedEdits = 12, sources = Some(AddedSources(9, 21))),
      OfContest
    )
    val text = wiki(of)
    val (header, rows) = table(text, "Activities")
    rows.map(_(header.indexOf("Edits that added a source"))) shouldBe Vector("", "9")
    rows.map(_(header.indexOf("Sources added"))) shouldBe Vector("", "21")
    text should include("Whom an edit with the hashtag counts")
    text should include("* Activities whose sources are counted (“Example week”)")
    text should not include "An exception to the rule on hashtags"
    val lines = Report.activities(of).linesIterator.map(_.split("\t", -1).toVector).toVector
    lines.tail.map(_(lines.head.indexOf("sources_added"))) shouldBe Vector("21", "")
    wiki(of, labels = Labels.of("uk").value) should include("(«Example week»): редагування додало")
    wiki(counted(OfContest)) should not include "Whom an edit with the hashtag counts"
    val file = write(folder().resolve("rules.tsv"), Seq("rule\tscope\tvalue", "tagged\t\tsource"))
    val strict = RuleBook.read(file, Set.empty, Set.empty, Map.empty).value
    Report.wiki(yearOf(of, Made), of, strict, Labels.English, YearsEnd) should include(
      "An exception to the rule on hashtags"
    )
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

  it should "say once that the year has no targets, in every language" in {
    val none = Made.copy(targets = Vector.empty)
    val text = wiki(counted(OfContest), none, today = Today)
    text.linesIterator.count(_ == "* There are no targets for 2025.") shouldBe 1
    wiki(counted(OfContest), today = Today) should not include "no targets"
    wiki(counted(OfContest), none, labels = Labels.of("uk").value) should include(
      "* На 2025 рік цілей немає.\n"
    )
  }

  it should "say of which year the targets are when it is another" in {
    val earlier = Made.copy(targets = Made.targets.map(_.copy(year = 2024)))
    val text = wiki(counted(OfContest), earlier, today = Today)
    val (header, _) = table(text, "Totals against the targets of 2024")
    header should contain("Target of 2024")
    header should not contain "Target"
    text should include("* These are the targets of 2024, not of 2025.\n")
    val totals = Report.totals(yearOf(counted(OfContest), earlier)).linesIterator.toVector
    val at = totals.head.split("\t").indexOf("target_year")
    totals.tail.map(_.split("\t", -1)(at)).toSet shouldBe Set("", "2024")
    val ukrainian = wiki(counted(OfContest), earlier, labels = Labels.of("uk").value)
    ukrainian should include("== Підсумки й цілі 2024 року ==")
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
    of("Came or signed up, no edits") shouldBe Vector("30", "200")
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

  it should "tell what the row of a part's programme lacks, and what its target is compared with" in {
    val editors =
      Target(2025, TargetMetric.Counted(Metric.Editors), Some("community"), 100, Basis.Method)
    val text = wiki(Whole, Made.copy(targets = Vector(editors)))
    val (_, rows) = table(text, "Totals against targets")
    rows.head.slice(3, 6) shouldBe Vector("110", "affiliate’s method", "105")
    text should include(
      "* “National part” is a part of “Example photo contest”, which is in the programme " +
        "“Contests”. So the row of its own programme has neither its people nor the numbers " +
        "typed in for it, but the figure that a target of its own programme is compared with " +
        "has both."
    )
    // All of it is in the figure, so nothing below the tables changes how it is to be read.
    rows.head.last shouldBe "so far"
    table(text, "Programmes") match
      case (header, programmes) => programmes(1)(header.indexOf("Editors")) shouldBe "80"
  }

  it should "say why the programmes may add up to more than the affiliate, once" in {
    val why = "so the programmes may add up to more than the whole affiliate."
    for basis <- Basis.values do
      val editors =
        Target(2025, TargetMetric.Counted(Metric.Editors), Some("community"), 100, basis)
      wiki(Whole, Made.copy(targets = Vector(editors))).split(why, -1) should have size 2
    wiki(Whole, Made.copy(targets = Vector(Everyone))) should not include why
  }

  it should "tell what contradicts a part of another programme's activity in its own programme" in {
    val inner = activity("inner", "Inner part", "community", "2025-03-02", "2025-03-05")(Photos)
      .copy(within = Some("national"))
    val national = count(National, typed = Map(Metric.Editors -> 5))
    val of = counted(OfContest, national, count(inner, accounts(1 to 9*)))
    val text = wiki(of, Made.copy(targets = Vector.empty))
    text should include("the number typed in for “National part” is lower")
    val lacking = counted(OfContest, OfNational, count(inner, accounts(31 to 34*)))
    wiki(lacking, Made.copy(targets = Vector.empty)) should include(
      "the programme “Community”: 4 people were counted for the parts of “National part”"
    )
  }

  it should "write a measure's own name so that it cannot change the page" in {
    val odd = Map[Metric, Long](Metric.Other("a__notoc__") -> 1)
    wiki(counted(count(Training, typed = odd))) should include(
      "never added up: <nowiki>a__notoc__</nowiki>."
    )
  }

  it should "tell a part that brings its own figures, and by which name" in {
    wiki(counted(OfNational).copy(failed = Vector(Contest -> NotRead))) should (include(
      "* “National part” is a part of “Example photo contest”, which is not among the activities " +
        "counted. So its own figures are in the totals."
    ) and not include "not added to the totals again")
  }

  it should "tell a number typed for a part that the year lacks and its programme's target has" in {
    val part = OfNational.copy(typed = Map(Metric.Organisers -> 4))
    val text = wiki(counted(OfContest, part, OfTraining))
    text should include(
      "* Organisers: the number typed in for “National part” (4) is in no total of the year, as " +
        "“Example photo contest” has no such figure, or a smaller one. But the figure that a " +
        "target of its own programme, “Community”, is compared with has it.\n"
    )
    text should not include "or of a programme"
    val (_, rows) = table(text, "Totals against targets")
    rows.filter(_.last == "see the notes").map(_.head) shouldBe Vector("Organisers")
    // Contests has none of the four, so nothing may say that it does.
    text should not include "in the figures of that programme"
    val (_, programmes) = table(text, "Programmes")
    programmes.map(row => row.head -> row.last).toMap.get("Contests") shouldBe
      Some("see the notes")
  }

  it should "tell a number typed for a part of its own programme's activity that no total has" in {
    val part = OfNational.copy(
      activity = National.copy(programme = "contests"),
      typed = Map(Metric.Organisers -> 4)
    )
    val text = wiki(counted(OfContest, part))
    text should include(
      "* Organisers: the number typed in for “National part” (4) is in no total of the year or of " +
        "a programme, as the activity it is a part of has no such figure, or a smaller one.\n"
    )
    text should not include "The totals of the year have it"
  }

  /** A region in a country's part, itself in a contest of another programme. */
  private val Region = activity("region", "Region", "community", "2025-03-02", "2025-03-05")(Photos)
    .copy(within = Some("national"))

  it should "tell a number that the year has and the target of the part's programme lacks" in {
    val contest = OfContest.copy(typed = Map(Metric.Organisers -> 12))
    val region = count(Region, typed = Map(Metric.Organisers -> 3))
    val organisers =
      Target(2025, TargetMetric.Counted(Metric.Organisers), Some("community"), 10, Basis.Method)
    val text = wiki(
      counted(contest, OfNational, region),
      Made.copy(targets = Vector(organisers))
    )
    text should include(
      "* Organisers: the number typed in for “Region” (3) is not in the figure that a target of " +
        "the programme “Community” is compared with, as “National part” has no such figure, or a " +
        "smaller one. The totals of the year have it, in the number of a larger activity of " +
        "another programme.\n"
    )
    text should not include "in no total"
    // The note on what the row lacks does not say that the figure has all of the region.
    text should include(
      "* “Region” is a part of “Example photo contest”, which is in the programme “Contests”. So " +
        "the row of its own programme has neither its people nor the numbers typed in for it. " +
        "What the figure that a target of its own programme is compared with lacks of them is " +
        "told below.\n"
    )
    text.split("is compared with has both.", -1) should have size 2
  }

  it should "tell once of a number that neither the year nor the programme's target has" in {
    val region = count(Region, typed = Map(Metric.Organisers -> 3))
    val text = wiki(counted(OfContest, OfNational, region))
    text.split("the number typed in for “Region”", -1) should have size 2
    text should include("“Region” (3) is in no total of the year or of a programme, as")
  }

  it should "tell the people of a part whom its whole lacks, and mark the figures" in {
    val month = Contest.copy(sources = Vector.empty)
    val whole = count(month).copy(signedUp = accounts(1))
    val of = counted(whole, OfNational)
    val text = wiki(of)
    text should include(
      "* Editors: 30 people were counted for the parts of “Example photo contest” (“National " +
        "part”), but not for “Example photo contest” itself. So neither the sum of the activities " +
        "nor the year’s total by the affiliate’s method counts them for this activity, while the " +
        "exact count does. But the figure that a target of the programme “Community” is compared " +
        "with has those counted for its own activities.\n"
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

  it should "tell of the same people that the year lacks them and their programme's target not" in {
    val national = OfNational.copy(
      editors = accounts((1 to 24) ++ (301 to 314)*),
      newEditors = Set.empty
    )
    val editors =
      Target(2025, TargetMetric.Counted(Metric.Editors), Some("community"), 150, Basis.Method)
    val text = wiki(counted(OfContest, national), Made.copy(targets = Vector(editors)))
    val (_, rows) = table(text, "Totals against targets")
    rows.head(3) shouldBe "38"
    text should include("a target of its own programme is compared with has both.\n")
    text should include(
      "* Editors: 14 people were counted for the parts of “Example photo contest” (“National " +
        "part”), but not for “Example photo contest” itself. So neither the sum of the activities " +
        "nor the year’s total by the affiliate’s method counts them for this activity, while the " +
        "exact count does. But the figure that a target of the programme “Community” is compared " +
        "with has those counted for its own activities.\n"
    )
  }

  it should "not say that a target's figure has people whom it lacks too, or whom no other has" in {
    val claim = "has those counted for its own activities"
    val plain = "while the exact count does.\n"
    // The national part lacks the region's editors as the contest does.
    val both = wiki(counted(OfContest, OfNational, count(Region, accounts(301, 302))))
    both should (include(plain) and include("the programme “Community”: 2 people were counted"))
    both should not include claim
    // The part is of the contest's own programme.
    val own = count(National.copy(programme = "contests"), accounts(301))
    wiki(counted(OfContest, own)) should (include(plain) and not include claim)
  }

  it should "name each programme whose target's figure has some of the people" in {
    val talks = count(
      National.copy(id = "talk", name = "Talk part", programme = "talks"),
      accounts(311, 312)
    )
    wiki(counted(OfContest, OfNational.copy(editors = accounts(301)), talks)) should include(
      "But the figures that targets of the programmes “Community”, “Talks” are compared with " +
        "have those counted for their own activities.\n"
    )
  }

  it should "tell of a programme the signers of a part who edited in another programme" in {
    val signed = count(National.copy(programme = "contests")).copy(signedUp = accounts(1, 2))
    val beside = count(Summer, accounts(1))
    val text = wiki(counted(count(Contest, accounts(3)), signed, beside))
    val programmes = table(text, "Programmes") match
      case (_, rows) => rows.map(row => row.head -> row.last).toMap
    programmes("Contests") shouldBe "see the notes"
    text should include(
      "* Came or signed up, no edits, the programme “Contests”: 2 people were counted for the " +
        "parts of “Example photo contest” (“National part”), but not for “Example photo contest” " +
        "itself. So neither the row of the programme nor, by the affiliate’s method, the figure " +
        "that its target is compared with counts them for this activity, while an exact count for " +
        "the programme does. Whoever of them edited in another programme is an editor in the exact " +
        "count of the year.\n"
    )
    text should include("* Came or signed up, no edits: 1 person was counted for the parts")
    // Where the year lacks the same people, it is told once.
    val same = wiki(counted(count(Contest, accounts(3)), signed))
    same should not include "the programme “Contests”:"
    same should include("* Came or signed up, no edits: 2 people were counted for the parts")
  }

  it should "mark the content that a programme lacks of its part's typed numbers" in {
    val part = OfNational.copy(typed = Map(Metric.Files -> 50))
    val files =
      Target(2025, TargetMetric.Counted(Metric.Files), Some("community"), 200, Basis.Method)
    val of = counted(OfContest, part)
    val affiliate = Made.copy(targets = Vector(files))
    val (_, rows) = table(wiki(of, affiliate), "Totals against targets")
    rows.head.head shouldBe "Files"
    // The target is compared with the 120 files counted and the 50 typed in, so it lacks none.
    rows.head(3) shouldBe "170"
    rows.head.last should not include "see the notes"
    val totals = Report.totals(yearOf(of, affiliate)).linesIterator.map(_.split('\t')).toVector
    def marks(programme: String) = totals
      .filter(row => row.head == programme && row(1) == "files")
      .map(row => (row(2), row(3), row.last))
    marks("community") shouldBe Vector(("count", "120", "yes"), ("in_all", "170", "no"))
    marks("contests").map((_, _, notes) => notes) shouldBe Vector("no", "no")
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
      Vector(Programme("contests", "Contests", "content", BigDecimal("0.3"), None))
    )
    val text = wiki(counted(OfContest), low.copy(targets = Vector.empty))
    text should include("fewer editors than the new ones alone: “Contests”.")
    val (_, rows) = table(text, "Programmes")
    rows.map(_.last) shouldBe Vector("see the notes")
    rows.head.take(6) shouldBe Vector("Contests", "0.3", "40", "40", "40", "0")
  }

  /** The table of activities by its heading rows and, under them, the first cells of the rows. */
  private def outline(text: String): Vector[String] =
    val own = text.linesIterator.dropWhile(_ != "== Activities ==").drop(1).toVector
    own
      .takeWhile(_ != "|}")
      .collect {
        case line if line.startsWith("! colspan") => line
        case line if line.startsWith("| ")        => line.split(""" \|\|""", -1).head
      }

  it should "group the activities by the sections of the programmes, without a sum" in {
    val sections =
      Map("contests" -> "Contests & meetings!!", "community" -> "Contests & meetings!!")
    val named =
      Made.copy(programmes = Made.programmes.map(of => of.copy(section = sections.get(of.id))))
    val text = wiki(Whole, named)
    val left = """ style="text-align: left" | """
    val columns = table(text, "Activities") match
      case (header, _) => header.size.toString
    val section = "<nowiki>Contests & meetings&#33;&#33;</nowiki>"
    outline(text) shouldBe Vector(
      s"""! colspan="$columns" | Content""",
      s"""! colspan="$columns"$left$section: 6 activities""",
      "| Example photo contest",
      "| National part",
      "| Example marathon",
      "| Example summer week",
      "| Example lost contest",
      "| Example autumn contest",
      s"""! colspan="$columns" | Learning""",
      s"""! colspan="$columns"${left}Education: 1 activity""",
      "| Example training"
    )
    def others(of: String) = of.linesIterator.takeWhile(_ != "== Activities ==").toVector
    others(text) shouldBe others(wiki(Whole))
  }

  it should "show last an activity whose programme is not among the affiliate's" in {
    val fewer =
      Made.copy(programmes = Made.programmes.filter(_.id == "contests"), targets = Vector.empty)
    outline(wiki(counted(OfNational, OfContest), fewer)).map(_.replaceFirst(".*\\| ", "")) shouldBe
      Vector(
        "Content",
        "Contests: 1 activity",
        "Example photo contest",
        "Not in the list of programmes: 1 activity",
        "National part"
      )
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
        "these numbers may still change"
      )
    do text should not include word
    text.linesIterator.find(_.startsWith("! Activity !! Days !! Group")).get should
      not include "Remarks"
  }

  it should "say of whom it is not known whether they are new, and what may still change" in {
    val of = Vector(
      Cohort(WithObjects, CohortGroup(10, Followed), CohortGroup(10, Followed), 10, 4, 0),
      Cohort(Summer, CohortGroup(10, Followed), CohortGroup(10, Followed), 10, 0, 45)
    )
    val all = cohorts(of*).copy(
      failed = Vector(Lost -> NotRead),
      open = Set("summer")
    )
    val text = wiki(counted(OfMarathon).copy(retention = all))
    val (_, rows) = table(text, Still)
    rows.map(_.last) shouldBe Vector("", "", "so far", "so far")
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

  "The people of a report" should "be read as they were written, the mark left out" in {
    val file = folder().resolve("people.tsv")
    write(file, Report.people(Whole).linesIterator.toSeq)
    val people = Report.readPeople(file).get
    people.map(_.activity).distinct shouldBe Vector("photos", "national", "marathon", "summer")
    people.filter(_.activity == "summer").map(of => of.account -> of.as.id) shouldBe
      ((1 to 5).map(_ -> "returning_editors") ++ (161 to 165).map(_ -> "new_editors"))
        .map((n, as) => s"ExampleUser$n" -> as)
        .sortBy((account, _) => account)
  }

  it should "have those of an activity whose id starts as a comment or the mark does" in {
    val file = folder().resolve("people.tsv")
    for id <- Vector("#photos", "# incomplete") do
      val named = count(Contest.copy(id = id), accounts(1))
      for of <- Vector(counted(named), counted(named).copy(failed = Vector(Lost -> NotRead)))
      do
        write(file, Report.people(of).linesIterator.toSeq)
        Report.readPeople(file).get.map(of => of.activity -> of.account) shouldBe
          Vector(id -> "ExampleUser1")
  }

  it should "be read behind a byte-order mark, which an editor may have put there" in {
    val file = folder().resolve("people.tsv")
    val people = counted(count(Contest, accounts(1)))
    for of <- Vector(people, people.copy(failed = Vector(Lost -> NotRead))) do
      write(file, ("\uFEFF" + Report.people(of)).linesIterator.toSeq)
      Report.readPeople(file).get.map(_.account) shouldBe Vector("ExampleUser1")
  }

  it should "not be read from another table" in {
    val file = folder().resolve("people.tsv")
    val header = "activity\taccount\tcounts_as"
    Report.readPeople(file) shouldBe None
    for lines <- Vector(
        Seq.empty,
        Seq(""),
        Seq("\uFEFF"),
        Seq("\uFEFF", ""),
        Seq("# incomplete: not counted: lost"),
        Seq("activity\taccount"),
        Seq(header, "photos\tExampleUser\tfiles"),
        Seq(header, "photos\t\tnew_editors")
      )
    do withClue(lines)(Report.readPeople(write(file, lines)) shouldBe None)
    for mark <- Vector("", "\uFEFF") do
      Report.readPeople(write(file, Seq(mark + header))) shouldBe Some(Vector.empty)
  }
