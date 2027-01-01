package ua.org.wikimedia.mediawiki4s.wikitext.html.tags

import java.nio.charset.StandardCharsets.UTF_8
import java.util.regex.Pattern

import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.{Attribute, AttributeFilter, Attributes}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Escaping, Php, Problem, Tag, TagPlace}
import ua.org.wikimedia.mediawiki4s.wikitext.html.PageTags.Part
import ua.org.wikimedia.mediawiki4s.wikitext.html.highlight.{CodeFrame, Languages}

/** `<syntaxhighlight>` and `<source>`, its older name, without colours (`SyntaxHighlight` of
  * MediaWiki). Links in attributes begin with one of `protocols`.
  */
final private[html] class HighlightTags(protocols: Vector[String]) extends TagExtension:
  import HighlightTags.*

  private val filter = AttributeFilter(protocols)

  def names: Set[String] = Set("syntaxhighlight", "source")

  def onPage(page: PageOfTags): TagsOnPage = new TagsOnPage:
    private val isRead = page.cell(false)

    def read(tag: Tag, place: TagPlace): ReadTag =
      isRead.set(true)
      // A name that `#tag` gives may hold anything. MediaWiki shows marks of its own in the values.
      val attributes = Attributes
        .of(tag.copy(attributes = place.attributes))
        .filter(one => Attributes.isName(one.name))
        .map(one => one.copy(value = page.unmarked(one.value)(_ => Some(""))))
      def value(name: String): Option[String] = attributes.find(_.name == name).map(_.value)
      val lexer = value("lang").flatMap(Languages.lexer)
      val frame = CodeFrame(
        filter.allowed(attributes, "div").filter(isKept),
        lexer,
        isRightToLeft = value("dir").contains("rtl"),
        hasLines = value("line").isDefined,
        hasCopy = value("copy").isDefined
      )
      val isInline = value("inline").isDefined || value("enclose").contains("none")
      val code = codeOf(tag.content.getOrElse(""))
      for name <- lexer if hasColours(code) do page.tell(Problem.Kind.NoHighlighting(name))
      val html = if isInline then inLine(frame, code) else block(frame, code)
      ReadTag(Vector(Part.Html(html)), Print.Source)

    /** Whether MediaWiki gives `code`, which is in a language that it knows, to Pygments. */
    private def hasColours(code: String): Boolean =
      code.nonEmpty && code.getBytes(UTF_8).length <= MostBytes && page.mayAsk() &&
        !OwnTokens.matcher(code).find()

    private def inLine(frame: CodeFrame, code: String): String =
      frame.inLine(escaped(Php.trimmed(code)).replace('\n', ' '))

    private def block(frame: CodeFrame, code: String): String =
      // Nothing in it is read as wikitext, nor as lines of the page.
      frame.block(if code.isEmpty then "" else page.aside(s"<pre>${escaped(code)}</pre>"))

    /** `code` as HTML, which may be five times as long. */
    private def escaped(code: String): String =
      val html = InHtml.in(code)
      page.holdBeside(html.length.toLong)
      html

    def ask(): Unit = ()

    override def scripts: Vector[String] =
      if isRead.value then Vector(Script) else Vector.empty

private[html] object HighlightTags:

  /** The module of scripts of each page with a code. */
  private val Script = "ext.pygments.view"

  /** A longer code has no colours in MediaWiki (`HIGHLIGHT_MAX_BYTES`). */
  private val MostBytes = 102_400

  /** MediaWiki leaves a code with this plain, so that Pygments does not read it as its own tokens.
    */
  private val OwnTokens = Pattern.compile("(?i)x-pygments-tokens")

  private val InHtml = Escaping.Replacements("&" -> "&amp;", "<" -> "&lt;", ">" -> "&gt;")

  /** `text` without the line breaks around it and the blanks at its end. */
  private def codeOf(text: String): String =
    val from = text.indexWhere(_ != '\n')
    if from < 0 then ""
    else
      val until = text.lastIndexWhere(!Blank(_)) + 1
      if until <= from then "" else text.substring(from, until)

  private val Blank = " \t\n\r\u0000\u000b".toSet

  /** Of all that a `<div>` may have these alone are left to the tag. */
  private def isKept(one: Attribute): Boolean =
    Own(one.name) || one.name.startsWith("data-") || one.name.startsWith("xmlns:")

  private val Own = Set("style", "class", "id")
