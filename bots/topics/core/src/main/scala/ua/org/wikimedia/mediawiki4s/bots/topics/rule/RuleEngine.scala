package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.{Callable, Executors}

import scala.annotation.tailrec
import scala.concurrent.duration.*
import scala.jdk.CollectionConverters.*
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{Facts, LinkSet, Once}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryNode, LinkId}

/** The rule named `rule` took longer than a rule may, 30 seconds. */
final case class RuleTimeout(rule: String)
    extends RuntimeException(s"the rule $rule was stopped: it took longer than a rule may")

/** Something else ended the run of the rule named `rule`: `cause`, which may be an `Error`, such as
  * the `StackOverflowError` of a pattern that `java.util.regex` goes too deep for. A text that a
  * rule makes too long ends it so too.
  */
final case class RuleFailed(rule: String, cause: Throwable)
    extends RuntimeException(s"the rule $rule failed: ${RuleFailed.reason(cause)}", cause)

object RuleFailed:
  private def reason(cause: Throwable): String = cause match
    case long: TextTooLong => long.getMessage
    case other             => other.getClass.getSimpleName

/** Runs rules on `facts`. A rule selects a link when its pattern has at least one solution with the
  * link's ends as `?parent` and `?child`, as SPARQL has it.
  *
  * For each link the clauses are searched depth first until one solution is found, in an order that
  * is fixed once for the rule ([[Planner]]). The links are cut into as many ranges as there are
  * processors, each a thread's of its own for the time of the run.
  *
  * What a path leads to from a constant, such as a tree of classes, is walked by the first run that
  * asks and kept for all the others. Several threads may run rules at once.
  */
final class RuleEngine private[topics] (facts: Facts, limit: FiniteDuration):

  /** An engine that gives a rule 30 seconds. */
  def this(facts: Facts) = this(facts, RuleEngine.Limit)

  private val graph = facts.graph
  private val closures: Closures = Once()
  private val paths = Paths(facts, closures)

  /** How many walks from a constant are kept. */
  private[rule] def closed: Int = closures.size

  /** The links that `rule` selects for `topic`. Without a topic, `?topic` is a category that no
    * fact is about and that equals only itself: `EXISTS` over it is false, `NOT EXISTS` true. A
    * rule that does not use it ([[Rule.usesTopic]]) selects the same links for every topic.
    *
    * It fails with [[RuleTimeout]] after 30 seconds, with an `InterruptedException` when the
    * calling thread is interrupted, and with [[RuleFailed]] when one of its threads fails for
    * another reason; no thread of the run is left behind.
    */
  def run(rule: Rule, topic: Option[CategoryNode]): LinkSet =
    val watch = started(rule)
    val places = placesOf(rule)
    val selects = planned(rule, places, watch)
    val words = new Array[Long](LinkSet.words(graph.links))

    def search(range: Range): Unit =
      val search = searching(places, watch, topic)
      val parent = places(RuleVocabulary.Parent)
      val child = places(RuleVocabulary.Child)

      def selected(link: LinkId): Boolean =
        search.spend(1)
        search.values(parent) = graph.parent(link).value
        search.values(child) = graph.child(link).value
        selects.holds(search)

      range.foreach { word =>
        val first = word * LinkSet.WordLinks
        val last = math.min(first + LinkSet.WordLinks, graph.links)
        @tailrec def bits(link: Int, found: Long): Long =
          if link == last then found
          else bits(link + 1, if selected(LinkId(link)) then found | (1L << link) else found)
        words(word) = bits(first, 0)
      }

    inThreads(rule.name, RuleEngine.ranges(words.length), watch)(search)
    LinkSet.ofWords(graph.links, words)

  /** Whether the clauses of `rule`, which say nothing of a link ([[Parts.topic]]), have a solution
    * for `topic`. It fails as [[run]] does.
    */
  def holds(rule: Rule, topic: Option[CategoryNode]): Boolean =
    val watch = started(rule)
    val places = placesOf(rule)
    val condition = planned(rule, places, watch)
    val held = AtomicBoolean()
    inThreads(rule.name, RuleEngine.Alone, watch) { _ =>
      held.set(condition.holds(searching(places, watch, topic)))
    }
    held.get

  private def started(rule: Rule): Watch =
    val watch = Watch(rule.name, limit)
    watch.check()
    watch

  /** The place of each variable in [[Search.values]]. */
  private def placesOf(rule: Rule): Map[String, Int] =
    (Planner.Given ++ Clause.variables(rule.where)).zipWithIndex.toMap

  private def planned(rule: Rule, places: Map[String, Int], watch: Watch): Condition =
    Planner(facts, paths, rule.where, places, Search(watch, places.size)).whole

  /** A search of one thread, which knows the topic and no link yet. */
  private def searching(
      places: Map[String, Int],
      watch: Watch,
      topic: Option[CategoryNode]
  ): Search =
    val search = Search(watch, places.size)
    search.values(places(RuleVocabulary.Topic)) = topic.fold(Search.NoCategory)(_.value)
    search

  /** Runs `search` on every range at once; the first failure ends all of them and is thrown when no
    * thread is left.
    */
  private def inThreads(rule: String, ranges: Vector[Range], watch: Watch)(
      search: Range => Unit
  ): Unit =
    val tasks = ranges.map[Callable[Unit]] { range => () =>
      // Whatever it is, an `Error` too: it ends the run, not one of its threads unseen.
      try search(range)
      catch case error: Throwable => watch.fail(error)
    }
    if tasks.nonEmpty then
      val threads = Thread
        .ofPlatform()
        .name(RuleEngine.threadName(rule), 0)
        .stackSize(RuleEngine.StackSize)
        .factory()
      Using.resource(Executors.newFixedThreadPool(tasks.length, threads)) { pool =>
        // When the caller is interrupted it interrupts the threads, and closing waits for them.
        pool.invokeAll(tasks.asJava): Unit
      }
    watch.failure.foreach {
      case known: (RuleTimeout | InterruptedException) => throw known
      case other                                       => throw RuleFailed(rule, other)
    }

object RuleEngine:

  /** To be raised with every change by which a rule may select other links of the same graph and
    * statements, here, in the planner, in the parser, in [[Parts]], in [[Selections]] or in
    * [[Facts]]: links that were kept before are run again. `RuleFormatSpec` has what fixed rules
    * select on a made-up wiki, and fails when that changes.
    */
  private[topics] val Format = 1

  /** What the names of the threads of a run of the rule named `rule` start with. */
  private[topics] def threadName(rule: String): String = s"topics-rule $rule "

  private val Limit = 30.seconds

  /** For the search, which goes a few calls down for each clause, and for `java.util.regex`. */
  private val StackSize = 16L * 1024 * 1024

  /** One range, for one thread. */
  private val Alone = Vector(Range(0, 1))

  /** The fewest words of links worth a thread. */
  private val FewestWords = 64

  /** As many ranges of `words` words of links as there are processors, or fewer for few words. */
  private def ranges(words: Int): Vector[Range] =
    val processors = Runtime.getRuntime.availableProcessors
    val each = math.max(FewestWords, (words + processors - 1) / processors)
    Range(0, words, each).map(from => from until math.min(from + each, words)).toVector
