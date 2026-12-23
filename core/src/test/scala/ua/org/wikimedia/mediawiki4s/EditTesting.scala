package ua.org.wikimedia.mediawiki4s

import java.util.concurrent.atomic.{AtomicBoolean, AtomicReference}
import scala.concurrent.duration.FiniteDuration
import sttp.capabilities.Effect
import sttp.client4.{Backend, GenericRequest, Response}
import sttp.monad.MonadError
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.ApiRuntime
import ua.org.wikimedia.mediawiki4s.session.Credentials
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}

/** What the write specs share: the read of `Sandbox` that `wiki.pages` sends before a guarded edit,
  * the guarded edit itself, the two answers an edit gets most often, a count of the edits sent, the
  * end of every scripted write case, and a backend that notes when each request was sent.
  */
private[mediawiki4s] object EditTesting:

  /** The timestamp of every revision the reads here answer with. */
  val T = "2026-01-01T00:00:00Z"

  /** The read of `Sandbox`, answering its revision `rev` (page id 7) with `content`. */
  def read(rev: Long, content: String): Step =
    TestSession.readText("Sandbox")(
      Reply.json(TestSession.pageJson("Sandbox", PageId(7), RevisionId(rev), T, content))
    )

  /** The read of `Sandbox`, answering that the page does not exist. */
  val missing: Step =
    TestSession.readText("Sandbox")(Reply.json(TestSession.missingJson("Sandbox")))

  /** The edit of `Sandbox` that `save` and `edit` send for a page read at revision `rev`. */
  def write(rev: Long, text: String)(reply: Reply): Step =
    Step.write(
      "action" -> "edit",
      "title" -> "Sandbox",
      "text" -> text,
      "summary" -> "s",
      "baserevid" -> rev.toString,
      "starttimestamp" -> T,
      "nocreate" -> ""
    )(reply)

  /** `Sandbox` (page 7) saved as revision 11 over revision 10. */
  def saved: Reply = Reply.fixture("/edit", "saved")

  /** An `editconflict` error. */
  def conflict: Reply = Reply.fixture("/errors", "editconflict")

  /** How many of `sent` are `action=edit`. */
  def edits(sent: Seq[SentRequest]): Int = sent.count(_.params.get("action").contains("edit"))

  /** How many requests after the login are `action=edit`. */
  def edits(fx: LoggedIn): Int = edits(fx.sent)

  /** `body`, then `fx.backend.assertExhausted()`, also when `body` fails: a script mismatch the
    * code under test swallowed, or a step left unsent, fails the case.
    */
  def exhausted[A](fx: LoggedIn)(body: => A): A =
    try body
    finally fx.backend.assertExhausted()

  /** A failed assertion: the session was lost on the wiki. */
  def lost: Reply = Reply.fixture("/errors", "assertuserfailed")

  /** What the repair's re-login surfaces when the wiki refuses it. */
  val refused: LoginFailed = LoginFailed("Failed", Some("x"))

  /** The two requests of a re-login the wiki refuses with [[refused]]. */
  def refusedLogin: Seq[Step] =
    val steps = TestSession.login()
    Seq(
      steps(0),
      steps(1).copy(reply = Reply.json("""{"login":{"result":"Failed","reason":"x"}}"""))
    )

  /** A wiki logged in with OAuth 2, whose session logs out right after the first csrf token request
    * is answered: the write that asked for the token then fails with the restart error
    * (`RetriesExhausted` whose cause is an `IllegalStateException`) and is not sent. `steps` follow
    * the login's identity check.
    */
  def loggedOutDuringToken(steps: Step*): (Wiki[Identity], ScriptedBackend[Identity]) =
    val identity =
      Step.api("action" -> "query", "meta" -> "userinfo", "uiprop" -> "groups|rights|ratelimits")(
        Reply.json(TestSession.userInfoJson())
      )
    val scripted = ScriptedBackend.sync((identity +: steps)*)
    val wiki = new AtomicReference[Wiki[Identity]]()
    val logout = new AtomicBoolean(true)
    val backend = new Backend[Identity]:
      val monad: MonadError[Identity] = scripted.monad
      def send[T](request: GenericRequest[T, Any & Effect[Identity]]): Response[T] =
        val response = scripted.send(request)
        if request.uri.toString.contains("type=csrf") && logout.getAndSet(false) then
          wiki.get.session.logout
        response
      def close(): Unit = ()
    wiki.set(Wiki(TestWiki.config, backend)(using VirtualTime[Identity]))
    wiki.get.session.login(Credentials.OAuth2("example-access-token"))
    (wiki.get, scripted)

  /** A backend that passes each request to `scripted` and notes the instant of `time`'s clock at
    * which it was handed over, so that a spec can tell when a request went out, not only in which
    * order. For cases that send one request at a time: [[timeline]] pairs the requests and the
    * instants by their order.
    */
  final class Timed[F[_]](val scripted: ScriptedBackend[F], time: ApiRuntime[F]) extends Backend[F]:
    private val instants = new AtomicReference(Vector.empty[FiniteDuration])
    val monad: MonadError[F] = scripted.monad

    def send[T](request: GenericRequest[T, Any & Effect[F]]): F[Response[T]] =
      monad.flatMap(time.monotonic) { now =>
        instants.updateAndGet(_ :+ now)
        scripted.send(request)
      }

    def close(): F[Unit] = monad.unit(())

    /** Each request sent, named by [[label]], with the instant it was sent at. */
    def timeline: Vector[(String, FiniteDuration)] =
      val sent = scripted.sent
      val at = instants.get
      if sent.size != at.size then
        throw new AssertionError(s"${sent.size} requests recorded, ${at.size} instants noted")
      sent.map(label).zip(at)

  /** `read` for a read of page text, `token/{type}` for a token request, `query` for another query,
    * else the action.
    */
  def label(r: SentRequest): String = r.params.get("action") match
    case Some("query") if r.params.contains("prop")               => "read"
    case Some("query") if r.params.get("meta").contains("tokens") => s"token/${r.params("type")}"
    case Some(action)                                             => action
    case None                                                     => "?"

  /** A synchronous wiki on `config` over a [[Timed]] backend and virtual time, logged in with
    * `TestSession.credentials`; `steps` follow the login. The timeline starts after the login.
    */
  def timedLogin(config: WikiConfig = TestWiki.config)(steps: Step*): TimedWiki =
    val scripted = ScriptedBackend.sync((TestSession.login() ++ steps)*)
    val time = VirtualTime[Identity]
    val backend = Timed(scripted, time)
    val wiki = Wiki(config, backend)(using time)
    wiki.session.login(TestSession.credentials)
    TimedWiki(wiki, backend, time)

  /** A logged-in wiki of [[timedLogin]], its backend and its virtual time. */
  final case class TimedWiki(
      wiki: Wiki[Identity],
      backend: Timed[Identity],
      time: VirtualTime[Identity]
  ):

    /** The requests sent after the login, each with its instant. */
    def timeline: Vector[(String, FiniteDuration)] =
      backend.timeline.drop(TestSession.login().size)

    /** `body`, then `assertExhausted()` of the script, also when `body` fails. */
    def exhausted[A](body: => A): A =
      try body
      finally backend.scripted.assertExhausted()

  /** The failure of a write whose session changed while it was being prepared. */
  def isRestartError(failure: Throwable): Boolean = failure match
    case RetriesExhausted(_, cause: IllegalStateException) =>
      cause.getMessage == "the session changed while the request was being prepared"
    case _ => false
