package ua.org.wikimedia.mediawiki4s.wikitext.html

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.Attributes

/** Finds the `:` of `; term : text`, which stands in no tag, in no element and in no text for
  * variants, `-{…}-` (`BlockLevelPass::findColonNoLinks`).
  */
private[html] object DefinitionColon:

  /** Where the first one from `from` on stands in `line`; -1 for none. */
  def in(line: String, from: Int): Int =

    /** From `at`, which is in the text of `depth` elements. */
    @tailrec def inText(at: Int, depth: Int): Int =
      val next = line.indexWhere(char => char == ':' || char == '<' || char == '-', at)
      if next < 0 then -1
      else if line.charAt(next) == '<' then
        val tag = Tag.at(line, next)
        if tag.end < 0 then -1 else inText(tag.end, (depth + tag.depth).max(0))
      else if line.startsWith(VariantStart, next) then
        val end = afterVariants(line, next + VariantStart.length)
        if end < 0 then -1 else inText(end, depth)
      else if line.charAt(next) == ':' && depth == 0 then next
      else inText(next + 1, depth)

    inText(from, 0)

  private val VariantStart = "-{"
  private val VariantEnd = "}-"

  /** After the end of the variants whose text begins at `from`; -1 for no end. */
  private def afterVariants(line: String, from: Int): Int =
    /** The first `pattern` from `at` on, the end of the line for none. `last` was the first one
      * from an earlier place on: only when it is passed does anybody look again.
      */
    def next(pattern: String, at: Int, last: Int): Int =
      if last >= at then last
      else
        val found = line.indexOf(pattern, at)
        if found < 0 then line.length else found

    @tailrec def after(at: Int, depth: Int, lastStart: Int, lastEnd: Int): Int =
      val start = next(VariantStart, at, lastStart)
      val end = next(VariantEnd, at, lastEnd)
      if end == line.length then -1
      else if start < end then after(start + VariantStart.length, depth + 1, start, end)
      else if depth == 1 then end + VariantEnd.length
      else after(end + VariantEnd.length, depth - 1, start, end)

    after(from, 1, -1, -1)

  /** What a `<` begins: where the text goes on, -1 for never, and by how many elements it is deeper
    * then.
    */
  final private case class Tag(end: Int, depth: Int)

  private object Tag:

    def at(line: String, start: Int): Tag =
      line.lift(start + 1) match
        case None      => Tag(-1, 0)
        case Some('/') => Tag(after(line, ">", start + "</".length), -1)
        case Some('!') => Tag(afterComment(line, start + "<!".length), 0)
        case Some('>') => Tag(start + "<>".length, 0)
        case Some(_)   => opening(line, start + 1)

    private def after(line: String, end: String, from: Int): Int =
      val at = line.indexOf(end, from)
      if at < 0 then -1 else at + end.length

    /** After `--` a `>` ends the comment, and any other character is passed over. */
    @tailrec private def afterComment(line: String, from: Int): Int =
      val at = line.indexOf("--", from)
      if at < 0 || at + "--".length >= line.length then -1
      else if line.startsWith("-->", at) then at + "-->".length
      else afterComment(line, at + "-->".length)

    /** A tag whose name begins at `from`. A `/` hides the character after it, and the name goes on
      * up to a blank.
      */
    private def opening(line: String, from: Int): Tag =
      @tailrec def read(at: Int, nameEnd: Int): Tag =
        if at >= line.length then Tag(-1, 0)
        else
          line.charAt(at) match
            case '>' =>
              val name = line.substring(from, if nameEnd < 0 then at else nameEnd)
              Tag(at + 1, if Void(Attributes.lowered(name)) then 0 else 1)
            case '/' if line.startsWith("/>", at) => Tag(at + "/>".length, 0)
            case '/' => read(at + Hiding, if nameEnd < 0 then at else nameEnd)
            case ' ' => read(at + 1, if nameEnd < 0 then at else nameEnd)
            case _   => read(at + 1, nameEnd)
      read(from + 1, -1)

    /** The length of a `/` with the character that it hides. */
    private val Hiding = 2

    private val Void = (
      "area base basefont bgsound br col embed frame hr img input keygen link menuitem meta param " +
        "source spacer track wbr"
    ).split(' ').toSet
