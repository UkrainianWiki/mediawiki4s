package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import ua.org.wikimedia.mediawiki4s.bots.topics.book.*
import ua.org.wikimedia.mediawiki4s.dumps.categories.RatingNames

/** A line of a rulebook, or a rule of it, as a person reads it.
  *
  * @param text
  *   what tells it from others that are shown alike: the whole text of a rule
  */
private[cycle] final case class BookLine(shown: String, text: String)

/** What the files of a rulebook say, line by line; the order of the lines never matters. */
private[cycle] object BookLines:

  /** What a file has in the place of a name that there is none of. */
  private val Unnamed = "-"

  def of(book: Rulebook): Vector[BookLine] =
    val rules = book.rules.map { rule =>
      BookLine(s"${VerdictLog.named(Entry.OfRule(rule))}, a rule: ${rule.reason}", rule.text)
    }
    val lines = wiki(book.wiki) ++ book.ratings.toVector.flatMap(ratings) ++
      book.marks.map(mark => s"${VerdictLog.named(Entry.OfMark(mark))}: ${mark.reason}") ++
      book.topics.flatMap(topic) ++ book.subjects.map { title =>
        val kind = if book.local(title) then "local" else "general"
        s"$kind subject ${title.value}"
      } ++ book.main.map(title => s"main subject ${title.value}") ++
      book.foreign.map { pair =>
        s"foreign to ${pair.subject.value}: ${pair.category.value}"
      } ++ book.concepts.map(concept)
    rules ++ lines.map(BookLine(_, ""))

  private def wiki(file: WikiFile): Vector[String] =
    val lines = Vector(
      s"wiki ${file.wiki}",
      s"prefix ${file.prefix}",
      s"root ${file.root.value}",
      s"references ${file.references.mkString(", ")}"
    ) ++ file.split.map(word => s"split $word")
    lines.map(line => s"wiki.tsv: $line")

  /** The lines of `ratings.tsv`, whose order says only which grade is the better. */
  private def ratings(names: RatingNames): Vector[String] =
    def ranked(words: Vector[String]): String = s"the best first: ${words.mkString(", ")}"
    def graded(word: Option[String]): String = word.getOrElse(Unnamed)
    val qualities = (names.kinds.flatMap(_.quality) ++ names.levels.flatMap(_.quality)).distinct
    val importances = names.importances.flatMap(_.importance)
    val lines = s"project ${names.project}" +: (
      names.kinds.map(kind => s"kind ${graded(kind.quality.map(_.word))}: ${kind.start}") ++
        names.levels.map(of => s"level ${graded(of.quality.map(_.word))}: ${of.ending}") ++
        names.importances.map { of =>
          s"importance ${graded(of.importance.map(_.word))}: ${of.ending}"
        } ++ Vector(
          s"qualities, ${ranked(qualities.sorted.map(_.word))}",
          s"importances, ${ranked(importances.sorted.map(_.word))}"
        )
    )
    lines.map(line => s"ratings.tsv: $line")

  private def topic(file: TopicFile): Vector[String] =
    val lines = Vector("a file of its own") ++ file.except.map { except =>
      val what = except.what match
        case Excepted.OfRule(name)     => name
        case Excepted.OfLock(category) => s"the lock of ${category.value}"
      s"except $what, ${except.reason}"
    } ++ file.inside.map(statement("inside", _)) ++ file.outside.map(statement("outside", _)) ++
      file.marks.map(mark => s"${mark.name}, ${mark.reason}") ++ file.project.map {
        case OwnProject.Named(name) => s"project $name"
        case OwnProject.NoProject   => s"project $Unnamed"
      } ++ file.beside.map(name => s"project of ${name.wiki}, ${name.project}")
    lines.map(line => s"topic ${file.topic.value}: $line")

  private def statement(word: String, of: Statement): String =
    val below = if of.subclasses then " with subclasses" else ""
    s"$word ${of.property.text} ${of.item.text}$below, ${of.reason}"

  private def concept(concept: Concept): String =
    val what = concept match
      case Concept.Lock(item, _)       => s"concept lock ${item.text}"
      case Concept.In(topic, item, _)  => s"concept of ${topic.value}: in ${item.text}"
      case Concept.Out(topic, item, _) => s"concept of ${topic.value}: out ${item.text}"
    s"$what: ${concept.reason}"
