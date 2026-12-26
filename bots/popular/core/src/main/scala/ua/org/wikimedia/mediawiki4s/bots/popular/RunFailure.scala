package ua.org.wikimedia.mediawiki4s.bots.popular

import java.io.{IOException, UncheckedIOException}
import java.nio.file.FileSystemException

import ua.org.wikimedia.mediawiki4s.bots.{MessagesNotRead, SafeError}
import ua.org.wikimedia.mediawiki4s.cli.UsageError
import ua.org.wikimedia.mediawiki4s.dumps.DumpError
import ua.org.wikimedia.mediawiki4s.pageviews.PageviewsError

/** Why a run stopped, as every front end tells it: never a stack trace, and of an error that can
  * repeat what was sent or received only its class and code ([[SafeError]]).
  */
enum RunFailure:
  /** How the bot was called. */
  case Usage(text: String)

  /** A dump, the page views, a file or the bot's own texts. */
  case Failed(text: String)

  /** Anything else: the network, the wiki, a bug. */
  case Stopped(text: String)

  /** The line that tells it. */
  def text: String

object RunFailure:

  /** The failure `error` stands for: a usage error with its suggestions, the dumps' and the page
    * views' errors by their own message (a status and an address), as the bot's texts', a file's by
    * its class and, where the system names it, the file.
    */
  def of(error: Throwable): RunFailure = error match
    case usage: UsageError                                     => Usage(usage.render)
    case e @ (_: PageviewsError | _: DumpError)                => Failed(e.getMessage)
    case e: MessagesNotRead                                    => Failed(e.getMessage)
    case e: FileSystemException if Option(e.getFile).isDefined =>
      Failed(s"a file could not be read or written: ${e.getFile} (${SafeError.describe(e)})")
    // What a stream of a folder's files wraps.
    case e: UncheckedIOException => of(e.getCause)
    case e: IOException => Failed(s"a file could not be read or written: ${SafeError.describe(e)}")
    case other          => Stopped(s"stopped: ${SafeError.describe(other)}")
