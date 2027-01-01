package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import java.util.Locale

import scala.annotation.tailrec
import scala.collection.mutable
import scala.concurrent.duration.*
import scala.util.{Random, Using}

import org.apache.jena.datatypes.xsd.XSDDatatype
import org.apache.jena.graph.{Graph, Node, NodeFactory}
import org.apache.jena.query.{Query, QueryCancelledException, QueryFactory}
import org.apache.jena.sparql.exec.QueryExec
import org.apache.jena.sparql.graph.GraphFactory
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.{Outcome, TestSuite}

import ua.org.wikimedia.mediawiki4s.bots.topics.facts.*
import ua.org.wikimedia.mediawiki4s.bots.topics.{
  SmallCategory,
  SmallLink,
  SmallStatement,
  SmallWiki
}
import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryNode
import ua.org.wikimedia.mediawiki4s.title.CategoryName

/** Made-up wikis, and a rule run on one of them in this engine and in Jena's, which must select the
  * same links.
  */
trait ComparedWithJena extends TestSuite:
  self: AnyFlatSpec =>

  // The nodes below are made while other specs may be starting Jena.
  JenaStart.done()

  // Jena's LCASE is of the machine's locale, the engine's of none.
  override def withFixture(test: NoArgTest): Outcome =
    PlainLocale.during(super.withFixture(test))

  /** How long Jena may take while the smallest wiki is looked for. */
  private val Patience = 3.seconds

  protected val Categories = 30
  private val Links = 60

  /** The classes that the plan's stop rules name. */
  private val Classes = Vector(5L, 16521L, 27096213L, 43229L, 1190554L, 17537576L, 186081L)

  /** The items of the categories, fewer than there are categories. */
  private val Own = Vector.range(21L, 34L)

  private val Bases = Vector(
    "Фізика",
    "Музика",
    "фізика",
    "Музиканти",
    "Музей_ІМ",
    "1990",
    "1990_у_музиці",
    "2001_у_музиці",
    "10_в_музиці",
    "Книги_1990-х",
    "Книги_1980-ті",
    "Music_\uD834\uDD1E",
    "\uD834\uDD1E"
  )
  private val Tails = Vector(
    "",
    "_за_країною",
    "_за_роком",
    "_у_Польщі",
    "_України",
    "_(наука)",
    "_12",
    "_\uD834\uDD1E_ABC"
  )

  /** A made-up wiki, whose classes are a few of its own, those of the plan and `named`. */
  protected def made(random: Random, named: Vector[Long]): SmallWiki =
    def pick[A](from: Vector[A]): A = from(random.nextInt(from.length))
    val titles =
      for
        base <- Bases
        tail <- Tails
      yield base + tail
    val categories = random.shuffle(titles).take(Categories).map { title =>
      val item = Option.when(random.nextInt(5) > 0)(pick(Own))
      SmallCategory(CategoryName(title), item, random.nextInt(4))
    }
    val links =
      Vector.fill(Links)(SmallLink(random.nextInt(Categories), random.nextInt(Categories)))
    def some(count: Int, property: Property, items: Vector[Long], values: Vector[Long]) =
      Vector.fill(count)(SmallStatement(property, pick(items), pick(values)))
    // The items: classes, things that are of them, and the categories' own.
    val classes = Vector.range(1L, 10L) ++ (Classes ++ named).distinct
    val things = Vector.range(10L, 21L)
    val statements = Vector(
      some(16, Property.SubclassOf, classes, classes),
      some(6, Property.SubclassOf, things, things ++ classes),
      some(3, Property.SubclassOf, Own, Own),
      some(14, Property.InstanceOf, things, classes),
      some(12, Property.MainTopic, Own, things),
      some(16, Property.CombinesTopics, Own, things.take(5)),
      some(10, Property.Contains, Own, classes),
      some(8, Property.FieldOfOccupation, things, things)
    ).flatten
    SmallWiki(categories, links.distinct, statements.distinct)

  // The words of the rules, as Jena is given them.

  private def category(at: Int): Node =
    NodeFactory.createURI(s"https://example.org/wiki/Category:${at.toString}")
  private val noCategory: Node = NodeFactory.createURI("https://example.org/no-topic")
  private def item(number: Long): Node =
    NodeFactory.createURI(s"${RuleVocabulary.Wd}Q${number.toString}")
  private def number(value: Int): Node =
    NodeFactory.createLiteralDT(value.toString, XSDDatatype.XSDinteger)
  private def word(name: String): Node =
    NodeFactory.createURI(RuleVocabulary.MediaWiki + name)

  protected def jenaGraph(wiki: SmallWiki): Graph =
    val graph = GraphFactory.createDefaultGraph()
    val label = NodeFactory.createURI(RuleVocabulary.Rdfs + "label")
    val about = NodeFactory.createURI(RuleVocabulary.Schema + "about")
    wiki.categories.zipWithIndex.foreach { (found, at) =>
      val node = category(at)
      graph.add(node, label, NodeFactory.createLiteralString(found.name.value))
      graph.add(node, word("pages"), number(found.articles))
      graph.add(node, word("subcategories"), number(wiki.links.count(_.parent == at)))
      found.item.foreach(own => graph.add(node, about, item(own)))
    }
    wiki.links.foreach { link =>
      graph.add(category(link.child), word("isInCategory"), category(link.parent))
    }
    wiki.statements.foreach { statement =>
      val property = NodeFactory.createURI(RuleVocabulary.Wdt + statement.property.text)
      graph.add(item(statement.item), property, item(statement.value))
    }
    graph

  /** A rule, and the query that it is for Jena. */
  protected final case class Compared(rule: Rule, query: Query)

  protected def compared(name: String, text: String): Compared =
    val rule = RuleParser.parse(name, text).fold(error => fail(error.toString), identity)
    val prefixes = RuleVocabulary.Prefixes.map((prefix, iri) => s"PREFIX $prefix: <$iri>")
    val select = s"${prefixes.mkString(" ")} SELECT DISTINCT ?parent ?child WHERE {\n$text\n}"
    Compared(rule, QueryFactory.create(select))

  protected def patterned(name: String, pattern: String): Compared =
    compared(name, s"# stop\n# reason: a test\n?child mediawiki:isInCategory ?parent .\n$pattern")

  /** The links that Jena selects, `None` when it takes longer than `patience`. */
  protected def jena(
      graph: Graph,
      asked: Compared,
      topic: Option[Int],
      patience: FiniteDuration
  ): Option[Set[SmallLink]] =
    val bound = topic.fold(noCategory)(category)
    val found = mutable.Set.empty[SmallLink]
    def place(node: Node): Int = node.getURI.split(':').last.toInt
    val execution = QueryExec
      .graph(graph)
      .query(asked.query)
      .substitution(RuleVocabulary.Topic, bound)
      .timeout(patience.toMillis)
      .build()
    try
      Using.resource(execution) { running =>
        running.select().forEachRemaining { row =>
          found += SmallLink(
            place(row.get(RuleVocabulary.Parent)),
            place(row.get(RuleVocabulary.Child))
          ): Unit
        }
      }
      Some(found.toSet)
    catch case _: QueryCancelledException => None

  /** The links that `engine`, of `facts`, selects: the same with the rule run whole and with its
    * topic's part judged apart.
    */
  protected def ours(
      engine: RuleEngine,
      facts: Facts,
      rule: Rule,
      topic: Option[Int]
  ): Set[SmallLink] =
    val graph = facts.graph
    val node = topic.map(CategoryNode(_))
    val whole = engine.run(rule, node)
    if Selections(facts, engine.run, engine.holds)(rule, node) != whole then
      fail(s"in two parts, topic ${topic.toString}, this selects other links:\n${rule.text}")
    val found = mutable.Set.empty[SmallLink]
    whole.foreach { link =>
      found += SmallLink(graph.parent(link).value, graph.child(link).value)
    }
    found.toSet

  /** What only this engine and what only Jena selects on `wiki`, both made anew; `None` when Jena
    * takes too long.
    */
  private def apart(
      wiki: SmallWiki,
      asked: Compared,
      topic: Option[Int]
  ): Option[(Set[SmallLink], Set[SmallLink])] =
    val facts = wiki.facts
    val here = ours(RuleEngine(facts), facts, asked.rule, topic)
    jena(jenaGraph(wiki), asked, topic, Patience).map(there => (here -- there, there -- here))

  /** `wiki` without what can be left out while the two still differ. */
  @tailrec
  private def smallest(wiki: SmallWiki, differs: SmallWiki => Boolean): SmallWiki =
    val links =
      wiki.links.indices.iterator.map(at => wiki.copy(links = wiki.links.patch(at, Nil, 1)))
    val statements = wiki.statements.indices.iterator.map { at =>
      wiki.copy(statements = wiki.statements.patch(at, Nil, 1))
    }
    val categories = wiki.categories.zipWithIndex.iterator
      .filter((found, _) => found.item.isDefined || found.articles > 0)
      .map { (found, at) =>
        val bare = SmallCategory(found.name, None, 0)
        wiki.copy(categories = wiki.categories.updated(at, bare))
      }
    (links ++ statements ++ categories).find(differs) match
      case Some(smaller) => smallest(smaller, differs)
      case None          => wiki

  /** Fails with the rule, the topic and the smallest wiki on which the two differ. */
  protected def differs(wiki: SmallWiki, asked: Compared, topic: Option[Int]): Nothing =
    def differ(smaller: SmallWiki): Boolean =
      apart(smaller, asked, topic).exists((here, there) => here.nonEmpty || there.nonEmpty)
    if !differ(wiki) then
      fail(
        s"only an engine that has run other rules differs: ${asked.rule.name}\n${asked.rule.text}"
      )
    val small = smallest(wiki, differ)
    val named = small.categories.zipWithIndex
      .filter { (found, at) =>
        found.item.isDefined || topic.contains(at) ||
        small.links.exists(link => link.parent == at || link.child == at)
      }
      .map((found, at) => s"${at.toString}: ${found.toString}")
    fail(s"""${asked.rule.name}, topic ${topic.toString}
            |${asked.rule.text}
            |${named.mkString("\n")}
            |${small.links.mkString("\n")}
            |${small.statements.mkString("\n")}
            |only here, only in Jena: ${apart(small, asked, topic).toString}""".stripMargin)

/** The machine's locale put aside for the specs that need none, which may run at the same time. */
private object PlainLocale:

  private val held = mutable.ArrayBuffer.empty[Locale]

  def during[A](run: => A): A =
    synchronized {
      held += Locale.getDefault
      Locale.setDefault(Locale.ROOT)
    }
    try run
    finally
      synchronized {
        // The first one put aside is the machine's: it comes back with the last to leave.
        val locale = held.head
        held.remove(held.length - 1): Unit
        if held.isEmpty then Locale.setDefault(locale)
      }
