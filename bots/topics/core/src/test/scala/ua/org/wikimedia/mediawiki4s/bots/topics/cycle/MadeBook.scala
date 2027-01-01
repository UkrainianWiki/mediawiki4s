package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import ua.org.wikimedia.mediawiki4s.bots.topics.book.*
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.Decider
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{Facts, Statements}
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.MadeGraph
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.{Rule, RuleParser}
import ua.org.wikimedia.mediawiki4s.title.CategoryName

/** A made-up rulebook. */
final case class MadeBook(
    subjects: Vector[String],
    local: Set[String],
    marks: Vector[Mark],
    topics: Vector[TopicFile],
    foreign: Vector[ForeignPair],
    rules: Vector[Rule]
):

  def book: Rulebook = Rulebook(
    WikiFile("en.example", "Category", CategoryName("Root"), Vector.empty, None),
    rules,
    marks,
    topics,
    subjects.map(CategoryName(_)),
    Vector.empty,
    foreign,
    Vector.empty,
    local.map(CategoryName(_)),
    None,
    "version",
    Map.empty
  )

  def decider(facts: Facts): Decider = Decider(facts, book)

  /** The rulebook over a graph without statements. */
  def decider(made: MadeGraph): Decider =
    val statements = Statements.builder("en.example", made.graph.date, Vector.empty).result()
    decider(Facts(made.graph, statements))

object MadeBook:

  /** A rule that stops every link to a category whose name has `word`. */
  def stopsNamed(word: String): Rule =
    val text = s"""# stop
                  |# reason: made up
                  |?child mediawiki:isInCategory ?parent .
                  |?child rdfs:label ?name .
                  |FILTER(CONTAINS(?name, "$word"))
                  |""".stripMargin
    RuleParser.parse(s"$word-stop", text).fold(error => sys.error(error.message), identity)

  /** A rulebook of general subjects and marks. */
  def of(subjects: Vector[String], marks: Vector[Mark]): MadeBook =
    MadeBook(subjects, Set.empty, marks, Vector.empty, Vector.empty, Vector.empty)
