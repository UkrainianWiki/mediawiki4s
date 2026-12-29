package ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy

import java.text.Normalizer
import java.util.regex.Pattern

import ua.org.wikimedia.mediawiki4s.wikitext.CharacterReferences
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Codes
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.{
  Attribute as Written,
  AttributeFilter,
  StyleFilter,
  TagFilter
}

/** The tags of a title that a page gives itself, on a wiki whose links begin with `protocols`
  * (`Sanitizer::removeSomeTags` as `CoreParserFunctions::displaytitle` calls it).
  */
final private[wikitext] class TitleTags(protocols: Vector[String]):

  import TitleTags.*

  private val filter = AttributeFilter(protocols)

  /** `text` as HTML with all its tags closed; `None` with a tag that no title may have. MediaWiki
    * writes such a tag as text, which no title of a page has.
    */
  def filtered(text: String): Option[Repaired] =
    val copies = Copies(MostCopies)
    val builder = TreeBuilder(copies, wrapsText = false)
    val tables = Tables(builder, BodyTags(builder))
    val reader = Reader(tables)
    HtmlTokens(Codes.normal(text), reader).read()
    tables.finished()
    Option.unless(reader.isRefused):
      Repaired(HtmlWriter(builder.root, identity).written, !copies.isExhausted)

  /** Tells `next` what a title may have, its codes read. */
  final private class Reader(next: HtmlTokens.Reader) extends HtmlTokens.Reader:

    var isRefused: Boolean = false // scalafix:ok DisableSyntax.var

    def text(text: String): Unit = next.text(CharacterReferences.decoded(text))
    def comment(text: String): Unit = ()
    def style(attributes: Vector[Attribute], text: String): Unit = isRefused = true

    def start(name: String, attributes: Vector[Attribute]): Unit =
      val read = attributes.map: one =>
        val value = CharacterReferences.decoded(one.value)
        Written(one.name, if one.name == "style" then styleOf(value) else value)
      if !mayHave(name) || !TagFilter.isWhole(name, read) then isRefused = true
      else next.start(name, filter.allowed(read, name).map(one => Attribute(one.name, one.value)))

    override def startClosed(name: String, attributes: Vector[Attribute]): Unit =
      start(name, attributes)
      if TagFilter.isPair(name) then end(name)

    def end(name: String): Unit = if mayHave(name) then next.end(name) else isRefused = true

private[wikitext] object TitleTags:

  /** `html` with its codes read, as a notice shows it
    * (`Sanitizer::decodeCharReferencesAndNormalize`).
    */
  def shown(html: String): String =
    val decoded = CharacterReferences.decoded(html)
    if decoded == html then html else Normalizer.normalize(decoded, Normalizer.Form.NFC)

  /** The text of `html` in one line, by which the title is known. */
  def plain(html: String): String = Blanks.matcher(PlainText.of(html)).replaceAll(" ")

  private val Blanks = Pattern.compile("[ \\r\\n\\t]+")

  /** A style by which a title could hide what it is of. */
  private def styleOf(value: String): String =
    val checked = StyleFilter.checked(value)
    if Hiding.findFirstIn(checked).isDefined then "/* attempt to bypass $wgRestrictDisplayTitle */"
    else checked

  private val Hiding = "(?i)(?:display|user-select|visibility)\\s*:".r

  private def mayHave(name: String): Boolean = TagFilter.Allowed(name) && !Refused(name)

  /** Tags of a page that its title may not have. */
  private val Refused: Set[String] =
    ("h1 h2 h3 h4 h5 h6 div blockquote ol ul li hr table tr th td dl dd caption p ruby rb rt rtc " +
      "rp br").split(' ').toSet

  /** How often formatted text may begin again: far more than any title needs. */
  private val MostCopies = 10_000
