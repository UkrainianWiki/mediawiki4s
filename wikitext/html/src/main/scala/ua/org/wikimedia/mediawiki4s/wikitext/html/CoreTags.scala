package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.util.regex.Pattern

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Escaping, Tag}

/** What stands for a tag in the page. HTML that `isLast` is put in after the lists and paragraphs
  * are made, so nothing in it is read as wikitext.
  */
final private[html] case class TagHtml(html: String, isLast: Boolean)

/** The tags of MediaWiki itself, `<nowiki>` and `<pre>` (`ParserCoreTagHooks`). `withoutMarks`
  * takes the marks out of an attribute, `source` gives a tag as it is written.
  */
final private[html] class CoreTags(
    attributes: AttributeFilter,
    withoutMarks: String => String,
    source: Tag => String
):

  import CoreTags.*

  def html(tag: Tag): TagHtml =
    val content = tag.content.getOrElse("")
    Attributes.lowered(tag.name) match
      case "nowiki" =>
        TagHtml(InNowiki.in(content), true)
      case "pre" => TagHtml(preformatted(tag, content), false)
      case _     => TagHtml(unsupported(source(tag)), true)

  private def preformatted(tag: Tag, content: String): String =
    val written = Attributes.read(tag.attributeText)
    // A name that `#tag` gives was not read from the text of a tag: it may hold anything, a mark too.
    val added = tag.attributes
      .map(Attribute(_, _))
      .filter(one => Attributes.isName(one.name) && !written.exists(_.name == one.name))
    val clean = (written ++ added).map(one => one.copy(value = withoutMarks(one.value)))
    val allowed = attributes
      .allowed(clean, "pre")
      .map(one => one.copy(name = Attributes.lowered(one.name)))
    val inside = escaped(withoutNowiki(content)).replace("\u0338", "&#x338;")
    s"<pre${HtmlAttributes.written(allowed)}>$inside</pre>"

private[html] object CoreTags:

  /** The class of what stands for a tag that is not read. */
  val NotSupported: String = "mw4s-unsupported"

  /** Whether the page has the HTML of the tag `name`. */
  def isRead(name: String): Boolean = name == "nowiki" || name == "pre"

  /** What stands for `source`, wikitext that is not read. */
  def unsupported(source: String): String =
    s"<span class=\"$NotSupported\">${escaped(source)}</span>"

  private val InNowiki =
    Escaping.Replacements("-{" -> "-&#123;", "}-" -> "&#125;-", "<" -> "&lt;", ">" -> "&gt;")

  /** Codes and marks stay as they are. */
  private def escaped(text: String): String = text.replace("<", "&lt;").replace(">", "&gt;")

  private val Nowiki = Pattern.compile("(?i)<(/?)nowiki>")

  /** `text` without each `<nowiki>` and its end; one without an end stays. */
  private def withoutNowiki(text: String): String =
    val out = StringBuilder()
    val tags = Nowiki.matcher(text)

    /** Up to `written` the text is written. After it an open `<nowiki>` stands at `open`, whose
      * contents begin at `inside`; -1 for none.
      */
    @tailrec def from(written: Int, open: Int, inside: Int): String =
      if !tags.find() then out.append(text.substring(written)).toString
      else if tags.group(1).isEmpty then
        if open < 0 then from(written, tags.start, tags.end) else from(written, open, inside)
      else if open < 0 then from(written, open, inside)
      else
        out ++= text.substring(written, open)
        out ++= text.substring(inside, tags.start)
        from(tags.end, -1, -1)
    from(0, -1, -1)
