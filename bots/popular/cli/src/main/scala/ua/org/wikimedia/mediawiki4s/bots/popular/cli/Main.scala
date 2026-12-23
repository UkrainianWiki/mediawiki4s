package ua.org.wikimedia.mediawiki4s.bots.popular.cli

import java.io.{IOException, PrintStream}
import java.time.{LocalDate, ZoneOffset}

import scala.util.control.NonFatal

import sttp.client4.DefaultSyncBackend
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.bots.SafeError
import ua.org.wikimedia.mediawiki4s.bots.popular.review.ReviewFiles
import ua.org.wikimedia.mediawiki4s.bots.popular.{Engine, LiveSources, Options, Outcome}
import ua.org.wikimedia.mediawiki4s.cli.{ExitStatus, UsageError}
import ua.org.wikimedia.mediawiki4s.dumps.DumpError
import ua.org.wikimedia.mediawiki4s.pageviews.{PageviewsError, SliceStore}
import ua.org.wikimedia.mediawiki4s.session.Credentials

/** The entry point: the list goes to the standard output or `--out`, the notes and the progress to
  * the standard error. It reads only, without a login.
  */
object Main:
  def main(args: Array[String]): Unit =
    val today = LocalDate.now(ZoneOffset.UTC)
    val status = CommandLine.parse(args.toVector, today, SliceStore.defaultFolder(sys.env)) match
      case Left(stop) =>
        tell(stop.text)
        if stop.helpWanted then ExitStatus.Ok else ExitStatus.Usage
      case Right(options) => guarded(run(options))
    sys.exit(status.code)

  private def tell(line: String): Unit = System.err.print(line + "\n")

  /** A `PrintStream` keeps a failed write to itself. */
  private[popular] def write(out: PrintStream, text: String): Unit =
    out.print(text)
    if out.checkError() then throw IOException("the list was not written whole")

  private def guarded(body: => ExitStatus): ExitStatus =
    try body
    catch
      case e: UsageError =>
        tell(e.render)
        ExitStatus.Usage
      case e @ (_: PageviewsError | _: DumpError) =>
        tell(e.getMessage)
        ExitStatus.Failed
      case e: IOException =>
        tell(s"a file could not be read or written: ${SafeError.describe(e)}")
        ExitStatus.Failed
      case NonFatal(e) =>
        tell(s"stopped: ${SafeError.describe(e)}")
        ExitStatus.Transport

  private def run(options: Options): ExitStatus =
    // The review is read before anything is counted, so a wrong table costs no download.
    val decisions = options.review.fold(Right(Vector.empty))(ReviewFiles.read)
    val backend = DefaultSyncBackend()
    try
      val sources = LiveSources(backend, UserAgent.fromEnv, Credentials.fromEnv)
      Engine(sources, event => tell(event.text)).run(options, decisions, write(System.out, _)) match
        case Outcome.Done            => ExitStatus.Ok
        case Outcome.Unreadable(why) =>
          tell(why)
          ExitStatus.Usage
        case Outcome.Conflicts(_)                  => ExitStatus.Usage
        case Outcome.Short(_) | Outcome.Incomplete => ExitStatus.Failed
    finally backend.close()
