package ua.org.wikimedia.mediawiki4s.bots.topics.facts

import java.nio.charset.StandardCharsets.UTF_8
import java.time.LocalDate

import scala.collection.mutable.ArrayBuffer
import scala.jdk.CollectionConverters.*
import scala.util.{Random, Using}

import org.apache.jena.graph.{Graph, Node, NodeFactory}
import org.apache.jena.sparql.exec.QueryExec
import org.apache.jena.sparql.graph.GraphFactory
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import sttp.client4.testing.{BackendStub, ResponseStub}

import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.bots.topics.MadeLinks
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.{JenaStart, RuleVocabulary}
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.dumps.Http
import ua.org.wikimedia.mediawiki4s.dumps.wikidata.ItemLinks
import ua.org.wikimedia.mediawiki4s.dumps.wikidata.MadeClaims.{link, statement, without, withClaims}

class DumpStatementsSpec extends AnyFlatSpec with Matchers:

  private val Wiki = "xx.wikipedia"
  private val Today = LocalDate.of(2026, 12, 24)
  private val PartOf = Property.parse("P361").get

  private def rows(wanted: Wanted*): Vector[(String, Long, Long)] =
    var found = Vector.empty[(String, Long, Long)] // scalafix:ok DisableSyntax.var
    temporary { root =>
      val source = DumpStatements(ItemLinks.open(MadeLinks.in(root)))
      found = source
        .fetch(Wiki, wanted.toVector, Today, _ => ())
        .rows
        .map((property, item, value) => (property.text, item.value, value.value))
        .toVector
    }
    found

  "The statements of a dump" should "be those of every item" in {
    rows(Wanted(Property.SubclassOf, Scope.Whole)) shouldBe Vector(("P279", 2, 3), ("P279", 3, 4))
  }

  they should "be those of the items with a page on the wiki, the best ones" in {
    rows(
      Wanted(Property.InstanceOf, Scope.PagesOf(Wiki)),
      Wanted(Property.MainTopic, Scope.PagesOf(Wiki)),
      Wanted(PartOf, Scope.PagesOf(Wiki))
    ) shouldBe Vector(("P31", 1, 5), ("P31", 10, 100), ("P301", 10, 1), ("P361", 1, 2))
  }

  they should "be those of the items that the wiki's categories name" in {
    // Q1 is a P301, Q3 a P971 without a P31, Q6 a P4224; Q7 is named on another wiki alone
    rows(Wanted(Property.InstanceOf, Scope.TopicsOf(Wiki))) shouldBe
      Vector(("P31", 1, 5), ("P31", 6, 5))
  }

  they should "be those of P361 for these items too" in {
    rows(StatementSource.forTopics(Wiki, Set(PartOf))*) shouldBe
      Vector(("P361", 1, 2), ("P361", 6, 8))
  }

  they should "be of the dump's day, and tell where they are from" in temporary { root =>
    val source = DumpStatements(ItemLinks.open(MadeLinks.in(root)))
    val told = ArrayBuffer.empty[Progress]
    val wanted = Wanted(Property.InstanceOf, Scope.PagesOf(Wiki))
    val made = source.fetch(Wiki, Vector(wanted), Today, told += _)
    source.day(Today) shouldBe MadeLinks.Day
    source.isWhole shouldBe true
    DumpStatements(ItemLinks.open(MadeLinks.in(root, cut = true))).origin shouldBe
      StatementOrigin.Dump(isWhole = false)
    made.date shouldBe MadeLinks.Day
    made.origin shouldBe StatementOrigin.Dump(isWhole = true)
    made.fetched shouldBe Vector(wanted)
    told.toVector shouldBe Vector(Progress(wanted, 1, None), Progress(wanted, 1, Some(2)))
  }

  they should "be refused for a wiki without a page, as the service refuses it" in temporary {
    root =>
      val source = DumpStatements(ItemLinks.open(MadeLinks.in(root)))
      val error = the[StatementsError] thrownBy
        source.fetch("zz.wikipedia", StatementSource.forRules("zz.wikipedia"), Today, _ => ())
      error.getMessage shouldBe
        "P31: no page of zz.wikipedia has a statement: is the wiki's name right?"
      error.unreachable shouldBe false
  }

  /** A statement of a made-up item: the number of its property, and of the item that is its value,
    * `None` for an unknown one.
    */
  private final case class Claim(property: Int, value: Option[Int], rank: String = "normal")

  private final case class Made(item: Int, pages: Vector[String], claims: Vector[Claim])

  private val Judging = StatementSource.forJudging(Wiki).map(_.property.text.drop(1).toInt)

  /** Items at random, with statements of every rank, unknown values among them. */
  private def items(random: Random): Vector[Made] =
    val properties = Judging ++ Vector(17, 31, 279, 301, 971)
    def any[A](of: Vector[A]): A = of(random.nextInt(of.size))
    val first = Made(1, Vector("xxwiki"), Vector(Claim(31, Some(2))))
    first +: (2 to 60).toVector.map { item =>
      val claims = Vector.fill(random.nextInt(12)) {
        val value = Option.when(random.nextInt(8) > 0)(1 + random.nextInt(60))
        Claim(any(properties), value, any(Vector("normal", "normal", "preferred", "deprecated")))
      }
      Made(item, Vector("xxwiki", "yywiki").filter(_ => random.nextBoolean()), claims)
    }

  private def line(made: Made): String =
    val claims = made.claims.groupBy(_.property).toVector.map { (property, some) =>
      property -> some.map { claim =>
        claim.value.fold(statement(without("somevalue"), claim.rank))(link(_, claim.rank))
      }
    }
    withClaims(made.item, claims, made.pages)

  /** The items as the query service has them: of each property the best statements alone. */
  private def graphOf(made: Vector[Made]): Graph =
    val graph = GraphFactory.createDefaultGraph()
    def iri(text: String) = NodeFactory.createURI(text)
    def item(number: Int) = iri(s"${RuleVocabulary.Wd}Q${number.toString}")
    made.foreach { of =>
      of.pages.foreach { wiki =>
        val site = s"https://${wiki.stripSuffix("wiki")}.wikipedia.org/"
        val page = iri(s"${site}wiki/${of.item.toString}")
        graph.add(page, iri(s"${RuleVocabulary.Schema}about"), item(of.item))
        graph.add(page, iri(s"${RuleVocabulary.Schema}isPartOf"), iri(site))
      }
      of.claims.groupBy(_.property).foreach { (property, all) =>
        val ranked = all.filter(_.rank != "deprecated")
        val preferred = ranked.filter(_.rank == "preferred")
        (if preferred.isEmpty then ranked else preferred).foreach { claim =>
          val value = claim.value.fold(NodeFactory.createBlankNode())(item)
          graph.add(item(of.item), iri(s"${RuleVocabulary.Wdt}P${property.toString}"), value)
        }
      }
    }
    graph

  /** The service over `graph`, as Jena answers. */
  private def service(graph: Graph): StatementSource =
    val prefixes =
      RuleVocabulary.Prefixes.map((prefix, iri) => s"PREFIX $prefix: <$iri>").mkString(" ")
    def cell(node: Node): String =
      if node.isURI then s"<${node.getURI}>"
      else if node.isBlank then "_:b0"
      else node.getLiteralLexicalForm
    val backend = BackendStub.synchronous.whenAnyRequest.thenRespondF { request =>
      val query = s"$prefixes ${request.uri.params.get("query").get}"
      val text = Using.resource(QueryExec.graph(graph).query(query).build()) { run =>
        val found = run.select()
        val names = found.getResultVars.asScala.toVector
        val rows = found.asScala.map(row => names.map(name => cell(row.get(name))).mkString("\t"))
        (names.map(_.toString).mkString("\t") +: rows.toVector).map(_ + "\n").mkString
      }
      ResponseStub.adjust(text.getBytes(UTF_8))
    }
    StatementSource(
      Http(backend, UserAgent("Example/1.0 (https://example.org)"), _ => ()),
      uri"https://example.org/sparql",
      _ => ()
    )

  they should "be what the service gives for the same items, of every set that judges ask" in {
    JenaStart.done()
    val others = Set(Property.parse("P17").get, Property.PartOf)
    val sets = Vector(
      StatementSource.forJudging(Wiki),
      StatementSource.forRules(Wiki) ++ StatementSource.forTopics(Wiki, others)
    )
    val random = Random(20270101)
    val rows = Vector.fill(10)(items(random)).flatMap { made =>
      val asked = service(graphOf(made))
      var sizes = Vector.empty[(String, Int)] // scalafix:ok DisableSyntax.var
      temporary { root =>
        val dump = DumpStatements(ItemLinks.open(MadeLinks.of(root, made.map(line))))
        sizes = sets.flatMap { wanted =>
          val one = dump.fetch(Wiki, wanted, Today, _ => ())
          val other = asked.fetch(Wiki, wanted, Today)
          one.rows.toVector shouldBe other.rows.toVector
          one.fetched shouldBe other.fetched
          wanted.map(_.property).distinct.map(of => of.text -> one.size(of))
        }
      }
      sizes
    }
    // Of every property the judges ask there was something to compare.
    val compared = rows.groupMapReduce((name, _) => name)((_, size) => size)(_ + _)
    Judging.foreach(number => compared(s"P${number.toString}") should be > 0)
  }
