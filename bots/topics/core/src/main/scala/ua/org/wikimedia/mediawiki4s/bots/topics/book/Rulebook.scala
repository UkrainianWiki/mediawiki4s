package ua.org.wikimedia.mediawiki4s.bots.topics.book

import java.nio.file.Path

import cats.data.NonEmptyList
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Rule
import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryGraph
import ua.org.wikimedia.mediawiki4s.tables.ReadError

/** The wiki a rulebook is for, `wiki.tsv`.
  *
  * @param wiki
  *   its id, `uk.wikipedia`
  * @param prefix
  *   the name of its category namespace
  * @param root
  *   the category from which every article should be reached
  * @param references
  *   the wikis whose trees vote
  */
final case class WikiFile(wiki: String, prefix: String, root: String, references: Vector[String]):

  /** The category `text` names, as the graph keeps it: with underscores, runs of spaces and
    * underscores as one, without the wiki's own prefix or `Category:` (in any case), the first
    * letter as written. `None` when nothing is left. Another word before a colon is a part of the
    * title.
    */
  def category(text: String): Option[String] =
    val joined = WikiFile.joined(text)
    val title = Vector(WikiFile.joined(prefix), WikiFile.CanonicalPrefix)
      .filter(_.nonEmpty)
      .map(_ + ":")
      .find(start => joined.regionMatches(true, 0, start, 0, start.length))
      .fold(joined)(start => joined.drop(start.length).stripPrefix("_"))
    Option.when(title.nonEmpty)(title)

object WikiFile:

  /** The prefix that every wiki reads for its category namespace. */
  private[book] val CanonicalPrefix = "Category"

  private def joined(text: String): String = text.split("[ _]+").filter(_.nonEmpty).mkString("_")

/** A line of `foreign.tsv`: `category` is plainly not of `subject`. */
final case class ForeignPair(subject: String, category: String)

/** What a rulebook holds that [[Rulebook.resolve]] may note as gone. */
enum Entered:
  case OfRoot
  case OfMark(mark: Mark)
  case OfTopic(topic: String)
  case OfTopicMark(topic: String, mark: Mark)
  case OfExcept(topic: String, except: Except)
  case OfSubject(category: String)
  case OfForeign(pair: ForeignPair)

/** Where an entry stands: its file, as a path inside the folder, and its line. */
final case class Place(file: String, line: Option[Long])

/** A wiki's rulebook, as its folder holds it ([[Rulebook.read]]).
  *
  * @param rules
  *   the rules of `rules/`, by name
  * @param marks
  *   the lines of `marks.tsv`, in the file's order
  * @param topics
  *   the files of `topics/`, by the files' names
  * @param subjects
  *   the topics the metrics are measured on, in the order of `subjects.tsv`
  * @param foreign
  *   the lines of `foreign.tsv`
  * @param local
  *   the `subjects` that are `local`; the others are `general`
  * @param version
  *   SHA-256 over the files read, 12 hex digits: their paths and their bytes, a BOM and CRs left
  *   out
  * @param places
  *   where the entries stand
  */
final case class Rulebook(
    wiki: WikiFile,
    rules: Vector[Rule],
    marks: Vector[Mark],
    topics: Vector[TopicFile],
    subjects: Vector[String],
    foreign: Vector[ForeignPair],
    local: Set[String],
    version: String,
    places: Map[Entered, Place]
):

  /** The rulebook with nodes of `graph` in the place of titles. An entry that names what the graph
    * lacks is left out and noted.
    */
  def resolve(graph: CategoryGraph): (ResolvedBook, Vector[Note]) = Resolution(this, graph)()

object Rulebook:

  /** The rulebook in `folder`, or every error of every file of it, each naming its file as a path
    * inside the folder. Only `wiki.tsv` must be there; `log.tsv`, files whose names start with a
    * dot and unknown files are not read.
    */
  def read(folder: Path): Either[NonEmptyList[ReadError], Rulebook] = BookReader.read(folder)
