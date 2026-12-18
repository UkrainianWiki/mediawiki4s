package ua.org.wikimedia.mediawiki4s.oracle.scan

import java.util.concurrent.atomic.AtomicReference

import scala.annotation.tailrec
import scala.util.control.NonFatal

import sttp.client4.SttpClientException
import ua.org.wikimedia.mediawiki4s.modules.{
  BlockError,
  DeleteError,
  EditError,
  MoveError,
  ProtectError,
  RevisionDeleteError,
  UndeleteError
}
import ua.org.wikimedia.mediawiki4s.oracle.{OracleModules, StateId}
import ua.org.wikimedia.mediawiki4s.{
  ApiError,
  DecodeError,
  HttpError,
  LoginFailed,
  RetriesExhausted
}

/** The layer a seeding step failed at: the library's session, its pipeline, a typed write, or the
  * seeder's own waits and checks.
  */
enum Layer:
  case Session, Pipeline, Write, Seeding

object Layer:

  /** The API codes of a session that is not, or no longer, the one asked for. */
  val SessionCodes: Set[String] = Set(
    "assertuserfailed",
    "assertnameduserfailed",
    "assertbotfailed",
    "badtoken",
    "notloggedin"
  )

  /** The actions of the session's own requests. */
  val SessionActions: Set[String] = Set("login", "clientlogin", "logout")

  private val Action = "action"
  private val Query = "query"
  private val Meta = "meta"
  private val Tokens = "tokens"
  private val Token = "token"

  /** What separates the values of a multi-value parameter: `|`, or U+001F before the first. */
  private val ValueSeparators = Array('|', '\u001f')

  /** The layer of `error`, met by the request and answer of `exchange` when one is known.
    *
    *   - Session: [[LoginFailed]]; an [[ApiError]] of [[SessionCodes]]; any failure whose exchange
    *     is a request of the session ([[SessionActions]], or `meta=tokens`).
    *   - Pipeline: [[HttpError]], [[DecodeError]], [[RetriesExhausted]], a transport exception
    *     ([[SttpClientException]]).
    *   - Write: the error of a typed write, or an [[ApiError]] of a write request: its exchange's
    *     action is one of [[OracleModules.Writes]], or its parameters carry `token` (an
    *     [[Exchange]] has no `write` flag; the action names a write exactly).
    *   - Seeding: anything else (the seeder's own waits and checks).
    */
  def of(error: Throwable, exchange: Option[Exchange]): Layer = error match
    case _: LoginFailed                               => Session
    case api: ApiError if SessionCodes(api.code)      => Session
    case _ if exchange.exists(bySession)              => Session
    case _: HttpError | _: DecodeError                => Pipeline
    case _: RetriesExhausted | _: SttpClientException => Pipeline
    case _: EditError | _: MoveError | _: DeleteError => Write
    case _: UndeleteError | _: ProtectError           => Write
    case _: RevisionDeleteError | _: BlockError       => Write
    case _: ApiError if exchange.exists(writes)       => Write
    case _                                            => Seeding

  private def value(exchange: Exchange, name: String): Option[String] =
    exchange.params.collectFirst { case (`name`, value) => value }

  private def bySession(exchange: Exchange): Boolean =
    val action = value(exchange, Action)
    action.exists(SessionActions) || action.contains(Query) &&
    value(exchange, Meta).exists(_.split(ValueSeparators).contains(Tokens))

  private def writes(exchange: Exchange): Boolean =
    value(exchange, Action).exists(OracleModules.Writes) ||
      exchange.params.exists((name, _) => name == Token)

/** A seeding step that failed and was skipped: the states it would have made (none for a shared
  * step), the step's name, the [[Layer]] it failed at, the API code (the first [[ApiError]] of the
  * failure's causes, or a failed login's result), the failure as a line, and the request and answer
  * that met it, when the step sent one.
  */
final case class SeedGap(
    states: Vector[StateId],
    step: String,
    layer: Layer,
    code: Option[String],
    detail: String,
    exchange: Option[Exchange]
)

/** How the seeding takes a failed step: strictly, as the response oracle always has (the failure
  * ends the seeding), or tolerantly, for a version that cannot make every state (the step is
  * skipped and recorded as a [[SeedGap]], its exchange taken from `log`).
  */
final class SeedAttempts private (tolerant: Boolean, log: Option[ExchangeLog]):

  private val recorded = AtomicReference(Vector.empty[SeedGap])

  /** `work`'s result. Strict: `work` itself, its failure thrown as it came. Tolerant: None for a
    * non-fatal failure, recorded as one gap of `states` with the exchange the step sent last (none
    * when the step sent nothing).
    */
  def attempt[A](step: String, states: StateId*)(work: => A): Option[A] =
    if !tolerant then Some(work)
    else
      val before = log.flatMap(_.last)
      try Some(work)
      catch
        case NonFatal(error) =>
          // The thread's last exchange is the step's only when the step sent it.
          val exchange = log.flatMap(_.last).filterNot(last => before.exists(_ eq last))
          val gap = SeedGap(
            states.toVector,
            step,
            Layer.of(error, exchange),
            SeedAttempts.code(error),
            SeedAttempts.detail(error),
            exchange
          )
          recorded.updateAndGet(_ :+ gap)
          None

  /** The steps skipped so far, in order; always empty when strict. */
  def gaps: Vector[SeedGap] = recorded.get

object SeedAttempts:

  /** Every failure ends the seeding, as it came: the response oracle's mode. */
  def strict(): SeedAttempts = new SeedAttempts(false, None)

  /** A failed step is skipped and recorded with the last exchange `log` holds for the thread. */
  def tolerant(log: ExchangeLog): SeedAttempts = new SeedAttempts(true, Some(log))

  /** The code of the first [[ApiError]] among the error and its causes, or a failed login's result.
    */
  def code(error: Throwable): Option[String] =
    @tailrec def find(cause: Option[Throwable], seen: Set[Throwable]): Option[String] =
      cause match
        case None                         => None
        case Some(looped) if seen(looped) => None
        case Some(api: ApiError)          => Some(api.code)
        case Some(login: LoginFailed)     => Some(login.result)
        case Some(other)                  => find(Option(other.getCause), seen + other)
    find(Some(error), Set.empty)

  /** The failure as one line: its class and message. */
  def detail(error: Throwable): String =
    s"${error.getClass.getSimpleName}: ${Option(error.getMessage).getOrElse("")}"
