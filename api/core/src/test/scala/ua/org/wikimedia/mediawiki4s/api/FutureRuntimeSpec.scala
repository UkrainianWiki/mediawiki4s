package ua.org.wikimedia.mediawiki4s.api

import java.util.concurrent.atomic.AtomicInteger
import scala.concurrent.{Await, ExecutionContext, Future}
import scala.concurrent.duration.*
import sttp.monad.{FutureMonad, MonadError}

class FutureRuntimeSpec extends ApiRuntimeBehaviours[Future]:

  given ExecutionContext = ExecutionContext.global

  def runtime: ApiRuntime[Future] = ApiRuntime.futureRuntime
  def monad: MonadError[Future] = new FutureMonad()
  def run[A](fa: => Future[A]): A = Await.result(fa, 30.seconds)

  "unsafeLimiter" should "never run more than its permits at once" in {
    val limiter = runtime.unsafeLimiter(2)
    val inFlight = new AtomicInteger(0)
    val maxInFlight = new AtomicInteger(0)
    val tasks = (1 to 8).map { _ =>
      limiter.withPermit {
        val now = inFlight.incrementAndGet()
        maxInFlight.accumulateAndGet(now, math.max)
        runtime.sleep(20.millis).map { _ =>
          inFlight.decrementAndGet()
          ()
        }
      }
    }
    run(Future.sequence(tasks))
    maxInFlight.get shouldBe 2
  }
