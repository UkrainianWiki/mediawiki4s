package ua.org.wikimedia.mediawiki4s.bots.oversight

import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

import scala.annotation.tailrec
import scala.util.Try

import cats.syntax.all.*
import com.monovore.decline.Command
import com.monovore.decline.Opts
import sttp.model.Uri
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.bots.Sites
import ua.org.wikimedia.mediawiki4s.cli.HelpLayout
import ua.org.wikimedia.mediawiki4s.cli.Suggest
import ua.org.wikimedia.mediawiki4s.cli.UsageError

/** What the operator asked for on the command line. Its text shows no value the operator gave (the
  * account name among them), only the shape of the run.
  *
  * @param sites
  *   the wikis given with `--site`; with `global`, the wikis of the global account are added
  * @param global
  *   the wikis of the global account are searched, and the global lock is planned
  * @param lock
  *   the global lock is planned on a run over the given wikis alone (a steward's hand-made list);
  *   it covers the given wikis whose id is the database name the central wiki gives
  * @param central
  *   the wiki where the global account is read and locked (only with `global` or `lock`)
  * @param writers
  *   workers per wiki where the operator has `noratelimit`
  * @param excluded
  *   ids of wikis searched and reported but left to their own oversighters
  */
final case class Options(
    account: String,
    level: NameLevel,
    sites: Vector[Site],
    global: Boolean,
    lock: Boolean,
    central: Site,
    since: Option[Instant],
    stringsFile: Option[Path],
    searchStrings: Boolean,
    parallelism: Option[Int],
    writers: Int,
    excluded: Set[String],
    planOut: Option[Path],
    stopFirst: Boolean,
    texts: Texts
):
  override def toString: String =
    s"Options(${level.toString}, ${sites.size} sites, global $global, lock $lock, writers $writers)"

object Options:

  /** The wiki where stewards act on global accounts. */
  val DefaultCentral: String = "meta.wikimedia.org"

  /** An option of the bot: its long name, the placeholder of its value (none for a flag) and its
    * help line.
    */
  private final case class Spec(name: String, value: Option[String], help: String):
    def flag: String = LongMark + name
    def cell: String = value.fold(flag)(placeholder => s"$flag $placeholder")

  private def valued(name: String, placeholder: String, help: String) =
    Spec(name, Some(placeholder), help)
  private def flag(name: String, help: String) = Spec(name, None, help)

  private val LongMark = "--"
  private val ValueMark = '='

  /** The words of an option followed by its value. */
  private val OptionAndValue = 2

  /** `--name=` with nothing after the mark. */
  private val EmptyValue = ValueMark.toString

  private val Account = valued("account", "NAME", "the account (required)")
  private val Level = valued(
    "name-level",
    "LEVEL",
    "how far the name is sensitive: not-sensitive, metadata or everywhere (metadata)"
  )
  private val Global =
    flag("global", "the wikis of the global account, read on the central wiki, and the global lock")
  private val SiteOption = valued("site", "ID=ENDPOINT", "a wiki by its API endpoint (repeatable)")
  private val Lock = flag(
    "lock",
    "the global lock on a run over the given sites alone (the lock needs --global or --lock; " +
      "a site's ID must be its database name)"
  )
  private val Central = valued("central", "HOST", s"the central wiki ($DefaultCentral)")
  private val Since = valued("since", "ISO", "start the search no later than this time or date")
  private val StringsFile =
    valued("strings-file", "PATH", "read the strings from a file (one a line; not deleted)")
  private val SearchStrings = flag("search-strings", "let the strings reach the wikis' search")
  private val Parallelism =
    valued("parallelism", "N", "at most N wikis at once (default: every wiki)")
  private val Writers = valued(
    "writers",
    "N",
    s"workers per wiki where the operator has noratelimit (${Sites.DefaultWriters.toString})"
  )
  private val Exclude = valued("exclude", "ID,...", "wikis left to their own oversighters")
  private val PlanOut = valued("plan-out", "PATH", "save the plan (ids and actions only)")
  private val StopFirst = flag("stop-first", "lock or block before the search, once confirmed")
  private val Summary = valued("summary", "TEXT", "the edit summary")
  private val Reason = valued("reason", "TEXT", "the revision-deletion reason")
  private val LockReason = valued("lock-reason", "TEXT", "the global lock's reason")
  private val BlockReason = valued("block-reason", "TEXT", "the local block's reason")

  /** Every option, in the order the usage lists them. */
  private val Specs = Vector(
    Account,
    Level,
    Global,
    SiteOption,
    Lock,
    Central,
    Since,
    StringsFile,
    SearchStrings,
    Parallelism,
    Writers,
    Exclude,
    PlanOut,
    StopFirst,
    Summary,
    Reason,
    LockReason,
    BlockReason
  )
  private val ByName = Specs.map(spec => spec.name -> spec).toMap

  private val UsageWidth = 100
  private val UsageIndent = 2

  /** The arguments, for a usage message. */
  val Usage: String =
    HelpLayout
      .section(
        "usage: oversight --account NAME (--global | --site ID=ENDPOINT ...) [options]",
        HelpLayout.columns(Specs.map(spec => spec.cell -> spec.help), UsageWidth - UsageIndent)
      )
      .mkString("\n")

  /** A name that may be shown as an option's: a word that looks like a value is never shown. */
  private val OptionName = "[a-z][a-z-]{0,40}".r
  private val Host = "[A-Za-z0-9.-]+(:[0-9]{1,5})?".r
  private val SiteId = "[A-Za-z0-9_.-]{1,64}".r

  /** What decline read: every value of each option in order, a flag's occurrences as `""`. */
  private type Given = Map[Spec, Vector[String]]

  private def read(spec: Spec): Opts[(Spec, Vector[String])] =
    spec.value match
      case None =>
        Opts.flags(spec.name, spec.help).withDefault(0).map(n => spec -> Vector.fill(n)(""))
      case Some(_) =>
        Opts.options[String](spec.name, spec.help).orEmpty.map(vs => spec -> vs.toVector)

  // decline's own help is never shown: the usage above is.
  private val parser: Command[Given] =
    Command("oversight", "the oversight bot", helpFlag = false)(
      Specs.toList.traverse(read).map(_.toMap)
    )

  /** The options, or a message naming the option at fault. A message never repeats a value given
    * (it may be a sensitive string typed in the wrong place), only an option's name.
    */
  def parse(args: Seq[String]): Either[String, Options] =
    val result =
      for
        _ <- scan(args.toList, 1)
        values <- parser
          .parse(args, Map.empty)
          .left
          // Not decline's text: `scan` has refused every word it would repeat, and this stays so.
          .map(_ => UsageError("the options could not be read"))
        options <- build(values).left.map(message => UsageError(message))
      yield options
    result.left.map(_.render)

  /** Refuses, before decline reads them, what decline would answer by repeating a word: an unknown
    * option (with the nearest names), a word that is not an option or an option's value, a value on
    * a flag and an option without its value. `at` is the position of the first word of `rest`.
    */
  @tailrec
  private def scan(rest: List[String], at: Int): Either[UsageError, Unit] = rest match
    case Nil                                                                           => Right(())
    case word :: tail if word.startsWith(LongMark) && OptionName.matches(nameOf(word)) =>
      val name = nameOf(word)
      val inline = word.drop(LongMark.length + name.length)
      ByName.get(name) match
        case None =>
          Left(
            UsageError(
              s"unknown option $LongMark$name",
              Suggest.nearest(LongMark + name, Specs.map(_.flag))
            )
          )
        case Some(spec) if spec.value.isEmpty =>
          if inline.isEmpty then scan(tail, at + 1)
          else Left(UsageError(s"${spec.flag} takes no value"))
        case Some(spec) if inline == EmptyValue => Left(UsageError(s"${spec.flag} needs a value"))
        case Some(_) if inline.nonEmpty         => scan(tail, at + 1)
        case Some(spec)                         =>
          tail match
            case Nil         => Left(UsageError(s"${spec.flag} needs a value"))
            case _ :: values => scan(values, at + OptionAndValue)
    case _ => Left(UsageError(s"unexpected argument at position ${at.toString}"))

  /** The name of a long option word, without its marks and any `=value`. */
  private def nameOf(word: String): String =
    word.drop(LongMark.length).takeWhile(_ != ValueMark)

  private def build(values: Given): Either[String, Options] =
    def all(spec: Spec) = values.getOrElse(spec, Vector.empty)
    def last(spec: Spec) = all(spec).lastOption
    def has(spec: Spec) = all(spec).nonEmpty
    def text(spec: Spec, default: String) = last(spec) match
      case None                      => Right(default)
      case Some(t) if t.trim.isEmpty => Left(s"${spec.flag} needs a text that is not blank")
      case Some(t)                   => Right(t)
    for
      account <- last(Account).toRight(s"${Account.cell} is required")
      _ <- Either.cond(
        Matcher.normalised(account).nonEmpty,
        (),
        s"${Account.flag}: a name with letters or digits"
      )
      level <- last(Level).fold(Right(NameLevel.Metadata))(nameLevel)
      sites <- traverse(all(SiteOption))(site)
      _ <- Either.cond(
        has(Global) || sites.nonEmpty,
        (),
        s"give ${Global.flag} or at least one ${SiteOption.flag}"
      )
      _ <- Either.cond(
        sites.map(_.id).distinct.size == sites.size,
        (),
        s"${SiteOption.flag}: each wiki id once"
      )
      central <- last(Central).fold(Right(DefaultCentral))(h =>
        Either.cond(Host.matches(h), h, s"${Central.flag}: a host name, such as $DefaultCentral")
      )
      since <- traverse(last(Since).toVector)(instant).map(_.headOption)
      stringsFile <- traverse(last(StringsFile).toVector)(path(StringsFile))
      planOut <- traverse(last(PlanOut).toVector)(path(PlanOut))
      parallelism <- traverse(last(Parallelism).toVector)(positive(Parallelism))
      writers <- last(Writers).fold(Right(Sites.DefaultWriters))(positive(Writers))
      excluded <- traverse(all(Exclude).flatMap(_.split(',')).map(_.trim).filter(_.nonEmpty))(id =>
        Either.cond(SiteId.matches(id), id, s"${Exclude.flag}: wiki ids separated by commas")
      )
      summary <- text(Summary, Texts.Default.summary)
      reason <- text(Reason, Texts.Default.revdelReason)
      lockReason <- text(LockReason, Texts.Default.lockReason)
      blockReason <- text(BlockReason, Texts.Default.blockReason)
    yield Options(
      account.trim,
      level,
      sites,
      has(Global),
      has(Lock),
      Site.wikimedia(central, "https://" + central),
      since,
      stringsFile.headOption,
      has(SearchStrings),
      parallelism.headOption,
      writers,
      excluded.toSet,
      planOut.headOption,
      has(StopFirst),
      Texts(summary, reason, lockReason, blockReason)
    )

  private def nameLevel(value: String): Either[String, NameLevel] = value match
    case "not-sensitive" => Right(NameLevel.NotSensitive)
    case "metadata"      => Right(NameLevel.Metadata)
    case "everywhere"    => Right(NameLevel.Everywhere)
    case _               => Left(s"${Level.flag}: one of not-sensitive, metadata, everywhere")

  /** `ID=ENDPOINT`: an id of letters, digits, `_`, `.` or `-`, and an http(s) URL with a host. */
  private def site(value: String): Either[String, Site] =
    val bad = s"${SiteOption.flag}: ID=ENDPOINT, such as local=http://localhost:8080/api.php"
    value.indexOf('=') match
      case at if at >= 0 && SiteId.matches(value.take(at)) =>
        val id = value.take(at)
        val endpoint = value.drop(at + 1)
        Uri
          .parse(endpoint)
          .toOption
          .filter(u => u.scheme.exists(Set("http", "https")) && u.host.exists(_.nonEmpty))
          .filter(_ => !endpoint.exists(_.isWhitespace))
          .map(Site(id, _))
          .toRight(bad)
      case _ => Left(bad)

  /** An instant (`2026-01-01T00:00:00Z`) or a date, read as its start in UTC. */
  private def instant(value: String): Either[String, Instant] =
    Try(Instant.parse(value))
      .orElse(Try(LocalDate.parse(value).atStartOfDay(ZoneOffset.UTC).toInstant))
      .toOption
      .toRight(s"${Since.flag}: an ISO time such as 2026-01-01T00:00:00Z, or a date")

  private def path(spec: Spec)(value: String): Either[String, Path] =
    try Right(Path.of(value))
    catch case _: InvalidPathException => Left(s"${spec.flag}: a file path")

  private def positive(spec: Spec)(value: String): Either[String, Int] =
    value.toIntOption.filter(_ >= 1).toRight(s"${spec.flag}: a whole number of at least 1")

  private def traverse[A, B](as: Vector[A])(f: A => Either[String, B]): Either[String, Vector[B]] =
    as.foldLeft(Right(Vector.empty[B]): Either[String, Vector[B]])((acc, a) =>
      acc.flatMap(done => f(a).map(done :+ _))
    )
