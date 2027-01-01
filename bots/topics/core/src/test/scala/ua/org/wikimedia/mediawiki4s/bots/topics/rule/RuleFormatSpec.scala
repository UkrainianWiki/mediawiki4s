package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.facts.*
import ua.org.wikimedia.mediawiki4s.bots.topics.{
  SmallCategory,
  SmallLink,
  SmallStatement,
  SmallWiki
}
import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryNode
import ua.org.wikimedia.mediawiki4s.title.CategoryName

/** What fixed rules select on a fixed made-up wiki, written down: the selections that are kept
  * between commands are found again by [[RuleEngine.Format]], so when these change the number must
  * change too.
  */
class RuleFormatSpec extends AnyFlatSpec with Matchers:

  /** The format under which the selections below were written down. */
  private val Written = 1

  private val wiki = SmallWiki(
    Vector(
      SmallCategory(CategoryName("Наука"), Some(101), 0),
      SmallCategory(CategoryName("Фізика"), Some(102), 2),
      SmallCategory(CategoryName("Фізика_за_країною"), Some(103), 0),
      SmallCategory(CategoryName("Фізики"), Some(104), 3),
      SmallCategory(CategoryName("Історія_фізики"), None, 1),
      SmallCategory(CategoryName("1990_у_фізиці"), Some(105), 1),
      SmallCategory(CategoryName("1990-ті_у_фізиці"), Some(106), 0),
      SmallCategory(CategoryName("Оптика_(наука)"), Some(107), 1),
      SmallCategory(CategoryName("Конгрес_1990"), Some(108), 4),
      SmallCategory(CategoryName("Physics_\uD834\uDD1E"), None, 0)
    ),
    Vector(
      0 -> 1,
      1 -> 2,
      1 -> 3,
      1 -> 4,
      1 -> 7,
      2 -> 3,
      6 -> 5,
      1 -> 6,
      5 -> 8,
      7 -> 8,
      7 -> 1,
      0 -> 9,
      9 -> 9
    ).map(SmallLink(_, _)),
    Vector(
      SmallStatement(Property.MainTopic, 101, 201),
      SmallStatement(Property.MainTopic, 102, 202),
      SmallStatement(Property.MainTopic, 104, 204),
      SmallStatement(Property.MainTopic, 107, 207),
      SmallStatement(Property.MainTopic, 108, 208),
      SmallStatement(Property.CombinesTopics, 103, 202),
      SmallStatement(Property.CombinesTopics, 105, 202),
      SmallStatement(Property.CombinesTopics, 105, 210),
      SmallStatement(Property.CombinesTopics, 106, 202),
      SmallStatement(Property.Contains, 103, 5),
      SmallStatement(Property.Contains, 104, 5),
      SmallStatement(Property.SubclassOf, 202, 201),
      SmallStatement(Property.SubclassOf, 207, 202),
      SmallStatement(Property.SubclassOf, 220, 221),
      SmallStatement(Property.InstanceOf, 208, 220),
      SmallStatement(Property.InstanceOf, 202, 230),
      SmallStatement(Property.FieldOfOccupation, 204, 202)
    )
  )

  /** What a pattern selects for the wiki, for the topic Наука and for the topic Конгрес 1990, each
    * link as `parent>child` by the places of the two among the categories.
    */
  private final case class Selected(wiki: String, science: String, congress: String)

  private object Selected:
    /** The same for all three. */
    def apply(links: String): Selected = Selected(links, links, links)

  /** A pattern of each form that a rule may have, and what it selects. */
  private val written: Vector[(String, Selected)] = Vector(
    "" -> Selected("0>1 0>9 1>2 1>3 1>4 1>6 1>7 2>3 5>8 6>5 7>1 7>8 9>9"),
    "?parent rdfs:label ?p . FILTER(CONTAINS(?p, \" за \"))" -> Selected("2>3"),
    "?parent rdfs:label ?p . ?child rdfs:label ?c . FILTER(CONTAINS(LCASE(?c), LCASE(?p)))" -> Selected(
      "1>2 9>9"
    ),
    "?parent rdfs:label ?p . ?child rdfs:label ?c . FILTER(STRLEN(?p) > 4) " +
      "FILTER(CONTAINS(CONCAT(\" \", LCASE(?c)), CONCAT(\" \", SUBSTR(LCASE(?p), 1, STRLEN(?p) - 2))))" -> Selected(
        "1>2 1>3 1>4 1>6 9>9"
      ),
    "?parent rdfs:label ?p . ?child rdfs:label ?c . FILTER(REGEX(?p, \"[0-9]\")) " +
      "FILTER(REPLACE(?p, \"[0-9]+(-ті)?\", \"#\") = REPLACE(?c, \"[0-9]+(-ті)?\", \"#\"))" -> Selected(
        "6>5"
      ),
    "?child rdfs:label ?c . FILTER(STRSTARTS(?c, \"1990\") || STRENDS(?c, \"1990\"))" -> Selected(
      "1>6 5>8 6>5 7>8"
    ),
    "?child rdfs:label ?c . FILTER(STRBEFORE(?c, \" \") = \"1990\")" -> Selected("6>5"),
    "?child rdfs:label ?c . FILTER(REGEX(LCASE(?c), \"^ф\") && !(STRLEN(?c) <= 6))" -> Selected(
      "1>2"
    ),
    "?child mediawiki:pages ?n . ?child mediawiki:subcategories ?m . FILTER(?n + 1 >= ?m && ?n != 0)" -> Selected(
      "1>3 1>4 1>7 2>3 5>8 6>5 7>8"
    ),
    "?child schema:about/wdt:P301/wdt:P279 ?x . ?parent schema:about/wdt:P301 ?x ." -> Selected(
      "0>1 1>7"
    ),
    "?child schema:about/wdt:P301/wdt:P279* ?x . ?parent schema:about/wdt:P301 ?x ." -> Selected(
      "0>1 1>7"
    ),
    "?child schema:about/wdt:P301/wdt:P279+ wd:Q201 ." -> Selected("0>1 1>7 7>1"),
    "?child schema:about/wdt:P4224 ?x . ?parent schema:about/wdt:P4224 ?x ." -> Selected("2>3"),
    "?parent schema:about/wdt:P301 ?f . ?child schema:about/(wdt:P301|wdt:P971) ?o . ?o wdt:P425 ?f ." -> Selected(
      "1>3"
    ),
    "?parent schema:about ?pi . ?child schema:about ?ci . FILTER EXISTS { ?pi wdt:P971 ?a } " +
      "FILTER NOT EXISTS { ?pi wdt:P971 ?t . FILTER NOT EXISTS { ?ci wdt:P971 ?t } }" -> Selected(
        "6>5"
      ),
    "?child schema:about/wdt:P301/wdt:P31/wdt:P279* wd:Q221 ." -> Selected("5>8 7>8"),
    "?child schema:about/wdt:P301/wdt:P31/wdt:P279* wd:Q221 . " +
      "FILTER NOT EXISTS { ?topic schema:about/wdt:P301/wdt:P31/wdt:P279* wd:Q221 }" -> Selected(
        "5>8 7>8",
        "5>8 7>8",
        ""
      ),
    "FILTER(?topic != ?parent)" -> Selected(
      "0>1 0>9 1>2 1>3 1>4 1>6 1>7 2>3 5>8 6>5 7>1 7>8 9>9",
      "1>2 1>3 1>4 1>6 1>7 2>3 5>8 6>5 7>1 7>8 9>9",
      "0>1 0>9 1>2 1>3 1>4 1>6 1>7 2>3 5>8 6>5 7>1 7>8 9>9"
    )
  )

  private val facts = wiki.facts

  private def selected(pattern: String, topic: Option[Int]): String =
    val text = s"# stop\n# reason: a test\n?child mediawiki:isInCategory ?parent .\n$pattern\n"
    val rule = RuleParser.parse("made-up", text).fold(error => fail(error.toString), identity)
    val found = Vector.newBuilder[String]
    val graph = facts.graph
    Selections.of(facts)(rule, topic.map(CategoryNode(_))).foreach { link =>
      found += s"${graph.parent(link).value.toString}>${graph.child(link).value.toString}"
    }
    found.result().mkString(" ")

  "What fixed rules select" should "be what it was under this RuleEngine.Format" in {
    written.foreach { (pattern, was) =>
      val now =
        Selected(selected(pattern, None), selected(pattern, Some(0)), selected(pattern, Some(8)))
      withClue(
        s"The rule `$pattern` selects other links than it did, so kept selections are old: raise " +
          "RuleEngine.Format, and write the new number and what is selected now in this spec. "
      )(now shouldBe was)
    }
    RuleEngine.Format shouldBe Written
  }
