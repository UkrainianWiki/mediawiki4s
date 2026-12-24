package ua.org.wikimedia.mediawiki4s.bots.topics.book

import ua.org.wikimedia.mediawiki4s.bots.topics.Titles
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryNode, ItemId}
import ua.org.wikimedia.mediawiki4s.tables.ReadError

/** A line of `concepts.tsv`, which corrects what Wikidata's statements lead to when articles are
  * judged by them ([[measure.Typed]]), and why. Topics are categories' titles as the graph keeps
  * them.
  */
enum Concept(val reason: String):

  /** An article is in no topic because it is something below `item`: a concept so vague that
    * anything is below it.
    */
  case Lock(item: ItemId, override val reason: String) extends Concept(reason)

  /** `item` and what is below it belong to `topic`, whatever the statements say. */
  case In(topic: String, item: ItemId, override val reason: String) extends Concept(reason)

  /** The statements do not lead to `topic` by `item`. */
  case Out(topic: String, item: ItemId, override val reason: String) extends Concept(reason)

/** The concepts given to one topic and those taken from it. */
final case class TopicConcepts(in: Vector[ItemId], out: Set[ItemId])

object TopicConcepts:

  /** What a topic without a line has. */
  val none: TopicConcepts = TopicConcepts(Vector.empty, Set.empty)

/** The lines of `concepts.tsv`, their topics found in a graph. */
final case class ResolvedConcepts(
    locked: Set[ItemId],
    topics: Map[CategoryNode, TopicConcepts]
)

/** The lines of `concepts.tsv` as they are read. */
private[book] object ConceptLines:

  private val TopicWord = "topic"
  private val Given = "in"
  private val Taken = "out"
  private val LockUsage = "lock, item, reason"
  private val TopicUsage = "topic, category, in or out, item, reason"

  /** @param subjects the categories of `subjects.tsv` that are judged */
  def concept(
      wiki: WikiFile,
      subjects: Set[String],
      line: Line
  ): Either[ReadError, Concept] =
    (line.word, line.cells) match
      case (Word.Lock, Vector(_, locked, why)) =>
        for
          item <- line.item(locked)
          reason <- line.reason(why)
        yield Concept.Lock(item, reason)
      case (Word.Lock, _)                                => Left(line.wrongCells(LockUsage))
      case (TopicWord, Vector(_, named, way, cell, why)) =>
        for
          topic <- line.subject(wiki, subjects, named)
          concept <- way match
            case Given => Right(Concept.In(topic, _, _))
            case Taken => Right(Concept.Out(topic, _, _))
            case _     => Left(line.error(s"$way is not in or out"))
          item <- line.item(cell)
          reason <- line.reason(why)
        yield concept(item, reason)
      case (TopicWord, _) => Left(line.wrongCells(TopicUsage))
      case (other, _)     => Left(line.error(s"unknown word $other"))

  /** The errors of a second lock of an item, and of a second line of one for the same topic. */
  def repeated(concepts: Vector[(Line, Concept)]): Vector[ReadError] =
    Repeated(concepts.map((line, concept) => line -> same(concept))) { (line, what, first) =>
      line.error(s"a second $what, the first at line ${first.toString}")
    }

  private def same(concept: Concept): Same =
    def of(topic: String, item: ItemId): Same =
      Same(Vector(topic, item.text), s"line of ${item.text} for ${Titles.spaced(topic)}")
    concept match
      case Concept.Lock(item, _)       => Same(Vector(item.text), s"lock of ${item.text}")
      case Concept.In(topic, item, _)  => of(topic, item)
      case Concept.Out(topic, item, _) => of(topic, item)
