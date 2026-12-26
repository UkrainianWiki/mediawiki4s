package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.{ConcurrentLinkedQueue, CountDownLatch, TimeUnit}

import scala.jdk.CollectionConverters.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class SizeQuestionsSpec extends AnyFlatSpec with Matchers:

  import Example.Commons

  private val Limit = Duration.ofSeconds(20)
  private val Tidying = Duration.ofMillis(50)
  private val Size = CategorySize(3, 2)

  "The questions about the sizes" should "tell nothing once they are closed, whatever comes" in {
    val (asked, open) = (CountDownLatch(1), CountDownLatch(1))
    val told = ConcurrentLinkedQueue[CategorySizes]()
    val questions =
      SizeQuestions.asking(Map(Commons -> Vector("Example")), told.add(_): Unit) { (_, titles) =>
        asked.countDown()
        // It answers in spite of the interrupt, as a read that swallows one would.
        try open.await()
        catch case _: InterruptedException => ()
        titles.map(_ -> Size).toMap
      }
    try
      asked.await()
      questions.begin(Duration.ZERO)
      questions.close()
      open.countDown()
      questions.allAnswered(Limit) shouldBe true
      withClue("the answer is taken: ")(
        questions.known shouldBe CategorySizes(Map((Commons, "Example") -> Size))
      )
      told.asScala.toVector shouldBe Vector(CategorySizes.Unknown)
    finally open.countDown()
  }

  they should "take what a wiki answers while another does not" in {
    val (hangs, told) = (CountDownLatch(1), ConcurrentLinkedQueue[CategorySizes]())
    val came = CountDownLatch(1)
    val wikis = Map(Commons -> Vector("Example"), "uk.wikipedia" -> Vector("Slow"))
    val questions = SizeQuestions.asking(
      wikis,
      sizes =>
        told.add(sizes): Unit
        if sizes.known.nonEmpty then came.countDown()
    ) { (wiki, titles) =>
      if wiki != Commons then hangs.await()
      titles.map(_ -> Size).toMap
    }
    try
      questions.begin(Duration.ZERO)
      came.await(Limit.toSeconds, TimeUnit.SECONDS) shouldBe true
      told.asScala.last shouldBe CategorySizes(Map((Commons, "Example") -> Size))
      questions.allAnswered(Duration.ZERO) shouldBe false
    finally questions.close()
  }

  they should "be over once they are closed, those that an interrupt ends" in {
    val (asked, hangs) = (CountDownLatch(1), CountDownLatch(1))
    val isOver = AtomicBoolean(false)
    val questions = SizeQuestions.asking(Map(Commons -> Vector("Example")), _ => ()) { (_, _) =>
      asked.countDown()
      try
        hangs.await()
        Map.empty
      finally
        // What it does after the interrupt takes a moment too.
        Thread.interrupted(): Unit
        Thread.sleep(Tidying.toMillis)
        isOver.set(true)
    }
    asked.await()
    questions.close()
    isOver.get shouldBe true
  }
