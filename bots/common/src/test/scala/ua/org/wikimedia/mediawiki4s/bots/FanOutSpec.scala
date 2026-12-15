package ua.org.wikimedia.mediawiki4s.bots

import java.util.concurrent.{CountDownLatch, LinkedBlockingQueue, Semaphore, TimeUnit}
import java.util.concurrent.atomic.AtomicInteger
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*

/** The gates are observable: a job waits on a latch or a permit the test gives, never on a clock. A
  * latch's timeout only keeps a broken run from hanging; a passing run never reaches it.
  */
class FanOutSpec extends AnyFlatSpec with Matchers:

  private val Patience = 30L

  /** How long a step that must not happen is waited for, in milliseconds. */
  private val Quiet = 100L
  private def sites(n: Int): Vector[Site] =
    Vector.tabulate(n)(i => Site(s"w$i", uri"http://localhost/w$i/api.php"))

  "FanOut.run" should "run every site at once without a cap" in {
    val all = sites(5)
    val started = CountDownLatch(5)
    val out = FanOut.run(all, None) { _ =>
      started.countDown()
      // Returns only once all five jobs have started, so all five were running together.
      started.await(Patience, TimeUnit.SECONDS)
    }
    out shouldBe all.map(_ -> Right(true))
  }

  it should "run at most n sites at once with Some(n)" in {
    val all = sites(5)
    val running = AtomicInteger(0)
    val most = AtomicInteger(0)
    val began = LinkedBlockingQueue[String]()
    val release = Semaphore(0)
    val done = LinkedBlockingQueue[Vector[(Site, Either[Throwable, String])]]()
    Thread.ofVirtual().start { () =>
      done.put(FanOut.run(all, Some(2)) { site =>
        most.accumulateAndGet(running.incrementAndGet(), math.max)
        began.put(site.id)
        release.acquire()
        running.decrementAndGet()
        site.id
      })
    }
    def next() = Option(began.poll(Patience, TimeUnit.SECONDS)).getOrElse(fail("no job began"))
    // Two jobs hold their slots; each further job begins only after the test lets one end.
    val first = Vector(next(), next())
    running.get shouldBe 2
    val rest = (3 to 5).map { _ =>
      release.release()
      next()
    }
    release.release(2)
    val out = Option(done.poll(Patience, TimeUnit.SECONDS)).getOrElse(fail("the run did not end"))
    most.get shouldBe 2
    (first ++ rest).sorted shouldBe all.map(_.id)
    out shouldBe all.map(s => s -> Right(s.id))
  }

  it should "keep a job's exception with its site, in the order of the sites" in {
    val all = sites(3)
    val boom = IllegalStateException("x")
    val out = FanOut.run(all, Some(1))(s => if s.id == "w1" then throw boom else s.id.length)
    out shouldBe Vector(all(0) -> Right(2), all(1) -> Left(boom), all(2) -> Right(2))
  }

  it should "refuse a cap below one" in {
    an[IllegalArgumentException] should be thrownBy FanOut.run(sites(1), Some(0))(_ => ())
  }

  "FanOut.each" should "return only once every job has ended when the caller is interrupted" in {
    val started = CountDownLatch(3)
    val never = CountDownLatch(1)
    val release = CountDownLatch(1)
    val ended = LinkedBlockingQueue[Int]()
    val done = LinkedBlockingQueue[Boolean]()
    val caller = Thread.ofVirtual().start { () =>
      val interrupted =
        try
          val _ = FanOut.each(Vector(0, 1, 2), None) { k =>
            started.countDown()
            // Each job outlives its interrupt until the test lets it end.
            try never.await()
            catch
              case _: InterruptedException =>
                release.await(Patience, TimeUnit.SECONDS)
                ended.put(k)
            k
          }
          false
        catch case _: InterruptedException => true
      done.put(interrupted)
    }
    started.await(Patience, TimeUnit.SECONDS) shouldBe true
    caller.interrupt()
    // While the jobs are still running, the call has not returned.
    Option(done.poll(Quiet, TimeUnit.MILLISECONDS)) shouldBe None
    release.countDown()
    Option(done.poll(Patience, TimeUnit.SECONDS)) shouldBe Some(true)
    ended.size shouldBe 3
  }

  it should "leave the other jobs running when one fails" in {
    val started = CountDownLatch(2)
    val failed = CountDownLatch(1)
    val boom = IllegalStateException("x")
    val out = FanOut.each(Vector(0, 1, 2), None) { k =>
      if k == 0 then
        started.await(Patience, TimeUnit.SECONDS)
        try throw boom
        finally failed.countDown()
      else
        started.countDown()
        // Ends only after job 0 has failed: a cancelled job would be interrupted here.
        failed.await(Patience, TimeUnit.SECONDS)
        k
    }
    out shouldBe Vector(Left(boom), Right(1), Right(2))
  }

  it should "not hand a job's exception to the uncaught-exception handler" in {
    val seen = LinkedBlockingQueue[Throwable]()
    val before = Thread.getDefaultUncaughtExceptionHandler
    Thread.setDefaultUncaughtExceptionHandler((_, e) => seen.put(e))
    try
      val out = FanOut.each(Vector(0), None)(_ => throw IllegalStateException("x"))
      out.map(_.isLeft) shouldBe Vector(true)
      seen.isEmpty shouldBe true
    finally Thread.setDefaultUncaughtExceptionHandler(before)
  }

  "Parallel.threads" should "run every job at once and give the results in job order" in {
    val started = CountDownLatch(3)
    val jobs = Vector.tabulate(3)(i =>
      () =>
        started.countDown()
        if started.await(Patience, TimeUnit.SECONDS) then i else -1
    )
    Parallel.threads.all(jobs) shouldBe Vector(0, 1, 2)
  }

  it should "throw the first failure in job order once every job has ended" in {
    val ended = AtomicInteger(0)
    val jobs = Vector[() => Int](
      () => { ended.incrementAndGet(); 1 },
      () => { ended.incrementAndGet(); throw IllegalStateException("first") },
      () => { ended.incrementAndGet(); throw IllegalArgumentException("second") }
    )
    val e = the[IllegalStateException] thrownBy Parallel.threads.all(jobs)
    e.getMessage shouldBe "first"
    ended.get shouldBe 3
  }

  "Parallel.sequential" should "run the jobs one after another in order" in {
    val order = Vector.newBuilder[Int]
    val jobs = Vector.tabulate(3)(i => () => { order += i; i * 10 })
    Parallel.sequential.all(jobs) shouldBe Vector(0, 10, 20)
    order.result() shouldBe Vector(0, 1, 2)
  }
