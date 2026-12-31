package ua.org.wikimedia.mediawiki4s.bots.metrics.published.fund

import scala.util.matching.Regex

/** What a cell of a page's table has in braces: where a template begins and ends, and what a
  * `#switch` gives.
  */
private[published] object WikiTemplates:

  private val Open = "{{"
  private val Close = "}}"
  private val LinkOpen = "[["
  private val LinkClose = "]]"
  private val PlainOpen = "<nowiki>"
  private val PlainClose = "</nowiki>"

  /** What closes each opening. */
  private val Closing =
    Map(Open -> Close, LinkOpen -> LinkClose, PlainOpen -> PlainClose)

  private val Brackets = """\{\{|\}\}|</?nowiki>""".r
  private val WithLinks = """\{\{|\}\}|\[\[|\]\]|</?nowiki>""".r

  /** Characters that no wiki's text uses, for those that would cut a text or a template. */
  private val Masks = Vector('\n' -> '\uE000', '\r' -> '\uE000', '|' -> '\uE001')
  private val Hidden = Masks.toMap
  private val Shown = Masks.filterNot { case (shown, _) => shown == '\r' }.map(_.swap).toMap

  private val Switch = """(?si)\{\{\s*#switch:(.*)\}\}""".r
  private val Default = "#default"

  /** The lines of `text` that have a text, without the blanks around each. The lines in a template
    * stay as they are.
    */
  def trimmedLines(text: String): String =
    shown(hidden(text, Brackets).linesIterator.map(_.trim).filter(_.nonEmpty).mkString("\n"))

  private def shown(text: String): String = text.map(char => Shown.getOrElse(char, char))

  /** `text` with each `{{#switch:v|v = a|w = b}}` replaced by the `a` that it gives. One that
    * another template decides stays as it is, and so does any other template.
    */
  def resolved(text: String): String =
    replaced(text, Brackets)(part => switched(part).getOrElse(part))

  private def hidden(text: String, brackets: Regex): String =
    replaced(text, brackets)(_.map(char => Hidden.getOrElse(char, char)))

  /** From `start` to before `end`. */
  private final case class Span(start: Int, end: Int)

  /** The brackets that are still open, the last one first, and the spans that are closed and in no
    * other closed one, the last one first.
    */
  private final case class Found(open: List[Regex.Match], closed: List[Span]):

    /** Between `<nowiki>` and its end nothing else counts. */
    def next(bracket: Regex.Match): Found = open match
      case first :: outer if Closing.get(first.matched).contains(bracket.matched) =>
        Found(outer, Span(first.start, bracket.end) :: closed.dropWhile(_.start > first.start))
      case first :: _ if first.matched == PlainOpen => this
      case _ if Closing.contains(bracket.matched)   => copy(open = bracket :: open)
      case _                                        => this

  private def replaced(text: String, brackets: Regex)(change: String => String): String =
    val spans =
      brackets.findAllMatchIn(text).foldLeft(Found(Nil, Nil))(_.next(_)).closed.reverse.toVector
    val between = (0 +: spans.map(_.end)).zip(spans.map(_.start) :+ text.length)
    val kept = between.map((from, to) => text.substring(from, to))
    kept
      .zipAll(spans.map(span => change(text.substring(span.start, span.end))), "", "")
      .map((before, part) => before + part)
      .mkString

  /** A case of a switch: `name = value`, or a name alone, which has the value of the next one. */
  private final case class Case(name: String, value: Option[String])

  /** What a template gives when it is a switch whose text and names have no other template. */
  private def switched(template: String): Option[String] = template match
    case Switch(inside) =>
      val parts =
        hidden(inside, WithLinks).split("""\|""", -1).toVector.map(part => shown(part).trim)
      val cases = parts.drop(1).map(caseOf)
      val names = parts.take(1) ++ cases.map(_.name)
      Option.when(!names.exists(_.contains(Open)) && !cases.contains(Case(Default, None)))(
        chosen(parts.headOption.getOrElse(""), cases)
      )
    case _ => None

  /** Cut at the first `=`. */
  private def caseOf(part: String): Case = part.span(_ != '=') match
    case (name, "")    => Case(name, None)
    case (name, value) => Case(name.trim, Some(value.drop(1).trim))

  private val Number = """[+-]?(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?""".r
  private val WholeNumber = """[+-]?\d{1,18}""".r

  /** Whether a switch takes the two for the same: PHP compares two numbers by their value. */
  private def isSame(one: String, other: String): Boolean = one == other || ((one, other) match
    case (WholeNumber(), WholeNumber()) => one.toLong == other.toLong
    case (Number(), Number())           => one.toDouble == other.toDouble
    case _                              => false)

  private def chosen(of: String, cases: Vector[Case]): String =
    def default = cases.lastOption
      .filter(_.value.isEmpty)
      .map(_.name)
      .orElse(cases.find(_.name == Default).flatMap(_.value))
    cases
      .dropWhile(one => !isSame(one.name, of))
      .flatMap(_.value)
      .headOption
      .orElse(default)
      .getOrElse("")
