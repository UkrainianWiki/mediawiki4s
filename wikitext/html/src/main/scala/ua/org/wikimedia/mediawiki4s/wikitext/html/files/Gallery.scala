package ua.org.wikimedia.mediawiki4s.wikitext.html.files

import ua.org.wikimedia.mediawiki4s.title.{FileName, Namespace, Title, TitleText}
import ua.org.wikimedia.mediawiki4s.wikitext.Escapes
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.{Attribute, Attributes}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Tag, TagPlace, Titles}
import ua.org.wikimedia.mediawiki4s.wikitext.html.PageTags.Passage

/** The tag `<gallery>` of a page (`Parser::renderImageGallery`).
  *
  * @param caption
  *   what stands above its pictures
  */
final private[html] class Gallery(
    val attributes: Vector[Attribute],
    val caption: Option[Passage],
    val lines: Vector[Gallery.Line]
):

  /** The files that it shows. */
  def files: Vector[FileName] = lines.flatMap(_.file)

private[html] object Gallery:

  /** A line of a gallery.
    *
    * @param written
    *   its title as the page writes it
    * @param words
    *   what stands after its first `|`
    */
  final case class Line(written: String, title: Title, words: Option[Passage]):

    /** The file that it shows: a line may name any page. */
    def file: Option[FileName] =
      Option.when(title.interwiki.isEmpty && title.ns == Namespace.File)(
        FileName(title.text.value)
      )

  /** `title` as MediaWiki names it: it takes a page of another wiki for a file there. */
  def named(title: Title): Title =
    if title.interwiki.isEmpty || title.ns != Namespace.Main then title
    else title.copy(text = TitleText(s"File:${title.text.value}"))

  /** That of `tag`, which stands at `place`, whose texts `passage` reads, in their order. */
  def of(tag: Tag, place: TagPlace, titles: Titles)(passage: String => Passage): Gallery =
    val attributes = Attributes.of(tag)
    val caption = Attributes.wikitext(tag, place, "caption").map(passage)
    val lines = tag.content.getOrElse("").split('\n').toVector.flatMap(lineOf(_, titles, passage))
    Gallery(attributes, caption, lines)

  /** `None` for a line that names nothing. */
  private def lineOf(line: String, titles: Titles, passage: String => Passage): Option[Line] =
    val name = line.takeWhile(_ != '|')
    // A `%` in the words counts too.
    val plain = if line.contains('%') then Escapes.percentDecoded(name) else name
    titles
      .read(plain, Namespace.File)
      .filter(_ => name.nonEmpty)
      .map: title =>
        val words = Option.when(name.length < line.length)(line.substring(name.length + 1))
        Line(name, title, words.map(passage))
