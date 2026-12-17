package ua.org.wikimedia.mediawiki4s.session

import scala.concurrent.duration.*
import scala.util.control.NonFatal

import sttp.monad.MonadError
import ua.org.wikimedia.mediawiki4s.ApiError
import ua.org.wikimedia.mediawiki4s.DecodeError
import ua.org.wikimedia.mediawiki4s.LoginFailed
import ua.org.wikimedia.mediawiki4s.RetriesExhausted
import ua.org.wikimedia.mediawiki4s.WikiConfig
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Multi
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single

/** The session of one wiki and the only caller of `Pipeline.run`.
  *
  * Every request of the wiki goes through [[execute]], which adds `assert` while credentials are
  * set: from the first `login` until `logout`, also after a login that failed; and `assertuser`
  * with the user's name while a user is stored, so that a request reaching the wiki in another
  * account's session is refused (`assertnameduserfailed`). The requests the session makes for
  * itself (the login token, `action=login` or `clientlogin`, the identity check, `action=logout`)
  * go straight to the pipeline, so they carry no `assert` and cannot recurse. `execute` also
  * resolves a request's token and repairs `badtoken` and a failed assertion, each once.
  *
  * The state is one cell. A one-permit limiter serialises logins, the reset of `logout` and the
  * decision of an assertion repair; it is not re-entrant. Locks are taken in one order: the
  * pipeline's write slot (`withWriteSlot`, which a read-then-write of `wiki.pages` holds across its
  * read, its token fetch, its write and the repairs of that write), then the wallet's permit (a
  * token fetch), then the login limiter, then the pipeline's main permits; no code holds a main
  * permit while it asks for a token or logs in, no login runs inside the wallet's permit, and
  * nothing the session sends for itself (a token fetch, a login, a logout) is a write, so none of
  * them waits for the write slot. Construction only allocates.
  *
  * Secrets: the password and the login token travel only in the body of a POST (`loginRequest`,
  * `ClientLogin.firstRequest`), so do a responder's answers (`ClientLogin.continueRequest`), the
  * csrf token of `logout` likewise, and the access token only in the bearer header. None of them
  * reaches an error, a log line or the `toString` of the state.
  */
private[mediawiki4s] final class SessionCore[F[_]](
    config: WikiConfig,
    pipeline: Pipeline[F],
    runtime: ApiRuntime[F],
    monad: MonadError[F]
) extends Session[F]:
  import SessionCore.*

  private val state: Cell[F, State] = runtime.unsafeCell(State())
  private val loginLimiter: Limiter[F] = runtime.unsafeLimiter(1)
  private val wallet: TokenWallet[F] = new TokenWallet(runtime, monad)

  /** Sends the request, with `assert={config.assertAs}` added while credentials are set, and
    * `assertuser={user name}` while a user is stored too (neither for a session action or a request
    * that carries an `assert` or `assertuser` of its own), and, for a request whose `token` names a
    * type and that carries no `token` parameter, the token of that type from the wallet, fetched
    * outside any pipeline permit. `assert`, the token fetch and the send of one attempt all derive
    * from one snapshot of the state.
    *
    * At most two refusals are repaired, each at most once per request, because the wiki wrote
    * nothing: `badtoken` of a token from the wallet, and a failed assertion of the session's own
    * `assert` (see [[repaired]] and [[repairSession]]), also when it is the token fetch that fails
    * it. A request is bound to the account of the state when `execute` starts: every later attempt,
    * a repaired one or a first attempt started again, goes out only while the session still has
    * that account (or is still anonymous, for a request started anonymously); otherwise nothing
    * more is sent, and a repaired request surfaces its failure, a restarted one `RetriesExhausted`
    * (the session changed while it was being prepared). A request with its own `assert` or
    * `assertuser` is not repaired by a login, and also loses the login repair when its token fetch
    * fails the session's own `assert`. When the generation moves between an attempt's snapshot and
    * its send, nothing is sent (see [[attempt]]). Every other failure is passed through unchanged,
    * so a write whose answer was lost is never sent again here.
    *
    * A write on a `dryRun` configuration goes straight to the pipeline's interpreter: no token is
    * fetched, no `assert` is added and nothing is sent.
    *
    * Every send of the request, a repaired one included, is spaced as `pacing` says ([[Pacing]]): a
    * paced write sent again waits out the write interval again, and one sent in a write slot waits
    * what remains of it since the attempt before.
    */
  def execute(request: ApiRequest, pacing: Pacing = Pacing.Paced): F[ApiResponse] =
    if config.dryRun && request.write then pipeline.run(request, pacing)
    else
      repaired(request.action, request.token, assertsForSession(request))(
        attempt(request, pacing, _)
      )

  /** Runs `body` in the pipeline's write slot (`Pipeline.withWriteSlot`). */
  def withWriteSlot[A](body: Pacing => F[A]): F[A] = pipeline.withWriteSlot(body)

  /** The session's generation (see [[SessionCore.State]]). */
  def generation: F[Long] = monad.map(state.get)(_.generation)

  /** The credentials the state keeps (an `Account`'s password is blank); sends nothing. */
  def storedCredentials: F[Option[Credentials]] = monad.map(state.get)(_.credentials)

  /** 500 when the logged-in user has `apihighlimits`, else 50; sends nothing. */
  def multiValueLimit: F[Int] =
    monad.map(state.get)(_.user.fold(UserInfo.MultiValueLimit)(_.multiValueLimit))

  def login(credentials: Credentials): F[UserInfo] =
    loginLimiter.withPermit(loginBody(credentials, aborting))

  def clientLogin(account: Credentials.Account)(
      respond: ClientLogin.Challenge => F[ClientLogin.Answer]
  ): F[UserInfo] =
    loginLimiter.withPermit(loginBody(account, respond))

  /** The responder of `login` with an account: it gives up at the first challenge. */
  private val aborting: ClientLogin.Challenge => F[ClientLogin.Answer] =
    _ => monad.unit(ClientLogin.Answer.Abort)

  def userInfo: F[UserInfo] =
    monad.flatMap(state.get) { s =>
      s.user match
        case Some(user) => monad.unit(user)
        case None       => monad.flatMap(execute(UserInfo.request))(r => read(UserInfo.decode(r)))
    }

  /** The cached token, else one fetch shared with concurrent callers; a failed assertion of the
    * fetch is repaired once, as in [[execute]].
    */
  def token(tokenType: String): F[String] =
    repaired("query", None, sessionAssert = true)(s => caught(walletToken(tokenType, s), None))

  /** Decides from a snapshot of the state: a bot-password or account session with a stored user is
    * logged out on the wiki; with OAuth 2, or after a failed login (no user is stored), nothing is
    * sent. It fetches the csrf token outside the login limiter (the fetch carries `assert`; a
    * failed assertion is not repaired, since logging in only to log out would send the password for
    * nothing). Inside the limiter it looks again: when the generation moved meanwhile (a login or
    * logout ran), the token may belong to the earlier session, so it is invalidated and the
    * decision is made again from the fresh state, outside the limiter.
    */
  def logout: F[Unit] =
    runtime.loop(()) { _ =>
      monad.flatMap(state.get) { snapshot =>
        def csrf: F[Option[String]] = snapshot.credentials match
          case Some(Credentials.BotPassword(_, _) | Credentials.Account(_, _))
              if snapshot.user.isDefined =>
            monad.map(walletToken("csrf", snapshot))(Some(_))
          case _ => monad.unit(None)
        val fetched: F[Either[Throwable, Option[String]]] =
          monad.map(caught(csrf, None))(_.left.map(_.cause))
        monad.flatMap(fetched) { got =>
          loginLimiter.withPermit {
            monad.flatMap(state.get) { current =>
              if current.generation != snapshot.generation then
                val stale = got match
                  case Right(Some(token)) => wallet.invalidate("csrf", token)
                  case _                  => monad.unit(())
                monad.map(stale)(_ => Left(()))
              else
                def sent: F[Unit] = got match
                  case Left(failure)      => monad.error(failure)
                  case Right(None)        => monad.unit(())
                  case Right(Some(token)) => monad.map(pipeline.run(logoutRequest(token)))(_ => ())
                monad.map(monad.ensure2(monad.suspend(sent), reset))(Right(_))
            }
          }
        }
      }
    }

  /** Runs `step` until it succeeds or fails for good, each attempt with one fresh snapshot of the
    * state. The credentials of the first snapshot, taken when this starts, bind the request: every
    * later attempt runs only while its snapshot holds the same account (`sameAccount`; anonymous
    * matches only anonymous). Otherwise nothing more is sent: a repaired attempt surfaces the
    * failure that led to it, and a restarted first attempt fails with `RetriesExhausted` whose
    * cause is [[Moved]]'s. When the generation moved between an attempt's snapshot and its send
    * ([[Moved]]), a repaired attempt surfaces the failure that led to it, and a first attempt
    * starts again from a new snapshot, at most `MaxRestarts` times (then `RetriesExhausted` as
    * well). Repairs, each at most once:
    *   - `badtoken` of a token from the wallet (`tokenType`): the token is invalidated, unless
    *     another caller already replaced it, and the step runs again;
    *   - a failed assertion, only of the session's own `assert` (`sessionAssert`, and the first
    *     attempt had credentials): [[repairSession]] decides, then the step runs again. When the
    *     repair was a login and the assertion fails again in that login's generation, the
    *     generation is recorded as uncured and the failure surfaces.
    *
    * Every other failure, and a repair's second need, surfaces unchanged; so does a failed
    * assertion of a request with an `assert` of its own, also when it is its token fetch (which
    * carries the session's `assert`) that fails it. `action` names the request in the log line of a
    * repair.
    */
  private def repaired[A](action: String, tokenType: Option[String], sessionAssert: Boolean)(
      step: State => F[Either[Miss, A]]
  ): F[A] =
    monad.flatMap(state.get) { initial =>
      val first = initial.credentials
      runtime.loop((Option.empty[Retry], 0)) { (retry, restarts) =>
        val snapshotted =
          if retry.isEmpty && restarts == 0 then monad.unit(initial) else state.get
        monad.flatMap(snapshotted) { snapshot =>
          if !sameAccount(first, snapshot.credentials) then
            retry match
              case Some(r) => monad.error(r.failure)
              case None    => monad.error(RetriesExhausted(restarts, Moved.cause))
          else
            val done = retry.fold(Repairs(token = false, login = false))(_.repairs)
            val relogged = retry.flatMap(_.relogged)
            def again(
                repairs: Repairs,
                failure: Throwable,
                relogged: Option[Long],
                notice: Option[String] = None
            ) = Left((Some(Retry(repairs, failure, relogged, notice)), restarts))
            // The notice of a token repair is logged once the attempt it announces may run.
            val announced =
              retry.flatMap(_.notice).fold(monad.unit(()))(n => monad.eval(logRepair(n)))
            monad.flatMap(monad.flatMap(announced)(_ => step(snapshot))) {
              case Right(result) => monad.unit(Right(result))
              case Left(Moved)   =>
                retry match
                  case Some(r)                        => monad.error(r.failure)
                  case None if restarts < MaxRestarts => monad.unit(Left((None, restarts + 1)))
                  case None => monad.error(RetriesExhausted(MaxRestarts + 1, Moved.cause))
              case Left(Failed(failure, sentToken)) =>
                (failure, tokenType, sentToken) match
                  case (e: ApiError, Some(tokenType), Some(stale))
                      if e.code == BadToken && !done.token =>
                    val notice =
                      repairNotice(action, e.code, s"sending it again with a new $tokenType token")
                    monad.map(wallet.invalidate(tokenType, stale)) { _ =>
                      again(done.copy(token = true), failure, relogged, Some(notice))
                    }
                  case (e: ApiError, _, _)
                      if AssertFailures(e.code) && sessionAssert && first.isDefined =>
                    relogged match
                      case Some(generation) =>
                        monad.flatMap(markUncured(generation))(_ => monad.error(failure))
                      case None if !done.login =>
                        monad.map(repairSession(action, snapshot, e)) { cure =>
                          val loggedIn = cure match
                            case Cure.Relogged(generation) => Some(generation)
                            case Cure.Resent               => None
                          again(done.copy(login = true), failure, loggedIn)
                        }
                      case None => monad.error(failure)
                  case _ => monad.error(failure)
            }
        }
      }
    }

  /** One send of the request, all from `snapshot`: its token (when its `token` names a type and it
    * carries no `token` parameter) from the wallet, then the request with `assert` and the token. A
    * failure is a value that holds the token the request carried, `None` when the token could not
    * be had.
    *
    * Once the token is resolved, from the cache or by a fetch, and just before the send, the state
    * is read again: if its generation is no longer the snapshot's, nothing is sent and the result
    * is [[Moved]]. A token that passes this check was fetched in the snapshot's generation: the
    * wallet gives a token only to callers of the generation it was fetched in, so a fetch that
    * another caller started in an earlier generation and that ends after the clear caches that
    * generation's token for no caller of a later one; a fetch the wallet runs for this attempt
    * declines to run when the generation moved while the attempt waited for the wallet's permit
    * (not while the fetch waits for a pipeline permit, so the fetch, a read, may still go out after
    * a switch, and its token then reaches only callers of the generation it was issued in, whose
    * attempts this check stops). A token fetched in the generation before its login stored the user
    * may still be one the wiki refuses with `badtoken`, a refusal that is repaired. Write safety
    * rests on this check, on the token and on `assertuser`, not on the token fetch staying unsent:
    * after the last check, the token ties a write to its session, and `assertuser` ties any request
    * whose snapshot stored a user (a read, a write without a token) to that account. A request
    * whose snapshot stored no user has no such tie: it may be answered in the session of an account
    * that logged in before it was sent.
    *
    * A write (not a session action) whose snapshot holds no credentials fails with
    * [[NoLoginMessage]] before its token is resolved, unless `config.anonymousWrites` allows it.
    */
  private def attempt(
      request: ApiRequest,
      pacing: Pacing,
      snapshot: State
  ): F[Either[Miss, ApiResponse]] =
    // A def, so that a fetch failing at once (as on `Identity`) is caught by `caught` too.
    def resolved: F[Option[String]] = request.token match
      case Some(tokenType) if !request.params.exists(_._1 == "token") =>
        monad.map(walletToken(tokenType, snapshot))(Some(_))
      case _ => monad.unit(None)
    if request.write && !config.anonymousWrites && snapshot.credentials.isEmpty &&
      !Pipeline.SessionActions(request.action)
    then monad.unit(Left(Failed(IllegalStateException(NoLoginMessage), None)))
    else
      monad.flatMap(caught(resolved, None)) {
        case Left(miss)   => monad.unit(Left(miss))
        case Right(token) =>
          monad.flatMap(state.get) { now =>
            if now.generation != snapshot.generation then monad.unit(Left(Moved))
            else
              val withToken = token.fold(request)(t => request.param("token", Single(t)))
              caught(pipeline.run(asserted(withToken, snapshot), pacing), token)
          }
      }

  /** The answer to a failed assertion of the session's own `assert`, decided inside the login
    * limiter, so that no login or logout runs meanwhile:
    *   - when a login in the current generation did not cure an assertion less than [[UncuredFor]]
    *     ago (`State.uncured`), or no user is logged in now (logged out, or the last login was
    *     refused), the failure surfaces;
    *   - else, when the session was renewed since the request read `snapshot` (the generation
    *     moved, or a login that was running then has stored its user), the request is sent again
    *     without a login, if [[repaired]] then finds the same account;
    *   - else, with a bot password, it logs in again with it. A login the wiki refuses
    *     (`LoginFailed`) surfaces and leaves the credentials set and no user, so later requests
    *     fail their assertion without another login. A login that fails otherwise (in transport,
    *     with an HTTP or API error) surfaces too, but keeps the earlier user, so the session stays
    *     established and a later request is repaired again: an outage at the moment of a session
    *     loss does not end the repairs for the life of the process;
    *   - else (OAuth 2, which has no password to log in with, or an account, whose login may need
    *     answers that no responder is there to give) the failure surfaces.
    */
  private def repairSession(action: String, snapshot: State, failure: ApiError): F[Cure] =
    loginLimiter.withPermit {
      monad.flatMap(runtime.monotonic) { now =>
        monad.flatMap(state.get) { current =>
          def logged(repair: String)(next: => F[Cure]): F[Cure] =
            monad.flatMap(monad.eval(logRepair(repairNotice(action, failure.code, repair))))(_ =>
              next
            )
          val renewed = current.generation != snapshot.generation || snapshot.user.isEmpty
          val uncured = current.uncured.exists { u =>
            u.generation == current.generation && now - u.at < UncuredFor
          }
          if uncured || current.user.isEmpty then monad.error(failure)
          else if renewed then
            logged("sending it again in the session renewed meanwhile")(monad.unit(Cure.Resent))
          else
            current.credentials match
              case Some(credentials @ Credentials.BotPassword(_, _)) =>
                logged("logging in again and sending it again") {
                  // A def, so that a login failing at once (as on `Identity`) is handled too.
                  def relogged = monad.flatMap(loginBody(credentials, aborting)) { _ =>
                    monad.map(state.get)(s => Cure.Relogged(s.generation))
                  }
                  monad.handleError(relogged) {
                    case refused: LoginFailed => monad.error(refused)
                    case NonFatal(other)      =>
                      val kept = state.modify { s =>
                        (if s.user.isEmpty then s.copy(user = current.user) else s, ())
                      }
                      monad.flatMap(kept)(_ => monad.error(other))
                  }
                }
              case _ => monad.error(failure)
        }
      }
    }

  /** Records that a login in `generation` did not cure an assertion, and when, unless the session
    * has moved on since.
    */
  private def markUncured(generation: Long): F[Unit] =
    monad.flatMap(runtime.monotonic) { now =>
      state.modify { s =>
        (
          if s.generation == generation then s.copy(uncured = Some(Uncured(generation, now)))
          else s,
          ()
        )
      }
    }

  /** The result of `fa`, or as a value its failure with `token`, or [[Moved]] for a token fetch
    * that declined to run.
    */
  private def caught[A](fa: => F[A], token: Option[String]): F[Either[Miss, A]] =
    monad.handleError(monad.map(monad.suspend(fa))(Right(_))) {
      case _: TokenWallet.Declined => monad.unit(Left(Moved))
      case NonFatal(failure)       => monad.unit(Left(Failed(failure, token)))
    }

  /** The token of the type cached for the snapshot's generation, else one fetch shared with
    * concurrent callers of the same scope (generation, and whether a user is stored): a read with
    * the `assert` of `snapshot` and no repair, so that no login runs while the wallet's permit is
    * held; the caller repairs a failed assertion. The wallet gives a token only to callers of the
    * generation it was fetched in, and a failure only to callers of the scope it was fetched in, so
    * the failure of a fetch of an earlier session (or of the re-login's generation before its user
    * was stored) never uses up a request's login repair or marks a newer session uncured. Once it
    * holds the wallet's permit, the fetch declines to run (`TokenWallet.Declined`) when the
    * generation is no longer the snapshot's. That covers a switch during the wait for the wallet's
    * permit only: a switch while the fetch waits for a pipeline permit lets it go out. It is a
    * read, and [[attempt]]'s check before the send, not this one, keeps a write from going out
    * after a switch.
    */
  private def walletToken(tokenType: String, snapshot: State): F[String] =
    wallet.get(tokenType, TokenWallet.Scope(snapshot.generation, snapshot.user.isDefined)) {
      monad.flatMap(state.get) { now =>
        if now.generation != snapshot.generation then monad.error(new TokenWallet.Declined)
        else
          monad.flatMap(pipeline.run(asserted(tokenRequest(tokenType), snapshot))) { r =>
            read(tokenFrom(r, tokenType))
          }
      }
    }

  /** `request` with `assert={config.assertAs}` while `s` has credentials and, while it also stores
    * a user, `assertuser={user name}`: the wiki then refuses a request that reaches it in another
    * account's session (`assertnameduserfailed`), also a write that carries no token. Neither is
    * added to a session action or to a request that carries an `assert` or `assertuser` of its own.
    */
  private def asserted(request: ApiRequest, s: State): ApiRequest =
    if s.credentials.isEmpty || !assertsForSession(request) then request
    else
      val withAssert = request.param("assert", Single(config.assertAs.value))
      s.user.fold(withAssert)(user => withAssert.param("assertuser", Single(user.name)))

  /** Starts from a clean session: forgets the session (bearer token, cookies, tokens) first, then
    * installs the credentials with no user and a new generation, then the bearer token of OAuth 2;
    * logs in and stores the user. A request sent meanwhile fails closed: `assert` without the
    * earlier account's cookies. A failure keeps the credentials, so `assert` is still sent, and
    * forgets the session again (bearer token, cookies, tokens): a login whose `action=login`
    * succeeded but whose identity check failed must not leave the account's cookies in use while
    * the state says nobody is logged in. `respond` answers the challenges of an account login.
    */
  private def loginBody(
      credentials: Credentials,
      respond: ClientLogin.Challenge => F[ClientLogin.Answer]
  ): F[UserInfo] =
    val bearerToken = credentials match
      case Credentials.OAuth2(accessToken)                           => Some(accessToken)
      case Credentials.BotPassword(_, _) | Credentials.Account(_, _) => None
    def attempt: F[UserInfo] =
      // A def: on a runtime whose cells change at once (Identity, Future) a val would install the
      // new state before the earlier session is forgotten.
      def installed = state.modify { s =>
        (State(Some(withoutAccountPassword(credentials)), None, s.generation + 1), ())
      }
      monad.flatMap(forgetSession) { _ =>
        monad.flatMap(installed) { _ =>
          monad.flatMap(pipeline.bearer.modify(_ => (bearerToken, ()))) { _ =>
            monad.flatMap(identify(credentials, respond)) { info =>
              state.modify(s => (s.copy(user = Some(info)), info))
            }
          }
        }
      }
    monad.handleError(monad.suspend(attempt)) { case NonFatal(failure) =>
      monad.flatMap(forgetSession)(_ => monad.error(failure))
    }

  /** The login requests of the credentials and the identity check after them; `respond` answers the
    * challenges of an account login.
    */
  private def identify(
      credentials: Credentials,
      respond: ClientLogin.Challenge => F[ClientLogin.Answer]
  ): F[UserInfo] =
    /** The identity check: the wiki's user, unless anonymous or not `expected`. */
    def checked(expected: Option[String]): F[UserInfo] =
      monad.flatMap(pipeline.run(UserInfo.request))(r =>
        read(verified(UserInfo.decode(r), expected))
      )
    credentials match
      case Credentials.BotPassword(user, password) =>
        monad.flatMap(pipeline.run(loginTokenRequest)) { tokens =>
          monad.flatMap(read(tokenFrom(tokens, "login"))) { loginToken =>
            monad.flatMap(pipeline.run(loginRequest(user, password, loginToken))) { answer =>
              monad.flatMap(read(loggedInName(answer)))(name => checked(Some(name)))
            }
          }
        }
      case Credentials.OAuth2(_)               => checked(None)
      case account @ Credentials.Account(_, _) =>
        monad.flatMap(clientLoginName(account, respond))(name => checked(Some(name)))

  /** Runs the `clientlogin` machine (`ClientLogin.move`) to the user name of its `PASS`: a login
    * token, then `ClientLogin.firstRequest`; for each challenge `respond`'s answer, sent with the
    * same token (`ClientLogin.continueRequest`) and counted in `rounds`; on `RESTART` a new token
    * and the first request again, counted in `restarts` (`rounds` is kept, so
    * [[ClientLogin.MaxRounds]] bounds the answers of the whole login). An `Abort` fails with
    * `LoginFailed("Aborted", status)`; a stop of the machine with its `LoginFailed`. Decoding and
    * building the requests happen inside the effect, so their failures do too.
    */
  private def clientLoginName(
      account: Credentials.Account,
      respond: ClientLogin.Challenge => F[ClientLogin.Answer]
  ): F[String] =
    import ClientLogin.{Answer, Move}
    def start: F[(String, ApiResponse)] =
      monad.flatMap(pipeline.run(loginTokenRequest)) { tokens =>
        monad.flatMap(read(tokenFrom(tokens, "login"))) { token =>
          val first = ClientLogin.firstRequest(account, token, config.endpoint.toString)
          monad.map(pipeline.run(first))(token -> _)
        }
      }
    monad.flatMap(start) { started =>
      runtime.loop((started, 0, 0)) { case ((token, answer), rounds, restarts) =>
        monad.flatMap(read(ClientLogin.move(ClientLogin.decode(answer), rounds, restarts))) {
          case Move.Finish(name)   => monad.unit(Right(name))
          case Move.Stop(failure)  => monad.error(failure)
          case Move.StartOver      => monad.map(start)(again => Left((again, rounds, restarts + 1)))
          case Move.Ask(challenge) =>
            monad.flatMap(monad.suspend(respond(challenge))) {
              case Answer.Abort =>
                monad.error(LoginFailed("Aborted", Some(challenge.name)))
              case Answer.Submit(fields) =>
                monad.flatMap(read(ClientLogin.continueRequest(fields, token))) { request =>
                  monad.map(pipeline.run(request)) { next =>
                    Left(((token, next), rounds + 1, restarts))
                  }
                }
            }
        }
      }
    }

  /** Forgets the bearer token, the cookies and the tokens. */
  private def forgetSession: F[Unit] =
    monad.flatMap(pipeline.bearer.modify(_ => (None, ()))) { _ =>
      monad.flatMap(pipeline.cookies.modify(jar => (jar.cleared, ())))(_ => wallet.clear)
    }

  /** Forgets the session first, then the user and the credentials, with a new generation; a request
    * sent in between carries `assert` without the session, so it fails closed.
    */
  private def reset: F[Unit] =
    monad.flatMap(forgetSession) { _ =>
      state.modify(s => (State(generation = s.generation + 1), ()))
    }

  private def read[A](value: => A): F[A] =
    try monad.unit(value)
    catch case NonFatal(e) => monad.error(e)

private[mediawiki4s] object SessionCore:

  /** `generation` changes whenever the session's identity may have changed: when a login starts
    * (after the earlier session is forgotten) and on logout. A request that read it before it was
    * sent can tell whether a login or logout happened since. `uncured` records the generation in
    * which a login repaired an assertion failure and the request sent again failed its assertion
    * anyway, and when (`ApiRuntime.monotonic`); while it is the current generation and less than
    * [[UncuredFor]] has passed, assertion failures surface without a login. A login and a logout
    * build a fresh state, which forgets it. The `toString` of the credentials hides the secret, so
    * this one does too.
    */
  final case class State(
      credentials: Option[Credentials] = None,
      user: Option[UserInfo] = None,
      generation: Long = 0,
      uncured: Option[Uncured] = None
  )

  /** A login in `generation` that did not cure an assertion, at `at` on the runtime's clock. */
  final case class Uncured(generation: Long, at: FiniteDuration)

  /** Whether the session adds its own assertion to the request: not to a session action, nor to a
    * request that carries an `assert` or an `assertuser` of its own.
    */
  def assertsForSession(request: ApiRequest): Boolean =
    !Pipeline.SessionActions(request.action) &&
      !request.params.exists((name, _) => name == "assert" || name == "assertuser")

  /** The message of the `IllegalStateException` of a write refused because nobody logged in. */
  val NoLoginMessage: String =
    "a write needs a login: no credentials are set " +
      "(WikiConfig.anonymousWrites allows anonymous writes)"

  /** The codes of a failed `assert`: the session is gone or is not the one asserted. */
  val AssertFailures: Set[String] =
    Set("assertuserfailed", "assertbotfailed", "assertnameduserfailed")

  /** The code of a refused token. */
  val BadToken: String = "badtoken"

  /** Why an attempt did not give a result: a failure, or a session that moved under it. */
  private[session] sealed trait Miss:
    def cause: Throwable

  /** A failed send or token fetch, with the token the request carried. */
  private[session] final case class Failed(failure: Throwable, token: Option[String]) extends Miss:
    def cause: Throwable = failure

    /** Names the failure only, never the token. */
    override def toString: String = s"Failed(${failure.toString})"

  /** The generation moved between an attempt's snapshot and its send; nothing was sent. */
  private[session] case object Moved extends Miss:
    def cause: Throwable =
      IllegalStateException("the session changed while the request was being prepared")

  /** How long a re-login that did not cure an assertion is remembered (see [[State]]); after it, an
    * assertion failure may be repaired by one login again, so a session store that was not yet
    * consistent does not disable the repair for good.
    */
  val UncuredFor: FiniteDuration = 10.minutes

  /** How often a first attempt starts again when the session moves under it. */
  val MaxRestarts: Int = 3

  /** Which repairs a request has used. */
  private[session] final case class Repairs(token: Boolean, login: Boolean)

  /** The state of a repaired request between attempts: the repairs used, the failure that surfaces
    * when the next attempt may not run, the generation of the login its repair performed, if it
    * did, and the notice to log once the next attempt may run.
    */
  private[session] final case class Retry(
      repairs: Repairs,
      failure: Throwable,
      relogged: Option[Long],
      notice: Option[String] = None
  )

  /** What an assertion repair did before the request is sent again. */
  private[session] enum Cure:
    case Resent
    case Relogged(generation: Long)

  /** What the state keeps of the credentials: an account's password is used once, to log in, and no
    * path needs it again (a lost account session is not logged in again), so it is not kept. A bot
    * password stays, because the assertion repair logs in with it; an OAuth 2 token is sent with
    * every request.
    */
  private[session] def withoutAccountPassword(credentials: Credentials): Credentials =
    credentials match
      case Credentials.Account(user, _) => Credentials.Account(user, "")
      case other                        => other

  /** Whether two credentials are the same account: both absent, the same bot-password user, the
    * same OAuth 2 access token, or the same account user.
    */
  private[session] def sameAccount(a: Option[Credentials], b: Option[Credentials]): Boolean =
    (a, b) match
      case (None, None)                                                               => true
      case (Some(Credentials.BotPassword(x, _)), Some(Credentials.BotPassword(y, _))) => x == y
      case (Some(Credentials.OAuth2(x)), Some(Credentials.OAuth2(y)))                 => x == y
      case (Some(Credentials.Account(x, _)), Some(Credentials.Account(y, _)))         => x == y
      case _                                                                          => false

  /** The line logged before a repair: the action, the error code and what is done. It carries no
    * token, password or parameter value.
    */
  def repairNotice(action: String, code: String, repair: String): String =
    s"$action: refused with $code; $repair"

  /** Logs a repair notice at level `INFO` through the logger of `WikiConfig.logWarning`. */
  private[session] def logRepair(notice: String): Unit =
    System.getLogger(WikiConfig.LoggerName).log(System.Logger.Level.INFO, notice)

  def tokenRequest(tokenType: String): ApiRequest =
    ApiRequest("query", "meta" -> Multi(Seq("tokens")), "type" -> Multi(Seq(tokenType)))

  val loginTokenRequest: ApiRequest = tokenRequest("login")

  /** A POST, so the password and the login token travel in the body. */
  def loginRequest(user: String, password: String, token: String): ApiRequest =
    ApiRequest(
      "login",
      Vector(
        "lgname" -> Single(user),
        "lgpassword" -> Single(password),
        "lgtoken" -> Single(token)
      ),
      post = true
    )

  /** A POST, so the token travels in the body. */
  def logoutRequest(token: String): ApiRequest =
    ApiRequest("logout", Vector("token" -> Single(token)), post = true)

  /** `query.tokens.{tokenType}token`, else `DecodeError`. */
  private def tokenFrom(response: ApiResponse, tokenType: String): String =
    val key = s"${tokenType}token"
    member(response.body, "query", "tokens", key)
      .flatMap(_.strOpt)
      .getOrElse(missing(s"query.tokens.$key"))

  /** The `lgusername` of a successful `action=login`; any other result fails with `LoginFailed`,
    * whose reason is `login.reason` when it is a string, else its `text`.
    */
  private def loggedInName(response: ApiResponse): String =
    val login = member(response.body, "login").flatMap(_.objOpt).getOrElse(missing("login"))
    val result = login.get("result").flatMap(_.strOpt).getOrElse(missing("login.result"))
    if result != "Success" then
      val reason = login.get("reason").flatMap { r =>
        r.strOpt.orElse(r.objOpt.flatMap(_.get("text")).flatMap(_.strOpt))
      }
      throw LoginFailed(result, reason)
    login.get("lgusername").flatMap(_.strOpt).getOrElse(missing("login.lgusername"))

  /** The user, unless the wiki reports an anonymous one (whose name is the client's address, which
    * the failure does not repeat) or another name than `expected`.
    */
  private def verified(info: UserInfo, expected: Option[String]): UserInfo =
    if info.anonymous then
      throw LoginFailed("NoSession", Some("the wiki reports an anonymous user"))
    if expected.exists(_ != info.name) then
      throw LoginFailed("NoSession", Some(s"the wiki reports ${info.name}"))
    info

  private def member(json: ujson.Value, path: String*): Option[ujson.Value] =
    path.foldLeft(Option(json))((value, key) => value.flatMap(_.objOpt).flatMap(_.get(key)))

  private def missing(what: String): Nothing =
    throw DecodeError(s"no $what in the response", new NoSuchElementException(what))
