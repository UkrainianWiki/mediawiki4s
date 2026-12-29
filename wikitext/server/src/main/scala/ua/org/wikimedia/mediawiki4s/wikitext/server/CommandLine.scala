package ua.org.wikimedia.mediawiki4s.wikitext.server

import java.net.URI
import java.util.Locale

import scala.concurrent.duration.*
import scala.util.Try

import cats.syntax.all.*
import com.monovore.decline.{Command as Line, Opts}

/** What a command line asks for.
  *
  * @param wiki
  *   the host of the wiki whose pages and templates are used
  * @param asksWiki
  *   whether the wiki is asked for a page that cannot be made whole here
  */
final case class Command(wiki: String, server: ServerOptions, asksWiki: Boolean)

object CommandLine:

  /** Why there is no command: the help was asked for, or the line is wrong. */
  final case class Stop(text: String, helpWanted: Boolean)

  private val HelpFlags = Set("--help", "-h")
  private val DefaultPort = 8100
  private val LastPort = 65535

  /** How many requests may wait for each that is answered. */
  private val WaitingForEach = 16

  /** How long a page may take. */
  private val Within = 1.minute

  /** How long a client may be silent. */
  private val Idle = 30.seconds

  /** How many bytes of requests are held at the same time. */
  private val Room = 128 << 20

  private val Loopback = "127.0.0.1"

  def parse(args: Vector[String]): Either[Stop, Command] =
    Line(
      "wikitext-server",
      "An API like MediaWiki's (action=parse and action=expandtemplates), whose pages are made " +
        "here with the templates of a wiki."
    )(command)
      .parse(args, Map.empty)
      .left
      .map(help => Stop(help.toString, help.errors.isEmpty || args.exists(HelpFlags)))

  private val HostName = "[A-Za-z0-9.-]+(:\\d+)?".r

  private val wiki: Opts[String] =
    Opts
      .option[String]("wiki", "the host of the wiki, such as uk.wikipedia.org", metavar = "host")
      .validate("--wiki is a host without https://")(HostName.matches)

  private val port: Opts[Int] =
    Opts
      .option[Int]("port", s"the port to listen on ($DefaultPort; 0 for any)")
      .withDefault(DefaultPort)
      .validate(s"--port is from 0 to $LastPort")(port => port >= 0 && port <= LastPort)

  private val listen: Opts[String] =
    Opts
      .option[String](
        "listen",
        s"the address to listen on ($Loopback: this computer alone)",
        metavar = "address"
      )
      .withDefault(Loopback)

  private val hosts: Opts[List[String]] =
    Opts
      .options[String]("host", "a name by which the server is called too", metavar = "name")
      .orEmpty

  private val origins: Opts[Origins] =
    Opts
      .options[String](
        "allow-origin",
        "a site whose pages may ask, such as https://uk.wikipedia.org; * for all",
        metavar = "site"
      )
      .orEmpty
      .validate("--allow-origin is a scheme and a host, without a path, or *")(_.forall(isOrigin))
      .map(sites =>
        if sites.contains("*") then Origins.All else Origins.Only(sites.map(asSent).toSet)
      )

  private def isOrigin(text: String): Boolean =
    text == "*" || Try(URI(text)).toOption.exists: site =>
      Option(site.getHost).isDefined && text == s"${site.getScheme}://${site.getRawAuthority}"

  /** `site` as a browser writes it: in small letters, without the port that its scheme has. */
  private def asSent(site: String): String =
    val small = site.toLowerCase(Locale.ROOT)
    if small.startsWith("https:") then small.stripSuffix(":443") else small.stripSuffix(":80")

  private val atOnce: Opts[Int] =
    Opts
      .option[Int]("at-once", "how many pages are made at the same time (one for each processor)")
      .withDefault(Runtime.getRuntime.availableProcessors)
      .validate("--at-once is at least 1")(_ > 0)

  private val asksWiki: Opts[Boolean] =
    Opts
      .flag("ask-wiki", "ask the wiki for the pages that cannot be made whole here")
      .orFalse

  private val server: Opts[ServerOptions] =
    (listen, port, hosts, origins, atOnce).mapN: (address, port, names, origins, atOnce) =>
      ServerOptions(
        address,
        port,
        Set(Loopback, "localhost", address) ++ names.map(_.toLowerCase),
        origins,
        atOnce,
        atOnce * WaitingForEach,
        Within,
        Idle,
        Room
      )

  private val command: Opts[Command] = (wiki, server, asksWiki).mapN(Command(_, _, _))
