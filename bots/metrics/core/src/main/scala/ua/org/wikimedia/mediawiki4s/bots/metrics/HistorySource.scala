package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.io.{IOException, UncheckedIOException}
import java.nio.file.Path
import java.time.ZoneOffset

import scala.util.control.NonFatal

import sttp.client4.SttpClientException
import ua.org.wikimedia.mediawiki4s.bots.SafeError
import ua.org.wikimedia.mediawiki4s.dumps.history.*
import ua.org.wikimedia.mediawiki4s.dumps.{DumpError, Http}

/** Which edit history files a run reads. */
enum HistoryChoice:

  /** The newest version that has the files of every wiki needed. */
  case Newest

  /** This one, from the folder where it has the files. */
  case Of(version: HistoryVersion)

  /** None: every edit is asked of the wikis. */
  case Off

/** The files that a run reads, all of them in the folder, by the wiki's id as the register has it.
  */
final case class HistoryPlan(version: HistoryVersion, parts: Map[String, Vector[HistoryPart]]):

  /** Whether the edits of `period` on `wiki` are read from the files. */
  private[metrics] def covers(wiki: String, period: Period): Boolean =
    parts.contains(wiki) && period.isOverBy(version.until)

/** The edit history files cannot be had or read, so the run stops: `line` says why and what to do.
  */
private[metrics] final class HistoryRefused(val line: String) extends RuntimeException(line)

/** Chooses, downloads and reads the edit history files of a run: `store` is the folder of `files`,
  * and `tell` is told of each download and each read before it begins. A file or a listing that
  * cannot be had or read is a [[HistoryRefused]]; an interrupt stays what it is.
  */
final class HistorySource(files: HistoryFiles, store: HistoryStore, tell: String => Unit):
  import HistorySource.*

  /** The files for the periods that `needs` has by wiki, downloaded where the folder lacks them.
    *
    * A period that the version does not cover to its end needs none, and a wiki whose files are
    * split by month is left out. `None` when that leaves nothing, and then nothing is downloaded;
    * without any need nothing is asked either. `counted` are the wikis whose edits are counted, so
    * that they are asked of the wiki without the files, and `proofread` those whose pages proofread
    * are, which only the files tell; on the others the files only tell whether the editors named
    * edited.
    */
  def plan(
      choice: HistoryChoice,
      needs: Map[String, Vector[Period]],
      counted: Set[String],
      proofread: Set[String]
  ): Option[HistoryPlan] =
    val without = Without(counted, proofread)
    val asked = needs.filter((_, periods) => periods.nonEmpty)
    if asked.isEmpty then None
    else
      val chosen = choice match
        case HistoryChoice.Newest      => newest(asked, without)
        case HistoryChoice.Of(version) => of(version, asked, without)
        case HistoryChoice.Off         => None
      chosen.flatMap(downloaded(_, without))

  /** The edits that `wanted` has by wiki, each planned wiki's files read once for all of them. A
    * wiki of which nothing is wanted is not read. What is picked is kept in `cache` as
    * [[KeptEdits]] does, and a wiki of which an earlier run kept the very same is not read again:
    * `tell` is told so. That it cannot be kept is told too, and fails nothing.
    */
  private[metrics] def read(
      plan: HistoryPlan,
      wanted: Vector[Map[String, Wanted]],
      cache: Path
  ): Map[String, EditIndex] =
    val kept = KeptEdits(cache)
    val indexes = for
      (wiki, parts) <- plan.parts.toVector.sortBy((wiki, _) => wiki)
      asked = wanted.flatMap(_.get(wiki))
      if asked.nonEmpty
    yield wiki -> indexOf(wiki, plan.version, parts, asked, kept)
    indexes.toMap

  /** The index of `parts`, as an earlier run kept it or by reading them. */
  private def indexOf(
      wiki: String,
      version: HistoryVersion,
      parts: Vector[HistoryPart],
      wanted: Vector[Wanted],
      kept: KeptEdits
  ): EditIndex =
    def question = PickedFrom(
      version,
      wiki,
      parts.map(part => part.name -> orRefused(part.name.fileName)(part.size)),
      wanted
    )
    val asked = question
    kept.find(asked) match
      case Some(index) =>
        tell(s"$wiki: the edits that an earlier run picked from the history files are used")
        index
      case None =>
        val index = EditIndex.read(parts, wanted)(readOne)
        // Not of a file that another run replaced meanwhile: its size is then another.
        try
          if question == asked then kept.keep(asked, index)
          else
            tell(
              s"$wiki: a history file changed while the files were read, so the edits picked from " +
                "them are not kept: the next run reads the files again"
            )
        catch
          case _: HistoryRefused =>
            tell(
              s"$wiki: a history file is gone or cannot be looked at since the files were read, " +
                "so the edits picked from them are not kept: the next run needs all the files again"
            )
          case NonFatal(e) if !Http.interrupted(e) =>
            tell(
              s"$wiki: the edits picked from the history files cannot be kept: " +
                s"${SafeError.describe(e)}: the next run reads the files again"
            )
        index

  private[metrics] def readOne(name: PartName, read: () => Unit): Unit =
    val file = name.fileName
    tell(s"reading $file: a year of a large wiki takes a minute or more")
    try orRefused(file)(read())
    catch
      case e: DumpError.Damaged =>
        throw HistoryRefused(
          s"${e.getMessage}: delete the file from the folder of the history files and run again, " +
            s"or $Instead"
        )

  /** The newest version that has the files for all it covers of `needs`. An older one that covers
    * nothing of them is no choice.
    */
  private def newest(
      needs: Map[String, Vector[Period]],
      without: Without
  ): Option[Chosen] =
    val all = versions
    val latest =
      all.headOption.getOrElse(throw HistoryRefused(s"the site lists no history files: $Instead"))
    if covered(needs, latest).isEmpty then nothingCovered(latest, without)
    else
      // Lazy, so that an older version is asked about only when a newer one lacks a wiki.
      val tried = LazyList
        .from(all)
        .map(version => version -> covered(needs, version))
        .filter((_, wanted) => wanted.nonEmpty)
        .map((version, wanted) =>
          Chosen(version, wanted.map((wiki, of) => wiki -> listed(version, wiki, of)))
        )
      tried.find(_.lacking.isEmpty).orElse(tried.headOption).map(whole)

  /** `version`, each wiki's files from the folder when it has all, else as the site lists them. */
  private def of(
      version: HistoryVersion,
      needs: Map[String, Vector[Period]],
      without: Without
  ): Option[Chosen] =
    val wanted = covered(needs, version)
    if wanted.isEmpty then nothingCovered(version, without)
    else
      val splits = wanted.map { (wiki, periods) =>
        val split = Split.of(ofFolder(store.parts(version, wiki)), periods) match
          case Split.Lacking => fromSite(version, wiki, periods)
          case kept          => kept
        wiki -> split
      }
      Some(whole(Chosen(version, splits)))

  /** What the site lists. A version that it does not keep any more tells nothing of a wiki, whose
    * files the folder never has when they are split by month: the newest version tells that.
    */
  private def fromSite(version: HistoryVersion, wiki: String, periods: Vector[Period]): Split =
    listed(version, wiki, periods) match
      case Split.Lacking =>
        versions.headOption
          .filterNot(_ == version)
          .map(listed(_, wiki, periods))
          .filter(_ == Split.Monthly)
          .getOrElse(Split.Lacking)
      case found => found

  private def nothingCovered(version: HistoryVersion, without: Without): Option[Chosen] =
    tell(
      s"no activity was over by the end of the history files of version ${version.text}: " +
        without.on(_ => true, "the edits are asked of the wikis")
    )
    None

  /** `chosen`, refused when it lacks a wiki's files. */
  private def whole(chosen: Chosen): Chosen =
    chosen.lacking.foreach { wiki =>
      throw HistoryRefused(
        s"no history files of $wiki at version ${chosen.version.text}: $Instead"
      )
    }
    chosen

  private def downloaded(chosen: Chosen, without: Without): Option[HistoryPlan] =
    val splits = chosen.splits.toVector.sortBy((wiki, _) => wiki)
    splits.foreach {
      case (wiki, Split.Monthly) =>
        val instead = without.on(_ == wiki, "its edits are asked of the wiki")
        tell(s"$wiki: its history files are split by month, so $instead")
      case _ => ()
    }
    val wanted = splits.collect { case (wiki, Split.Files(parts)) => wiki -> parts }
    Option.when(wanted.nonEmpty) {
      tell(s"edits are read from the history files of version ${chosen.version.text}")
      HistoryPlan(
        chosen.version,
        wanted.map((wiki, parts) => wiki -> parts.map(download)).toMap
      )
    }

  private def download(part: PartFile): HistoryPart =
    val file = part.name.fileName
    if !ofFolder(store.has(part)) then
      tell(s"downloading $file${part.size.fold("")(size => s", ${megabytes(size)} MB")}")
    orAgain(file)(written(file)(files.file(part)))

  /** The site's versions, the newest first; none also when it has no listing of them. */
  private def versions: Vector[HistoryVersion] =
    orAgain("the list of the history files' versions") {
      try files.versions
      catch case _: DumpError.NoFile => Vector.empty
    }

  private def listed(version: HistoryVersion, wiki: String, periods: Vector[Period]): Split =
    val parts = orAgain(s"the list of the history files of $wiki at version ${version.text}")(
      files.parts(version, wiki)
    )
    Split.of(parts, periods)

private[metrics] object HistorySource:

  /** What every refusal ends with. */
  private val Instead = "run with --no-history to ask the wikis instead"

  /** What a run goes without where only the editors named needed the files. */
  private val NotChecked = "whether those named as editors edited is not checked"

  /** What a run goes without where only the pages proofread needed the files. */
  private val NotProofread = "pages proofread are not counted"

  /** What becomes of the wikis without files: `counted` and `proofread` as `plan` is given them. */
  private final case class Without(counted: Set[String], proofread: Set[String]):

    /** What is told of the wikis `are`; `asked` when the edits of one of them are counted. */
    def on(are: String => Boolean, asked: String): String =
      val said = Vector(
        Option.when(counted.exists(are))(asked),
        Option.when(proofread.exists(are))(NotProofread)
      ).flatten
      if said.isEmpty then NotChecked else said.mkString(", and ")

  private val Megabyte = 1000000L

  /** Rounded up, so that no file is of 0 MB. */
  private def megabytes(bytes: Long): String = ((bytes + Megabyte - 1) / Megabyte).toString

  /** The periods of `needs` that were over by the end of `version`, without the wikis that have
    * none.
    */
  private def covered(
      needs: Map[String, Vector[Period]],
      version: HistoryVersion
  ): Map[String, Vector[Period]] =
    needs
      .map((wiki, periods) => wiki -> periods.filter(_.isOverBy(version.until)))
      .filter((_, periods) => periods.nonEmpty)

  /** The files of a version that a run would read, by wiki. */
  private final case class Chosen(version: HistoryVersion, splits: Map[String, Split]):

    /** The first wiki, by its id, that has no files for its periods. */
    def lacking: Option[String] =
      splits.collect { case (wiki, Split.Lacking) => wiki }.minOption

  /** What a list of a wiki's files has for some periods. */
  private enum Split:

    /** The files of every span that the periods touch, no two of which share time. */
    case Files(parts: Vector[PartFile])

    /** Files of single months only, as the largest wikis have. */
    case Monthly
    case Lacking

  private object Split:

    /** The one file of all time where there is one, else the years; the months beside them, which a
      * folder filled by hand may have, are passed over.
      */
    def of(parts: Vector[PartFile], periods: Vector[Period]): Split =
      val bySpan = parts.map(part => part.name.span -> part).toMap
      val years = parts.map(_.name.span).collect { case year: PartSpan.OfYear => year }
      val touched = periods.flatMap(yearsOf).distinct
      if bySpan.contains(PartSpan.AllTime) then Files(Vector(bySpan(PartSpan.AllTime)))
      else if years.isEmpty && parts.nonEmpty then Monthly
      else if touched.forall(bySpan.contains) then Files(touched.map(bySpan))
      else Lacking

    /** The years, in UTC as the files have them, that `period` touches. */
    private def yearsOf(period: Period): Vector[PartSpan] =
      val from = period.from.atZone(ZoneOffset.UTC).getYear
      val until = period.until.atZone(ZoneOffset.UTC).getYear
      (from to until)
        .map(PartSpan.OfYear(_))
        .filter(_.overlaps(period.from, period.until))
        .toVector

  /** `ask` of the folder of the history files, its failure told as the folder's. */
  def ofFolder[A](ask: => A): A =
    def refused(why: Throwable) = HistoryRefused(
      s"the folder of the history files cannot be read: ${SafeError.describe(why)}: " +
        s"make it readable and run again, or $Instead"
    )
    try ask
    catch
      case e: IOException if !Http.interrupted(e) => throw refused(e)
      // What a list of a folder that fails in its middle throws.
      case e: UncheckedIOException if !Http.interrupted(e) => throw refused(e.getCause)

  /** `download`, a failure to write told as the folder's: the network's own failures are no
    * `IOException` there.
    */
  private def written[A](file: String)(download: => A): A =
    try download
    catch
      case e: IOException if !Http.interrupted(e) =>
        throw HistoryRefused(
          s"$file: the download cannot be written: ${SafeError.describe(e)}: check the rights and " +
            s"the free space of the folder of the history files and run again, or $Instead"
        )

  /** `ask`, its failure told as one of `what`, which another run may not have. */
  private def orAgain[A](what: String)(ask: => A): A =
    try orRefused(what)(ask)
    catch case e: DumpError.Damaged => throw again(e.getMessage)

  /** `ask`, its failure told as one of `what`; a damaged file is left to the caller. */
  private def orRefused[A](what: String)(ask: => A): A =
    try ask
    catch
      case e: DumpError.Damaged      => throw e
      case DumpError.Http(status, _) => throw again(s"$what: HTTP ${status.toString}")
      case _: DumpError.NoFile       => throw again(s"$what: there is no such file")
      case e: DumpError              => throw again(e.getMessage)
      case e: (SttpClientException | IOException) if !Http.interrupted(e) =>
        throw again(s"$what: ${SafeError.describe(e)}")

  private def again(why: String): HistoryRefused = HistoryRefused(s"$why: run again, or $Instead")
