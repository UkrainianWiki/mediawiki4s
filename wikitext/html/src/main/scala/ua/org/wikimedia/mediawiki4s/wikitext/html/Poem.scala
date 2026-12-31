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

  // Only `\n` ends a line.
  private val Indented = Pattern.compile("(?dm)^(?<colons>:++)(?<line>.+)$")
  private val FirstNewline = Pattern.compile("\\A\n")
  private val LastNewline = Pattern.compile("\n\\z")
  private val Newline = Pattern.compile("(?dm)(?<!^----)\n")
  private val Blanks = Pattern.compile("(?dm)^ +")

  /** The wikitext of a poem's `text`, with `lineBreak` at the end of each line but the last. */
  def lines(text: String, lineBreak: String): String =
    val indented = Indented
      .matcher(text)
      .replaceAll: line =>
        val opening = "<span class=\"mw-poem-indented\" style=\"display: inline-block; " +
          s"margin-inline-start: ${line.group("colons").length.toString}em;\">"
        Matcher.quoteReplacement(s"$opening${line.group("line")}</span>")
    val bare = LastNewline.matcher(FirstNewline.matcher(indented).replaceFirst("")).replaceFirst("")
    val broken = Newline.matcher(bare).replaceAll(Matcher.quoteReplacement(s"$lineBreak\n"))
    Blanks.matcher(broken).replaceAll(blanks => "&#160;".repeat(blanks.group().length))

  /** `attributes` with the class of a poem before their own ones. */
  private def named(attributes: Vector[Attribute]): Vector[Attribute] =
    if attributes.exists(_.name == Class) then
      attributes.map(one =>
        if one.name == Class then one.copy(value = s"$Name ${one.value}") else one
      )
    else attributes :+ Attribute(Class, Name)
