package ua.org.wikimedia.mediawiki4s.wikitext.expand

import ua.org.wikimedia.mediawiki4s.wikitext.{Document, Node, Stretch}

/** The nodes of a page, and where the tags are that name its parts, so that each of many calls
  * finds one without going through the page again.
  *
  * @param names
  *   those of the tag that names a part, in lower case
  */
final private[expand] class PartTags(document: Document, names: Set[String]):
  import PartTags.*

  /** The nodes as MediaWiki's preprocessor has them, which sees no heading in a line that begins
    * with a comment or a mark of transclusion.
    */
  val nodes: Vector[Node] = document.nodesWithoutLinks.foldLeft(Vector.empty[Node]):
    case (before, Node.Heading(_, _, None, line)) => before ++ line
    case (before :+ (first: Node.Text), next: Node.Text) if first.span.end == next.span.start =>
      before :+ Node.Text(first.span.copy(end = next.span.end))
    case (before, node) => before :+ node

  /** The places of all tags among `nodes`, and what they have. */
  private val (places, tags) =
    nodes.zipWithIndex.collect { case (tag: Node.Extension, at) => at -> tagOf(tag) }.unzip

  /** The tag at `place` of the nodes. */
  def tagAt(place: Int): Option[Extension] =
    Option.when(nodes(place).isInstanceOf[Node.Extension])(tags(indexFrom(place)))

  /** The tags from `place` on, each with its place. */
  def from(place: Int): Iterator[(Int, Extension)] =
    val first = indexFrom(place)
    places.iterator.drop(first).zip(tags.iterator.drop(first))

  private def indexFrom(place: Int): Int = places.search(place).insertionPoint

  private def tagOf(tag: Node.Extension): Extension =
    if names(Stretch.lowerCase(tag.tag)) then Extension.OfPart(Frame.written(tag, document.source))
    else Extension.Other(hasContent = tag.content.isDefined)

private[expand] object PartTags:

  /** A tag of an extension in a page: one that names a part, or any other. */
  enum Extension:
    case OfPart(tag: Tag)
    case Other(hasContent: Boolean)

  /** Stand for a tag whose pieces are only counted. */
  val Empty: Tag = Tag("", "", Vector.empty, None, "")
  val WithContent: Tag = Empty.copy(content = Some(""))
