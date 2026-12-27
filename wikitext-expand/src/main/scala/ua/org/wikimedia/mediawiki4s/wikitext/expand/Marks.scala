package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.util.regex.Matcher

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Marks.*

/** The tags of one expansion, which stand in its texts as marks, as MediaWiki's do. A page cannot
  * write a mark, so what looks at a text, such as `{{lc:…}}`, never sees or changes a tag.
  *
  * @param notice
  *   the text of a message with its number filled in
  */
private[expand] final class Marks(notice: (String, String) => String):

  private val made = mutable.ArrayBuffer.empty[Tag]

  def tags: Vector[Tag] = made.toVector

  def size: Int = made.size

  /** Forgets the tags after the first `size`. */
  def cutTo(size: Int): Unit = made.takeInPlace(size)

  /** Keeps `tag` and gives its mark. */
  def add(tag: Tag): String =
    made += tag
    f"$Prefix-${tag.name}-${made.size - 1}%08X$Suffix"

  /** `text` with the tags written out in place of their marks. Like MediaWiki it stops at tags that
    * are too deep in one another or too much text together, which `#tag` can make: each tag may
    * stand in the next one twice.
    */
  def writtenOut(text: String): String =
    var bytes = 0L
    def out(text: String, depth: Int): String =
      if !text.contains(Prefix) then text
      else
        Mark.replaceAllIn(
          text,
          mark =>
            val written =
              if mark.group("index") == null then OmittedNotice
              else if depth >= MostDepth then
                errorSpan(notice("unstrip-depth-warning", MostDepth.toString))
              else
                val inside = source(made(Integer.parseInt(mark.group("index"), Hexadecimal)))
                bytes += Escaping.bytes(inside)
                if bytes > MostBytes then
                  errorSpan(notice("unstrip-size-warning", MostBytes.toString))
                else out(inside, depth + 1)
            Matcher.quoteReplacement(written)
        )
    out(text, 0)

  private def source(tag: Tag): String =
    val attributes = tag.attributes.map: (name, value) =>
      s""" ${Escaping.htmlWithApostrophe(name)}="${Escaping.html(writtenOut(value))}""""
    val opening = s"<${tag.name}${tag.attributeText}${attributes.mkString}"
    tag.content.fold(s"$opening/>")(content => s"$opening>$content${tag.close}")

private[expand] object Marks:

  private val Prefix = "\u007f'\"`UNIQ-"
  private val Suffix = "-QINU`\"'\u007f"

  /** Stands for [[OmittedNotice]], so that no function sees it as text. */
  val Omitted: String = s"$Prefix-item-0-$Suffix"

  private val OmittedNotice =
    "<!-- WARNING: template omitted, post-expand include size too large -->"

  private val Mark =
    s"$Prefix-(?:item-0-|[^\u007f<>&'\"]+-(?<index>[0-9A-F]{8}))$Suffix".r

  private val Hexadecimal = 16

  /** Those of MediaWiki's `StripState`. */
  private val MostDepth = 20
  private val MostBytes = 5_000_000

  /** `text` without its marks. */
  def removed(text: String): String =
    if text.contains(Prefix) then Mark.replaceAllIn(text, "") else text

  def errorSpan(text: String): String = s"""<span class="error">$text</span>"""

  /** `text` with `change` made on all of it but the marks (`Parser::markerSkipCallback`). */
  def around(text: String)(change: String => String): String =
    if !text.contains(Prefix) then change(text)
    else
      val out = StringBuilder()
      val end = Mark
        .findAllMatchIn(text)
        .foldLeft(0): (from, mark) =>
          out ++= change(text.substring(from, mark.start))
          out ++= mark.matched
          mark.end
      out ++= change(text.substring(end))
      out.toString
