package ua.org.wikimedia.mediawiki4s.wikitext.server

import java.net.BindException
import java.time.Instant

import sttp.client4.DefaultSyncBackend
import ua.org.wikimedia.mediawiki4s.cli.ExitStatus
import ua.org.wikimedia.mediawiki4s.wikitext.api.{LiveWiki, WikitextApi}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Limits
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules
import ua.org.wikimedia.mediawiki4s.{UserAgent, Wiki, WikiConfig, WikiError}

/** The command `wikitext-server`. */
object Main:

  private val Commons = "commons.wikimedia.org"

  def main(args: Array[String]): Unit =
    CommandLine.parse(args.toVector) match
      case Left(stop) if stop.helpWanted =>
        Console.out.println(stop.text) // scalafix:ok DisableSyntax.println
      case Left(stop) =>
        Console.err.println(stop.text) // scalafix:ok DisableSyntax.println
        sys.exit(ExitStatus.Usage.code)
      case Right(command) =>
        try
          val server = start(command, told)
          Console.out.println(
            s"wikitext-server: ${server.address}"
          ) // scalafix:ok DisableSyntax.println
        catch
          case _: BindException =>
            Console.err.println(
              s"the port ${command.server.port} cannot be listened on"
            ) // scalafix:ok DisableSyntax.println
            sys.exit(ExitStatus.Failed.code)

  /** Starts a server for the wiki of `command`, which is asked for nothing before the first
    * request.
    */
  def start(command: Command, failed: Throwable => Unit): ApiServer =
    val wiki = LiveWiki(Wiki(command.wiki), Wiki(Commons))
    val asked =
      AskedWiki(WikiConfig.forHost(command.wiki).endpoint, DefaultSyncBackend(), UserAgent.fromEnv)
    val pages = new Answers:
      private lazy val api = WikitextApi(wiki, LuaModules(), Limits.Default, () => Instant.now())
      export api.{answer, refusal}
    val answers = PassOn(asked, if command.asksWiki then AskWiki(asked, pages) else pages)
    ApiServer.start(answers, command.server, failed)

  /** Tells a failure by its class, and the wiki's own errors by what they say: never by what was
    * asked.
    */
  private def told(error: Throwable): Unit =
    val said = error match
      case wiki: WikiError => s": ${wiki.getMessage}"
      case _               => ""
    Console.err.println(
      s"failed: ${error.getClass.getSimpleName}$said"
    ) // scalafix:ok DisableSyntax.println
