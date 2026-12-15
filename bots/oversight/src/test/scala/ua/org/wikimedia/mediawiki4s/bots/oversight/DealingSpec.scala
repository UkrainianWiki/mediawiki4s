package ua.org.wikimedia.mediawiki4s.bots.oversight

import java.util.concurrent.{CountDownLatch, LinkedBlockingQueue, TimeUnit}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** The gates are observable: a share waits on a latch the test opens, never on a clock. A latch's
  * timeout only keeps a broken run from hanging; a passing run never reaches it.
  */
class DealingSpec extends AnyFlatSpec with Matchers:

  private val Patience = 30L

  /** How long a step that must not happen is waited for, in milliseconds. */
  private val Quiet = 100L

  "Dealing.deal" should "let every share end before throwing the first failure" in {
    val seen = LinkedBlockingQueue[String]()
    val go = CountDownLatch(1)
    val thrown = LinkedBlockingQueue[Throwable]()
    val boom = IllegalStateException("worker 0")
    // Page 0 goes to worker 0, page 1 to worker 1.
    val items = Vector(0L, 1L)
    Thread.ofVirtual().start { () =>
      try
        val _ = Dealing.deal(Vector(0, 1), items)(Some(_)) { (worker, _) =>
          if worker == 0 then
            seen.put("failed")
            throw boom
          else
            try
              go.await(Patience, TimeUnit.SECONDS)
              seen.put("finished")
            catch case _: InterruptedException => seen.put("interrupted")
        }
      catch case e: Throwable => thrown.put(e)
    }
    Option(seen.poll(Patience, TimeUnit.SECONDS)) shouldBe Some("failed")
    // An interrupted worker 1 would show at once.
    Option(seen.poll(Quiet, TimeUnit.MILLISECONDS)) shouldBe None
    go.countDown()
    Option(seen.poll(Patience, TimeUnit.SECONDS)) shouldBe Some("finished")
    Option(thrown.poll(Patience, TimeUnit.SECONDS)) shouldBe Some(boom)
  }
