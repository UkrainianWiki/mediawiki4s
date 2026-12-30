package ua.org.wikimedia.mediawiki4s.cats

import _root_.cats.effect.IO
import _root_.cats.syntax.all.*
import java.util.concurrent.atomic.AtomicInteger
import scala.concurrent.duration.*
import ua.org.wikimedia.mediawiki4s.CatsEffectTestHelpers
import ua.org.wikimedia.mediawiki4s.api.{ApiRuntime, ApiRuntimeBehaviours}
import ua.org.wikimedia.mediawiki4s.cats.syntax.given

class CatsRuntimeSpec extends ApiRuntimeBehaviours[IO] with CatsEffectTestHelpers:

  val runtime: ApiRuntime[IO] = summon[ApiRuntime[IO]]

  "unsafeLimiter" should "never run more than its permits at once" in {
    val limiter = runtime.unsafeLimiter(2)
    val inFlight = new AtomicInteger(0)
    val maxInFlight = new AtomicInteger(0)
    val tasks = List.fill(8) {
      limiter.withPermit {
        val now = inFlight.incrementAndGet()
        maxInFlight.accumulateAndGet(now, math.max)
        runtime.sleep(20.millis).map { _ =>
          inFlight.decrementAndGet()
          ()
        }
      }
    }
    run(tasks.parSequence_)
    maxInFlight.get shouldBe 2

    // a cancelled holder gives its permit back
    val single = runtime.unsafeLimiter(1)
    run(single.withPermit(IO.never[Int]).timeout(50.millis).attempt).isLeft shouldBe true
    run(single.withPermit(IO(7)).timeout(1.second)) shouldBe 7
  }
