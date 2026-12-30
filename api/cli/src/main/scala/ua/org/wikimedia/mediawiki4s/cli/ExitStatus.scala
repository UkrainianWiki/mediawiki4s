package ua.org.wikimedia.mediawiki4s.cli

/** How a command ends: the process exit status, decided at the front end only. */
enum ExitStatus(val code: Int):
  /** The command did what it was asked. */
  case Ok extends ExitStatus(0)

  /** An API error, a refused check, or output that could not be written. */
  case Failed extends ExitStatus(1)

  /** The command line is wrong. */
  case Usage extends ExitStatus(2)

  /** A transport failure, or retries exhausted. */
  case Transport extends ExitStatus(3)

  /** SIGINT. */
  case Interrupted extends ExitStatus(130)

  /** SIGTERM. */
  case Terminated extends ExitStatus(143)
