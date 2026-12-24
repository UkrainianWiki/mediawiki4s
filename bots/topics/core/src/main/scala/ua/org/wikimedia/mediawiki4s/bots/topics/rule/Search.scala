package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicReference

import scala.concurrent.duration.FiniteDuration

/** Watches one run of the rule named `rule`: its time, and whether one of its threads has failed.
  */
private[rule] final class Watch(rule: String, limit: FiniteDuration):

  private val start = System.nanoTime()
  private val failed = AtomicReference(Option.empty[Throwable])

  /** Has the run end with `error`, unless something else ended it before. */
  def fail(error: Throwable): Unit = failed.compareAndSet(None, Some(error)): Unit

  /** What ended the run. */
  def failure: Option[Throwable] = failed.get

  /** Fails when the run is to end: another thread has failed, this one is interrupted, or the time
    * is over.
    */
  def check(): Unit =
    if failure.isDefined then throw CancellationException()
    if Thread.interrupted() then throw InterruptedException()
    if System.nanoTime() - start > limit.toNanos then throw RuleTimeout(rule)

/** One thread's search for a solution: the values of the variables, each at its variable's place. A
  * category is its number in the graph ([[Search.NoCategory]] for a topic that is not there), an
  * item and a number their own, and a text the category whose name it is, since only `rdfs:label`
  * gives a variable a text.
  */
private[rule] final class Search(watch: Watch, variables: Int):

  val values: Array[Long] = new Array[Long](variables)

  // What was done since the watch was last asked.
  private var spent = 0 // scalafix:ok DisableSyntax.var

  /** Counts `work` lookups or characters, and asks the watch every few thousand. */
  def spend(work: Int): Unit =
    spent += work
    if spent >= Search.CheckedAfter then
      spent = 0
      watch.check()

private[rule] object Search:

  /** A category that no fact is about, and a text that is no category's name. */
  val NoCategory: Long = -1

  private val CheckedAfter = 4096
