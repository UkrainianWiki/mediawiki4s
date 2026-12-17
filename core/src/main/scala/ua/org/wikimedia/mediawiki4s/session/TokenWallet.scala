package ua.org.wikimedia.mediawiki4s.session

import scala.util.control.NoStackTrace
import scala.util.control.NonFatal

import sttp.monad.MonadError
import ua.org.wikimedia.mediawiki4s.api.ApiRuntime
import ua.org.wikimedia.mediawiki4s.api.Cell
import ua.org.wikimedia.mediawiki4s.api.Limiter
import ua.org.wikimedia.mediawiki4s.api.Pipeline

/** The tokens of one session (`csrf`, `rollback`, ...), fetched on first use and kept until they
  * are invalidated or cleared.
  *
  * Every `get` names the [[TokenWallet.Scope]] of its caller: the session generation and whether a
  * user was stored, which is what the caller's fetch asserts. A token is kept with the generation
  * it was fetched in and is given only to callers of that generation; a failed fetch caches
  * nothing, and its failure is kept with the scope it was fetched in and is given only to callers
  * of that scope. So the outcome of a fetch of an earlier session never reaches a caller of a later
  * one: a stale token is not sent with a request of a new session, and a stale failure is not taken
  * for the new session's. A caller that finds only such an outcome fetches for itself.
  *
  * Callers of one session that need the same token at once share one fetch: a token cached for the
  * caller's generation is returned without the permit; otherwise the caller takes the wallet's one
  * permit, looks again, and fetches only if there is still no token for its generation. A failure
  * is kept until a fetch of that type succeeds or the wallet is cleared; a caller whose turn comes
  * while it is kept receives it when the fetch ended after the caller found the token absent and
  * was fetched in the caller's scope (also on `Identity`); a later `get` fetches again. A [[clear]]
  * in between (a login or a logout) takes the kept failure away: a caller that was waiting for the
  * failed fetch then runs its own fetch, which may decline.
  *
  * The fetch is given with each `get`, so that it can carry the caller's view of the session (its
  * `assert`); callers that share a fetch receive the token of the one that ran it. A fetch may
  * decline to run by failing with [[TokenWallet.Declined]] (the caller's view of the session is out
  * of date): that failure goes to its caller only, is not recorded, and the callers waiting behind
  * it fetch in turn. So does the failure of a fetch whose caller is being cancelled (an interrupt
  * caused it, or the thread's interrupt flag is set on a runtime that cancels by interrupt:
  * `Pipeline.cancelled`), which only that caller should see.
  *
  * `invalidate` and `clear` only change the cell and never take the permit, so a fetch may call
  * them (a re-login during a token fetch clears the wallet) without a deadlock.
  */
private[mediawiki4s] final class TokenWallet[F[_]](runtime: ApiRuntime[F], monad: MonadError[F]):
  import TokenWallet.{Scope, State}

  private val cell: Cell[F, State] = runtime.unsafeCell(State.empty)
  private val permit: Limiter[F] = runtime.unsafeLimiter(1)

  /** The token cached for the generation of `scope`, else one fetch shared by the callers that find
    * it absent. A fetch that was already running when [[clear]] was called still caches its result
    * (or keeps its failure) with the scope it was fetched in, so it reaches only callers of that
    * scope's generation (or of that scope).
    */
  def get(tokenType: String, scope: Scope)(fetch: => F[String]): F[String] =
    monad.flatMap(cell.get) { seen =>
      seen.token(tokenType, scope) match
        case Some(token) => monad.unit(token)
        case None        =>
          permit.withPermit(fetchOnce(tokenType, scope, seen.ended(tokenType), fetch))
    }

  /** Forgets the token only while it still equals `stale`, so callers that all failed with the same
    * old token cause one new fetch, not one each.
    */
  def invalidate(tokenType: String, stale: String): F[Unit] =
    cell.modify { state =>
      if state.tokens.get(tokenType).exists((token, _) => token == stale) then
        (state.copy(tokens = state.tokens - tokenType), ())
      else (state, ())
    }

  /** Forgets every token, and the failure of a fetch, so the next `get` of any type fetches. A
    * fetch already running is not cancelled: its token is cached, or its failure kept, when it
    * ends, with the scope it was fetched in, also when it was issued before this call.
    */
  def clear: F[Unit] =
    cell.modify(state => (state.copy(tokens = Map.empty, failures = Map.empty), ()))

  /** Runs inside the permit. `seenRound` is the number of fetches of this type that had ended when
    * the caller found the token absent: a failure recorded after that, in the caller's scope, ended
    * a fetch the caller waited behind, and the caller receives it.
    */
  private def fetchOnce(
      tokenType: String,
      scope: Scope,
      seenRound: Long,
      fetch: => F[String]
  ): F[String] =
    monad.flatMap(cell.get) { state =>
      state.token(tokenType, scope) match
        case Some(token) => monad.unit(token)
        case None        =>
          state.failures.get(tokenType) match
            case Some((round, failure, of)) if round > seenRound && of == scope =>
              monad.error(failure)
            case _ =>
              // By name, so that a fetch failing at once (as on `Identity`) is handled too.
              def fetched = monad.flatMap(monad.suspend(fetch)) { token =>
                cell.modify(s => (s.succeeded(tokenType, token, scope), token))
              }
              monad.handleError(fetched) {
                case declined: TokenWallet.Declined => monad.error(declined)
                // Its caller is being cancelled; the callers waiting behind it are not.
                case failure if Pipeline.cancelled(runtime, failure) => monad.error(failure)
                case NonFatal(failure)                               =>
                  monad.flatMap(cell.modify(s => (s.failed(tokenType, failure, scope), ()))) { _ =>
                    monad.error(failure)
                  }
              }
    }

private[mediawiki4s] object TokenWallet:

  /** Where a fetch is issued: the session `generation` and whether a user was stored (`user`).
    * Together they decide what the fetch asserts (`assert`, and `assertuser` once a user is
    * stored), so a failure of an assertion is a verdict on that scope only; a token belongs to the
    * session of its generation.
    */
  final case class Scope(generation: Long, user: Boolean)

  /** The failure of a fetch that declined to run; never recorded or shared. */
  final class Declined extends Exception("the token fetch declined to run") with NoStackTrace

  /** `tokens` holds each cached token with the generation it was fetched in; `rounds` counts the
    * ended fetches per type; `failures` holds the last failed fetch of a type with its round and
    * its scope, until a fetch of that type succeeds or the wallet is cleared.
    */
  private final case class State(
      tokens: Map[String, (String, Long)],
      rounds: Map[String, Long],
      failures: Map[String, (Long, Throwable, Scope)]
  ):
    def ended(tokenType: String): Long = rounds.getOrElse(tokenType, 0L)

    /** The token of the type fetched in the generation of `scope`, if one is cached. */
    def token(tokenType: String, scope: Scope): Option[String] =
      tokens.get(tokenType).collect { case (token, scope.generation) => token }

    def succeeded(tokenType: String, token: String, scope: Scope): State =
      State(
        tokens.updated(tokenType, token -> scope.generation),
        rounds.updated(tokenType, ended(tokenType) + 1),
        failures - tokenType
      )

    def failed(tokenType: String, failure: Throwable, scope: Scope): State =
      val round = ended(tokenType) + 1
      copy(
        rounds = rounds.updated(tokenType, round),
        failures = failures.updated(tokenType, (round, failure, scope))
      )

    /** Names the cached types only; a token never reaches a log line. */
    override def toString: String =
      tokens.keys.toSeq.sorted.mkString("TokenWallet.State(", ", ", ")")

  private object State:
    val empty: State = State(Map.empty, Map.empty, Map.empty)
