package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.time.Duration
import java.util.concurrent.{ConcurrentLinkedQueue, CountDownLatch}

import scala.jdk.CollectionConverters.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class SizeQuestionsSpec extends AnyFlatSpec with Matchers:

  import Example.Commons

  private val Limit = Duration.ofSeconds(20)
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
