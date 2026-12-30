package ua.org.wikimedia.mediawiki4s.session

import java.io.IOException
import java.net.SocketException
import java.nio.channels.ClosedByInterruptException
import java.util.concurrent.{CountDownLatch, Executors, TimeUnit}
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}
import scala.collection.mutable.ListBuffer
import scala.concurrent.{Await, ExecutionContext, Future, Promise}
import scala.concurrent.duration.*
import scala.util.{Failure, Try}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.monad.{FutureMonad, IdentityMonad, MonadError}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.ApiError
import ua.org.wikimedia.mediawiki4s.api.{ApiRuntime, Cell, Limiter}

class TokenWalletSpec extends AnyFlatSpec with Matchers:

  /** The scope of every caller unless a case names another: generation 0, a user stored. */
  private val Scope0 = TokenWallet.Scope(0, user = true)

  /** A wallet with one fetch for every `get`. */
  private final class Fetching[F[_]](
      fetch: String => F[String],
      runtime: ApiRuntime[F],
      monad: MonadError[F]
  ):
    val wallet: TokenWallet[F] = new TokenWallet[F](runtime, monad)
    def get(tokenType: String, scope: TokenWallet.Scope = Scope0): F[String] =
      wallet.get(tokenType, scope)(fetch(tokenType))
    export wallet.{clear, invalidate}

  /** A wallet on `Identity` whose fetch records the types asked for and numbers the tokens. */
  private final class Fixture(fail: Int => Option[Throwable] = _ => None):
    val calls: ListBuffer[String] = ListBuffer.empty
    val wallet: Fetching[Identity] = new Fetching[Identity](
      tokenType => {
        calls += tokenType
        fail(calls.size).foreach(throw _)
        s"$tokenType-${calls.size}+\\"
      },
      ApiRuntime.identityRuntime,
      IdentityMonad
    )

  private def futureWallet(fetch: String => Future[String])(using
      ExecutionContext
  ): Fetching[Future] =
    new Fetching[Future](fetch, ApiRuntime.futureRuntime, new FutureMonad())

  /** Fails instead of hanging when the body deadlocks. */
  private def within[A](body: => A): A =
    Await.result(Future(body)(using ExecutionContext.global), 10.seconds)

  "get" should "fetch lazily, once per type" in {
    val fx = Fixture()
    fx.calls shouldBe empty
    fx.wallet.get("csrf") shouldBe "csrf-1+\\"
    fx.wallet.get("csrf") shouldBe "csrf-1+\\"
    fx.wallet.get("rollback") shouldBe "rollback-2+\\"
    fx.calls shouldBe Vector("csrf", "rollback")
  }

  "invalidate" should "forget a token only while it is the stale one" in {
    val fx = Fixture()
    fx.wallet.get("csrf") shouldBe "csrf-1+\\"
    fx.wallet.invalidate("csrf", "other+\\")
    fx.wallet.get("csrf") shouldBe "csrf-1+\\"
    fx.calls shouldBe Vector("csrf")
    fx.wallet.invalidate("csrf", "csrf-1+\\")
    fx.wallet.get("csrf") shouldBe "csrf-2+\\"
    fx.wallet.invalidate("csrf", "csrf-1+\\")
    fx.wallet.get("csrf") shouldBe "csrf-2+\\"
    fx.calls shouldBe Vector("csrf", "csrf")
  }

  it should "leave other token types alone" in {
    val fx = Fixture()
    fx.wallet.get("csrf")
    fx.wallet.get("rollback")
    fx.wallet.invalidate("csrf", "csrf-1+\\")
    fx.wallet.get("rollback") shouldBe "rollback-2+\\"
    fx.calls shouldBe Vector("csrf", "rollback")
  }

  "clear" should "forget every token" in {
    val fx = Fixture()
    fx.wallet.get("csrf")
    fx.wallet.get("rollback")
    fx.wallet.clear
    fx.wallet.get("csrf") shouldBe "csrf-3+\\"
    fx.wallet.get("rollback") shouldBe "rollback-4+\\"
    fx.calls shouldBe Vector("csrf", "rollback", "csrf", "rollback")
  }

  "get" should "not cache a failed fetch" in {
    val boom = ApiError("readapidenied", "x")
    val fx = Fixture(call => Option.when(call == 1)(boom))
    the[ApiError] thrownBy fx.wallet.get("csrf") shouldBe boom
    fx.wallet.get("csrf") shouldBe "csrf-2+\\"
    fx.calls shouldBe Vector("csrf", "csrf")
  }

  it should "serve concurrent callers with one fetch" in {
    // `parasitic` runs every step on the calling thread, so all eight callers are queued on the
    // permit while the first one's fetch is pending, whatever the scheduling.
    given ExecutionContext = ExecutionContext.parasitic
    val fetchCount = AtomicInteger(0)
    val token = Promise[String]()
    val wallet = futureWallet { _ =>
      fetchCount.incrementAndGet()
      token.future
    }
    val results = Vector.fill(8)(wallet.get("csrf"))
    fetchCount.get shouldBe 1
    results.exists(_.isCompleted) shouldBe false
    token.success("csrf-1+\\")
    Await.result(Future.sequence(results), 10.seconds) shouldBe Vector.fill(8)("csrf-1+\\")
    fetchCount.get shouldBe 1
    Await.result(wallet.get("csrf"), 10.seconds) shouldBe "csrf-1+\\"
    fetchCount.get shouldBe 1
  }

  it should "give a failed fetch to every caller waiting for it, and fetch again afterwards" in {
    // `parasitic` runs every step on the calling thread, so all three callers are waiting for the
    // one fetch before it fails, whatever the scheduling.
    given ExecutionContext = ExecutionContext.parasitic
    val boom = ApiError("readapidenied", "x")
    val fetchCount = AtomicInteger(0)
    val first = Promise[String]()
    val wallet = futureWallet { _ =>
      fetchCount.incrementAndGet()
      if fetchCount.get == 1 then first.future else Future.successful(s"csrf-${fetchCount.get}+\\")
    }
    val results = Vector.fill(3)(wallet.get("csrf"))
    fetchCount.get shouldBe 1
    results.exists(_.isCompleted) shouldBe false
    first.failure(boom)
    results.foreach { result =>
      the[ApiError] thrownBy Await.result(result, 10.seconds) shouldBe boom
    }
    fetchCount.get shouldBe 1
    Await.result(wallet.get("csrf"), 10.seconds) shouldBe "csrf-2+\\"
    fetchCount.get shouldBe 2
  }

  it should "give a failed fetch to every waiting caller on Identity too" in {
    // Each caller reads the cell before it asks for the permit; the fetch fails only once all of
    // them have asked, so every caller saw the token absent before the failure was recorded.
    val callers = 3
    val asked = new CountDownLatch(callers)
    val runtime = new ApiRuntime[Identity]:
      private val underlying = ApiRuntime.identityRuntime
      def sleep(duration: FiniteDuration): Identity[Unit] = underlying.sleep(duration)
      def monotonic: Identity[FiniteDuration] = underlying.monotonic
      override def cancelsByInterrupt: Boolean = underlying.cancelsByInterrupt
      def unsafeCell[A](initial: A): Cell[Identity, A] = underlying.unsafeCell(initial)
      def loop[S, B](initial: S)(step: S => Identity[Either[S, B]]): Identity[B] =
        underlying.loop(initial)(step)
      def unsafeLimiter(permits: Int): Limiter[Identity] =
        val limiter = underlying.unsafeLimiter(permits)
        new Limiter[Identity]:
          def withPermit[A](fa: => Identity[A]): Identity[A] =
            asked.countDown()
            limiter.withPermit(fa)
    val boom = ApiError("readapidenied", "x")
    val fetchCount = new AtomicInteger(0)
    val wallet = new Fetching[Identity](
      _ => {
        fetchCount.incrementAndGet()
        if !asked.await(10, TimeUnit.SECONDS) then fail("the callers never asked for the permit")
        throw boom
      },
      runtime,
      IdentityMonad
    )
    val pool = Executors.newFixedThreadPool(callers)
    try
      given ExecutionContext = ExecutionContext.fromExecutor(pool)
      val results = Vector.fill(callers)(Future(wallet.get("csrf")))
      results.foreach { result =>
        Await.ready(result, 10.seconds).value shouldBe Some(Failure(boom))
      }
      fetchCount.get shouldBe 1
    finally pool.shutdownNow()
  }

  "a failed fetch" should "be given only to the callers of the scope it was fetched in" in {
    // `parasitic`: the three callers queue on the permit while the first fetch is pending.
    given ExecutionContext = ExecutionContext.parasitic
    val boom = ApiError("assertuserfailed", "x")
    val failing = Promise[String]()
    val fetches = ListBuffer.empty[TokenWallet.Scope]
    val wallet = new TokenWallet[Future](ApiRuntime.futureRuntime, new FutureMonad())
    def get(scope: TokenWallet.Scope, result: => Future[String]) =
      wallet.get("csrf", scope) {
        fetches += scope
        result
      }
    val earlier = TokenWallet.Scope(0, user = true)
    val sameGenerationNoUser = TokenWallet.Scope(1, user = false)
    val later = TokenWallet.Scope(1, user = true)
    val first = get(earlier, failing.future)
    val sameScope = get(earlier, Future.successful("unused+\\"))
    val beforeUser = get(sameGenerationNoUser, Future.successful("csrf-1+\\"))
    val other = get(later, Future.successful("csrf-2+\\"))
    failing.failure(boom)
    the[ApiError] thrownBy Await.result(first, 10.seconds) shouldBe boom
    the[ApiError] thrownBy Await.result(sameScope, 10.seconds) shouldBe boom
    Await.result(beforeUser, 10.seconds) shouldBe "csrf-1+\\"
    // A token is the session's: the generation's caller with a user stored takes it.
    Await.result(other, 10.seconds) shouldBe "csrf-1+\\"
    fetches shouldBe Vector(earlier, sameGenerationNoUser)
  }

  "a cached token" should "be given only to callers of the generation it was fetched in" in {
    val fx = Fixture()
    fx.wallet.get("csrf", TokenWallet.Scope(0, user = true)) shouldBe "csrf-1+\\"
    fx.wallet.get("csrf", TokenWallet.Scope(1, user = false)) shouldBe "csrf-2+\\"
    fx.wallet.get("csrf", TokenWallet.Scope(1, user = true)) shouldBe "csrf-2+\\"
    fx.wallet.get("csrf", TokenWallet.Scope(0, user = true)) shouldBe "csrf-3+\\"
    fx.calls shouldBe Vector("csrf", "csrf", "csrf")
  }

  "a declined fetch" should "fail its caller only, record nothing and let a waiting caller fetch" in {
    // `parasitic` runs every step on the calling thread, so the second caller waits for the permit
    // while the first one's fetch is pending.
    given ExecutionContext = ExecutionContext.parasitic
    val wallet = new TokenWallet[Future](ApiRuntime.futureRuntime, new FutureMonad())
    val declining = Promise[String]()
    val fetchCount = AtomicInteger(0)
    val first = wallet.get("csrf", Scope0)(declining.future)
    val second = wallet.get("csrf", Scope0) {
      fetchCount.incrementAndGet()
      Future.successful("csrf-2+\\")
    }
    second.isCompleted shouldBe false
    declining.failure(new TokenWallet.Declined)
    a[TokenWallet.Declined] should be thrownBy Await.result(first, 10.seconds)
    Await.result(second, 10.seconds) shouldBe "csrf-2+\\"
    fetchCount.get shouldBe 1
  }

  "a fetch that an interrupt failed" should "fail its caller only, record nothing and let a waiting caller fetch" in {
    // The cancelled caller's failure has an interrupt in its cause chain, as a socket closed by an
    // interrupt does; the waiting caller was not cancelled and fetches for itself.
    given ExecutionContext = ExecutionContext.parasitic
    val wallet = new TokenWallet[Future](ApiRuntime.futureRuntime, new FutureMonad())
    val cancelled = Promise[String]()
    val fetchCount = AtomicInteger(0)
    val first = wallet.get("csrf", Scope0)(cancelled.future)
    val second = wallet.get("csrf", Scope0) {
      fetchCount.incrementAndGet()
      Future.successful("csrf-2+\\")
    }
    second.isCompleted shouldBe false
    val closed = new IOException(new ClosedByInterruptException)
    cancelled.failure(closed)
    Await.ready(first, 10.seconds).value shouldBe Some(Failure(closed))
    Await.result(second, 10.seconds) shouldBe "csrf-2+\\"
    fetchCount.get shouldBe 1
  }

  it should "not reach a waiting caller when it failed while its thread was interrupted" in {
    // A virtual thread's socket read ends with a plain SocketException and the interrupt flag
    // still set. The second caller asks for the permit while the first one's fetch runs.
    val asked = new CountDownLatch(2)
    val runtime = new ApiRuntime[Identity]:
      private val underlying = ApiRuntime.identityRuntime
      def sleep(duration: FiniteDuration): Identity[Unit] = underlying.sleep(duration)
      def monotonic: Identity[FiniteDuration] = underlying.monotonic
      override def cancelsByInterrupt: Boolean = underlying.cancelsByInterrupt
      def unsafeCell[A](initial: A): Cell[Identity, A] = underlying.unsafeCell(initial)
      def loop[S, B](initial: S)(step: S => Identity[Either[S, B]]): Identity[B] =
        underlying.loop(initial)(step)
      def unsafeLimiter(permits: Int): Limiter[Identity] =
        val limiter = underlying.unsafeLimiter(permits)
        new Limiter[Identity]:
          def withPermit[A](fa: => Identity[A]): Identity[A] =
            asked.countDown()
            limiter.withPermit(fa)
    val closed = new SocketException("Closed by interrupt")
    val fetchCount = new AtomicInteger(0)
    val pool = Executors.newSingleThreadExecutor()
    given ExecutionContext = ExecutionContext.fromExecutor(pool)
    val second = AtomicReference[Future[String]](Future.never)
    lazy val wallet: Fetching[Identity] = new Fetching[Identity](
      _ =>
        if fetchCount.incrementAndGet() == 1 then
          second.set(Future(wallet.get("csrf")))
          if !asked.await(10, TimeUnit.SECONDS) then fail("the second caller never asked")
          Thread.currentThread().interrupt()
          throw closed
        else "csrf-2+\\",
      runtime,
      IdentityMonad
    )
    try
      val first =
        try Try(wallet.get("csrf"))
        finally Thread.interrupted()
      first shouldBe Failure(closed)
      Await.result(second.get, 10.seconds) shouldBe "csrf-2+\\"
      fetchCount.get shouldBe 2
    finally pool.shutdownNow()
  }

  "clear and invalidate" should "return at once when called from inside a fetch" in {
    // The fetch runs inside the wallet's permit, as a re-login during a token fetch does.
    val calls = AtomicInteger(0)
    lazy val wallet: Fetching[Identity] = new Fetching[Identity](
      tokenType => {
        calls.incrementAndGet()
        wallet.invalidate(tokenType, "csrf-0+\\")
        wallet.clear
        s"$tokenType-${calls.get}+\\"
      },
      ApiRuntime.identityRuntime,
      IdentityMonad
    )
    within(wallet.get("csrf")) shouldBe "csrf-1+\\"
    within(wallet.get("csrf")) shouldBe "csrf-1+\\"
    calls.get shouldBe 1
  }

  it should "return at once from inside a fetch on Future too" in {
    given ExecutionContext = ExecutionContext.global
    lazy val wallet: Fetching[Future] = futureWallet { tokenType =>
      wallet.clear.flatMap(_ => wallet.invalidate(tokenType, "csrf-0+\\")).map(_ => "csrf-1+\\")
    }
    Await.result(wallet.get("csrf"), 10.seconds) shouldBe "csrf-1+\\"
  }
