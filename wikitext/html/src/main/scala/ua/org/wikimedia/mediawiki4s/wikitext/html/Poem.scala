package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.util.regex.{Matcher, Pattern}

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Php
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.{Attribute, HtmlAttributes}
import ua.org.wikimedia.mediawiki4s.wikitext.html.PageTags.Passage

/** A `<poem>`, whose lines stay lines, as MediaWiki's extension Poem has it.
  *
  * @param inside
  *   its text, as [[Poem.lines]] gives it
  * @param attributes
  *   those that a `<div>` may have
  * @param isCompact
  *   whether no paragraph is made of its first and last lines
  * @param lineBreak
  *   what stands for the end of a line
  */
final private[html] class Poem(
    val inside: Passage,
    attributes: Vector[Attribute],
    isCompact: Boolean,
    lineBreak: String
):

  /** The poem around the HTML of [[inside]]. */
  def html(text: String): String =
    // The breaks after rules of more than four dashes, which `lines` leaves there.
    val lines = Php.trimmed(text.replace(Poem.Rule + lineBreak, Poem.Rule))
    val newline = if isCompact then "" else "\n"
    s"<div${HtmlAttributes.written(Poem.named(attributes))}>$newline$lines$newline</div>"

private[html] object Poem:

  /** The attribute by which a poem is compact, whatever its value. */
  val Compact: String = "compact"

  private val Rule = "<hr />"
  private val Class = "class"
  private val Name = "poem"
  private val Closing = "</span>"
  private val Blank = "&#160;"

  // Only `\n` ends a line.
  private val Indented = Pattern.compile("(?dm)^(?<colons>:++)(?<line>.+)$")
  private val FirstNewline = Pattern.compile("\\A\n")
  private val LastNewline = Pattern.compile("\n\\z")
  private val Newline = Pattern.compile("(?dm)(?<!^----)\n")
  private val Blanks = Pattern.compile("(?dm)^ +")

  /** What stands around a line that begins with so many `colons`. */
  private def openingOf(colons: Int): String =
    "<span class=\"mw-poem-indented\" style=\"display: inline-block; " +
      s"margin-inline-start: ${colons.toString}em;\">"

  /** At most how many characters [[lines]] gives, told without making them: each short line of
    * `text` may become a hundred characters.
    */
  def mostLength(text: String, lineBreak: String): Long =
    def sum(pattern: Pattern)(added: Matcher => Long): Long =
      val found = pattern.matcher(text)
      Iterator.continually(found).takeWhile(_.find()).map(added).sum
    val indented = sum(Indented): line =>
      openingOf(line.end("colons") - line.start("colons")).length.toLong + Closing.length
    val blanks = sum(Blanks)(found => (found.end - found.start).toLong * Blank.length)
    text.length + indented + blanks + text.count(_ == '\n').toLong * lineBreak.length

  /** The wikitext of a poem's `text`, with `lineBreak` at the end of each line but the last. */
  def lines(text: String, lineBreak: String): String =
    val indented = Indented
      .matcher(text)
      .replaceAll: line =>
        val opening = openingOf(line.group("colons").length)
        Matcher.quoteReplacement(s"$opening${line.group("line")}$Closing")
    val bare = LastNewline.matcher(FirstNewline.matcher(indented).replaceFirst("")).replaceFirst("")
    val broken = Newline.matcher(bare).replaceAll(Matcher.quoteReplacement(s"$lineBreak\n"))
    Blanks.matcher(broken).replaceAll(blanks => Blank.repeat(blanks.group().length))

  /** `attributes` with the class of a poem before their own ones. */
  private def named(attributes: Vector[Attribute]): Vector[Attribute] =
    if attributes.exists(_.name == Class) then
      attributes.map(one =>
        if one.name == Class then one.copy(value = s"$Name ${one.value}") else one
      )
    else attributes :+ Attribute(Class, Name)
