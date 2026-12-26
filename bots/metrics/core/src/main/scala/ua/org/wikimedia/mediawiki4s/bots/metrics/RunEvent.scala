package ua.org.wikimedia.mediawiki4s.bots.metrics

import ua.org.wikimedia.mediawiki4s.tables.ReadError

/** What an [[Engine]] and its [[HistorySource]] tell of a run. No event names an account. */
enum RunEvent:

  /** A problem of an input file, named by its name. */
  case Problem(error: ReadError)

  /** Decisions that contradict one another, which shows only once the wikis have told what they
    * call their user pages: so the run stops for it, and [[Engine.check]] does not find it.
    */
  case DecisionsDiffer(error: ReadError)

  /** Names in the input files are taken as written, since no wiki knows their prefix. */
  case NamesAsWritten(left: PrefixesLeft)

  /** The activities that are to be counted, each by its id and name. */
  case Begun(activities: Vector[(String, String)])

  /** What is read from the wikis' replicas, as `line` says. */
  case ReplicasUsed(how: String)

  /** A replica cannot be read, or none can be reached as the environment says; `why` ends with what
    * to do.
    */
  case NoReplicas(why: String)

  /** The history files that are read are those of `source`, as a `DumpSource` names itself. */
  case HistoryFrom(source: String)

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

  /** The lists of an activity that reads history files are read. */
  case ListsRead(activity: String)

  /** An activity is counted. */
  case Counted(activity: String)

  /** An activity cannot be counted, because of `failure`. */
  case NotCounted(activity: String, failure: Failure)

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
    case Begun(_)                         => None
    case Problem(error)                   => Some(error.text)
    case DecisionsDiffer(error)           => Some(error.text)
    case NamesAsWritten(left)             => Some(left.lines.mkString(" "))
    case HistoryFrom(source)              => Some(s"the history files are those of $source")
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
    case ListsRead(activity)       => Some(s"$activity: its lists are read")
    case Counted(activity)         => Some(s"$activity: counted")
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
