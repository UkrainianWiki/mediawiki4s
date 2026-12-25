package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.nio.file.Path

import scala.util.control.NonFatal

import upickle.default.write

/** What a report was counted from, so that a later look tells whether it is the same still: a
  * SHA-256 of each input, by its key, and the time zone and the report's language as they are. An
  * input that is not given, is missing or cannot be read has no key. What has several parts is
  * hashed as JSON, so that no two inputs give one text.
  */
object Fingerprint:

  private val RegisterKey = "register"
  private val AccountsKey = "accounts"
  private val RulesKey = "rules"
  private val NotPeopleKey = "not-people"
  private val ProgrammesKey = "programmes"
  private val DirectionsKey = "directions"
  private val TargetsKey = "targets"
  private val DecisionsKey = "decisions"
  private val ZoneKey = "zone"
  private val LanguageKey = "language"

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
      TargetsKey -> affiliate.flatMap(_.targets).flatMap(ofFile),
      DecisionsKey -> options.decisions.flatMap(ofDecisions),
      ZoneKey -> options.zone.map(_.getId),
      LanguageKey -> Some(options.labels.language)
    ).collect { case (key, Some(value)) => key -> value }.toMap

  /** The keys of what is not the same `now` as when it was `counted`, sorted. */
  def changed(now: Map[String, String], counted: Map[String, String]): Vector[String] =
    (now.keySet ++ counted.keySet).filter(key => now.get(key) != counted.get(key)).toVector.sorted

  private def ofFile(file: Path): Option[String] =
    ifRead(ReportFiles.content(file).flatten.map(bytes => KeptFile.digest(bytes.toArray)))

  /** One for all the files of accounts that the register names, each by its name there; `None` when
    * it names none or cannot be read, as then they are not known.
    */
  private def ofAccounts(register: Path): Option[String] =
    val files = ifRead(Register.read(register).toOption).toVector
      .flatMap(_.activities)
      .flatMap(_.sources)
      .map(_.reading)
      .collect { case Reading.Accounts(file, _, _) => file }
      .distinct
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
    ifRead(Some(Decisions.read(file))).flatMap {
      case Left(_)          => ofFile(file)
      case Right(decisions) =>
        val decided = for
          decision <- decisions
          verdict <- decision.verdict
        yield (decision.activity, decision.rule.id, decision.account, verdict.word)
        Option.when(decided.nonEmpty)(KeptFile.digest(write(decided.sorted)))
    }

  /** What `read` gives; `None` when it fails: the run itself then tells what is wrong. */
  private def ifRead[A](read: => Option[A]): Option[A] =
    try read
    catch case NonFatal(_) => None
