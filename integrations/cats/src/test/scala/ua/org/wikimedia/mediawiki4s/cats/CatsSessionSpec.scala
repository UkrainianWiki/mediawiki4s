package ua.org.wikimedia.mediawiki4s.cats

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import java.util.concurrent.atomic.AtomicInteger
import scala.concurrent.duration.*
import _root_.cats.effect.{Deferred, IO}
import sttp.capabilities.Effect
import sttp.client4.{Backend, GenericRequest, Response}
import sttp.monad.MonadError
import ua.org.wikimedia.mediawiki4s.{CatsEffectTestHelpers, Wiki}
import ua.org.wikimedia.mediawiki4s.api.ApiRuntime
import ua.org.wikimedia.mediawiki4s.cats.syntax.given
import ua.org.wikimedia.mediawiki4s.model.EditResult
import ua.org.wikimedia.mediawiki4s.session.SessionEffectBehaviours
import ua.org.wikimedia.mediawiki4s.testkit.*

class CatsSessionSpec extends SessionEffectBehaviours[IO] with CatsEffectTestHelpers:

  val runtime: ApiRuntime[IO] = summon[ApiRuntime[IO]]

  def subject: String = "a session on cats-effect IO"

  /** Passes requests to `scripted`; the answer to request number `held` never comes, once `reached`
    * is completed.
    */
  private final class HoldsOne(
      scripted: ScriptedBackend[IO],
      held: Int,
      reached: Deferred[IO, Unit]
  ) extends Backend[IO]:
    private val sends = new AtomicInteger(0)
    val monad: MonadError[IO] = scripted.monad
    def send[T](request: GenericRequest[T, Any & Effect[IO]]): IO[Response[T]] =
      IO.defer {
        if sends.incrementAndGet() == held then
          scripted.send(request) *> reached.complete(()) *> IO.never
        else scripted.send(request)
      }
    def close(): IO[Unit] = IO.unit

  "an edit cancelled after it took the write slot" should "give the slot back and record no write" in {
    val scripted = ScriptedBackend(monad)(cancelledEditScript*)
    val time = VirtualTime[IO]
    val program = for
      reached <- Deferred[IO, Unit]
      wiki = Wiki(TestWiki.config, HoldsOne(scripted, CancelledRead, reached))(using time)
      _ <- wiki.session.login(TestSession.credentials)
      _ <- wiki.pages.save(PageTitle("Sandbox"), "a", "s")
      edit <- wiki.pages.edit(PageTitle("Sandbox"), "s")(_ + "!").start
      _ <- reached.get
      _ <- edit.cancel
      outcome <- edit.join
      // A slot that was not given back would hold this write for ever: the timeout fails the case.
      raw <- wiki.call(rawEdit).timeout(5.seconds)
      slept <- time.slept
    yield (outcome.isCanceled, raw, slept)
    val (cancelled, raw, slept) = run(program)
    cancelled shouldBe true
    raw shouldBe a[EditResult.Saved]
    slept shouldBe Vector(10.seconds)
    scripted.assertExhausted()
  }
