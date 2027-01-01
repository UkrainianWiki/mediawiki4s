package ua.org.wikimedia.mediawiki4s.bots.metrics.run

import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{PrefixesLeft, ProgrammePlace}
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.ListedSizes
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.{FigureData, Mark}
import ua.org.wikimedia.mediawiki4s.tables.ReadError

/** An activity that is to be counted, `programme` the id of its programme. */
final case class BegunActivity(id: String, name: String, programme: String)

/** One piece of a run's work: the activity with this id as the year counts it, or, `ofCohort`, the
  * whole of it counted for its retention alone. A run may have both of one activity, whose id alone
  * then does not tell which of the two is meant.
  */
final case class RunUnit(activity: String, ofCohort: Boolean)

object RunUnit:
  def ofYear(activity: String): RunUnit = RunUnit(activity, ofCohort = false)
  def ofCohort(activity: String): RunUnit = RunUnit(activity, ofCohort = true)

/** What an [[Engine]] and its [[HistorySource]] tell of a run. No event names an account. */
enum RunEvent:

  /** A problem of an input file, named by its name. */
  case Problem(error: ReadError)

  /** The register's wikis are asked what they call their user pages, since names in the input files
    * have other prefixes than `User:`. Told before anything else, and only when they are asked.
    */
  case AskingUserPages

  /** Decisions that contradict one another, which shows only once the wikis have told what they
    * call their user pages: so the run stops for it, and [[Engine.check]] does not find it.
    */
  case DecisionsDiffer(error: ReadError)

  /** Names in the input files are taken as written, since no wiki knows their prefix. */
  case NamesAsWritten(left: PrefixesLeft)

  /** The activities that are to be counted, and the affiliate's programmes as the run read them, in
    * the order of the report; none when it was given none.
    */
  case Begun(activities: Vector[BegunActivity], programmes: Vector[ProgrammePlace])

  /** What is read from the wikis' replicas, as `line` says. */
  case ReplicasUsed(how: String)

  /** A replica cannot be read, or none can be reached as the environment says; `why` ends with what
    * to do.
    */
  case NoReplicas(why: String)

  /** How large, in bytes, the answers are that the run used: those `saved` from an earlier one, and
    * those `asked` of the wikis now. Told once nothing more is asked.
    */
  case AnswersUsed(saved: Long, asked: Long)

  /** The stages that the run has, before the first of them begins. */
  case Stages(all: Vector[RunStage])

  /** What there is to count, in the groups that are done one after another, as they share wikis,
    * while the groups go on at once. Told before the activities are worked through; those that are
    * typed alone may be counted by then, and each is a group of its own.
    */
  case InTurn(groups: Vector[Vector[RunUnit]])

  /** Of these activities [[SizesKnown]], which is told next, has only what some of their rows have:
    * the least that their lists can have, and not their size.
    */
  case SizesInPart(activities: Set[String])

  /** How much the lists of the activities have, by their ids, as far as that is known before any of
    * them is read: people, articles and files together. One counted for its cohort too has the same
    * lists there. Told before the activities are worked through, whose lists may turn out to have
    * more or less, and again when a wiki tells more of it later.
    */
  case SizesKnown(things: Map[String, Int])

  /** The passes over the edit history files that the run will make, in no order: each comes when
    * its lists are read. Told before the activities are worked through, and only when the run uses
    * the files.
    */
  case Passes(all: Vector[HistoryPass])

  /** An earlier run seems to have kept all that the pass over the files of `wikis` would pick. Told
    * before the pass has its turn, for the time left alone.
    */
  case PassKept(wikis: Vector[String])

  /** The pass over the files of these `wikis` has its turn. */
  case PassBegun(wikis: Vector[String])

  /** So many of the bytes of the pass over the files of `wikis` are done: those alone that it is to
    * read for what it is asked.
    */
  case PassMeasured(wikis: Vector[String], done: Long, of: Long)

  /** The pass over the files of `wikis` is made, or nobody needs it any more. */
  case PassEnded(wikis: Vector[String])

  /** A stage begins; of the writing [[Writing]] tells. For one that works through the activities
    * `inTurn` has what it does: those of one group are done one after another, as they share wikis,
    * and the groups at once.
    */
  case StageBegun(stage: RunStage, inTurn: Vector[Vector[RunUnit]])

  /** How much of a stage without activities is done, in its own measure: the bytes of the files, or
    * the windows after the activities.
    */
  case Measured(stage: RunStage, done: Long, of: Long)

  /** An activity's turn has come: to be counted or, when its edits come from the history files,
    * first for its lists to be read, and again to be counted once the files are.
    */
  case ActivityBegun(unit: RunUnit)

  /** How far the steps of an activity are. */
  case ActivitySteps(unit: RunUnit, steps: Vector[StepAt])

  /** The history files that are read are those of `source`, as a `DumpSource` names itself: a
    * folder of dumps, or else the site, as usual.
    */
  case HistoryFrom(source: String, isFolder: Boolean)

  /** The files of `version` are not read although it is newer than those that are: the folder of
    * dumps lacks some of `wiki`.
    */
  case HistoryPassedOver(version: String, wiki: String)

  /** Edits are read from the history files of `version`. */
  case HistoryUsed(version: String)

  /** No activity was over by the end of the files of `version`; `instead` is what becomes of the
    * run.
    */
  case HistoryNotCovering(version: String, instead: String)

  /** The files of `wiki` are split by month, so none is read; `instead` is what the run goes
    * without.
    */
  case HistoryByMonth(wiki: String, instead: String)

  /** The files of `version` for some of the days after an activity are not listed, so `wiki` is
    * asked who edited then.
    */
  case HistoryLacksWindows(wiki: String, version: String)

  /** The edits of `wiki` are those that an earlier run picked. */
  case PickedUsed(wiki: String)

  /** A file of `wiki` changed while the files were read, so the edits picked are not kept. */
  case PickedOfChangedFile(wiki: String)

  /** A file of `wiki` is gone or cannot be looked at, so the edits picked are not kept. */
  case PickedOfMissingFile(wiki: String)

  /** The edits picked of `wiki` cannot be kept, for `why`. */
  case PickedNotKept(wiki: String, why: String)

  /** A download begins; `size` is in bytes, when the site lists it. */
  case Downloading(file: String, size: Option[Long])

  /** A read of a history file begins. */
  case Reading(file: String)

  /** The history files cannot be had or read, so the run stops: `why` says it and what to do. */
  case NoHistory(why: String)

  /** The lists of an activity that reads history files are read, and have as much as `listed`. */
  case ListsRead(activity: String, listed: ListedSizes)

  /** An activity is counted: `figures` and the `marks` beside it are those of the report. */
  case Counted(activity: String, figures: Vector[FigureData], marks: Vector[Mark])

  /** An activity cannot be counted, because of `failure`. */
  case NotCounted(activity: String, failure: Failure)

  /** A person put an activity off: it is read only once it is [[Resumed]]. */
  case PutOff(unit: RunUnit)

  /** A person took up an activity again that was put off. */
  case Resumed(unit: RunUnit)

  /** The lists of an activity counted for its retention alone, so not one of those [[Begun]], are
    * read.
    */
  case CohortListsRead(activity: String)

  /** An activity is counted for its retention alone. */
  case CohortCounted(activity: String)

  /** The wikis are about to be asked which of the `editors` of an activity edited later, in
    * `windows` of the `ofWindows` there are.
    */
  case LaterEdits(activity: String, editors: Int, windows: Int, ofWindows: Int)

  /** The editors of an activity cannot be followed, for `why`. The activity itself may be counted.
    */
  case CohortNotCounted(activity: String, why: String)

  /** The report is put together, and its files are about to be replaced. */
  case Writing

  /** The differences were changed during the run, so the new table is `newName`. */
  case DifferencesChanged(newName: String)

  /** The differences were saved while the report was written: what was saved is `aside`. */
  case SavedMeanwhile(aside: String)

  /** The differences held decisions or notes that the run lacks: they are kept as `aside`. */
  case DecisionsKept(aside: String)

  /** Files of the year that an earlier run wrote and this one does not. */
  case OfEarlierRun(files: Vector[String])

  /** The report is written. */
  case Written

  /** The report cannot be written, for `why`. */
  case NotWritten(why: String)

  /** The present differences, moved aside, could not be put back: they are kept as `aside`. */
  case NotPutBack(aside: String)

  /** What the command line prints of the event; `None` when it prints nothing. */
  def line: Option[String] = this match
    case AskingUserPages                  => None
    case Begun(_, _)                      => None
    case AnswersUsed(_, _)                => None
    case Stages(_)                        => None
    case InTurn(_)                        => None
    case SizesInPart(_)                   => None
    case SizesKnown(_)                    => None
    case StageBegun(_, _)                 => None
    case Measured(_, _, _)                => None
    case Passes(_)                        => None
    case PassKept(_)                      => None
    case PassBegun(_)                     => None
    case PassMeasured(_, _, _)            => None
    case PassEnded(_)                     => None
    case ActivityBegun(_)                 => None
    case ActivitySteps(_, _)              => None
    case PutOff(_)                        => None
    case Resumed(_)                       => None
    case Problem(error)                   => Some(error.text)
    case DecisionsDiffer(error)           => Some(error.text)
    case NamesAsWritten(left)             => Some(left.lines.mkString(" "))
    case HistoryFrom(source, _)           => Some(s"the history files are those of $source")
    case HistoryPassedOver(version, wiki) =>
      Some(
        s"version $version of the history files is passed over: the folder lacks files of $wiki " +
          "in it, and may still be being filled"
      )
    case HistoryUsed(version) =>
      Some(s"edits are read from the history files of version $version")
    case HistoryNotCovering(version, instead) =>
      Some(s"no activity was over by the end of the history files of version $version: $instead")
    case HistoryByMonth(wiki, instead) =>
      Some(s"$wiki: its history files are split by month, so $instead")
    case HistoryLacksWindows(wiki, version) =>
      Some(
        s"$wiki: version $version has no file for some of the days after an activity, so the " +
          "wiki is asked who edited then"
      )
    case PickedUsed(wiki) =>
      Some(s"$wiki: the edits that an earlier run picked from the history files are used")
    case PickedOfChangedFile(wiki) =>
      Some(
        s"$wiki: a history file changed while the files were read, so the edits picked from " +
          "them are not kept: the next run reads the files again"
      )
    case PickedOfMissingFile(wiki) =>
      Some(
        s"$wiki: a history file is gone or cannot be looked at since the files were read, " +
          "so the edits picked from them are not kept: the next run needs all the files again"
      )
    case PickedNotKept(wiki, why) =>
      Some(
        s"$wiki: the edits picked from the history files cannot be kept: " +
          s"$why: the next run reads the files again"
      )
    case Downloading(file, size) =>
      Some(
        s"downloading $file${size.fold("")(bytes => s", ${RunEvent.megabytes(bytes)} MB")}"
      )
    case Reading(file) =>
      Some(s"reading $file: a year of a large wiki takes a minute or more")
    case NoHistory(why)            => Some(why)
    case ReplicasUsed(how)         => Some(how)
    case NoReplicas(why)           => Some(why)
    case ListsRead(activity, _)    => Some(s"$activity: its lists are read")
    case Counted(activity, _, _)   => Some(s"$activity: counted")
    case NotCounted(activity, of)  => Some(s"$activity: not counted: ${of.why}")
    case CohortListsRead(activity) =>
      Some(s"${RunEvent.cohortOf(activity)}: its lists are read")
    case CohortCounted(activity) => Some(s"${RunEvent.cohortOf(activity)}: counted")
    case LaterEdits(activity, editors, windows, ofWindows) =>
      Some(
        s"${RunEvent.cohortOf(activity)}: asking about later edits. Editors: " +
          s"${editors.toString}, windows over: ${windows.toString} of ${ofWindows.toString}"
      )
    case CohortNotCounted(activity, why) =>
      Some(s"${RunEvent.cohortOf(activity)}: not counted: $why")
    case Writing                     => Some("writing the report")
    case DifferencesChanged(newName) =>
      Some(
        s"${Engine.DifferencesFile} changed during the run: it is kept as it is, " +
          s"and the new table is $newName"
      )
    case SavedMeanwhile(aside) =>
      Some(
        s"${Engine.DifferencesFile} was saved while the report was being written: what was " +
          s"saved is kept as $aside"
      )
    case DecisionsKept(aside) =>
      Some(
        s"${Engine.DifferencesFile} held decisions or notes that this run does not have as " +
          s"they were: it is kept as $aside"
      )
    case OfEarlierRun(files) =>
      Some(s"${files.mkString(", ")}: of an earlier run, as this one was given no programmes")
    case Written           => Some("the report is written")
    case NotWritten(why)   => Some(s"the report cannot be written: $why")
    case NotPutBack(aside) =>
      Some(s"${Engine.DifferencesFile} could not be put back: it is kept as $aside")

object RunEvent:

  private val Megabyte = 1000000L

  /** How what is done for an activity's retention is told. */
  private def cohortOf(activity: String): String = s"$activity, for its retention"

  /** Rounded up, so that no file is of 0 MB. */
  private def megabytes(bytes: Long): String = ((bytes + Megabyte - 1) / Megabyte).toString
