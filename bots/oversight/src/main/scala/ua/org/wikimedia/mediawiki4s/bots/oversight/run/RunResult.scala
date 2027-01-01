package ua.org.wikimedia.mediawiki4s.bots.oversight.run

import ua.org.wikimedia.mediawiki4s.cli.ExitStatus

/** How a [[Run]] ended. A value for any front end to show: the console prints it and turns it into
  * an [[ExitCode]], a web application would show it on a page.
  */
enum RunResult:

  /** Every wiki was searched and verified clean, and the plan was saved when asked. */
  case Clean

  /** Something is left (`left`: what, and in which state), or the plan could not be saved. */
  case Unfinished(left: Vector[Leftover], planSaved: Boolean)

  /** Neither the options nor the global account gave a wiki to work on. */
  case NoWiki

  /** The run was refused before it read or wrote anything that matters. */
  case Refused(problem: UsageProblem)

  /** An error stopped the run; `description` is its `SafeError` description. */
  case Stopped(description: String)

/** Something a run leaves to the operator: `what` is a wiki's id or `global lock`, `state` a wiki's
  * state ([[Report.state]]), `declined`, `not searched`, or after a stop in the stop-first stage
  * `not searched; block log entry not hidden` (the bot blocked the account but did not hide its
  * block's own log entry).
  */
final case class Leftover(what: String, state: String)

/** Why a run was refused. Each message is the bot's own fixed text, never a value it was given, so
  * it may be shown as it is.
  */
enum UsageProblem:

  /** The override of `field` (`summary`, `revdelReason`, `lockReason` or `blockReason`) matches a
    * sensitive string.
    */
  case TextMatches(field: String)

  /** The strings file could not be read; `description` is the failure's `SafeError` description.
    */
  case StringsFileUnreadable(description: String)

  /** No string was given, or every one was blank. */
  case NoStrings

  /** A [[ua.org.wikimedia.mediawiki4s.cli.UsageError]]'s fixed message. */
  case Usage(text: String)

  def message: String = this match
    case TextMatches(field) => s"the $field matches a sensitive string: give another text"
    case StringsFileUnreadable(description) => s"cannot read the strings file: $description"
    case NoStrings                          => "no sensitive strings given"
    case Usage(text)                        => text

/** The exit status of the console bot, decided only at its edge ([[Main]]). */
enum ExitCode(val code: Int):

  /** Every wiki was searched and verified clean. */
  case Success extends ExitCode(0)

  /** Something is left: a wiki to rerun, to check, handed off, not applied, not verified or not
    * searched, a declined lock, an unsaved plan, or a run stopped by an error.
    */
  case SomethingLeft extends ExitCode(1)

  /** The bot was started wrongly: an option, the environment, the console or the strings; the
    * command-line layer's usage status.
    */
  case Usage extends ExitCode(ExitStatus.Usage.code)

object ExitCode:

  def of(result: RunResult): ExitCode = result match
    case RunResult.Clean                               => Success
    case RunResult.Unfinished(_, _) | RunResult.NoWiki => SomethingLeft
    case RunResult.Stopped(_)                          => SomethingLeft
    case RunResult.Refused(_)                          => Usage
