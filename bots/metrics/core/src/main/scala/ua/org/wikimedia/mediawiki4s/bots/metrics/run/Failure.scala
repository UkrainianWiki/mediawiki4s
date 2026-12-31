package ua.org.wikimedia.mediawiki4s.bots.metrics.run

import sttp.client4.SttpClientException
import ua.org.wikimedia.mediawiki4s.WikiError
import ua.org.wikimedia.mediawiki4s.bots.SafeError
import ua.org.wikimedia.mediawiki4s.bots.metrics.count.NotAnswering
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.WikiRefused

/** What was at fault when something could not be counted; `id` is its name in the data. */
enum FailureKind(val id: String):

  /** A wiki could not be read or did not answer. */
  case Wiki extends FailureKind("wiki")

  /** Something else, or it is not known to be a wiki. */
  case Other extends FailureKind("other")

  /** Nothing: a person left it out of the count. */
  case Skipped extends FailureKind("skipped")

  /** Nothing: its turn has not come. Only the report of a run that goes on has it ([[CountSoFar]]).
    */
  case Waiting extends FailureKind("waiting")

/** Why an activity could not be counted or its editors followed. `why` is the name of the error as
  * [[SafeError]] gives it, after the wiki it was on when that is known, as `HttpError(503)`.
  */
final case class Failure(why: String, kind: FailureKind)

object Failure:

  /** That of an activity which a person skipped. */
  val Skipped: Failure = Failure("skipped", FailureKind.Skipped)

  /** That of an activity which the run has still to count. */
  val Waiting: Failure = Failure("not counted yet", FailureKind.Waiting)

  private[metrics] def of(error: Throwable): Failure = error match
    case on: NotAnswering =>
      Failure(s"on ${on.wiki}: ${SafeError.describe(on.error)}", FailureKind.Wiki)
    case other =>
      val kind = if isOfWiki(other) then FailureKind.Wiki else FailureKind.Other
      Failure(SafeError.describe(other), kind)

  /** Whether `error` is of asking a wiki: never a fault of the bot, of its cache or of the hashtag
    * tool.
    */
  private[metrics] def isOfWiki(error: Throwable): Boolean = error match
    case _: (WikiError | SttpClientException | WikiRefused) => true
    case _                                                  => false
