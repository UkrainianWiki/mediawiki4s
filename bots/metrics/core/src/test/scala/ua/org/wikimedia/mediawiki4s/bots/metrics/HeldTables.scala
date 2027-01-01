package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.util.concurrent.{CountDownLatch, TimeUnit}

import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.WikiTables
import ua.org.wikimedia.mediawiki4s.replicas.{Page, ReplicaError}
import ua.org.wikimedia.mediawiki4s.title.{CategoryName, Namespace}

/** The replica `under`, where the question about the category `held` waits until an interrupt ends
  * it, as a lookup's does; that about the category `failing` fails once the other waits.
  */
private[metrics] final class HeldTables(
    under: WikiTables,
    held: String,
    failing: Option[String] = None
) extends WikiTables:
  import HeldTables.LimitSeconds

  export under.{members as _, *}

  private val asked = CountDownLatch(1)
  private val cut = CountDownLatch(1)

  /** Whether the question that waits has come. */
  def isAsked: Boolean = asked.await(LimitSeconds, TimeUnit.SECONDS)

  /** Whether an interrupt has ended it. */
  def isCut: Boolean = cut.await(LimitSeconds, TimeUnit.SECONDS)

  def members(category: CategoryName): Vector[Page] = gated(category)(under.members(category))

  def members(category: CategoryName, namespace: Namespace): Vector[Page] =
    gated(category)(under.members(category, namespace))

  private def gated(category: CategoryName)(answer: => Vector[Page]): Vector[Page] =
    if category.value == held then
      asked.countDown()
      try CountDownLatch(1).await()
      catch
        case error: InterruptedException =>
          cut.countDown()
          throw error
    else if failing.contains(category.value) then
      isAsked: Unit
      throw ReplicaError.Lost("the members of a category")
    answer

private object HeldTables:
  private val LimitSeconds = 20L
