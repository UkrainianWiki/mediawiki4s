package ua.org.wikimedia.mediawiki4s.api

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.monad.MonadError
import scala.concurrent.duration.*

/** Cases every `ApiRuntime` instance must pass; each instance's spec extends this. */
abstract class ApiRuntimeBehaviours[F[_]] extends AnyFlatSpec with Matchers:

  def runtime: ApiRuntime[F]
  def monad: MonadError[F]

  /** Runs the effect and rethrows its failure. */
  def run[A](fa: => F[A]): A

  "loop" should "run 100000 steps without growing the stack" in {
    run(runtime.loop(0)(i => monad.unit(if i < 100000 then Left(i + 1) else Right(i)))) shouldBe
      100000
  }

  "unsafeCell" should "apply modify and return its result" in {
    val cell = runtime.unsafeCell(1)
    run(cell.modify(a => (a + 1, a))) shouldBe 1
    run(cell.get) shouldBe 2
  }

  "unsafeLimiter" should "release its permit after a failure" in {
    val limiter = runtime.unsafeLimiter(1)
    an[IllegalStateException] should be thrownBy
      run(limiter.withPermit(monad.error[Int](new IllegalStateException("x"))))
    an[IllegalStateException] should be thrownBy
      run(limiter.withPermit[Int](throw new IllegalStateException("y")))
    run(limiter.withPermit(monad.unit(7))) shouldBe 7
  }

  "sleep" should "wait at least the duration by the monotonic clock" in {
    val before = run(runtime.monotonic)
    run(runtime.sleep(30.millis))
    val after = run(runtime.monotonic)
    (after - before) should be >= 30.millis
  }
