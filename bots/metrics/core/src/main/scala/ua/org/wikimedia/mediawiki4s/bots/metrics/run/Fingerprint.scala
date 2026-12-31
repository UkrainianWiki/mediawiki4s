package ua.org.wikimedia.mediawiki4s.bots.metrics.run

import java.nio.file.{Files, Path}
import java.time.{ZoneId, ZoneOffset}

import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.bots.metrics.count.Totals
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{
  Affiliate,
  Decision,
  Decisions,
  Register,
  Target
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.{ReportData, ReportFiles}
import ua.org.wikimedia.mediawiki4s.cache.KeptFile
import upickle.default.write

/** What a report was counted from, so that a later look tells whether it is the same still: a
  * SHA-256 of each input, by its key, and the time zone, `UTC` when none is given, the report's
  * language and the year whose targets were chosen, when it is another than the report's, as they
  * are. An input that is not given, is missing or cannot be read has no key, and neither has one
  * that is no regular file, such as a pipe: it is not opened, since what it holds can be read only
  * once, by the run. What has several parts is hashed as JSON, so that no two inputs give one text.
  * Of the targets only those of the year that the report is compared with are hashed.
  */
object Fingerprint:

  private[metrics] val RegisterKey = "register"
  private val AccountsKey = "accounts"
  private val RulesKey = "rules"
  private val NotPeopleKey = "not-people"
  private val ProgrammesKey = "programmes"
  private val DirectionsKey = "directions"
  private val TargetsKey = "targets"

  /** No input that can change by itself: a later look takes the choice from the report. */
  private val TargetsOfKey = "targets-of"
  private[metrics] val DecisionsKey = "decisions"
  private val ZoneKey = "zone"
  private val LanguageKey = "language"

  /** Every key that can be told as changed. */
  private[metrics] val Keys: Vector[String] = Vector(
    RegisterKey,
    AccountsKey,
    RulesKey,
    NotPeopleKey,
    ProgrammesKey,
    DirectionsKey,
    TargetsKey,
    DecisionsKey,
    ZoneKey,
    LanguageKey
  )

  /** The keys of what is no file. */
  private[metrics] val SettingsKeys: Vector[String] = Vector(ZoneKey, LanguageKey)

  private val Utc = "UTC"

  /** The fingerprint of the inputs as they are now. It never fails. */
  def of(options: Options): Map[String, String] =
    val affiliate = options.affiliate
    Vector(
      RegisterKey -> ofFile(options.register),
      AccountsKey -> ofAccounts(options.register),
      RulesKey -> options.rules.flatMap(ofFile),
      NotPeopleKey -> options.notPeople.flatMap(ofFile),
      ProgrammesKey -> affiliate.map(_.programmes).flatMap(ofFile),
      DirectionsKey -> affiliate.map(_.directions).flatMap(ofFile),
      TargetsKey -> targetsFile(options).flatMap(ofTargets(_, targetsYear(options))),
      TargetsOfKey ->
        affiliate.flatMap(_.targets).flatMap(_.of).filter(_ != options.year).map(_.toString),
      DecisionsKey -> options.decisions.flatMap(ofDecisions),
      ZoneKey -> Some(nameOf(options.days)),
      LanguageKey -> Some(options.labels.language)
    ).collect { case (key, Some(value)) => key -> value }.toMap

  /** The year, another than the report's, whose targets were chosen for it. */
  def targetsOf(counted: Map[String, String]): Option[Int] =
    counted.get(TargetsOfKey).flatMap(_.toIntOption)

  /** The keys of what `options` give otherwise than the `report` was counted from, sorted, but for
    * the year whose targets were chosen: `options` have it from the report.
    *
    * An older report has a hash of the whole file of targets. It is as it was while the file is, or
    * while the file's targets for the report's year are those that the report itself holds.
    */
  def changedSince(report: ReportData, options: Options): Vector[String] =
    def sameTargets =
      targetsFile(options).flatMap(ofFile).exists(report.from.get(TargetsKey).contains) ||
        targetsNow(options).contains(heldBy(report))
    changed(of(options), report.from).filter {
      case TargetsOfKey => false
      case TargetsKey   => !sameTargets
      case _            => true
    }

  /** The keys of what is not the same `now` as when it was `counted`, sorted. */
  def changed(now: Map[String, String], counted: Map[String, String]): Vector[String] =
    (now.keySet ++ counted.keySet).filter(key => now.get(key) != counted.get(key)).toVector.sorted

  /** One name for each zone that counts alike: UTC and other fixed offsets have several. */
  private def nameOf(zone: ZoneId): String = zone.normalized match
    case ZoneOffset.UTC => Utc
    case other          => other.getId

  private def ofFile(file: Path): Option[String] = ifRegular(file)(
    ReportFiles.content(file).flatten.map(bytes => KeptFile.digest(bytes.toArray))
  )

  private def targetsFile(options: Options): Option[Path] =
    options.affiliate.flatMap(_.targets).map(_.file)

  /** The year whose targets a count is compared with. */
  private def targetsYear(options: Options): Int =
    options.affiliate.flatMap(_.targets).flatMap(_.of).getOrElse(options.year)

  /** What a target asks: its metric, its programme, the number and the figure it is compared with.
    */
  private type Asked = (String, Option[String], Long, String)

  private def asked(targets: Vector[Target]): Vector[Asked] = targets
    .map(of => (of.metric.id, of.programme, of.target, Totals.figureOf(of).id))
    .sorted

  /** Of the targets for `year`, whatever their order. `None` without any. A file whose targets for
    * it cannot be read counts by its bytes, so that it shows as changed.
    */
  private def ofTargets(file: Path, year: Int): Option[String] =
    ifRegular(file)(Some(Affiliate.targetsFor(file, year))).flatMap {
      case Left(_)        => ofFile(file)
      case Right(targets) =>
        Option.when(targets.nonEmpty)(KeptFile.digest(write(asked(targets))))
    }

  /** The targets that a count with `options` is compared with, none without a file; `None` when
    * they cannot be read.
    */
  private def targetsNow(options: Options): Option[Vector[Asked]] =
    targetsFile(options)
      .flatMap(file => ifRegular(file)(Some(Affiliate.targetsFor(file, targetsYear(options)))))
      .fold(Some(Vector.empty))(_.toOption.map(asked))

  /** The targets that the report was compared with. */
  private def heldBy(report: ReportData): Vector[Asked] = report.whole.toVector
    .flatMap(_.targets)
    .map(of => (of.metric, of.programme, of.target, of.basis))
    .sorted

  /** One for all the files of accounts that the register names, each by its name there; `None` when
    * it names none or cannot be read, as then they are not known.
    */
  private def ofAccounts(register: Path): Option[String] =
    val files = ifRegular(register)(Some(Register.accountFiles(register))).toVector.flatten
    val hashes = files.flatMap(file => ofFile(file).map(nameIn(register, file) -> _))
    Option.when(hashes.nonEmpty)(KeptFile.digest(write(hashes.sorted)))

  /** The name by which the register has a file, so that a project may be moved to another folder.
    */
  private def nameIn(register: Path, file: Path): String =
    Option(register.getParent)
      .filter(folder => file.startsWith(folder) && file.getNameCount > folder.getNameCount)
      .fold(file)(folder => file.subpath(folder.getNameCount, file.getNameCount))
      .toString

  /** Of the decisions that change a count, whatever their order: a run writes their file anew, and
    * a reason moves no figure. `None` without any. A file that cannot be read as decisions counts
    * by its bytes, so that it shows as changed.
    */
  private def ofDecisions(file: Path): Option[String] =
    ifRegular(file)(Some(Decisions.read(file))).flatMap {
      case Left(_)          => ofFile(file)
      case Right(decisions) => digestOf(decisions)
    }

  private def digestOf(decisions: Vector[Decision]): Option[String] =
    val decided = for
      decision <- decisions
      verdict <- decision.verdict
    yield (decision.activity, decision.rule.id, decision.account, verdict.word)
    Option.when(decided.nonEmpty)(KeptFile.digest(write(decided.sorted)))

  /** `counted` for a run that writes the file of its decisions anew: `typed`, as they were read of
    * it, become `named`. A file that was changed before it was read keeps its own.
    */
  private[metrics] def rewritten(
      counted: Map[String, String],
      typed: Vector[Decision],
      named: Vector[Decision]
  ): Map[String, String] =
    if digestOf(typed) == counted.get(DecisionsKey) then
      counted ++ digestOf(named).map(DecisionsKey -> _)
    else counted

  /** What `read` gives of `file`; `None` for one that is no regular file, which is not read, and
    * when it fails: the run itself then tells what is wrong.
    */
  private def ifRegular[A](file: Path)(read: => Option[A]): Option[A] =
    try if Files.isRegularFile(file) then read else None
    catch case NonFatal(_) => None
