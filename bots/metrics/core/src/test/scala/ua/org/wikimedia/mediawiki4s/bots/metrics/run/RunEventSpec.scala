package ua.org.wikimedia.mediawiki4s.bots.metrics.run

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.ListedSizes
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.{FigureData, Mark}
import ua.org.wikimedia.mediawiki4s.bots.metrics.YearEvents
import ua.org.wikimedia.mediawiki4s.tables.ReadError

class RunEventSpec extends AnyFlatSpec with Matchers:
  import RunEvent.{ActivityBegun as _, ActivitySteps as _, InTurn as _, StageBegun as _, *}
  import YearEvents.{ActivityBegun, ActivitySteps, InTurn, StageBegun}

  private val File = "2026-11.xxwiki.2025.tsv.bz2"
  private val Aside = "local/differences-before-20250601-120000.tsv"

  "The line of an event of the inputs" should "be that of the problem" in {
    Problem(ReadError("activities.tsv", Some(2L), None, "no name")).line shouldBe
      Some("activities.tsv:2: no name")
  }

  it should "be none for the activities begun" in {
    Begun(Vector(BegunActivity("a", "A", "talks")), Vector.empty).line shouldBe None
  }

  it should "be none for what only a page shows" in {
    val step = StepAt(ActivityStep.Files, 1, Some(2), StepState.Doing)
    val events = Vector(
      AskingUserPages,
      AnswersUsed(1, 2),
      Stages(Vector(RunStage.Counting, RunStage.Writing)),
      SizesKnown(Map("a" -> 1)),
      StageBegun(RunStage.Counting, Vector(Vector("a"))),
      Measured(RunStage.Download, 1, 2),
      Passes(Vector(HistoryPass(Vector("uk.wikipedia"), Vector(RunUnit.ofYear("a")), 2))),
      PassKept(Vector("uk.wikipedia")),
      PassBegun(Vector("uk.wikipedia")),
      PassMeasured(Vector("uk.wikipedia"), 1, 2),
      PassEnded(Vector("uk.wikipedia")),
      ActivityBegun("a"),
      ActivitySteps("a", Vector(step))
    )
    events.flatMap(_.line) shouldBe empty
  }

  it should "be none for the groups and for the sizes known in part" in {
    Vector(InTurn(Vector(Vector("a", "b"))), SizesInPart(Set("a"))).flatMap(_.line) shouldBe empty
  }

  it should "be what is said of the replicas" in {
    ReplicasUsed("read from the replicas").line shouldBe Some("read from the replicas")
    NoReplicas("cannot reach ukwiki").line shouldBe Some("cannot reach ukwiki")
  }

  "The line of an event of the history files" should "name the version read" in {
    HistoryFrom("the dumps in /example", isFolder = true).line shouldBe
      Some("the history files are those of the dumps in /example")
    HistoryUsed("2026-11").line shouldBe
      Some("edits are read from the history files of version 2026-11")
  }

  it should "name the version passed over, and why" in {
    HistoryPassedOver("2026-11", "xx.wikipedia").line shouldBe Some(
      "version 2026-11 of the history files is passed over: the folder lacks files of " +
        "xx.wikipedia in it, and may still be being filled"
    )
  }

  it should "tell what a version that covers nothing leaves" in {
    HistoryNotCovering("2026-11", "the edits are asked of the wikis").line shouldBe Some(
      "no activity was over by the end of the history files of version 2026-11: " +
        "the edits are asked of the wikis"
    )
  }

  it should "tell what a wiki split by month goes without" in {
    HistoryByMonth("xx.wikipedia", "its edits are asked of the wiki").line shouldBe Some(
      "xx.wikipedia: its history files are split by month, so its edits are asked of the wiki"
    )
  }

  it should "tell that the wiki is asked for the windows whose file is not listed" in {
    HistoryLacksWindows("xx.wikipedia", "2026-11").line shouldBe Some(
      "xx.wikipedia: version 2026-11 has no file for some of the days after an activity, so the " +
        "wiki is asked who edited then"
    )
  }

  it should "tell that an earlier run's edits are used" in {
    PickedUsed("xx.wikipedia").line shouldBe Some(
      "xx.wikipedia: the edits that an earlier run picked from the history files are used"
    )
  }

  it should "tell that a file changed, so the edits are not kept" in {
    PickedOfChangedFile("xx.wikipedia").line shouldBe Some(
      "xx.wikipedia: a history file changed while the files were read, so the edits picked from " +
        "them are not kept: the next run reads the files again"
    )
  }

  it should "tell that a file is gone, so the edits are not kept" in {
    PickedOfMissingFile("xx.wikipedia").line shouldBe Some(
      "xx.wikipedia: a history file is gone or cannot be looked at since the files were read, " +
        "so the edits picked from them are not kept: the next run needs all the files again"
    )
  }

  it should "tell why the edits cannot be kept" in {
    PickedNotKept("xx.wikipedia", "IOException").line shouldBe Some(
      "xx.wikipedia: the edits picked from the history files cannot be kept: IOException: " +
        "the next run reads the files again"
    )
  }

  it should "give the size of a download in MB, rounded up" in {
    Downloading(File, Some(240_000_000L)).line shouldBe Some(s"downloading $File, 240 MB")
    Downloading(File, Some(1L)).line shouldBe Some(s"downloading $File, 1 MB")
  }

  it should "give no size of a download that has none" in {
    Downloading(File, None).line shouldBe Some(s"downloading $File")
  }

  it should "name the file read" in {
    Reading(File).line shouldBe
      Some(s"reading $File: a year of a large wiki takes a minute or more")
  }

  it should "be the whole line of a refusal" in {
    NoHistory("the site lists no history files").line shouldBe
      Some("the site lists no history files")
  }

  "The line of an event of counting" should "tell that an activity's lists are read" in {
    ListsRead(
      "a",
      ListedSizes(1, 2, 3, 4, None, Vector.empty, Vector.empty, false)
    ).line shouldBe Some("a: its lists are read")
  }

  it should "tell that an activity is counted" in {
    Counted(
      "a",
      Vector(FigureData("files", Some(1), Vector.empty)),
      Vector(Mark.SoFar)
    ).line shouldBe Some("a: counted")
  }

  it should "tell why an activity is not counted" in {
    NotCounted("a", Failure("IOException", FailureKind.Other)).line shouldBe Some(
      "a: not counted: IOException"
    )
  }

  it should "say of an activity counted for its retention alone that it is" in {
    CohortListsRead("a").line shouldBe Some("a, for its retention: its lists are read")
    CohortCounted("a").line shouldBe Some("a, for its retention: counted")
    CohortNotCounted("a", "IOException").line shouldBe
      Some("a, for its retention: not counted: IOException")
  }

  it should "say how many editors and windows the wikis are asked about" in {
    LaterEdits("a", 4, 2, 4).line shouldBe Some(
      "a, for its retention: asking about later edits. Editors: 4, windows over: 2 of 4"
    )
  }

  "The line of an event of the report" should "tell that it is being written" in {
    Writing.line shouldBe Some("writing the report")
  }

  it should "name the new table of differences" in {
    DifferencesChanged("local/differences-new.tsv").line shouldBe Some(
      "local/differences.tsv changed during the run: it is kept as it is, " +
        "and the new table is local/differences-new.tsv"
    )
  }

  it should "name what was saved meanwhile" in {
    SavedMeanwhile(Aside).line shouldBe Some(
      "local/differences.tsv was saved while the report was being written: what was saved is " +
        s"kept as $Aside"
    )
  }

  it should "name where the decisions are kept" in {
    DecisionsKept(Aside).line shouldBe Some(
      "local/differences.tsv held decisions or notes that this run does not have as they " +
        s"were: it is kept as $Aside"
    )
  }

  it should "name the files of an earlier run" in {
    OfEarlierRun(Vector("report.wiki", "totals.tsv")).line shouldBe Some(
      "report.wiki, totals.tsv: of an earlier run, as this one was given no programmes"
    )
  }

  it should "tell that the report is written" in {
    Written.line shouldBe Some("the report is written")
  }

  it should "tell why the report cannot be written" in {
    NotWritten("IOException").line shouldBe Some("the report cannot be written: IOException")
  }

  it should "name the table that could not be put back" in {
    RunEvent.NotPutBack(Aside).line shouldBe
      Some(s"local/differences.tsv could not be put back: it is kept as $Aside")
  }
