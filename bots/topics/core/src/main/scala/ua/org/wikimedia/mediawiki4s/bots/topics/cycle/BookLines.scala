package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import ua.org.wikimedia.mediawiki4s.bots.topics.Titles
import ua.org.wikimedia.mediawiki4s.bots.topics.book.*

/** A line of a rulebook, or a rule of it, as a person reads it.
  *
  * @param text
  *   what tells it from others that are shown alike: the whole text of a rule
  */
private[cycle] final case class BookLine(shown: String, text: String)

/** What the files of a rulebook say, line by line; the order of the lines never matters. */
private[cycle] object BookLines:

  def of(book: Rulebook): Vector[BookLine] =
    val rules = book.rules.map { rule =>
      BookLine(s"${VerdictLog.named(Entry.OfRule(rule))}, a rule: ${rule.reason}", rule.text)
    }
    val lines = wiki(book.wiki) ++
      book.marks.map(mark => s"${VerdictLog.named(Entry.OfMark(mark))}: ${mark.reason}") ++
      book.topics.flatMap(topic) ++ book.subjects.map { title =>
        val kind = if book.local(title) then "local" else "general"
        s"$kind subject ${Titles.spaced(title)}"
      } ++ book.main.map(title => s"main subject ${Titles.spaced(title)}") ++
      book.foreign.map { pair =>
        s"foreign to ${Titles.spaced(pair.subject)}: ${Titles.spaced(pair.category)}"
      } ++ book.concepts.map(concept)
    rules ++ lines.map(BookLine(_, ""))

  private def wiki(file: WikiFile): Vector[String] =
    val lines = Vector(
      s"wiki ${file.wiki}",
      s"prefix ${file.prefix}",
      s"root ${Titles.spaced(file.root)}",
      s"references ${file.references.mkString(", ")}"
    ) ++ file.split.map(word => s"split $word")
    lines.map(line => s"wiki.tsv: $line")

  private def topic(file: TopicFile): Vector[String] =
    val lines = file.except.map { except =>
      val what = except.what match
        case Excepted.OfRule(name)     => name
        case Excepted.OfLock(category) => s"the lock of ${Titles.spaced(category)}"
      s"except $what, ${except.reason}"
    } ++ file.inside.map(statement("inside", _)) ++ file.outside.map(statement("outside", _)) ++
      file.marks.map(mark => s"${mark.name}, ${mark.reason}")
    lines.map(line => s"topic ${Titles.spaced(file.topic)}: $line")

  private def statement(word: String, of: Statement): String =
    val below = if of.subclasses then " with subclasses" else ""
    s"$word ${of.property.text} ${of.item.text}$below, ${of.reason}"

  private def concept(concept: Concept): String =
    val what = concept match
      case Concept.Lock(item, _)       => s"concept lock ${item.text}"
      case Concept.In(topic, item, _)  => s"concept of ${Titles.spaced(topic)}: in ${item.text}"
      case Concept.Out(topic, item, _) => s"concept of ${Titles.spaced(topic)}: out ${item.text}"
    s"$what: ${concept.reason}"
