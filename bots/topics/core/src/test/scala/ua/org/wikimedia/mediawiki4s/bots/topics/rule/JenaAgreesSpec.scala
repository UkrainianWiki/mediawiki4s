package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import java.nio.file.{Files, Path as FilePath}
import java.util.Locale

import scala.annotation.tailrec
import scala.collection.mutable
import scala.jdk.CollectionConverters.*
import scala.util.{Random, Using}

import org.apache.jena.datatypes.xsd.XSDDatatype
import org.apache.jena.graph.{Graph, Node, NodeFactory}
import org.apache.jena.query.{Query, QueryFactory}
import org.apache.jena.sparql.exec.QueryExec
import org.apache.jena.sparql.graph.GraphFactory
import org.scalatest.BeforeAndAfterAll
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.*
import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryNode

/** Runs rules on made-up wikis in this engine and in Jena's, which must select the same links. */
class JenaAgreesSpec extends AnyFlatSpec with Matchers with BeforeAndAfterAll:

  // The nodes below are made while other specs may be starting Jena.
  JenaStart.done()

  // Jena's LCASE is of the machine's locale, the engine's of none.
  private val locale = Locale.getDefault
  override def beforeAll(): Unit = Locale.setDefault(Locale.ROOT)
  override def afterAll(): Unit = Locale.setDefault(locale)

  private val Seed = 20261224L
  private val Graphs = 200
  private val Categories = 30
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

  private def made(random: Random): SmallWiki =
    def pick[A](from: Vector[A]): A = from(random.nextInt(from.length))
    val titles =
      for
        base <- Bases
        tail <- Tails
      yield base + tail
    val categories = random.shuffle(titles).take(Categories).map { title =>
      val item = Option.when(random.nextInt(5) > 0)(pick(Own))
      SmallCategory(title, item, random.nextInt(4))
    }
    val links =
      Vector.fill(Links)(SmallLink(random.nextInt(Categories), random.nextInt(Categories)))
    def some(count: Int, property: Property, items: Vector[Long], values: Vector[Long]) =
      Vector.fill(count)(SmallStatement(property, pick(items), pick(values)))
    // The items: classes, things that are of them, and the categories' own.
    val classes = Vector.range(1L, 10L) ++ Classes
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

  private def jenaGraph(wiki: SmallWiki): Graph =
    val graph = GraphFactory.createDefaultGraph()
    val label = NodeFactory.createURI(RuleVocabulary.Rdfs + "label")
    val about = NodeFactory.createURI(RuleVocabulary.Schema + "about")
    wiki.categories.zipWithIndex.foreach { (found, at) =>
      val node = category(at)
      graph.add(node, label, NodeFactory.createLiteralString(found.title.replace('_', ' ')))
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

  private final case class Compared(rule: Rule, query: Query)

  private def compared(name: String, text: String): Compared =
    val rule = RuleParser.parse(name, text).fold(error => fail(error.toString), identity)
    val prefixes = RuleVocabulary.Prefixes.map((prefix, iri) => s"PREFIX $prefix: <$iri>")
    val select = s"${prefixes.mkString(" ")} SELECT DISTINCT ?parent ?child WHERE {\n$text\n}"
    Compared(rule, QueryFactory.create(select))

  private def patterned(name: String, pattern: String): Compared =
    compared(name, s"# stop\n# reason: a test\n?child mediawiki:isInCategory ?parent .\n$pattern")

  private def jena(graph: Graph, query: Query, topic: Option[Int]): Set[SmallLink] =
    val bound = topic.fold(noCategory)(category)
    val found = mutable.Set.empty[SmallLink]
    def place(node: Node): Int = node.getURI.split(':').last.toInt
    Using.resource(
      QueryExec.graph(graph).query(query).substitution(RuleVocabulary.Topic, bound).build()
    ) { running =>
      running.select().forEachRemaining { row =>
        found += SmallLink(
          place(row.get(RuleVocabulary.Parent)),
          place(row.get(RuleVocabulary.Child))
        ): Unit
      }
    }
    found.toSet

  private def ours(facts: Facts, rule: Rule, topic: Option[Int]): Set[SmallLink] =
    val found = mutable.Set.empty[SmallLink]
    val graph = facts.graph
    RuleEngine(facts).run(rule, topic.map(CategoryNode(_))).foreach { link =>
      found += SmallLink(graph.parent(link).value, graph.child(link).value)
    }
    found.toSet

  private def differ(wiki: SmallWiki, asked: Compared, topic: Option[Int]): Boolean =
    ours(wiki.facts, asked.rule, topic) != jena(jenaGraph(wiki), asked.query, topic)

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
        val bare = SmallCategory(found.title, None, 0)
        wiki.copy(categories = wiki.categories.updated(at, bare))
      }
    (links ++ statements ++ categories).find(differs) match
      case Some(smaller) => smallest(smaller, differs)
      case None          => wiki

  private def shown(wiki: SmallWiki, asked: Compared, topic: Option[Int]): String =
    val named = wiki.categories.zipWithIndex
      .filter { (found, at) =>
        found.item.isDefined || topic.contains(at) ||
        wiki.links.exists(link => link.parent == at || link.child == at)
      }
      .map((found, at) => s"${at.toString}: ${found.toString}")
    val here = ours(wiki.facts, asked.rule, topic)
    val there = jena(jenaGraph(wiki), asked.query, topic)
    s"""${asked.rule.name}, topic ${topic.toString}
       |${asked.rule.text}
       |${named.mkString("\n")}
       |${wiki.links.mkString("\n")}
       |${wiki.statements.mkString("\n")}
       |only here: ${(here -- there).toString}
       |only in Jena: ${(there -- here).toString}""".stripMargin

  /** Compares each rule on every graph, and gives the names of those that never selected a link or
    * never left one out: such a rule compares nothing.
    */
  private def idle(rules: Vector[Compared]): Vector[String] =
    val random = Random(Seed)
    val selected = mutable.Map.empty[String, Int].withDefaultValue(0)
    val left = mutable.Map.empty[String, Int].withDefaultValue(0)
    Vector.fill(Graphs)(made(random)).foreach { wiki =>
      val facts = wiki.facts
      val graph = jenaGraph(wiki)
      val topic = Some(random.nextInt(Categories))
      rules.foreach { asked =>
        val topics = if asked.rule.usesTopic then Vector(None, topic) else Vector(None)
        topics.foreach { topic =>
          val here = ours(facts, asked.rule, topic)
          if here != jena(graph, asked.query, topic) then
            fail(shown(smallest(wiki, differ(_, asked, topic)), asked, topic))
          selected(asked.rule.name) += here.size
          left(asked.rule.name) += wiki.links.length - here.size
        }
      }
    }
    rules.map(_.rule.name).filter(name => selected(name) == 0 || left(name) == 0)

  private val Labels = "?parent rdfs:label ?p . ?child rdfs:label ?c ."

  /** Every predicate, path, test and function, and every place of `?topic`. */
  private val own: Vector[Compared] = Vector(
    "label-constant" -> "?parent mediawiki:isInCategory/rdfs:label \"Фізика за країною\" .",
    "label-back" -> """?child rdfs:label ?c . ?x rdfs:label ?c .
                      |?parent mediawiki:isInCategory/mediawiki:isInCategory ?x .""".stripMargin,
    "about-constant" -> "?child schema:about wd:Q21 .",
    "about-back" -> "?parent schema:about ?i . ?x schema:about ?i . FILTER(?x != ?parent)",
    "about-back-in" -> "?child schema:about ?i . ?x schema:about ?i ; mediawiki:isInCategory ?child .",
    "same-item" -> "?parent schema:about ?i . ?child schema:about ?i .",
    "no-item" -> "FILTER NOT EXISTS { ?child schema:about ?i }",
    "pages-constant" -> "?child mediawiki:pages 2 .",
    "pages-order" -> "?parent mediawiki:pages ?n . ?child mediawiki:pages ?m . FILTER(?n > ?m)",
    "pages-back" ->
      "?parent mediawiki:pages ?n . ?x mediawiki:pages ?n ; mediawiki:subcategories ?n .",
    "subcategories-back" ->
      "?parent mediawiki:subcategories ?n . ?x mediawiki:pages ?n . FILTER(?x != ?child)",
    "sums" -> """?parent mediawiki:pages ?n ; mediawiki:subcategories ?s .
                |FILTER(?n + ?s - 3 >= 1 && ?n - ?s <= -1 || ?n - 5 + ?s = -3)""".stripMargin,
    "other-parent" ->
      "?child mediawiki:isInCategory ?x . ?x mediawiki:pages 0 . FILTER(?x != ?parent)",
    "loop" -> "?parent mediawiki:isInCategory/mediawiki:isInCategory ?child .",
    "self" -> "?child mediawiki:isInCategory ?child .",
    "step-label" ->
      "?child mediawiki:isInCategory/rdfs:label ?l . FILTER(STRSTARTS(?l, \"Музика\"))",
    "star-constant" -> "?child schema:about/wdt:P301/wdt:P31/wdt:P279* wd:Q3 .",
    "plus-constant" -> "?child schema:about/wdt:P4224/wdt:P279+ wd:Q3 .",
    "star-variables" -> """?parent schema:about/wdt:P4224 ?x . ?child schema:about/wdt:P4224 ?y .
                          |?y wdt:P279* ?x .""".stripMargin,
    "plus-variables" -> """?parent schema:about/wdt:P4224 ?x .
                          |?child schema:about/wdt:P4224/wdt:P279+ ?x .""".stripMargin,
    "plus-self" -> "?child schema:about/wdt:P4224 ?x . ?x wdt:P279+ ?x .",
    "star-back" -> "?child schema:about/wdt:P4224 ?x . ?y wdt:P279* ?x . ?z wdt:P301/wdt:P31 ?y .",
    "star-twice" -> "?child schema:about/wdt:P301/wdt:P279*/wdt:P31/wdt:P279* wd:Q4 .",
    "star-middle" -> "?child schema:about/wdt:P301/wdt:P279*/wdt:P31 wd:Q4 .",
    "star-own" -> "?child schema:about/wdt:P279* wd:Q22 .",
    "either-constant" -> "?child schema:about/(wdt:P4224|wdt:P301/wdt:P31/wdt:P279+) wd:Q2 .",
    "either-variables" -> """?parent schema:about/(wdt:P301|wdt:P971) ?x .
                            |?child schema:about/(wdt:P301|wdt:P971)/wdt:P425* ?x .""".stripMargin,
    "from-constant" -> "wd:Q2 wdt:P279* ?x . ?child schema:about/wdt:P4224 ?x .",
    "from-constant-longer" -> "wd:Q12 wdt:P31/wdt:P279* ?x . ?parent schema:about/wdt:P4224 ?x .",
    "constants" -> "wd:Q1 wdt:P279+ wd:Q2 .",
    "starts-ends" ->
      s"""$Labels FILTER(STRSTARTS(?c, "Музи") && !STRENDS(?c, "країною") || ?p = "1990")""",
    "contains" -> s"$Labels FILTER(CONTAINS(?c, ?p) || CONTAINS(LCASE(?p), SUBSTR(LCASE(?c), 2, 4)))",
    "regex" -> s"""$Labels FILTER(REGEX(?c, "^[0-9]+ (в|у) |^.$$|\\\\bABC"))""",
    "lengths" -> s"$Labels FILTER(STRLEN(?c) < STRLEN(?p) && STRLEN(?c) != 8 || STRLEN(?p) = 1)",
    "cut" -> s"$Labels FILTER(SUBSTR(?c, 7, 1) = SUBSTR(?p, 7, 1) && SUBSTR(?c, 7, 1) != \"\")",
    "cut-negative" -> s"$Labels FILTER(SUBSTR(?c, 1, STRLEN(?c) - 9) = \"\" && SUBSTR(?p, 12) != \"\")",
    "cut-high" -> s"$Labels FILTER(SUBSTR(?c, 2) = \"\" || SUBSTR(?c, 7, 2) = \"\uD834\uDD1E\")",
    "lower" -> s"$Labels FILTER(LCASE(?c) != ?c && CONTAINS(LCASE(?p), \"ім\"))",
    "replace" -> s"""$Labels FILTER(REPLACE(?c, "([0-9]+|[а-я])+", "-") = REPLACE(?p, "[0-9а-я]+", "-"))""",
    "replace-high" -> s"""$Labels FILTER(REPLACE(?c, "[^ ]", "x") = "xxxxx x")""",
    "before" -> s"$Labels FILTER(STRBEFORE(?c, \" \") = STRBEFORE(?p, \" \"))",
    "before-empty" -> s"$Labels FILTER(STRBEFORE(?c, \"\") = STRBEFORE(?p, \"зик\"))",
    "concat" -> s"""$Labels FILTER(CONTAINS(CONCAT(" ", ?c, " "), CONCAT(" ", ?p, " ")))""",
    "all-in" -> """?parent schema:about ?pi . ?child schema:about ?ci .
                  |FILTER NOT EXISTS { ?pi wdt:P971 ?t . FILTER NOT EXISTS { ?ci wdt:P971 ?t } }
                  |""".stripMargin,
    "three-deep" ->
      """FILTER NOT EXISTS {
        |  ?child mediawiki:isInCategory ?x
        |  FILTER NOT EXISTS {
        |    ?x schema:about ?i
        |    FILTER EXISTS { ?i wdt:P971 ?t . ?y wdt:P301 ?t FILTER(?t != wd:Q10 || ?x = ?parent) }
        |  }
        |}""".stripMargin,
    "one-name-twice" -> """?child schema:about ?i . FILTER EXISTS { ?i wdt:P301 ?x }
                          |FILTER NOT EXISTS { ?i wdt:P4224 ?x }""".stripMargin,
    "exists-in-or" -> """?child mediawiki:pages ?n .
                        |FILTER(?n = 0 || EXISTS { ?parent mediawiki:pages ?m FILTER(?m < ?n) }
                        |  && !(EXISTS { ?child schema:about ?i }))""".stripMargin,
    "outer-in-filter" -> """?child rdfs:label ?c .
                           |FILTER EXISTS { ?child mediawiki:isInCategory/rdfs:label ?l
                           |  FILTER(?l != ?c && STRSTARTS(?l, SUBSTR(?c, 1, 1))) }""".stripMargin,
    "topic-parent" -> "?topic mediawiki:isInCategory ?parent .",
    "topic-child" -> "?child mediawiki:isInCategory ?topic .",
    "topic-equal" -> "FILTER(?topic = ?parent || ?topic = ?child)",
    "topic-unequal" -> "FILTER(?topic != ?parent && ?topic != ?child)",
    "topic-itself" -> "?child mediawiki:pages ?n . FILTER(?topic = ?topic && ?n > 1)",
    "topic-exists" -> "FILTER EXISTS { ?topic schema:about/wdt:P301 ?x . ?child schema:about ?i }",
    "topic-not-exists" -> """FILTER NOT EXISTS { ?topic mediawiki:pages ?n
                            |  FILTER NOT EXISTS { ?child mediawiki:pages ?n } }""".stripMargin,
    "topic-filter" -> "FILTER EXISTS { ?child mediawiki:isInCategory ?x FILTER(?x = ?topic) }",
    "topic-name" -> s"""$Labels FILTER NOT EXISTS { ?topic rdfs:label ?t
                       |  FILTER(!CONTAINS(LCASE(?c), LCASE(SUBSTR(?t, 1, 2)))) }""".stripMargin,
    "topic-back" -> "?topic schema:about ?i . ?x schema:about ?i ; mediawiki:isInCategory ?parent ."
  ).map(patterned(_, _))

  private val Head = "\" ((за|у|в|на|з|із|та|по|для|про|до|від) |[(]).*$\""
  private val Years = "\"[0-9]+(-ті|-х)?\""

  private def stop(path: String, value: String): String =
    val whole = s"schema:about/wdt:P301/$path wd:$value"
    s"?child $whole . FILTER NOT EXISTS { ?topic $whole }"

  /** The first rules of the rulebook, as the plan has them. */
  private val planned: Vector[Compared] = Vector(
    "split-follow" -> "?parent rdfs:label ?p . FILTER(CONTAINS(?p, \" за \"))",
    "name-follow" -> s"$Labels FILTER(CONTAINS(LCASE(?c), LCASE(?p)))",
    "head-follow" -> (s"$Labels FILTER(STRLEN(REPLACE(?p, $Head, \"\")) > 4 && " +
      s"STRENDS(REPLACE(LCASE(?c), $Head, \"\"), REPLACE(LCASE(?p), $Head, \"\")))"),
    "inflected-follow" -> (s"$Labels FILTER(STRLEN(?p) > 4 && !CONTAINS(?p, \" \") && " +
      "CONTAINS(CONCAT(\" \", LCASE(?c)), " +
      "CONCAT(\" \", SUBSTR(LCASE(?p), 1, STRLEN(?p) - 2))))"),
    "contents-follow" ->
      "?parent schema:about/wdt:P4224 ?x . ?child schema:about/wdt:P4224 ?x .",
    "topics-follow" ->
      """?parent schema:about ?pi . ?child schema:about ?ci . FILTER EXISTS { ?pi wdt:P971 ?a }
        |FILTER NOT EXISTS { ?pi wdt:P971 ?t . FILTER NOT EXISTS { ?ci wdt:P971 ?t } }
        |""".stripMargin,
    "main-combined-follow" ->
      "?parent schema:about/wdt:P301 ?x . ?child schema:about/wdt:P971 ?x .",
    "class-follow" ->
      "?parent schema:about/wdt:P301 ?x . ?child schema:about/wdt:P301/wdt:P279 ?x .",
    "occupation-follow" -> ("?parent schema:about/wdt:P301 ?f . " +
      "?child schema:about/(wdt:P301|wdt:P971) ?o . ?o wdt:P425 ?f ."),
    "year-follow" -> (s"$Labels FILTER(REGEX(?p, \"[0-9]\") && " +
      s"REPLACE(?p, $Years, \"#\") = REPLACE(?c, $Years, \"#\"))"),
    "year-place-follow" -> (s"$Labels FILTER(REGEX(?p, \"^[0-9]+ (в|у) \") && " +
      "STRBEFORE(?p, \" \") = STRBEFORE(?c, \" \"))"),
    "person-stop" -> stop("wdt:P31", "Q5"),
    "taxon-stop" -> stop("wdt:P31", "Q16521"),
    "place-stop" -> stop("wdt:P31/wdt:P279*", "Q27096213"),
    "organisation-stop" -> stop("wdt:P31/wdt:P279*", "Q43229"),
    "event-stop" -> stop("wdt:P31/wdt:P279*", "Q1190554"),
    "work-stop" -> stop("wdt:P31/wdt:P279*", "Q17537576"),
    "time-stop" -> stop("wdt:P31/wdt:P279*", "Q186081")
  ).map(patterned(_, _))

  /** The rules of the repository, if there are any yet. */
  private def kept: Vector[Compared] =
    val folder = FilePath.of("bots", "topics", "rules")
    if !Files.isDirectory(folder) then Vector.empty
    else
      Using.resource(Files.walk(folder)) { files =>
        files.iterator.asScala
          .filter(_.toString.endsWith(".rq"))
          .toVector
          .sorted
          .map(file => compared(file.toString, Files.readString(file)))
      }

  "The engine" should "select what Jena selects, for each part of the language" in {
    idle(own) shouldBe Vector.empty
  }

  it should "select what Jena selects, for the first rules of the plan" in {
    idle(planned) shouldBe Vector.empty
  }

  it should "select what Jena selects, for the rules of the repository" in {
    // A real rule may name items that no made-up wiki has, so that it selects nothing here.
    idle(kept): Unit
  }
