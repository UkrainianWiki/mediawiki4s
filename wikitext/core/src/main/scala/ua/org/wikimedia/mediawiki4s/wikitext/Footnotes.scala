package ua.org.wikimedia.mediawiki4s.wikitext

import java.util.Locale

import Footnotes.*

/** The footnotes of `page` that have a name, as Cite of MediaWiki 1.47 knows them. Those that a
  * template gives, `{{#tag:ref}}` too, are not seen.
  */
private[wikitext] final class Footnotes(page: Document):

  private val tags: Vector[Tag] =
    page.all
      .flatMap:
        case tag: Node.Extension => tagsIn(page, tag)
        case _                   => Iterator.empty
      .toVector

  private val (lists, notes) = tags.partition(_.isList)

  /** Where the `<references>` of each group end: one shows the footnotes before it and begins anew.
    */
  private val listEnds: Map[String, Array[Int]] =
    lists.groupMap(_.group)(_.span.end).view.mapValues(_.toArray).toMap

  private val listStarts = lists.map(_.span.start).toArray

  /** The `<references>` with the footnote in it. */
  private def listAround(note: Tag): Option[Tag] =
    lists.lift(NodeRow.lastUpTo(listStarts, note.span.start)).filter(note.span.end <= _.span.end)

  /** Those with a text, and by their places those that take the text of another one by its name.
    * Cite refuses a name of the digits 0 to 9 alone.
    */
  val (defined: Set[Name], uses: Map[Int, Name]) =
    val (texts, others) = notes
      .filter(note => !note.name.forall(char => char >= '0' && char <= '9'))
      .partition(_.hasText)
    (
      texts.map(nameOf).toSet,
      others.filter(listAround(_).isEmpty).map(note => note.span.start -> nameOf(note)).toMap
    )

  private def nameOf(note: Tag): Name =
    val group = if note.group.isEmpty then listAround(note).fold("")(_.group) else note.group
    val list = listEnds.get(group).fold(0)(NodeRow.lastUpTo(_, note.span.start) + 1)
    Name(group, list, note.name)

private[wikitext] object Footnotes:

  /** What a footnote is known by: its name in its group and in the list that shows it. */
  final case class Name(group: String, list: Int, name: String)

  /** Whether `text` may have one. */
  def mayBeIn(text: String): Boolean = Begin.findFirstIn(text).isDefined

  /** A `<ref>`, or a `<references>` if it `isList`. */
  private final case class Tag(
      span: Span,
      isList: Boolean,
      name: String,
      group: String,
      hasText: Boolean
  )

  private def tagsIn(page: Document, tag: Node.Extension): Iterator[Tag] =
    tag.tag.toLowerCase(Locale.ROOT) match
      case "ref"        => Iterator.single(read(page, tag, isList = false))
      case "references" => Iterator.single(read(page, tag, isList = true))
      case "gallery"    => tag.content.iterator.flatMap(tagsOf(page, _))
      case "imagemap"   => tag.content.flatMap(pictureIn(page, _)).iterator.flatMap(tagsOf(page, _))
      case _            => Iterator.empty

  /** Those in the wikitext at `span`, which the page does not tell as such. */
  private def tagsOf(page: Document, span: Span): Iterator[Tag] =
    Some(page.text(span))
      .filter(mayBeIn)
      .iterator
      .flatMap(Wikitext.parse(_, page.syntax).footnotes.tags)
      .map: tag =>
        tag.copy(span = Span(span.start + tag.span.start, span.start + tag.span.end))

  /** The line of an image map with its picture, whose caption is the only wikitext in it. */
  private def pictureIn(page: Document, content: Span): Option[Span] =
    Picture
      .findFirstMatchIn(page.text(content))
      .map(line => Span(content.start + line.start, content.start + line.end))

  private def read(page: Document, tag: Node.Extension, isList: Boolean): Tag =
    val whole = page.text(Span(tag.span.start, tag.content.fold(tag.span.end)(_.start)))
    val written = whole.stripSuffix(">")
    val inside = (if tag.content.isEmpty then written.stripSuffix("/") else written)
      .drop(1 + tag.tag.length)
    val attributes = TagAttributes
      .read(inside)((start, end) => TagAttributes.valueOf(inside.substring(start, end)))
      .toMap
    def valueOf(name: String): String = attributes.getOrElse(name, "")
    val hasText = tag.content.map(page.text).exists(!_.forall(Blanks.isBlank))
    Tag(tag.span, isList, valueOf("name"), valueOf("group"), hasText)

  private val Begin = "(?i)<ref".r

  /** The first line that is neither empty nor a comment. */
  private val Picture = """(?dm)^[ \t\r\x0B\x00]*+[^ \t\r\x0B\x00\n#][^\n]*+""".r
