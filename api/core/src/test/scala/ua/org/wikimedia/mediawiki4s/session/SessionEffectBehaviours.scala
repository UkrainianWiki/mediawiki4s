package ua.org.wikimedia.mediawiki4s.session

import ua.org.wikimedia.mediawiki4s.title.{PageRef, PageTitle}
import scala.concurrent.duration.*
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.monad.MonadError
import ua.org.wikimedia.mediawiki4s.{EditTesting, Wiki}
import ua.org.wikimedia.mediawiki4s.api.{ApiCall, ApiRuntime}
import ua.org.wikimedia.mediawiki4s.model.EditResult
import ua.org.wikimedia.mediawiki4s.modules.{Edit, EditParams}
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}

/** The session, a repaired write and the pacing of `wiki.pages` on an effect library's runtime:
  * each effect module's spec extends this and supplies the runtime, the sttp monad and how to run
  * an effect.
  */
abstract class SessionEffectBehaviours[F[_]] extends AnyFlatSpec with Matchers:

  def runtime: ApiRuntime[F]
  def monad: MonadError[F]

  /** Runs the effect and rethrows its failure. */
  def run[A](fa: => F[A]): A

  /** The subject of the cases, naming the library. */
  def subject: String

  private def edit(reply: Reply, token: String): Step =
    Step.write("action" -> "edit", "title" -> "Sandbox", "text" -> "new", "token" -> token)(reply)

  subject should "log in, log in again once when an edit meets a lost session, and save the edit" in {
    val backend = ScriptedBackend(monad)(
      (TestSession.login() ++
        Seq(TestSession.csrf(), edit(Reply.fixture("/errors", "assertuserfailed"), "csrf-1+\\")) ++
        TestSession.login() ++
        Seq(TestSession.csrf("csrf-2+\\"), edit(Reply.fixture("/edit", "saved"), "csrf-2+\\")))*
    )
    val wiki = Wiki(TestWiki.config, backend)(using VirtualTime[F](using runtime))
    run(wiki.session.login(TestSession.credentials)) shouldBe TestSession.user
    run(
      wiki.call(Edit(EditParams(PageRef.page(PageTitle("Sandbox"))).text("new")))
    ) should matchPattern {
      case EditResult.Saved(
            PageId(7L),
            PageTitle("Sandbox"),
            Some(RevisionId(10L)),
            RevisionId(11L),
            _,
            false
          ) =>
    }
    backend.sent.map(r => r.params("action") + r.params.get("type").fold("")("/" + _)) shouldBe
      Vector(
        "query/login",
        "login",
        "query",
        "query/csrf",
        "edit",
        "query/login",
        "login",
        "query",
        "query/csrf",
        "edit"
      )
    backend.assertExhausted()
  }

  subject should "wait out the write interval, then read, then save, in wiki.pages.save" in {
    import EditTesting.{read, saved, write}
    val scripted = ScriptedBackend(monad)(
      (TestSession.login() ++ Seq(
        read(10, "old"),
        TestSession.csrf(),
        write(10, "a")(saved),
        read(11, "a"),
        write(11, "b")(saved)
      ))*
    )
    val time = VirtualTime[F](using runtime)
    val backend = EditTesting.Timed(scripted, time)
    val wiki = Wiki(TestWiki.config, backend)(using time)
    run(wiki.session.login(TestSession.credentials))
    run(wiki.pages.save(PageTitle("Sandbox"), "a", "s")) shouldBe a[EditResult.Saved]
    run(wiki.pages.save(PageTitle("Sandbox"), "b", "s")) shouldBe a[EditResult.Saved]
    backend.timeline.drop(TestSession.login().size) shouldBe Vector(
      "read" -> 0.seconds,
      "token/csrf" -> 0.seconds,
      "edit" -> 0.seconds,
      "read" -> 10.seconds,
      "edit" -> 10.seconds
    )
    scripted.assertExhausted()
  }

  /** The script of a cancellation case of an effect module: after the login, a `save` written at t =
    * 0 (read, csrf token, edit), then the read of an `edit` that waited for the write slot until t =
    * 10 s and is cancelled while that read's answer is held (request number [[CancelledRead]]),
    * then a raw edit of `Sandbox` to `raw` ([[rawEdit]]), which must go out at t = 10 s with no
    * wait of its own: the cancelled edit gave the slot back and recorded no write.
    */
  protected def cancelledEditScript: Seq[Step] =
    import EditTesting.{read, saved, write}
    TestSession.login() ++ Seq(
      read(10, "old"),
      TestSession.csrf(),
      write(10, "a")(saved),
      read(11, "a"),
      Step.write("action" -> "edit", "title" -> "Sandbox", "text" -> "raw")(saved)
    )

  /** The number of the request whose answer a cancellation case holds: the cancelled edit's read.
    */
  protected val CancelledRead: Int = TestSession.login().size + 4

  /** The raw edit a cancellation case sends after the cancellation. */
  protected def rawEdit: ApiCall[EditResult] = Edit(
    EditParams(PageRef.page(PageTitle("Sandbox"))).text("raw")
  )
