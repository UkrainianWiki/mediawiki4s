package ua.org.wikimedia.mediawiki4s.bots.metrics.report

import java.time.{Duration, Instant, LocalDate}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.Messages
import ua.org.wikimedia.mediawiki4s.bots.metrics.count.{Cohorts, Note, People, YearCount}
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.{Failure, FailureKind}
import ua.org.wikimedia.mediawiki4s.bots.metrics.{Example, MadeUpYear}

/** The report as data, held against the same year's `totals.tsv` and `report.wiki`. */
class ReportDataSpec extends AnyFlatSpec with Matchers with MadeUpYear:

  import Example.{Commons, Wikipedia}

  private val From = Map("register" -> "ab12", "language" -> "en")

  private def dataOf(
      of: Counted,
      affiliate: Affiliate = Made,
      labels: Messages = Labels.English,
      today: LocalDate = Today
  ): ReportData =
    ReportData.of(
      of,
      Some(yearOf(of, affiliate)),
      labels,
      today,
      keptAnswers = false,
      historyAllowed = true,
      From
    )

  private def wholeOf(of: Counted, affiliate: Affiliate = Made): YearData =
    dataOf(of, affiliate).whole.get

  private def wikiOf(of: Counted, affiliate: Affiliate = Made): String =
    Report.wiki(yearOf(of, affiliate), of, Rules, Labels.English, Today)

  /** A figure's place in `totals.tsv`: its programme, its metric and how it was reached. */
  private type Place = (String, String, String)

  /** Each row of `totals.tsv`, with the marks that its columns tell. */
  private def inTotals(year: YearCount): Map[Place, (String, Set[Mark])] =
    val lines = Report.totals(year).linesIterator.filterNot(_.startsWith("#"))
    val rows = lines.map(_.split("\t", -1).toVector).toVector
    rows.tail.map { cells =>
      val row = rows.head.zip(cells).toMap
      val isIncomplete = row("incomplete") == "yes"
      val marks = Set(
        Option.when(isIncomplete)(Mark.Incomplete),
        // The column says of an incomplete figure only that it is not final.
        Option.when(!isIncomplete && row("final") == "no")(Mark.SoFar),
        Option.when(row("bound") == "at-least")(Mark.AtLeast),
        Option.when(row("bound") == "at-most")(Mark.AtMost),
        Option.when(row("see_notes") == "yes")(Mark.SeeNotes)
      ).flatten
      (row("programme"), row("metric"), row("figure")) -> (row("value"), marks)
    }.toMap

  /** Each figure of the data by its place; one that a target has too must be the same there. */
  private def inData(whole: YearData): Map[Place, FigureData] =
    def figureOf(metric: String) = Metric.of(metric) match
      case Right(Metric.Organisers | Metric.Partnerships) => "method"
      case Right(of) if People.Metrics(of)                => "method"
      case _                                              => "count"
    val people = whole.people.flatMap(row =>
      Vector("sum" -> row.sum, "method" -> row.method, "exact" -> row.exact)
        .map((figure, of) => ("", row.metric, figure) -> of)
    )
    val content = whole.content.map(of => ("", of.metric, figureOf(of.metric)) -> of)
    val programmes = for
      programme <- whole.programmes
      of <- programme.figures
    yield (programme.id, of.metric, figureOf(of.metric)) -> of
    val inAll = for
      programme <- whole.programmes
      of <- programme.inAll.toVector.flatten
      (figure, found) <- ("in_all" -> of.figure) +: of.exact.toVector.map("exact" -> _)
      // Only a target asks for the exact figure of a programme there.
      if figure == "in_all" || whole.targets.exists(target =>
        target.programme.contains(programme.id) && target.metric == of.figure.metric
      )
    yield (programme.id, of.figure.metric, figure) -> found
    val targets = whole.targets.flatMap { target =>
      val programme = target.programme.getOrElse("")
      val figure =
        if programme.isEmpty || target.basis == "exact" then target.basis else "in_all"
      ((programme, target.metric, figure) -> target.reached) +:
        target.exact.toVector.map((programme, target.metric, "exact") -> _)
    }
    val all = people ++ content ++ programmes ++ inAll ++ targets
    for (place, found) <- all.groupMap((place, _) => place)((_, of) => of) do
      withClue(place)(found.distinct should have size 1)
    all.toMap

  /** The rows of `totals.tsv` that `report.wiki` does not show, so that the data lacks them. */
  private def isOnlyInTotals(place: Place): Boolean = place match
    case (_, _, "exact_accounts")                  => true
    case (_, "organisers" | "partnerships", "sum") => true
    case _                                         => false

  private def agree(of: Counted, affiliate: Affiliate = Made): Unit =
    val year = yearOf(of, affiliate)
    val data = inData(dataOf(of, affiliate).whole.get)
    val totals = inTotals(year).filterNot((place, _) => isOnlyInTotals(place))
    totals.keySet -- data.keySet shouldBe empty
    for (place, figure) <- data do
      withClue(place) {
        totals.get(place) match
          case Some((value, marks)) =>
            figure.value.fold("")(_.toString) shouldBe value
            val told = figure.marks.toSet
            (if told(Mark.Incomplete) then told - Mark.SoFar else told) shouldBe marks
          // A column of the programmes' table that is another programme's.
          case None => figure.value shouldBe None
      }

  private val Proofreading = "xx.wikisource" -> Reading.Proofread(None)
  private val Scans =
    activity("scans", "Example scans", "community", "2025-02-01", "2025-02-07")(
      Proofreading,
      Wikipedia -> Reading.PeoplePage("Example results", PeopleAs.Editors)
    )
  private val Unread =
    count(Scans, accounts(1)).copy(notProofread = true, notes = Vector(Note.NotProofread))

  /** The numbers typed for the part are in no total of the year. */
  private val Odd = OfNational.copy(typed = Map(Metric.Organisers -> 4))
  private val OfFiles = Target(2025, TargetMetric.Counted(Metric.Objects), None, 5, Basis.Method)
  private val OfPages = Vector(None, Some("community")).map(
    Target(2025, TargetMetric.Pages("wikipedia"), _, 60, Basis.Method)
  )
  private val OfReturning =
    Target(2025, TargetMetric.Counted(Metric.ReturningEditors), None, 90, Basis.Method)

  "report.json" should "have the figures of totals.tsv, each with its marks" in {
    agree(Whole)
    agree(Whole.copy(failed = Vector.empty))
    agree(counted(OfContest, OfTraining), Made.copy(targets = Vector(OfFiles, OfReturning)))
    agree(counted(OfContest, Odd, OfTraining, Unread))
    agree(Whole, Made.copy(targets = OfPages))
    val lost = Whole.copy(notBegun = Vector.empty, notFinal = Map.empty)
    agree(lost)
    withClue("so far is told of an incomplete figure too, as in report.wiki: ") {
      wholeOf(Whole).content.map(_.marks).distinct shouldBe
        Vector(Vector(Mark.Incomplete, Mark.SoFar))
      wholeOf(lost).content.map(_.marks).distinct shouldBe Vector(Vector(Mark.Incomplete))
    }
  }

  /** The ids of the metrics that the made-up activities have, none of them another column's name.
    */
  private val MetricIds =
    ((Counts :+ Unread).flatMap(_.metrics).toSet ++ People.Metrics + Metric.Files).map(_.id)

  private def json(of: ReportData): ujson.Value = ujson.read(of.text)

  it should "write a figure that is not known as null, and a 0 as 0" in {
    val none = count(Summer)
    val activities = json(dataOf(counted(OfTraining, none)))("activities")
    def valueOf(at: Int, metric: String) =
      activities(at)("figures").arr.find(_("metric").str == metric).map(_("value"))
    valueOf(0, "new_editors") shouldBe Some(ujson.Null)
    valueOf(0, "editors") shouldBe Some(ujson.Num(15))
    withClue("not asked for by its rows: ")(valueOf(0, "files") shouldBe None)
    valueOf(1, "editors") shouldBe Some(ujson.Num(0))
    val year = json(dataOf(counted(OfTraining)))("whole")
    year("people")(2)("method") shouldBe
      ujson.Obj("metric" -> "new_editors", "value" -> ujson.Null, "marks" -> ujson.Arr())
  }

  it should "have the activities as activity-figures.tsv, with their marks and days" in {
    val data = dataOf(Whole)
    data.activities.map(_.id) shouldBe Counts.map(_.activity.id)
    val summer = data.activities.last
    (summer.start, summer.end) shouldBe (Summer.start, Summer.end)
    summer.marks shouldBe Vector(Mark.SoFar)
    data.activities.init.flatMap(_.marks) shouldBe empty
    val part = data.activities(1)
    part.within shouldBe Some("photos")
    part.wikis shouldBe Vector(Commons)
    val training = data.activities(3)
    training.typed shouldBe Map(
      "editors" -> 15,
      "non_editors" -> 200,
      "organisers" -> 13,
      "partnerships" -> 12,
      "course_completed" -> 18
    )
    training.figures.map(of => of.metric -> of.value) shouldBe Vector(
      "participants" -> Some(215),
      "editors" -> Some(15),
      "new_editors" -> None,
      "returning_editors" -> None,
      "non_editors" -> Some(200),
      "organisers" -> Some(13),
      "partnerships" -> Some(12),
      "course_completed" -> Some(18)
    )
    for of <- Vector(Whole, counted(Unread, OfTraining)) do
      val rows = Report
        .activities(of)
        .linesIterator
        .filterNot(_.startsWith("#"))
        .map(_.split("\t", -1).toVector)
        .toVector
      val activities = dataOf(of).activities
      for (activity, cells) <- activities.zip(rows.tail) do
        val row = rows.head.zip(cells).toMap
        activity.id shouldBe row("activity")
        activity.marks.contains(Mark.SoFar) shouldBe row("final") == "no"
        for figure <- activity.figures do
          withClue(s"${activity.id}, ${figure.metric}: ") {
            row(figure.metric) shouldBe figure.value.fold("")(_.toString)
          }
        val known = row.filter((name, cell) => MetricIds(name) && cell.nonEmpty).keySet
        known -- activity.figures.map(_.metric) shouldBe empty
  }

  it should "mark incomplete an activity whose pages proofread were not counted" in {
    val data = dataOf(counted(Unread, OfTraining))
    data.activities.map(_.marks) shouldBe Vector(Vector(Mark.Incomplete), Vector.empty)
    data.activities.head.figures should contain(
      FigureData("pages_created:wikisource", None, Vector.empty)
    )
    data.activities.head.notes.last should startWith("Pages proofread were not counted")
    data.whole.get.content should contain(
      FigureData("pages_created:wikisource", None, Vector(Mark.Incomplete))
    )
    data.whole.get.marks shouldBe Vector(Mark.Incomplete)
  }

  it should "tell which activities were not counted, and why, and which had not begun" in {
    dataOf(Whole).notCounted shouldBe Vector(
      NotCountedData(
        "lost",
        "Example lost contest",
        Some("IOException"),
        Some(FailureKind.Other)
      ),
      NotCountedData("autumn", "Example autumn contest", None, None)
    )
  }

  it should "tell which activities' editors could not be followed, and why" in {
    val why = "on xx.wikipedia: HttpError(503)"
    val failed = Vector(Lost -> Failure(why, FailureKind.Wiki))
    val data = dataOf(Whole.copy(retention = Cohorts.Nobody.copy(failed = failed)))
    data.notFollowed shouldBe
      Vector(NotCountedData("lost", "Example lost contest", Some(why), Some(FailureKind.Wiki)))
    json(data)("notFollowed")(0)("failure").str shouldBe "wiki"
    ReportData.read(data.text) shouldBe Some(data)
    dataOf(Whole).notFollowed shouldBe empty
  }

  it should "ask for a new count exactly when something failed, and else tell of gaps" in {
    val good = counted(OfContest, OfTraining)
    val notFollowed = Cohorts.Nobody.copy(failed = Vector(Contest -> NotRead))
    val cases = Vector(
      good -> Completeness.Complete,
      good.copy(notBegun = Vector(Autumn), notFinal = Map("contest" -> None)) ->
        Completeness.Complete,
      good.copy(failed = Vector(Lost -> NotRead)) -> Completeness.CountAgain,
      good.copy(retention = notFollowed) -> Completeness.CountAgain,
      counted(Unread, OfTraining) -> Completeness.Gaps,
      counted(Unread, OfTraining).copy(retention = notFollowed) -> Completeness.CountAgain
    )
    for ((of, completeness), at) <- cases.zipWithIndex do
      withClue(s"case ${at.toString}: ") {
        dataOf(of).completeness shouldBe completeness
        withClue("without the year: ") {
          ReportData
            .of(of, None, Labels.English, Today, keptAnswers = false, historyAllowed = true, From)
            .completeness shouldBe completeness
        }
        (completeness == Completeness.CountAgain) shouldBe of.hasFailures
      }
    json(dataOf(counted(Unread)))("completeness").str shouldBe "gaps"
  }

  it should "tell of old answers when kept ones were more than a day old at the count" in {
    def isOld(age: Option[Duration], keptAnswers: Boolean) =
      val of = Whole.copy(oldestAnswer = age.map(Whole.countedOn.minus(_)))
      ReportData
        .of(of, None, Labels.English, Today, keptAnswers, historyAllowed = true, From)
        .oldAnswers
    val aDay = Duration.ofDays(1)
    isOld(Some(aDay), keptAnswers = true) shouldBe false
    isOld(Some(aDay.plusSeconds(1)), keptAnswers = true) shouldBe true
    isOld(Some(aDay.plusSeconds(1)), keptAnswers = false) shouldBe false
    isOld(None, keptAnswers = true) shouldBe false
  }

  it should "give the days counted, and an activity of another year with that year" in {
    val winter = Contest.copy(
      id = "winter",
      start = LocalDate.of(2024, 12, 10),
      end = LocalDate.of(2025, 1, 20)
    )
    val file = write(folder().resolve("rules.tsv"), Seq("rule\tvalue", "year\tdays"))
    val days = RuleBook.read(file, Set.empty, Set.empty, Map.empty).value
    def of(year: Int, book: RuleBook) =
      val chosen = Register(Vector(winter, Marathon)).of(year, book)
      counted(chosen.activities.map(count(_))*).copy(
        year = year,
        leftOut = chosen.leftOut,
        rules = book.used
      )
    val byDays = dataOf(of(2025, days))
    byDays.activities.map(of => (of.id, of.start.toString, of.end.toString)) shouldBe Vector(
      ("winter", "2025-01-01", "2025-01-20"),
      ("marathon", "2025-01-25", "2025-01-31")
    )
    byDays.elsewhere shouldBe empty
    byDays.rules.map(_.rule) should contain("year")
    byDays.activities.head.notes.head should startWith("Across the new year: only its days")
    val earlier = dataOf(of(2024, RuleBook.BuiltIn))
    earlier.activities shouldBe empty
    earlier.elsewhere shouldBe Vector(ElsewhereData("winter", Contest.name, 2025))
    withClue("the rule is told only where it matters: ") {
      dataOf(Whole).rules.map(_.rule) should not contain "year"
    }
  }

  it should "give each target its share, rounded as in report.wiki, in every year" in {
    def percentsOf(targets: Target*) =
      wholeOf(counted(OfContest, OfTraining), Made.copy(targets = targets.toVector)).targets
        .map(_.percent)
    def files(target: Long) =
      Target(2025, TargetMetric.Counted(Metric.Files), None, target, Basis.Method)
    percentsOf(files(401), files(300), files(0), OfFiles, OfReturning) shouldBe
      Vector(Some(99), Some(133), None, None, Some(67))
    withClue("a share too large for the data is the largest there: ") {
      Shown.percent(1, Some(Long.MaxValue), None) shouldBe Some(Long.MaxValue)
    }
    val later = dataOf(counted(OfContest), today = YearsEnd).whole.get
    later.day shouldBe None
    later.days shouldBe 365
    later.targets.head.percent shouldBe Some(8)
    val now = wholeOf(counted(OfContest))
    now.day shouldBe Some(182)
    now.targets.head shouldBe TargetData(
      Some(2025),
      "participants",
      None,
      1000,
      "method",
      FigureData("participants", Some(80), Vector.empty),
      Some(FigureData("participants", Some(100), Vector.empty)),
      Some(8),
      None
    )
    now.targets.map(_.basis) shouldBe
      Vector("method", "exact", "count", "method", "method", "method")
    now.targets.map(_.exact.nonEmpty) shouldBe Vector(true, true, false, true, false, false)
  }

  it should "have a target of pages created and improved together, with the marks of both" in {
    val marked = Vector(Mark.Incomplete, Mark.SoFar)
    wholeOf(Whole, Made.copy(targets = OfPages)).targets.map(of =>
      (of.metric, of.programme, of.basis, of.reached.value, of.exact, of.percent)
    ) shouldBe Vector(
      ("pages:wikipedia", None, "count", Some(89), None, Some(148)),
      ("pages:wikipedia", Some("community"), "count", Some(89), None, Some(148))
    )
    wholeOf(Whole, Made.copy(targets = OfPages.take(1))).targets.head.reached.marks shouldBe marked
    // Only the pages created may lack those proofread.
    val scans = Target(2025, TargetMetric.Pages("wikisource"), None, 5, Basis.Method)
    wholeOf(counted(Unread), Made.copy(targets = Vector(scans))).targets.head.reached shouldBe
      FigureData("pages:wikisource", None, Vector(Mark.Incomplete))
  }

  it should "have the programmes and directions of report.wiki, with its coefficients" in {
    val whole = wholeOf(Whole)
    whole.programmes.map(of => (of.id, of.name, of.overlap)) shouldBe Vector(
      ("contests", "Contests", "0.8"),
      ("community", "Community", "1"),
      ("education", "Education", "1"),
      ("talks", "Talks", "1")
    )
    val (content, learning) = (whole.directions.head, whole.directions.last)
    (content.programmes, learning.programmes) shouldBe
      (Vector("Contests", "Community"), Vector("Education", "Talks"))
    (content.people, content.organisers, content.partnerships, content.partnershipsTo) shouldBe
      ("0.9", "0.5", "0.5", "10")
    content.figures.map(_.value) shouldBe
      Vector(Some(180), Some(150), Some(60), Some(90), Some(30), None, None)
    content.figures.map(_.marks).distinct shouldBe Vector(Vector(Mark.Incomplete, Mark.SoFar))
    learning.figures.map(_.marks) shouldBe
      Vector.tabulate(7)(at => if at == 3 then Vector(Mark.AtMost) else Vector.empty)
    whole.marks shouldBe Vector(Mark.Incomplete, Mark.SoFar)
  }

  it should "tell the notes on the year as report.wiki does, the names as they are" in {
    val years = Vector(
      Whole,
      counted(OfContest, Odd, OfTraining),
      counted(count(Contest).copy(signedUp = accounts(1)), OfNational),
      counted(OfNational).copy(failed = Vector(Contest -> NotRead))
    )
    for of <- years do
      val notes = wholeOf(of).notes
      notes should not be empty
      for note <- notes do wikiOf(of) should include(s"* $note\n")
    val odd = "A [[B]] | <b>C</b>"
    val named = Made.copy(programmes = Made.programmes.map(_.copy(name = odd)))
    wholeOf(counted(OfContest, OfNational), named).notes.mkString should include(s"“$odd”")
  }

  it should "have each activity's notes as notes.txt has them" in {
    val notes = Report.notes(Whole, None)
    for activity <- dataOf(Whole).activities do
      activity.notes should not be empty
      notes should include(
        s"${activity.id}: ${activity.name}\n${activity.notes.map(note => s"- $note\n").mkString}"
      )
  }

  it should "tell the settings, the comparisons, and what it was counted from and when" in {
    val data = dataOf(Whole.copy(countedOn = Instant.parse("2025-07-01T09:00:00Z")))
    data.comparisons shouldBe
      Vector(ComparisonData("photos", "photo-person", "uploader", "author", 101, 99))
    data.rules should contain(RuleData("marathon", "new", "wiki:2", builtIn = false))
    data.rules.head shouldBe RuleData("", "photo-person", "uploader", builtIn = true)
    data.from shouldBe From
    val written = json(data)
    written("format").num shouldBe ReportData.Format
    written("year").num shouldBe 2025
    written("countedOn").str shouldBe "2025-07-01T09:00:00Z"
    written("oldestAnswer").str shouldBe "2025-06-30T09:00:00Z"
    written("historyVersion") shouldBe ujson.Null
    written("keptAnswers") shouldBe ujson.False
    written("activities")(0)("start").str shouldBe "2025-03-01"
    written("activities")(4)("marks") shouldBe ujson.Arr("so-far")
  }

  it should "name no account" in {
    def difference(rule: RuleName, account: String) =
      Difference("marathon", rule, account, "editors", "edits", true, false, "ExampleDetail")
    val named = count(Scans, accounts(1, 2)).copy(
      signedUp = accounts(3),
      notes = Vector(Note.NamedEditors(2), Note.NamedWithoutEdit(1)),
      differences = Vector(
        difference(RuleName.Named, "ExampleUser2"),
        difference(RuleName.New, "ExampleUser1")
      ),
      decisionsApplied = 1
    )
    val of = counted((Counts :+ named)*)
      .copy(failed = Vector(Lost -> NotRead), notBegun = Vector(Autumn))
    for language <- Labels.Languages do
      val text = dataOf(of, labels = Labels.of(language).value).text
      text should include("Example scans")
      text should not include "ExampleUser"
      text should not include "ExampleDetail"
  }

  it should "be read back as it was written, and not when its format is another" in {
    val data = dataOf(Whole)
    ReportData.read(data.text) shouldBe Some(data)
    val alone = ReportData.of(
      Whole,
      None,
      Labels.English,
      Today,
      keptAnswers = true,
      historyAllowed = false,
      Map.empty
    )
    ReportData.read(alone.text) shouldBe Some(alone)
    ReportData.read(data.copy(format = ReportData.Format + 1).text) shouldBe None
  }

  it should "have the section and the direction of each programme" in {
    val named =
      Made.copy(programmes = Made.programmes.map(_.copy(section = Some("Meetings"))))
    val programmes = json(dataOf(Whole, named))("whole")("programmes")
    (programmes(0)("section").str, programmes(0)("direction").str) shouldBe ("Meetings", "content")
    json(dataOf(Whole))("whole")("programmes")(0)("section") shouldBe ujson.Null
  }

  it should "be read as it was written before its programmes had sections" in {
    val data = dataOf(Whole)
    val earlier = json(data)
    for programme <- earlier("whole")("programmes").arr do
      programme.obj.remove("section")
      programme.obj.remove("direction")
    val programmes = ReportData.read(earlier.render()).flatMap(_.whole).get.programmes
    programmes.map(_.name) shouldBe data.whole.get.programmes.map(_.name)
    programmes.flatMap(of => of.section ++ of.direction) shouldBe empty
    earlier("whole")("programmes")(0).obj.remove("name")
    ReportData.read(earlier.render()) shouldBe None
  }

  private val OfCommunity =
    Made.copy(targets =
      Vector(
        Target(2025, TargetMetric.Counted(Metric.Editors), Some("community"), 150, Basis.Method)
      )
    )

  it should "have all of each programme, with how many of it count under others" in {
    val whole = wholeOf(Whole, OfCommunity)
    val target = whole.targets.head
    (target.reached.value, target.exact.flatMap(_.value), target.percent) shouldBe
      (Some(110), Some(105), Some(73))
    target.reached.marks shouldBe Vector(Mark.SoFar)
    // The national part's 30 are in the contest, which is of the other programme.
    target.underOthers shouldBe Some(UnderOthersData(30, Vector("Contests")))
    val inAll = whole.programmes(1).inAll.get
    inAll.map(_.figure.metric) shouldBe whole.programmes(1).figures.map(_.metric)
    val editors = inAll.find(_.figure.metric == "editors").get
    editors shouldBe InAllData(target.reached, target.exact, target.underOthers)
    inAll.find(_.figure.metric == "files").get shouldBe InAllData(
      FigureData("files", Some(120), Vector(Mark.SoFar)),
      None,
      Some(UnderOthersData(120, Vector("Contests")))
    )
    whole.programmes.head.inAll.get.flatMap(_.underOthers) shouldBe empty
    withClue("the row stays: ") {
      whole.programmes(1).figures.find(_.metric == "editors").flatMap(_.value) shouldBe Some(80)
    }
  }

  it should "be read as it was written before its programmes had all of theirs" in {
    val data = dataOf(Whole, OfCommunity)
    ReportData.read(data.text) shouldBe Some(data)
    val earlier = json(data)
    for programme <- earlier("whole")("programmes").arr do programme.obj.remove("inAll")
    for target <- earlier("whole")("targets").arr do target.obj.remove("underOthers")
    val whole = ReportData.read(earlier.render()).flatMap(_.whole).get
    whole.programmes.map(_.inAll).distinct shouldBe Vector(None)
    whole.targets.map(_.copy(underOthers = data.whole.get.targets.head.underOthers)) shouldBe
      data.whole.get.targets
  }

  it should "be read as it was written before its targets had years" in {
    val data = dataOf(Whole)
    val earlier = json(data)
    for target <- earlier("whole")("targets").arr do target.obj.remove("year")
    val targets = ReportData.read(earlier.render()).flatMap(_.whole).get.targets
    targets shouldBe data.whole.get.targets.map(_.copy(year = None))
  }

  it should "not be read from a text that is no report" in {
    val good = json(dataOf(Whole))
    for field <- good.obj.keys.toVector do
      val lacking = ujson.copy(good)
      lacking.obj.remove(field)
      withClue(field)(ReportData.read(ujson.write(lacking)) shouldBe None)
    val odd = ujson.copy(good)
    odd("activities")(4)("marks") = ujson.Arr("another")
    def nulled(change: ujson.Value => Unit): String =
      val changed = ujson.copy(good)
      change(changed)
      withClue("changed: ")(changed should not be good)
      changed.render()
    val nulls = Vector(
      nulled(_("activities")(0)("name") = ujson.Null),
      nulled(_("activities")(0)("wikis") = ujson.Null),
      nulled(_("notCounted") = ujson.Null),
      nulled(_("year") = ujson.Null),
      nulled(_("whole")("days") = ujson.Null)
    )
    for (text, at) <- nulls.zipWithIndex do
      withClue(s"null ${at.toString}: ")(ReportData.read(text) shouldBe None)
    val texts = Vector("", "{", "[]", "null", "7", "{}", """{"format":1}""", "a\tb", odd.render())
    for text <- texts do withClue(text.take(20))(ReportData.read(text) shouldBe None)
  }

  it should "have no year without the affiliate's files" in {
    val alone = ReportData.of(
      Whole,
      None,
      Labels.English,
      Today,
      keptAnswers = false,
      historyAllowed = true,
      From
    )
    json(alone)("whole") shouldBe ujson.Null
    alone.activities shouldBe dataOf(Whole).activities
    alone.notCounted should have size 2
  }
