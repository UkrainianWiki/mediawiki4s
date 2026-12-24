package ua.org.wikimedia.mediawiki4s.bots.popular.ui

/** Markup that is safe to put in a page as it is: the text of an `html"…"`, or [[Html.trusted]].
  * Two are equal when their texts are.
  */
final class Html private[ui] (val text: String):

  override def equals(other: Any): Boolean =
    other match
      case that: Html => that.text == text
      case _          => false

  override def hashCode: Int = text.hashCode

object Html:

  /** Text as markup: `&`, `<`, `>`, `"` and `'` written as references, everything else as it is, so
    * it stands as the text of an element or as a quoted attribute's value.
    */
  def escape(text: String): String =
    text.flatMap {
      case '&'   => "&amp;"
      case '<'   => "&lt;"
      case '>'   => "&gt;"
      case '"'   => "&quot;"
      case '\''  => "&#39;"
      case other => other.toString
    }

  /** Markup made by the bot itself (the cards' SVG), put in as it is. */
  private[ui] def trusted(markup: String): Html = new Html(markup)

  /** The parts one after another. */
  def join(parts: Iterable[Html]): Html = new Html(parts.map(_.text).mkString)

/** What `html"…"` takes: markup as it is, or a value it writes as text. */
type HtmlPart = Html | String | Int | Long | Iterable[Html]

extension (context: StringContext)

  /** Markup written in the source, with every interpolated value escaped unless it is already
    * [[Html]]; several parts of markup are joined. The source's own text takes the escapes `s"…"`
    * takes.
    *
    * For literal interpolation only: the parts of the `StringContext` are put in as markup,
    * unescaped, so a `StringContext` built from a value (`StringContext(text).html()`) would put
    * that value in as it is. Text from anywhere else goes in as an interpolated value.
    */
  def html(parts: HtmlPart*): Html =
    StringContext.checkLengths(parts, context.parts)
    val source = context.parts.map(StringContext.processEscapes)
    val values = parts.map {
      case markup: Html            => markup.text
      case text: String            => Html.escape(text)
      case number: Int             => number.toString
      case number: Long            => number.toString
      case several: Iterable[Html] => Html.join(several).text
    }
    Html.trusted(source.zipAll(values, "", "").map((before, value) => before + value).mkString)
