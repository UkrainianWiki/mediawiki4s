package ua.org.wikimedia.mediawiki4s

import scala.util.control.NonFatal

import sttp.client4.{Backend, DefaultSyncBackend}
import sttp.monad.MonadError
import sttp.monad.syntax.*
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.query.QueryBuilder
import ua.org.wikimedia.mediawiki4s.session.{Session, SessionCore}

/** One wiki: a configuration, its session and the pipeline that sends its requests. The set of
  * methods is closed; the modules of the library are values that `request`, `call` and `pager` run.
  * Every request goes through the session, which adds `assert` once someone has logged in.
  *
  * Constructing a `Wiki` sends nothing; the retry, lag, pacing and session state belongs to this
  * instance.
  */
final class Wiki[F[_]] private (
    val config: WikiConfig,
    private[mediawiki4s] val core: SessionCore[F],
    private[mediawiki4s] val monad: MonadError[F],
    private[mediawiki4s] val runtime: ApiRuntime[F]
):

  /** Sends the request through the session and the pipeline and returns the raw response. Its
    * continuation is not followed: `continue`, or the older `query-continue`, stays in the body.
    */
  def request(request: ApiRequest): F[ApiResponse] = core.execute(request)

  /** Sends `call.request`, read inside `F`, and decodes the response. A decoder that throws
    * anything but a [[WikiError]] fails with [[DecodeError]].
    */
  def call[R](call: ApiCall[R]): F[R] = callWith(call, Pacing.Paced)

  /** As [[call]], with a write spaced as `pacing` says: `Pacing.Unpaced` for the chunks of one
    * upload, whose publication is the paced write; `Pacing.InSlot` for a write in the slot that
    * [[withWriteSlot]] holds.
    */
  private[mediawiki4s] def callWith[R](call: ApiCall[R], pacing: Pacing): F[R] =
    val sent = monad.handleError(monad.suspend(core.execute(call.request, pacing))) {
      case e: WikiError => monad.error(call.mapError(e))
    }
    monad.flatMap(sent) { response => guarded(call.decode(response)) }

  /** Runs `body` in the wiki's write slot (`Pipeline.withWriteSlot`): once `writeInterval` has
    * passed since the last write, with no other write until `body` ends; `body` passes the `Pacing`
    * it is given to its write, which then goes out without a second wait.
    */
  private[mediawiki4s] def withWriteSlot[A](body: Pacing => F[A]): F[A] = core.withWriteSlot(body)

  private val mark = WikiMark(config.endpoint)

  /** The pager of `step`, whose continuations name this wiki ([[api.WikiMark]]): each `next` is
    * marked, and a continuation of another wiki fails inside `F` before `step` runs, which never
    * sees the mark. Every pager of this wiki's own requests is made here; one mapped from another
    * pager has its continuations marked already.
    */
  private[mediawiki4s] def ownPager[A](step: Option[Continuation] => F[Batch[A]]): Pager[F, A] =
    // The inner pager compares what the server sent, so a position that does not advance is found
    // also when the caller's continuation has no mark.
    val unmarked = Pager.fromStep(monad, runtime)(step)
    Pager.fromStep(monad, runtime) { continuation =>
      for
        position <- continuation.fold(monad.unit(Option.empty[Continuation])) { token =>
          mark.opened(token).fold(monad.error, own => monad.unit(Some(own)))
        }
        batch <- unmarked.step(position)
      yield batch.copy(next = batch.next.map(mark.marked))
    }

  /** Every response of the request, following its continuation. */
  def pager(request: ApiRequest): Pager[F, ApiResponse] =
    ownPager { continuation =>
      monad.flatMap(monad.suspend(core.execute(withContinuation(request, continuation)))) {
        response =>
          monad.map(nextOf(response))(next => Batch(Vector(response), next, response.warnings))
      }
    }

  /** The items of every response of `call.request`, which is read when a step runs. */
  def pager[A](call: PagedCall[A]): Pager[F, A] =
    ownPager { continuation =>
      val sent = monad.handleError(
        monad.suspend(core.execute(withContinuation(call.request, continuation)))
      ) { case e: WikiError => monad.error(call.mapError(e)) }
      for
        response <- sent
        items <- guarded(call.decodeBatch(response))
        next <- nextOf(response)
      yield Batch(items, next, response.warnings)
    }

  /** A query with no page set and no prop module. */
  def query: QueryBuilder[F, EmptyTuple, EmptyTuple, EmptyTuple] = QueryBuilder.start(this)

  /** What this wiki says about itself, fetched on first use and kept. */
  val site: SiteOps[F] = new SiteOps(this)

  /** Common page reads and writes. */
  val pages: PageOps[F] = new PageOps(this)

  /** Login, identity, tokens and logout. */
  def session: Session[F] = core

  /** How many values one multi-value parameter may carry: 500 when the logged-in user has
    * `apihighlimits`, else 50.
    */
  private[mediawiki4s] def multiValueLimit: F[Int] = core.multiValueLimit

  private def withContinuation(
      request: ApiRequest,
      continuation: Option[Continuation]
  ): ApiRequest =
    continuation.fold(request)(request.continued)

  private given MonadError[F] = monad

  private def nextOf(response: ApiResponse): F[Option[Continuation]] =
    response.next.fold(monad.error, monad.unit)

  private def guarded[R](decode: => R): F[R] =
    try monad.unit(decode)
    catch
      case e: WikiError => monad.error(e)
      case NonFatal(e)  => monad.error(DecodeError(Option(e.getMessage).getOrElse(e.toString), e))

object Wiki:

  /** A wiki on the synchronous backend, at `https://{host}/w/api.php`. */
  def apply(host: String): Wiki[Identity] = apply(host, DefaultSyncBackend())

  def apply[F[_]: ApiRuntime](host: String, backend: Backend[F]): Wiki[F] =
    apply(WikiConfig.forHost(host), backend)

  def apply[F[_]: ApiRuntime](config: WikiConfig, backend: Backend[F]): Wiki[F] =
    val runtime = summon[ApiRuntime[F]]
    val pipeline = new Pipeline(config, backend, runtime)
    new Wiki(
      config,
      new SessionCore(config, pipeline, runtime, backend.monad),
      backend.monad,
      runtime
    )
