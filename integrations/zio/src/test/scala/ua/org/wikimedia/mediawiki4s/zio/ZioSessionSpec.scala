package ua.org.wikimedia.mediawiki4s.zio

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import scala.concurrent.duration.*
import _root_.zio.{Promise, Task, ZIO}
import sttp.capabilities.Effect
import sttp.client4.{Backend, GenericRequest, Response}
import sttp.monad.MonadError
import ua.org.wikimedia.mediawiki4s.{Wiki, ZioEffectTestHelpers}
import ua.org.wikimedia.mediawiki4s.api.ApiRuntime
import ua.org.wikimedia.mediawiki4s.model.EditResult
import ua.org.wikimedia.mediawiki4s.session.SessionEffectBehaviours
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.zio.syntax.given

class ZioSessionSpec extends SessionEffectBehaviours[Task] with ZioEffectTestHelpers:

  val runtime: ApiRuntime[Task] = summon[ApiRuntime[Task]]

  def subject: String = "a session on ZIO Task"

  /** Passes requests to `scripted`; the answer to request number `held` never comes, once `reached`
    * is completed.
    */
  private final class HoldsOne(
      scripted: ScriptedBackend[Task],
      held: Int,
      reached: Promise[Nothing, Unit]
  ) extends Backend[Task]:
    private val sends = new AtomicInteger(0)
    val monad: MonadError[Task] = scripted.monad
    def send[T](request: GenericRequest[T, Any & Effect[Task]]): Task[Response[T]] =
      ZIO.suspend {
        if sends.incrementAndGet() == held then
          scripted.send(request) *> reached.succeed(()) *> ZIO.never
        else scripted.send(request)
      }
    def close(): Task[Unit] = ZIO.unit

  "an edit interrupted after it took the write slot" should "give the slot back and record no write" in {
    val scripted = ScriptedBackend(monad)(cancelledEditScript*)
    val time = VirtualTime[Task]
    val program = for
      reached <- Promise.make[Nothing, Unit]
      wiki = Wiki(TestWiki.config, HoldsOne(scripted, CancelledRead, reached))(using time)
      _ <- wiki.session.login(TestSession.credentials)
      _ <- wiki.pages.save(PageTitle("Sandbox"), "a", "s")
      edit <- wiki.pages.edit(PageTitle("Sandbox"), "s")(_ + "!").fork
      _ <- reached.await
      exit <- edit.interrupt
      // A slot that was not given back would hold this write for ever: the timeout fails the case.
      raw <- wiki
        .call(rawEdit)
        .timeoutFail(new TimeoutException("the write slot was not given back"))(
          _root_.zio.Duration.fromScala(5.seconds)
        )
      slept <- time.slept
    yield (exit.isInterrupted, raw, slept)
    val (interrupted, raw, slept) = run(program)
    interrupted shouldBe true
    raw shouldBe a[EditResult.Saved]
    slept shouldBe Vector(10.seconds)
    scripted.assertExhausted()
  }
