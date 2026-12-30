package ua.org.wikimedia.mediawiki4s.api

import java.util.concurrent.atomic.AtomicInteger
import sttp.monad.{IdentityMonad, MonadError}
import sttp.shared.Identity

class IdentityRuntimeSpec extends ApiRuntimeBehaviours[Identity]:

  def runtime: ApiRuntime[Identity] = ApiRuntime.identityRuntime
  def monad: MonadError[Identity] = IdentityMonad
  def run[A](fa: => Identity[A]): A = fa

  "unsafeLimiter" should "never run more than its permits at once" in {
    val limiter = runtime.unsafeLimiter(2)
    val inFlight = new AtomicInteger(0)
    val maxInFlight = new AtomicInteger(0)
    val threads = (1 to 8).map { _ =>
      new Thread(() =>
        limiter.withPermit {
          val now = inFlight.incrementAndGet()
          maxInFlight.accumulateAndGet(now, math.max)
          Thread.sleep(20)
          inFlight.decrementAndGet()
          ()
        }
      )
    }
    threads.foreach(_.start())
    threads.foreach(_.join())
    maxInFlight.get shouldBe 2
  }
