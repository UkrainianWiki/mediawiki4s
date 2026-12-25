package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import ua.org.wikimedia.mediawiki4s.bots.topics.book.*
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.MadeGraph
import ua.org.wikimedia.mediawiki4s.bots.topics.{Decider, Facts, Statements}

/** A made-up rulebook without rules. */
final case class MadeBook(
    subjects: Vector[String],
    local: Set[String],
    marks: Vector[Mark],
    topics: Vector[TopicFile],
    foreign: Vector[ForeignPair]
):

  def book: Rulebook = Rulebook(
    WikiFile("en.example", "Category", "Root", Vector.empty, None),
    Vector.empty,
    marks,
    topics,
    subjects,
    Vector.empty,
    foreign,
    Vector.empty,
    local,
    "version",
    Map.empty
  )

  def decider(facts: Facts): Decider = Decider(facts, book)

  /** The rulebook over a graph without statements. */
  def decider(made: MadeGraph): Decider =
    val statements = Statements.builder("en.example", made.graph.date, Vector.empty).result()
    decider(Facts(made.graph, statements))

object MadeBook:

  /** A rulebook of general subjects and marks. */
  def of(subjects: Vector[String], marks: Vector[Mark]): MadeBook =
    MadeBook(subjects, Set.empty, marks, Vector.empty, Vector.empty)
