package ua.org.wikimedia.mediawiki4s.wikitext.expand.filter

import java.lang.StringBuilder as Written

import scala.annotation.tailrec

/** Lets through only the tags that a page may have, on a wiki whose links begin with `protocols`,
  * and writes the `<` of every other as text (`Sanitizer::internalRemoveHtmlTags`).
  */
final private[wikitext] class TagFilter(protocols: Vector[String]):

  import TagFilter.*

  val attributes: AttributeFilter = AttributeFilter(protocols)

  /** `text` without comments and with no other tags than the allowed ones. `unmarked` gives the
    * text of an attribute with what stands behind its marks, so that all of it is checked.
    */
  def filtered(text: String, unmarked: String => String = identity): String =
    val plain = Comments.removed(text)
    val out = Written(plain.length + plain.length / Spare)

    @tailrec def from(at: Int): String =
      val next = plain.indexOf('<', at + 1)
      val end = if next < 0 then plain.length else next
      val shut = plain.indexOf('>', at, end)
      if shut < 0 || !writeTag(at + 1, shut) then
        out.append("&lt;")
        writeText(at + 1, end)
      else writeText(shut + 1, end)
      if next < 0 then out.toString else from(next)

    /** Writes the tag between `start` and the `>` at `shut`, when a page may have it. */
    def writeTag(start: Int, shut: Int): Boolean =
      val isEnd = plain.charAt(start) == '/'
      val nameStart = if isEnd then start + 1 else start
      val nameEnd = endOfName(plain, nameStart, shut)
      val name = Attributes.lowered(plain.substring(nameStart, nameEnd))
      if !Allowed(name) then false
      else
        val isClosed = shut > nameEnd && plain.charAt(shut - 1) == '/'
        val written = unmarked(plain.substring(nameEnd, if isClosed then shut - 1 else shut))
        val read = Attributes.read(written)
        val isAllowed = isWhole(name, read)
        if isAllowed then
          out.append(if isEnd then "</" else "<").append(name)
          out.append(attributes.written(attributes.allowed(read, name)))
          out.append(
            if !isClosed || !Closable(name) then ">"
            else if Empty(name) then "/>"
            else s"></$name>"
          ): Unit
        isAllowed

    def writeText(start: Int, end: Int): Unit =
      val shut = plain.indexOf('>', start, end)
      if shut < 0 then out.append(plain, start, end): Unit
      else
        out.append(plain, start, shut).append("&gt;")
        writeText(shut + 1, end)

    val first = plain.indexOf('<')
    if first < 0 then plain.replace(">", "&gt;")
    else
      writeText(0, first)
      from(first)

private[wikitext] object TagFilter:

  /** How much longer the filtered text may be before its room must grow: an eighth. */
  private val Spare = 8

  @tailrec private def endOfName(text: String, at: Int, shut: Int): Int =
    if at >= shut || "\t\n\u000b\f\r />\u0000".indexOf(text.charAt(at)) >= 0 then at
    else endOfName(text, at + 1, shut)

  /** Elements that have no end. */
  private val Empty = Set("br", "wbr", "hr", "meta", "link")

  /** Elements for which `<li/>` is an empty one; for any other it is `<li>`. */
  private val Closable = Empty ++ Set("li", "dt", "dd")

  val Allowed: Set[String] = Closable ++
    """b bdi del i ins u font big small sub sup h1 h2 h3 h4 h5 h6 cite code em s strike strong tt var
      |div center blockquote ol ul dl table caption pre ruby rb rp rt rtc p span abbr dfn kbd samp
      |data time mark tr td th q bdo""".stripMargin.split("\\s+")

  /** Whether `<{name}/>` is an element with nothing in it, and has an end. */
  def isPair(name: String): Boolean = Closable(name) && !Empty(name)

  /** Whether a tag has the attributes without which it stays text. */
  def isWhole(name: String, attributes: Vector[Attribute]): Boolean =
    Needed.getOrElse(name, Vector.empty).forall(need => attributes.exists(_.name == need))

  private val Needed =
    Map("meta" -> Vector("itemprop", "content"), "link" -> Vector("itemprop", "href"))
