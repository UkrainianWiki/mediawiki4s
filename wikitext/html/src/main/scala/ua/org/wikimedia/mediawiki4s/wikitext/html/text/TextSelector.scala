package ua.org.wikimedia.mediawiki4s.wikitext.html.text

import java.util.Locale
import java.util.regex.Pattern

import ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy.{Element, PlainTree}

/** What names elements of a page, in the forms that [[TextRules.without]] tells. */
private[text] enum TextSelector:
  case OfTag(tag: String)
  case OfClass(name: String)
  case OfId(id: String)
  case OfTagWithClass(tag: String, name: String)

  /** As [[TextSelector.read]] takes it. */
  override def toString: String = this match
    case OfTag(tag)                => TextSelector.escaped(tag)
    case OfClass(name)             => s".${TextSelector.escaped(name)}"
    case OfId(id)                  => s"#${TextSelector.escaped(id)}"
    case OfTagWithClass(tag, name) =>
      s"${TextSelector.escaped(tag)}.${TextSelector.escaped(name)}"

private[text] object TextSelector:

  /** A character after a stroke is itself, as in CSS. */
  private val Name = """((?:[\p{L}\p{N}_-]|\\.)+)"""

  private val Tag = Name.r
  private val Class = s"\\.$Name".r
  private val Id = s"#$Name".r
  private val TagWithClass = s"$Name\\.$Name".r

  def read(selector: String): TextSelector = selector match
    case Tag(tag)                => OfTag(tagOf(tag))
    case Class(name)             => OfClass(plain(name))
    case Id(id)                  => OfId(plain(id))
    case TagWithClass(tag, name) => OfTagWithClass(tagOf(tag), plain(name))
    case _                       =>
      throw IllegalArgumentException(
        s"\"$selector\" is no selector of the forms tag, .class, #id and tag.class"
      )

  private def tagOf(name: String): String = plain(name).toLowerCase(Locale.ROOT)

  private def escaped(name: String): String =
    name.replaceAll("""[^\p{L}\p{N}_-]""", """\\$0""")

  private def plain(name: String): String = name.replaceAll("""\\(.)""", "$1")

/** Finds the elements that one of `all` names. */
final private[text] class Selectors(all: Vector[TextSelector]):

  import TextSelector.*

  private val tags = all.collect { case OfTag(tag) => tag }.toSet
  private val classes = all.collect { case OfClass(name) => name }.toSet
  private val ids = all.collect { case OfId(id) => id }.toSet
  private val classesOfTags: Map[String, Set[String]] =
    all
      .collect { case OfTagWithClass(tag, name) => tag -> name }
      .groupMap((tag, _) => tag)((_, name) => name)
      .map((tag, names) => tag -> names.toSet)

  def matches(element: Element): Boolean =
    val tag = element.tag.name
    tags(tag) || (element.attributes.nonEmpty && {
      val ofTag = classesOfTags.getOrElse(tag, Set.empty)
      Selectors.classesOf(element).exists(one => classes(one) || ofTag(one)) ||
      PlainTree.attribute(element, "id").exists(ids)
    })

private[text] object Selectors:

  private val Blanks = Pattern.compile("[ \\t\\n\\f\\r]+")

  def classesOf(element: Element): Iterator[String] = wordsOf(element, "class")

  /** The words of the attribute `name`. */
  def wordsOf(element: Element, name: String): Iterator[String] =
    PlainTree
      .attribute(element, name)
      .iterator
      .flatMap(Blanks.split(_))
      .filter(_.nonEmpty)
