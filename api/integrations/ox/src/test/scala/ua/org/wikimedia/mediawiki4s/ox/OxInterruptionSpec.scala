package ua.org.wikimedia.mediawiki4s.ox

import ua.org.wikimedia.mediawiki4s.title.{Category, PageTitle}
import _root_.ox.{CancellableFork, Ox, fork, forkCancellable, forkDiscard, supervised, timeout}
import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.util.concurrent.{CountDownLatch, Executors, TimeUnit}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.concurrent.duration.*
import sttp.client4.{DefaultSyncBackend, UriContext}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.{Wiki, WikiConfig}
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ApiRuntime, Cell, Limiter}
import ua.org.wikimedia.mediawiki4s.model.PurgeResult
import ua.org.wikimedia.mediawiki4s.modules.{CategoryMembers, Purge}
import ua.org.wikimedia.mediawiki4s.ox.syntax.*
import ua.org.wikimedia.mediawiki4s.testkit.{Fixtures, Reply, ScriptedBackend, Step, TestWiki}

/** How ox cancels a fork, by interrupting its thread, against the blocking runtime: whatever the
  * cancelled flow or call held (a limiter permit, the write slot) is released, no request is sent
  * after the cancel, and the same `Wiki` goes on working. Every wait is a latch, bounded so that a
  * broken case fails instead of hanging: a wait on a gate by its own timeout, a request after a
  * cancel by ox's `timeout`, and the cancel itself by a watchdog (`cancelWithin`).
  */
class OxInterruptionSpec extends AnyFlatSpec with Matchers:

  private val config: WikiConfig =
    TestWiki.config.copy(maxConcurrent = 1, writeInterval = Duration.Zero)

  private val membersParams = Seq(
    "action" -> "query",
    "list" -> "categorymembers",
    "cmtitle" -> "Category:Test",
    "cmlimit" -> "max"
  )
  private def membersStep(reply: Reply) = Step.api(membersParams*)(reply)
  private val page1 = Reply.fixture("/categorymembers", "page1")

  /** The plain request of every case, and its step. */
  private val plain = ApiRequest("query")
  private val plainStep = Step.api("action" -> "query")(Reply.json("{}"))

  private def members(wiki: Wiki[Identity]) = wiki.pager(CategoryMembers(Category("Test"))).flow

  private def awaitOpen(latch: CountDownLatch, what: String): Unit =
    assert(latch.await(5, TimeUnit.SECONDS), s"timed out waiting until $what")

  /** `body`, failed with ox's `TimeoutException` if it does not end within 5 s (a leaked permit).
    */
  private def bounded[A](body: => A): A = timeout(5.seconds)(body)

  private def interrupted(result: Either[Throwable, ?]) =
    result.left.toOption.map(_.getClass) shouldBe Some(classOf[InterruptedException])

  /** Cancels `running` and waits until it ends. A fork that ignored the interrupt would make that
    * wait last for good, so a watchdog opens `gate` (what the fork is held by) once 5 s pass
    * without the cancel returning; the fork can then end, and the case fails here instead of
    * hanging.
    */
  private def cancelWithin(running: CancellableFork[?], gate: CountDownLatch)(using
      Ox
  ): Either[Throwable, Any] =
    val returned = new CountDownLatch(1)
    val freed = new AtomicBoolean(false)
    forkDiscard {
      if !returned.await(5, TimeUnit.SECONDS) then
        freed.set(true)
        gate.countDown()
    }
    val result = running.cancel()
    returned.countDown()
    assert(!freed.get, "cancel did not stop the fork: it ended only once its gate was opened")
    result

  /** The blocking runtime, except that `sleep` opens `sleeping` and then waits on `wake`, which
    * only an interrupt (or a watchdog) ends.
    */
  private final class StuckSleep extends ApiRuntime[Identity]:
    private val underlying = ApiRuntime.identityRuntime
    val sleeping = new CountDownLatch(1)
    val wake = new CountDownLatch(1) // opened only by a watchdog
    def sleep(duration: FiniteDuration): Identity[Unit] =
      sleeping.countDown()
      wake.await()
    def monotonic: Identity[FiniteDuration] = underlying.monotonic
    override def cancelsByInterrupt: Boolean = underlying.cancelsByInterrupt
    def unsafeCell[A](initial: A): Cell[Identity, A] = underlying.unsafeCell(initial)
    def unsafeLimiter(permits: Int): Limiter[Identity] = underlying.unsafeLimiter(permits)
    def loop[S, B](initial: S)(step: S => Identity[Either[S, B]]): Identity[B] =
      underlying.loop(initial)(step)

  /** The blocking runtime, except that once `armed`, a caller of any limiter's `withPermit` opens
    * `arrived` just before it asks the limiter for a permit. An interrupt that comes before the
    * permit is asked for ends the wait as well: `Semaphore.acquire` throws at once.
    */
  private final class LimiterArrival extends ApiRuntime[Identity]:
    private val underlying = ApiRuntime.identityRuntime
    val armed = new AtomicBoolean(false)
    val arrived = new CountDownLatch(1)
    def sleep(duration: FiniteDuration): Identity[Unit] = underlying.sleep(duration)
    def monotonic: Identity[FiniteDuration] = underlying.monotonic
    override def cancelsByInterrupt: Boolean = underlying.cancelsByInterrupt
    def unsafeCell[A](initial: A): Cell[Identity, A] = underlying.unsafeCell(initial)
    def unsafeLimiter(permits: Int): Limiter[Identity] =
      val limiter = underlying.unsafeLimiter(permits)
      new Limiter[Identity]:
        def withPermit[A](fa: => Identity[A]): Identity[A] =
          if armed.get then arrived.countDown()
          limiter.withPermit(fa)
    def loop[S, B](initial: S)(step: S => Identity[Either[S, B]]): Identity[B] =
      underlying.loop(initial)(step)

  "a cancelled flow" should "release the permit when cancelled while a reply is held" in {
    val script = ScriptedBackend.sync(membersStep(page1), plainStep)
    val held = HeldBackend(script, holdFirst = 1)
    val wiki = Wiki(config, held)
    supervised {
      val running = forkCancellable(members(wiki).runToList())
      awaitOpen(held.entered, "the reply is held")
      interrupted(cancelWithin(running, held.release))
    }
    bounded(wiki.request(plain)).body shouldBe ujson.Obj()
    script.assertExhausted()
  }

  it should "give up waiting for a permit when cancelled, and send nothing" in {
    val script = ScriptedBackend.sync(plainStep, plainStep)
    val held = HeldBackend(script, holdFirst = 1)
    val runtime = LimiterArrival()
    val wiki = Wiki(config, held)(using runtime)
    supervised {
      // the first request takes the only permit and keeps it while its reply is held
      val holder = fork(wiki.request(plain))
      awaitOpen(held.entered, "the first reply is held")
      runtime.armed.set(true)
      val waiting = forkCancellable(members(wiki).runToList())
      awaitOpen(runtime.arrived, "the flow asks for a permit")
      interrupted(cancelWithin(waiting, held.release))
      held.release.countDown()
      bounded(holder.join()).body shouldBe ujson.Obj()
    }
    // the second step answers this request: the cancelled flow sent nothing
    bounded(wiki.request(plain)).body shouldBe ujson.Obj()
    script.assertExhausted()
  }

  it should "stop a retry wait when cancelled, and not send the retry" in {
    val script = ScriptedBackend.sync(membersStep(Reply.status(429)), plainStep)
    val runtime = StuckSleep()
    val wiki = Wiki(config, script)(using runtime)
    supervised {
      val running = forkCancellable(members(wiki).runToList())
      awaitOpen(runtime.sleeping, "the retry wait starts")
      interrupted(cancelWithin(running, runtime.wake))
    }
    script.sent should have size 1
    bounded(wiki.request(plain)).body shouldBe ujson.Obj()
    script.assertExhausted()
  }

  "a cancelled write" should "release the write slot" in {
    val purged =
      Reply.json("""{"batchcomplete":true,"purge":[{"ns":0,"title":"Example one","purged":""}]}""")
    val purgeStep = Step.api("action" -> "purge", "titles" -> "Example one")(purged)
    val script = ScriptedBackend.sync(purgeStep, purgeStep)
    val held = HeldBackend(script, holdFirst = 1)
    val wiki = Wiki(config.copy(anonymousWrites = true), held)
    val purge = Purge.titles(Seq(PageTitle("Example one")))
    supervised {
      val running = forkCancellable(wiki.call(purge))
      awaitOpen(held.entered, "the write's reply is held")
      interrupted(cancelWithin(running, held.release))
    }
    bounded(wiki.call(purge)) shouldBe a[PurgeResult.Purged]
    script.assertExhausted()
  }

  "a cancelled flow on the sync backend" should "stop its request and send no retry" in {
    val body = Fixtures.load("/categorymembers", "page1").getBytes(StandardCharsets.UTF_8)
    val requests = new AtomicInteger(0)
    val entered = new CountDownLatch(1)
    val release = new CountDownLatch(1)
    val server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0)
    val handlers = Executors.newCachedThreadPool()
    server.setExecutor(handlers)
    server.createContext(
      "/",
      exchange =>
        try
          requests.incrementAndGet()
          entered.countDown()
          release.await()
          exchange.getResponseHeaders.add("Content-Type", "application/json; charset=utf-8")
          exchange.sendResponseHeaders(200, body.length.toLong)
          exchange.getResponseBody.write(body)
        catch case _: IOException => () // the cancelled client has gone
        finally exchange.close()
    )
    server.start()
    val backend = DefaultSyncBackend()
    try
      val endpoint = uri"http://127.0.0.1:${server.getAddress.getPort}/api.php"
      val wiki = Wiki(config.copy(endpoint = endpoint), backend)
      supervised {
        val running = forkCancellable(members(wiki).runToList())
        awaitOpen(entered, "the server holds the request")
        interrupted(cancelWithin(running, release))
      }
      requests.get shouldBe 1
      release.countDown()
      // the same Wiki goes on working: the permit was released
      bounded(wiki.request(plain)).body("continue")("cmcontinue").str shouldBe "page|TOKEN123|456"
      requests.get shouldBe 2
    finally
      release.countDown()
      backend.close()
      server.stop(0)
      handlers.shutdownNow()
  }
