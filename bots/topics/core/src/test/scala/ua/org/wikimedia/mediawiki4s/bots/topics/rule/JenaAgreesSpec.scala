package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import java.nio.file.{Files, Path as FilePath}

import scala.collection.mutable
import scala.concurrent.duration.*
import scala.jdk.CollectionConverters.*
import scala.util.{Random, Using}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Runs each kind of rule there is on made-up wikis in this engine and in Jena's. */
class JenaAgreesSpec extends AnyFlatSpec with Matchers with ComparedWithJena:

  private val Seed = 20261224L
  private val Graphs = 200

  /** Longer than any of these rules takes. */
  private val Enough = 60.seconds

  /** Compares each rule on every graph, whose classes are also the items `named`, and gives the
    * names of those that never selected a link or never left one out: such a rule compares nothing.
    */
  private def idle(rules: Vector[Compared], named: Vector[Long]): Vector[String] =
    val random = Random(Seed)
    val selected = mutable.Map.empty[String, Int].withDefaultValue(0)
    val left = mutable.Map.empty[String, Int].withDefaultValue(0)
    Vector.fill(Graphs)(made(random, named)).foreach { wiki =>
      val facts = wiki.facts
      val engine = RuleEngine(facts)
      val graph = jenaGraph(wiki)
      val topic = Some(random.nextInt(Categories))
      rules.foreach { asked =>
        val topics = if asked.rule.usesTopic then Vector(None, topic) else Vector(None)
        topics.foreach { topic =>
          val here = ours(engine, facts, asked.rule, topic)
          if !jena(graph, asked, topic, Enough).contains(here) then differs(wiki, asked, topic)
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
    "known-item" -> "?child mediawiki:isInCategory ?x . ?x schema:about wd:Q21 .",
    "known-bound" -> "?child schema:about ?x . wd:Q22 wdt:P279* ?x .",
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
    "topic-alone" -> """?topic schema:about ?i . ?i wdt:P971 ?t . ?child mediawiki:pages ?n .
                       |FILTER(?n > 0) FILTER(?t != wd:Q10)""".stripMargin,
    "topic-alone-and-not" -> """FILTER EXISTS { ?topic schema:about ?x }
                               |FILTER EXISTS { ?child schema:about ?x }
                               |FILTER(?topic != ?parent)""".stripMargin,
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

  private val Rules = FilePath.of("bots", "topics", "rules")

  /** The rules of the repository. */
  private def kept: Vector[Compared] =
    Using.resource(Files.walk(Rules)) { files =>
      files.iterator.asScala
        .filter(_.toString.endsWith(".rq"))
        .toVector
        .sorted
        .map(file => compared(file.toString, Files.readString(file)))
    }

  private val Named = "wd:Q([0-9]+)".r

  "The engine" should "select what Jena selects, for each part of the language" in {
    idle(own, Vector.empty) shouldBe Vector.empty
  }

  it should "select what Jena selects, for the first rules of the plan" in {
    idle(planned, Vector.empty) shouldBe Vector.empty
  }

  it should "select what Jena selects, for the rules of the repository" in {
    assume(Files.isDirectory(Rules), "no rules yet")
    val rules = kept
    rules should not be empty
    val named = rules.flatMap(asked => Named.findAllMatchIn(asked.rule.text).map(_.group(1).toLong))
    idle(rules, named.distinct) shouldBe Vector.empty
  }
