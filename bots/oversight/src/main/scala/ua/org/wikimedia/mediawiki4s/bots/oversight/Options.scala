package ua.org.wikimedia.mediawiki4s.bots.oversight

import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

import scala.annotation.tailrec
import scala.util.Try

import sttp.model.Uri
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.bots.Sites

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

  /** The arguments, for a usage message. */
  val Usage: String =
    """usage: oversight --account NAME (--global | --site ID=ENDPOINT ...) [options]
      |  --name-level not-sensitive|metadata|everywhere   how far the name is sensitive (metadata)
      |  --global                 the wikis of the global account, read on the central wiki,
      |                           and the global lock
      |  --site ID=ENDPOINT       a wiki by its API endpoint (repeatable)
      |  --lock                   the global lock on a run over the given sites alone (the lock
      |                           needs --global or --lock; a site's ID must be its database name)
      |  --central HOST           the central wiki (meta.wikimedia.org)
      |  --since ISO              start the search no later than this time or date
      |  --strings-file PATH      read the strings from a file (one a line; not deleted)
      |  --search-strings         let the strings reach the wikis' search
      |  --parallelism N          at most N wikis at once (default: every wiki)
      |  --writers N              workers per wiki where the operator has noratelimit (4)
      |  --exclude ID,...         wikis left to their own oversighters
      |  --plan-out PATH          save the plan (ids and actions only)
      |  --stop-first             lock or block before the search, once confirmed
      |  --summary TEXT           the edit summary
      |  --reason TEXT            the revision-deletion reason
      |  --lock-reason TEXT       the global lock's reason
      |  --block-reason TEXT      the local block's reason""".stripMargin

  private val Flags = Set("--global", "--lock", "--search-strings", "--stop-first")
  private val Valued = Set(
    "--account",
    "--name-level",
    "--site",
    "--central",
    "--since",
    "--strings-file",
    "--parallelism",
    "--writers",
    "--exclude",
    "--plan-out",
    "--summary",
    "--reason",
    "--lock-reason",
    "--block-reason"
  )
  private val OptionName = "--[a-z][a-z-]{0,40}".r
  private val Host = "[A-Za-z0-9.-]+(:[0-9]{1,5})?".r
  private val SiteId = "[A-Za-z0-9_.-]{1,64}".r

  /** The options, or a message naming the option at fault. A message never repeats a value given
    * (it may be a sensitive string typed in the wrong place), only an option's name.
    */
  def parse(args: Seq[String]): Either[String, Options] =
    pairs(args.toVector).flatMap(build)

  /** Each option with its value (`""` for a flag), in order. */
  private def pairs(args: Vector[String]): Either[String, Vector[(String, String)]] =
    @tailrec
    def go(
        rest: List[String],
        acc: Vector[(String, String)]
    ): Either[String, Vector[(String, String)]] =
      rest match
        case Nil                                 => Right(acc)
        case arg :: tail if Flags(arg)           => go(tail, acc :+ (arg -> ""))
        case arg :: value :: tail if Valued(arg) => go(tail, acc :+ (arg -> value))
        case arg :: Nil if Valued(arg)           => Left(s"$arg needs a value")
        case arg :: _ if OptionName.matches(arg) => Left(s"unknown option $arg")
        case _ => Left(s"unexpected argument at position ${args.size - rest.size + 1}")
    go(args.toList, Vector.empty)

  private def build(args: Vector[(String, String)]): Either[String, Options] =
    def all(name: String) = args.collect { case (`name`, v) => v }
    def last(name: String) = all(name).lastOption
    def has(name: String) = args.exists((option, _) => option == name)
    def text(name: String, default: String) = last(name) match
      case None                      => Right(default)
      case Some(t) if t.trim.isEmpty => Left(s"$name needs a text that is not blank")
      case Some(t)                   => Right(t)
    for
      account <- last("--account").toRight("--account NAME is required")
      _ <- Either.cond(
        Matcher.normalised(account).nonEmpty,
        (),
        "--account: a name with letters or digits"
      )
      level <- last("--name-level").fold(Right(NameLevel.Metadata))(nameLevel)
      sites <- traverse(all("--site"))(site)
      _ <- Either.cond(
        has("--global") || sites.nonEmpty,
        (),
        "give --global or at least one --site"
      )
      _ <- Either.cond(
        sites.map(_.id).distinct.size == sites.size,
        (),
        "--site: each wiki id once"
      )
      central <- last("--central").fold(Right(DefaultCentral))(h =>
        Either.cond(Host.matches(h), h, "--central: a host name, such as meta.wikimedia.org")
      )
      since <- traverse(last("--since").toVector)(instant).map(_.headOption)
      stringsFile <- traverse(last("--strings-file").toVector)(path("--strings-file"))
      planOut <- traverse(last("--plan-out").toVector)(path("--plan-out"))
      parallelism <- traverse(last("--parallelism").toVector)(positive("--parallelism"))
      writers <- last("--writers").fold(Right(Sites.DefaultWriters))(positive("--writers"))
      excluded <- traverse(all("--exclude").flatMap(_.split(',')).map(_.trim).filter(_.nonEmpty))(
        id => Either.cond(SiteId.matches(id), id, "--exclude: wiki ids separated by commas")
      )
      summary <- text("--summary", Texts.Default.summary)
      reason <- text("--reason", Texts.Default.revdelReason)
      lockReason <- text("--lock-reason", Texts.Default.lockReason)
      blockReason <- text("--block-reason", Texts.Default.blockReason)
    yield Options(
      account.trim,
      level,
      sites,
      has("--global"),
      has("--lock"),
      Site.wikimedia(central, "https://" + central),
      since,
      stringsFile.headOption,
      has("--search-strings"),
      parallelism.headOption,
      writers,
      excluded.toSet,
      planOut.headOption,
      has("--stop-first"),
      Texts(summary, reason, lockReason, blockReason)
    )

  private def nameLevel(value: String): Either[String, NameLevel] = value match
    case "not-sensitive" => Right(NameLevel.NotSensitive)
    case "metadata"      => Right(NameLevel.Metadata)
    case "everywhere"    => Right(NameLevel.Everywhere)
    case _               => Left("--name-level: one of not-sensitive, metadata, everywhere")

  /** `ID=ENDPOINT`: an id of letters, digits, `_`, `.` or `-`, and an http(s) URL with a host. */
  private def site(value: String): Either[String, Site] =
    val bad = "--site: ID=ENDPOINT, such as local=http://localhost:8080/api.php"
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
      .toRight("--since: an ISO time such as 2026-01-01T00:00:00Z, or a date")

  private def path(name: String)(value: String): Either[String, Path] =
    try Right(Path.of(value))
    catch case _: InvalidPathException => Left(s"$name: a file path")

  private def positive(name: String)(value: String): Either[String, Int] =
    value.toIntOption.filter(_ >= 1).toRight(s"$name: a whole number of at least 1")

  private def traverse[A, B](as: Vector[A])(f: A => Either[String, B]): Either[String, Vector[B]] =
    as.foldLeft(Right(Vector.empty[B]): Either[String, Vector[B]])((acc, a) =>
      acc.flatMap(done => f(a).map(done :+ _))
    )
