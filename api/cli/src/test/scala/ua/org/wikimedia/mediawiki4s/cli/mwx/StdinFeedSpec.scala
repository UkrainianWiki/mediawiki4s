package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.io.IOException
import java.io.UncheckedIOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class StdinFeedSpec extends AnyFlatSpec with Matchers:

  private val JoinMillis = 10000L

  /** Gives `A`, then at its second `hasNext` runs `blocking` (it records its thread and counts down
    * `blocked`) and waits on `release`.
    */
  private final class Blocking(onBlock: () => Unit):
    val release = CountDownLatch(1)
    val blocked = CountDownLatch(1)
    val thread = AtomicReference[Thread]()
    private var handed = false // scalafix:ok DisableSyntax.var
    val lines: Iterator[String] = new Iterator[String]:
      def hasNext: Boolean =
        if !handed then true
        else
          thread.set(Thread.currentThread())
          onBlock()
          blocked.countDown()
          release.await()
          false
      def next(): String =
        handed = true
        "A"

  "StdinFeed" should "hand over the lines in order, then end" in {
    val feed = StdinFeed(Iterator("A", "B"), () => false)
    try feed.toVector shouldBe Vector("A", "B")
    finally feed.close()
  }

  it should "end when a stop comes while the lines block" in {
    val stop = AtomicBoolean(false)
    val blocking = Blocking(() => stop.set(true))
    val feed = StdinFeed(blocking.lines, () => stop.get)
    try
      feed.next() shouldBe "A"
      feed.hasNext shouldBe false
    finally
      blocking.release.countDown()
      feed.close()
  }

  it should "let its thread go when closed" in {
    val blocking = Blocking(() => ())
    val feed = StdinFeed(blocking.lines, () => false)
    try
      feed.next() shouldBe "A"
      val waiting = Thread(() => { feed.hasNext; () })
      waiting.setDaemon(true)
      waiting.start()
      blocking.blocked.await()
      feed.close()
      val reader = blocking.thread.get
      reader.join(JoinMillis)
      reader.isAlive shouldBe false
      waiting.join(JoinMillis)
      waiting.isAlive shouldBe false
    finally blocking.release.countDown()
  }

  it should "rethrow a failure of the lines" in {
    val failure = UncheckedIOException(IOException("closed"))
    val lines = new Iterator[String]:
      def hasNext: Boolean = throw failure
      def next(): String = throw failure
    val feed = StdinFeed(lines, () => false)
    try the[UncheckedIOException] thrownBy feed.hasNext shouldBe failure
    finally feed.close()
  }
