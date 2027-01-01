package ua.org.wikimedia.mediawiki4s.bots.topics.book

import java.nio.file.Path
import java.text.Normalizer
import java.util.Locale

import cats.data.NonEmptyList
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Rule
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, RatingNames}
import ua.org.wikimedia.mediawiki4s.tables.ReadError
import ua.org.wikimedia.mediawiki4s.title.{CategoryName, PageTitle}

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
  * @param split
  *   the word that splits a category in its subcategories' titles, "за" in "X за країною", as a
  *   title keeps it; `None` when the file names none
  */
final case class WikiFile(
    wiki: String,
    prefix: String,
    root: CategoryName,
    references: Vector[String],
    split: Option[String]
):

  /** The category `text` names: in NFC, a no-break space as a space, without the marks of the
    * direction of writing (U+200E, U+200F), with spaces for underscores and runs of either as one;
    * without the wiki's own prefix or `Category:` (in any case, a space before its colon allowed);
    * the first letter in upper case, as the wiki keeps a title, unless the wiki is a Wiktionary.
    * `None` when nothing is left. Another word before a colon is a part of the title.
    */
  def category(text: String): Option[CategoryName] =
    titled(unprefixed(WikiFile.joined(text))).map(CategoryName(_))

  /** The article `text` names: read as [[category]] does, with every word before a colon a part of
    * the title.
    */
  def article(text: String): Option[PageTitle] =
    titled(WikiFile.joined(text)).map(PageTitle(_))

  private def titled(title: String): Option[String] =
    Option.when(title.nonEmpty)(if wiki.endsWith(WikiFile.Wiktionary) then title else upper(title))

  private def unprefixed(joined: String): String =
    Vector(WikiFile.joined(prefix), WikiFile.CanonicalPrefix)
      .filter(_.nonEmpty)
      .filter(start => joined.regionMatches(true, 0, start, 0, start.length))
      .map(start => joined.drop(start.length).stripPrefix(" "))
      .collectFirst { case rest if rest.startsWith(":") => rest.drop(1).stripPrefix(" ") }
      .getOrElse(joined)

  // As MediaWiki does: a letter whose upper case is more than one, such as `ß`, stays.
  private def upper(title: String): String =
    val first = title.substring(0, title.offsetByCodePoints(0, 1))
    val raised = first.toUpperCase(Locale.ROOT)
    if raised.codePointCount(0, raised.length) == 1 then raised + title.drop(first.length)
    else title

object WikiFile:

  /** The prefix that every wiki reads for its category namespace. */
  private[topics] val CanonicalPrefix = "Category"

  private val Wiktionary = ".wiktionary"

  private val NoBreakSpace = '\u00a0'
  private val DirectionMarks = Set('\u200e', '\u200f')

  private[book] def joined(text: String): String =
    Normalizer
      .normalize(text, Normalizer.Form.NFC)
      .filterNot(DirectionMarks.contains)
      .replace(NoBreakSpace, ' ')
      .split("[ _]+")
      .filter(_.nonEmpty)
      .mkString(" ")

/** A line of `foreign.tsv`: `category` is plainly not of `subject`. */
final case class ForeignPair(subject: CategoryName, category: CategoryName)

/** What a rulebook holds that [[Rulebook.resolve]] may note as gone. */
enum Entered:
  case OfRoot
  case OfMark(mark: Mark)
  case OfTopic(topic: CategoryName)
  case OfTopicMark(topic: CategoryName, mark: Mark)
  case OfProject(topic: CategoryName)
  case OfExcept(topic: CategoryName, except: Except)
  case OfSubject(category: CategoryName)
  case OfMain(category: CategoryName)
  case OfForeign(pair: ForeignPair)
  case OfConcept(concept: Concept)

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
  *   the topics the metrics are measured on, the `general` and `local` lines of `subjects.tsv` in
  *   their order
  * @param main
  *   the main subjects, the `main` lines of `subjects.tsv`: under one of them every article should
  *   be. A category may be both
  * @param foreign
  *   the lines of `foreign.tsv`
  * @param concepts
  *   the lines of `concepts.tsv`
  * @param local
  *   the `subjects` that are `local`; the others are `general`
  * @param ratings
  *   how the wiki names the categories of its rated articles, `ratings.tsv`; `None` without it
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
    subjects: Vector[CategoryName],
    main: Vector[CategoryName],
    foreign: Vector[ForeignPair],
    concepts: Vector[Concept],
    local: Set[CategoryName],
    ratings: Option[RatingNames],
    version: String,
    places: Map[Entered, Place]
):

  /** The rulebook with nodes of `graph` in the place of titles. An entry that names what the graph
    * lacks is left out and noted.
    */
  def resolve(graph: CategoryGraph): (ResolvedBook, Vector[Note]) = Resolution(this, graph)()

  /** The rulebook with `entry` in it, in the place of the rule of its name, or of the mark that
    * speaks of the same link or categories; a pair of categories has one `share` or `nested`, in
    * whichever order they are named, as the files may have. An entry that is there already gives an
    * equal rulebook. `version` and `places` stay those of the files.
    */
  def withEntry(entry: Entry): Rulebook = entry match
    case Entry.OfRule(rule) =>
      if rules.exists(_.name == rule.name) then
        copy(rules = rules.map(held => if held.name == rule.name then rule else held))
      else copy(rules = rules :+ rule)
    case Entry.OfMark(mark) =>
      if marks.contains(mark) then this
      else copy(marks = marks.filterNot(Rulebook.subject(_) == Rulebook.subject(mark)) :+ mark)

  /** Where `entered` stands; what no file has stands in the rulebook. */
  private[book] def placed(entered: Entered): Place =
    places.getOrElse(entered, Place("the rulebook", None))

  /** What the reader of the files would refuse in the rulebook with `entry` in it: the rule's
    * properties that an `avoid` line names, or, for an `avoid` line, the rules and the topics'
    * `inside` lines that use its property. Empty when it would take it.
    */
  def refusals(entry: Entry): Vector[ReadError] = entry match
    case Entry.OfRule(rule) => Avoided.of(marks).errors(Vector(rule))
    case Entry.OfMark(mark) =>
      val avoided = Avoided.of(Vector(mark))
      val lines =
        for
          topic <- topics
          property <- topic.inside.map(_.property).distinct
          message <- avoided.message(property.text)
        yield BookFiles.error(placed(Entered.OfTopic(topic.topic)).file, None, message)
      avoided.errors(rules) ++ lines

  /** The topics' `except` lines that name `entry`, a rule or a lock, which the reader of the files
    * would refuse in the rulebook without it.
    */
  def excepting(entry: Entry): Vector[ReadError] =
    val named = entry match
      case Entry.OfRule(rule)                   => Some(Excepted.OfRule(rule.name) -> rule.name)
      case Entry.OfMark(Mark.Lock(category, _)) => Some(Excepted.OfLock(category) -> category.value)
      case Entry.OfMark(_)                      => None
    for
      (what, name) <- named.toVector
      topic <- topics
      except <- topic.except.distinct
      if except.what == what
    yield
      val place = placed(Entered.OfExcept(topic.topic, except))
      BookFiles.error(place.file, place.line, s"except $name, ${except.reason}")

  /** Whether the two say the same, wherever and in whatever order their rules and marks stand. */
  def says(other: Rulebook): Boolean = bare == other.bare

  private def bare: Rulebook =
    copy(rules = rules.sortBy(_.name), marks = marks.sortBy(_.line), version = "", places = Map())

  /** The rulebook's own entry that says what `entry` says, `None` when there is none: a rule of the
    * same name and text, or a mark of the same claim, whatever its reason and the order of the pair
    * that a `share` names.
    */
  def held(entry: Entry): Option[Entry] = entry match
    case Entry.OfRule(rule) =>
      rules.find(own => own.name == rule.name && own.text == rule.text).map(Entry.OfRule(_))
    case Entry.OfMark(mark) =>
      marks.find(_.ordered.claim == mark.ordered.claim).map(Entry.OfMark(_))

  /** The entry that [[withEntry]] puts `entry` in the place of, when it says something else: the
    * rule of its name with another text, the same link with another word, the same pair with
    * another ceiling.
    */
  def replaced(entry: Entry): Option[Entry] =
    if held(entry).isDefined then None
    else
      entry match
        case Entry.OfRule(rule) => rules.find(_.name == rule.name).map(Entry.OfRule(_))
        case Entry.OfMark(mark) =>
          marks.find(Rulebook.subject(_) == Rulebook.subject(mark)).map(Entry.OfMark(_))

  /** The rulebook without `entry`, equal to this one when it is not there: without the rule of its
    * name, whatever that says, or without that very mark.
    */
  def without(entry: Entry): Rulebook = entry match
    case Entry.OfRule(rule) => copy(rules = rules.filterNot(_.name == rule.name))
    case Entry.OfMark(mark) => copy(marks = marks.filterNot(_ == mark))

object Rulebook:

  /** The folders that [[read]] looks into, inside the rulebook's own. */
  private[topics] val Folders: Vector[String] =
    Vector(BookReader.RulesFolder, BookReader.TopicsFolder)

  /** The rule in `file`, which may stand anywhere, named by the file as one of the rulebook's is;
    * the error names the file without its folder.
    */
  def rule(file: Path): Either[ReadError, Rule] = BookReader.rule(file)

  /** The file that holds `entry` in a rulebook, as a path inside the folder. */
  private[topics] def fileOf(entry: Entry): String = entry match
    case Entry.OfRule(rule) => BookReader.ruleFile(rule.name)
    case Entry.OfMark(_)    => BookReader.MarksName

  /** Where a rejected rule named `name` is kept, as a path inside the folder; [[read]] does not
    * look there.
    */
  private[topics] def rejectedFile(name: String): String = BookReader.rejectedFile(name)

  /** What a mark speaks of, of which a book has one mark: a link whatever is said of it, a pair of
    * categories whatever is said of it, else what the mark's name says.
    */
  private[book] def subject(mark: Mark): Vector[String] = mark match
    case Mark.Link(_, parent, child, _) => Vector(Word.Link, parent.value, child.value)
    case Mark.Discuss(parent, child, _) => Vector(Word.Link, parent.value, child.value)
    case Mark.Share(a, b, _, _)         => pair(a, b)
    case Mark.Nested(inner, outer, _)   => pair(inner, outer)
    case other                          => Vector(other.name)

  private def pair(a: CategoryName, b: CategoryName): Vector[String] =
    Word.Share +: Vector(a, b).sorted.map(_.value)

  /** The rulebook in `folder`, or every error of every file of it, each naming its file as a path
    * inside the folder. Only `wiki.tsv` must be there; `log.tsv`, `rejected/`, files whose names
    * start with a dot and unknown files are not read.
    */
  def read(folder: Path): Either[NonEmptyList[ReadError], Rulebook] = BookReader.read(folder)
