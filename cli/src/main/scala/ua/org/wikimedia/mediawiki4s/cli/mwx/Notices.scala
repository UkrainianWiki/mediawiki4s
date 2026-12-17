package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger

import ua.org.wikimedia.mediawiki4s.WikiConfig

/** The library's notices (a retry's wait, a session's repair), which it logs through
  * `System.Logger` under `WikiConfig.LoggerName`, as plain lines of the tool's stderr.
  */
private[mediawiki4s] object Notices:

  /** What starts each notice's line. */
  val Prefix: String = "notice: "

  /** `body` with the library's logger writing each record's message, and nothing else of it (no
    * parameters, no exception), as one line of `io.err`, and not to the JVM's console handler; the
    * logger is restored afterwards. The library's records carry only actions, classes and codes,
    * never a value of a request.
    *
    * The logger is the JVM's, so one run routes it at a time: a second call from another thread
    * waits until the first has ended, and a call nested inside `body` is not supported (each notice
    * would be printed twice).
    */
  def routed[A](io: Io)(body: => A): A = Lock.synchronized(route(io)(body))

  /** Held while a run routes the logger. */
  private val Lock = Object()

  private def route[A](io: Io)(body: => A): A =
    val logger = Logger.getLogger(WikiConfig.LoggerName)
    val handler = new Handler:
      def publish(record: LogRecord): Unit =
        if isLoggable(record) then Option(record.getMessage).foreach(m => io.err(Prefix + m))
      def flush(): Unit = ()
      def close(): Unit = ()
    val parents = logger.getUseParentHandlers
    val level = logger.getLevel
    logger.addHandler(handler)
    logger.setUseParentHandlers(false)
    logger.setLevel(Level.INFO)
    try body
    finally
      logger.removeHandler(handler)
      logger.setUseParentHandlers(parents)
      logger.setLevel(level)
