package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.io.{IOException, UncheckedIOException}
import java.nio.file.{FileSystemException, Path}
import java.time.ZoneOffset

import scala.util.control.NonFatal

import sttp.client4.SttpClientException
import ua.org.wikimedia.mediawiki4s.bots.SafeError
import ua.org.wikimedia.mediawiki4s.dumps.history.*
import ua.org.wikimedia.mediawiki4s.dumps.{DumpError, DumpSource, Http, SiteLayout}

/** Which edit history files a run reads. */
enum HistoryChoice:

  /** The newest version that has the files of every wiki needed. */
  case Newest

  /** This one, from the folder where it has the files. */
  case Of(version: HistoryVersion)

  /** None: every edit is asked of the wikis. */
  case Off

/** The files that a run reads, all of them in the folder, by the wiki's id as the register has it.
  * `windows` are the periods after an activity of which they also tell who edited, by the wiki.
  */
final case class HistoryPlan(
    version: HistoryVersion,
    parts: Map[String, Vector[HistoryPart]],
    windows: Map[String, Vector[Period]] = Map.empty
):

  /** Whether the edits of `period` on `wiki` are read from the files. */
  private[metrics] def covers(wiki: String, period: Period): Boolean =
    parts.contains(wiki) && period.isOverBy(version.until)

/** The edit history files cannot be had or read, so the run stops: `line` says why and what to do.
  */
private[metrics] final class HistoryRefused(val line: String) extends RuntimeException(line)

/** Chooses, downloads and reads the edit history files of a run. `tell` is told where the `files`
  * are from, and of each download and each read before it begins; of a folder none is downloaded. A
  * file or a listing that cannot be had or read is a [[HistoryRefused]], which names the folder
  * where there is one; an interrupt stays what it is.
  */
final class HistorySource(files: HistoryFiles, tell: RunEvent => Unit):
  import HistorySource.*

  /** The folder that the site's files are downloaded into, or that of the dumps. */
  private val store = files.kept

  /** The folder of dumps that has the files, when they are not the site's. */
  private val folder: Option[Folder] = files.source match
    case DumpSource.Folder(root, _) => Some(Folder(root))
    case _: DumpSource.Site         => None

  /** The files for the periods that `needs` has by wiki, downloaded where the folder lacks them.
    *
    * A period that the version does not cover to its end needs none, and a wiki whose files are
    * split by month is left out. `None` when that leaves nothing, and then nothing is downloaded;
    * without any need nothing is asked either. `counted` are the wikis whose edits are counted, so
    * that they are asked of the wiki without the files, and `proofread` those whose pages proofread
    * are, which only the files tell; on the others the files only tell whether the editors named
    * edited.
    *
    * Of each wiki that then has files, those of the `windows` that the version covers are planned
    * too. They alone need no wiki's files and choose no version, and one whose files are not listed
    * is left out, which is told.
    */
  def plan(
      choice: HistoryChoice,
      needs: Map[String, Vector[Period]],
      counted: Set[String],
      proofread: Set[String],
      windows: Vector[Period]
  ): Option[HistoryPlan] =
    val without = Without(counted, proofread)
    val asked = needs.filter((_, periods) => periods.nonEmpty)
    if asked.isEmpty then None
    else
      val chosen = choice match
        case HistoryChoice.Newest      => newest(asked, windows, without)
        case HistoryChoice.Of(version) => of(version, asked, windows, without)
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
      parts.map(part => part.name -> had(part.name.fileName)(part.size)),
      wanted
    )
    val asked = question
    kept.find(asked) match
      case Some(index) =>
        tell(RunEvent.PickedUsed(wiki))
        index
      case None =>
        val index = EditIndex.read(parts, wanted)(readOne)
        // Not of a file that another run replaced meanwhile: its size is then another.
        try
          if question == asked then kept.keep(asked, index)
          else tell(RunEvent.PickedOfChangedFile(wiki))
        catch
          case _: HistoryRefused                   => tell(RunEvent.PickedOfMissingFile(wiki))
          case NonFatal(e) if !Http.interrupted(e) =>
            tell(RunEvent.PickedNotKept(wiki, SafeError.describe(e)))
        index

  private[metrics] def readOne(name: PartName, read: () => Unit): Unit =
    val file = name.fileName
    tell(RunEvent.Reading(file))
    try had(file)(read())
    catch
      case e: DumpError.Damaged =>
        throw folder.fold(
          HistoryRefused(
            s"${e.getMessage}: delete the file from the folder of the history files and run " +
              s"again, or $Instead"
          )
        )(_.damaged(e, name))

  /** The newest version that has the files for all it covers of `needs`. An older one that covers
    * nothing of them is no choice. In a folder a version that is seen to lack files gives way to an
    * older one that is not, since it may still be being copied; that is told.
    */
  private def newest(
      needs: Map[String, Vector[Period]],
      windows: Vector[Period],
      without: Without
  ): Option[Chosen] =
    val all = versions
    val latest =
      all.headOption.getOrElse(
        throw folder.fold(HistoryRefused(s"the site lists no history files: $Instead"))(_.noFiles)
      )
    if covered(needs, latest).isEmpty then nothingCovered(latest, without)
    else
      // Lazy, so that an older version is asked about only when a newer one lacks a wiki.
      val tried = LazyList
        .from(all)
        .map(version => version -> covered(needs, version))
        .filter((_, wanted) => wanted.nonEmpty)
        .map((version, wanted) =>
          Chosen(version, wanted.map((wiki, of) => wiki -> listed(version, wiki, of, windows)))
        )
      val chosen = tried
        .find(one => if folder.isEmpty then one.lacking.isEmpty else one.missing.isEmpty)
        .orElse(tried.find(_.lacking.isEmpty))
        .orElse(tried.headOption)
      if folder.isDefined then
        for
          one <- chosen
          newer <- tried.takeWhile(_.version != one.version)
          wiki <- newer.missing
        do tell(RunEvent.HistoryPassedOver(newer.version.text, wiki))
      chosen.map(whole)

  /** `version`, each wiki's files as the source lists them; of the site's those that were
    * downloaded are taken first, and the site is asked only about a wiki that lacks some.
    */
  private def of(
      version: HistoryVersion,
      needs: Map[String, Vector[Period]],
      windows: Vector[Period],
      without: Without
  ): Option[Chosen] =
    val wanted = covered(needs, version)
    if wanted.isEmpty then nothingCovered(version, without)
    else
      val has = if folder.isEmpty then downloadedFirst else fromSource
      val found = wanted.map((wiki, periods) => wiki -> has(version, wiki, periods, windows))
      Some(whole(Chosen(version, found)))

  private def downloadedFirst(
      version: HistoryVersion,
      wiki: String,
      periods: Vector[Period],
      windows: Vector[Period]
  ): Found =
    // Without their sizes: a file replaced since is then taken as it is, and one removed since is
    // downloaded by the site's size, not by that of the one that was here.
    val here = ofFolder(store.parts(version, wiki)).map(_.copy(size = None))
    val kept = Found.of(here, periods, windows, version)
    kept.split match
      case Split.Lacking              => fromSource(version, wiki, periods, windows)
      case _ if kept.unlisted.isEmpty => kept
      case _                          =>
        val site = listed(version, wiki, periods, windows)
        if site.windows.size > kept.windows.size then site else kept

  /** What the source lists. A version that it does not keep any more tells nothing of a wiki, whose
    * files the folder never has when they are split by month: the newest version tells that.
    */
  private def fromSource(
      version: HistoryVersion,
      wiki: String,
      periods: Vector[Period],
      windows: Vector[Period]
  ): Found =
    val found = listed(version, wiki, periods, windows)
    if found.split != Split.Lacking then found
    else
      versions.headOption
        .filterNot(_ == version)
        .map(listed(_, wiki, periods, windows))
        .filter(_.split == Split.Monthly)
        .getOrElse(found)

  private def nothingCovered(version: HistoryVersion, without: Without): Option[Chosen] =
    val instead = without.on(_ => true, "the edits are asked of the wikis")
    tell(RunEvent.HistoryNotCovering(version.text, instead))
    None

  /** `chosen`, refused when it lacks a wiki's files. */
  private def whole(chosen: Chosen): Chosen =
    chosen.lacking.foreach { wiki =>
      val lacks = s"no history files of $wiki at version ${chosen.version.text}"
      throw folder.fold(HistoryRefused(s"$lacks: $Instead"))(_.refused(lacks))
    }
    chosen

  private def downloaded(chosen: Chosen, without: Without): Option[HistoryPlan] =
    val found = chosen.found.toVector.sortBy((wiki, _) => wiki)
    found.foreach { (wiki, of) =>
      if of.split == Split.Monthly then
        val instead = without.on(_ == wiki, "its edits are asked of the wiki")
        tell(RunEvent.HistoryByMonth(wiki, instead))
      if of.unlisted.nonEmpty then tell(RunEvent.HistoryLacksWindows(wiki, chosen.version.text))
    }
    val wanted = found.collect { case (wiki, Found(Split.Files(parts), _, _, _)) => wiki -> parts }
    Option.when(wanted.nonEmpty) {
      tell(RunEvent.HistoryFrom(files.source.line))
      tell(RunEvent.HistoryUsed(chosen.version.text))
      HistoryPlan(
        chosen.version,
        wanted.map((wiki, parts) => wiki -> parts.map(fileOf)).toMap,
        chosen.found.map((wiki, of) => wiki -> of.windows)
      )
    }

  private def fileOf(part: PartFile): HistoryPart =
    // By its name alone: one that was replaced since the look at the folder is as good.
    if folder.isDefined then had(part.name.fileName)(files.file(part.copy(size = None)))
    else download(part)

  private def download(part: PartFile): HistoryPart =
    val file = part.name.fileName
    if !ofFolder(store.has(part)) then tell(RunEvent.Downloading(file, part.size))
    orAgain(file)(written(file)(files.file(part)))

  /** The versions there are, the newest first; none also when the site has no listing of them. */
  private def versions: Vector[HistoryVersion] =
    asked("the list of the history files' versions") {
      try files.versions
      catch case _: DumpError.NoFile if folder.isEmpty => Vector.empty
    }

  private def listed(
      version: HistoryVersion,
      wiki: String,
      periods: Vector[Period],
      windows: Vector[Period]
  ): Found =
    val parts = asked(s"the list of the history files of $wiki at version ${version.text}")(
      files.parts(version, wiki)
    )
    Found.of(parts, periods, windows, version)

  /** `ask` for a list `what`, its failure told as the folder's or as one of the site, which another
    * run may not have.
    */
  private def asked[A](what: String)(ask: => A): A =
    folder.fold(orAgain(what)(ask))(_.had(what)(ask))

  /** `ask` of a file `what`, by the same rule; a damaged file is left to the caller. */
  private def had[A](what: String)(ask: => A): A =
    folder.fold(orRefused(what)(ask))(_.had(what)(ask))

private[metrics] object HistorySource:

  /** What every refusal ends with. */
  private val Instead = "run with --no-history to ask the wikis instead"

  /** The refusal of a run whose environment names no place of the files, for the reason `why`. */
  def misplaced(why: String): String = s"$why: set it right, or $Instead"

  /** What is told of the files in the folder of dumps `root`, which the bot only reads: nothing
    * there can be deleted or downloaded again.
    */
  private final case class Folder(root: Path):

    def refused(why: String): HistoryRefused =
      HistoryRefused(s"$why in the dumps in ${root.toString}: $Instead")

    def noFiles: HistoryRefused =
      HistoryRefused(s"the dumps in ${root.toString} have no history files: $Instead")

    def damaged(error: DumpError.Damaged, name: PartName): HistoryRefused =
      val place = name.place.fold(root)(SiteLayout.in(root, _))
      HistoryRefused(
        s"${error.getMessage}: it is ${place.toString}, which may still be being copied: run " +
          s"again later, or $Instead"
      )

    /** `ask`, its failure told by the place it names, else as one of `what`; a damaged file is left
      * to the caller.
      */
    def had[A](what: String)(ask: => A): A =
      def unread(place: String, why: Throwable) =
        HistoryRefused(s"$place cannot be read: ${SafeError.describe(why)}: $Instead")
      try ask
      catch
        case DumpError.NoFile(place) => throw HistoryRefused(s"$place is not there: $Instead")
        case e: FileSystemException if Option(e.getFile).isDefined && !Http.interrupted(e) =>
          throw unread(e.getFile, reasonOf(e))
        case e: IOException if !Http.interrupted(e) =>
          throw unread(s"$what in ${root.toString}", e)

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
  private final case class Chosen(version: HistoryVersion, found: Map[String, Found]):

    /** The first wiki, by its id, that has no files for its periods. */
    def lacking: Option[String] =
      found.collect { case (wiki, Found(Split.Lacking, _, _, _)) => wiki }.minOption

    /** The first wiki, by its id, that is seen to lack a file, needed or not. */
    def missing: Option[String] =
      found.collect {
        case (wiki, of) if of.split == Split.Lacking || !of.complete => wiki
      }.minOption

  /** What a list of a wiki's files has: those for the periods needed and for `windows`, and the
    * windows `unlisted`, for which it lacks a file. `complete` says that no other year is seen to
    * be missing either.
    */
  private final case class Found(
      split: Split,
      windows: Vector[Period],
      unlisted: Vector[Period],
      complete: Boolean
  )

  private object Found:

    /** Without files for the `periods` no window is looked at, nor one that `version` does not
      * cover to its end.
      */
    def of(
        parts: Vector[PartFile],
        periods: Vector[Period],
        windows: Vector[Period],
        version: HistoryVersion
    ): Found =
      def has(asked: Vector[Period]) = Split.of(parts, asked) != Split.Lacking
      Split.of(parts, periods) match
        case Split.Files(_) =>
          val (listed, unlisted) =
            windows.filter(_.isOverBy(version.until)).partition(window => has(Vector(window)))
          Found(Split.of(parts, periods ++ listed), listed, unlisted, isComplete(parts, version))
        case none => Found(none, Vector.empty, Vector.empty, true)

    /** A wiki whose files are split by year has one for each year from its first to that of the
      * version; of any other nothing shows that a file is missing.
      */
    private def isComplete(parts: Vector[PartFile], version: HistoryVersion): Boolean =
      val spans = parts.map(_.name.span)
      val years = spans.collect { case PartSpan.OfYear(year) => year }
      spans.contains(PartSpan.AllTime) || years.minOption.forall { first =>
        (first to version.month.getYear).forall(years.contains)
      }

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
        throw again(s"$what: ${SafeError.describe(reasonOf(e))}")

  /** What made the read of a file fail, when `error` only gives it the file's name. */
  private def reasonOf(error: Throwable): Throwable = error match
    case named: FileSystemException => Option(named.getCause).getOrElse(named)
    case other                      => other

  private def again(why: String): HistoryRefused = HistoryRefused(s"$why: run again, or $Instead")
