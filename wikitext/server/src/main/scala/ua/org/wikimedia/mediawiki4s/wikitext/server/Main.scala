package ua.org.wikimedia.mediawiki4s.wikitext.server

import java.net.BindException
import java.time.Instant

import scala.concurrent.duration.*

import sttp.client4.DefaultSyncBackend
import ua.org.wikimedia.mediawiki4s.api.RetryPolicy
import ua.org.wikimedia.mediawiki4s.cli.ExitStatus
import ua.org.wikimedia.mediawiki4s.wikitext.api.{ApiAnswer, LiveWiki, WikitextApi}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Limits
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules
import ua.org.wikimedia.mediawiki4s.{ApiError, HttpError, UserAgent, Wiki, WikiConfig}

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

  /** Somebody waits for each answer, so the wiki is not tried for long. */
  private val Retry =
    RetryPolicy(maxAttempts = 3, initialDelay = 1.second, maxDelay = 5.seconds, lagFloor = 1.second)

  /** Starts a server for the wiki of `command`, which is asked for nothing before the first
    * request.
    */
  def start(command: Command, failed: Throwable => Unit): ApiServer =
    val backend = DefaultSyncBackend()
    def wikiAt(host: String) = Wiki(WikiConfig.forHost(host).copy(retry = Retry), backend)
    val wiki = LiveWiki(wikiAt(command.wiki), wikiAt(Commons))
    val asked = AskedWiki(WikiConfig.forHost(command.wiki).endpoint, backend, UserAgent.fromEnv)
    val pages = new Answers:
      private lazy val api = WikitextApi(wiki, LuaModules(), Limits.Default, () => Instant.now())
      export api.refusal
      def answer(params: Vector[(String, String)], until: Deadline): ApiAnswer = api.answer(params)
    val answers = PassOn(asked, if command.asksWiki then AskWiki(asked, pages) else pages)
    ApiServer.start(answers, command.server, failed)

  /** Tells a failure by its class and the code of the wiki, never by what was asked. */
  private def told(error: Throwable): Unit =
    val said = error match
      case ApiError(code, _, _, _, _) => s": $code"
      case HttpError(status, _, _)    => s": $status"
      case _                          => ""
    Console.err.println(
      s"failed: ${error.getClass.getSimpleName}$said"
    ) // scalafix:ok DisableSyntax.println
