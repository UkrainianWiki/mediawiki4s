package ua.org.wikimedia.mediawiki4s.wikitext.html.tags

import scala.annotation.tailrec
import scala.collection.immutable.VectorMap

import ua.org.wikimedia.mediawiki4s.title.{Namespace, Title}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Php, PhpJson, Titles}
import ua.org.wikimedia.mediawiki4s.wikitext.{Node, WikiSyntax, Wikitext}

/** The index page of a work as ProofreadPage reads it. */
private[html] object IndexPage:

  /** A chapter of a work: its page, and what the table of contents calls it. */
  final case class Chapter(title: Title, label: String)

  /** The fields that `text`, that of an index page, gives a value, as it is written
    * (`IndexContentHandler::unserializeContent`). They are the named arguments of its templates,
    * whatever these are called, and the last one of a name counts.
    */
  def fields(text: String, syntax: WikiSyntax): VectorMap[String, String] =
    PhpJson.read(text) match
      case Right(PhpJson.Record(all))                     => ofJson(all)
      case _ if Wikitext.redirect(text, syntax).isDefined => VectorMap.empty
      case _                                              => ofTemplates(text, syntax)

  private def ofJson(all: VectorMap[String, PhpJson]): VectorMap[String, String] =
    all.get("fields") match
      case Some(PhpJson.Record(fields)) =>
        fields.collect { case (name, PhpJson.Text(value)) => name -> value }
      case _ => VectorMap.empty

  private def ofTemplates(text: String, syntax: WikiSyntax): VectorMap[String, String] =
    val document = Wikitext.parse(text, syntax)
    val named = for
      case call: Node.Template <- outside(document.nodesWithoutLinks)
      argument <- call.arguments
      name <- argument.name
    yield
      val written = name.nodes.filterNot(_.isInstanceOf[Node.Comment]).map(_.span.in(text)).mkString
      Php.trimmed(written) -> argument.value.span.in(text).stripSuffix("\n")
    VectorMap.from(named)

  /** `nodes` with those of each line that only looks like a heading: MediaWiki's preprocessor sees
    * none in a line that begins with a comment.
    */
  private def outside(nodes: Vector[Node]): Vector[Node] = nodes.flatMap:
    case Node.Heading(_, _, None, line) => line
    case node                           => Vector(node)

  /** The links to the main namespace in `text`, which is expanded
    * (`WikitextLinksExtractor::getLinksToNamespace`).
    */
  def chapters(text: String, titles: Titles): Vector[Chapter] =
    for
      line <- text.split('\n').toVector
      link <- linksIn(line)
      title <- titles.read(link.target)
      if title.ns == Namespace.Main
    yield Chapter(title, if link.label.isEmpty then titles.lastPart(title) else link.label)

  final private case class Link(target: String, label: String)

  /** What `/\[\[(.*?)(\|(.*?)|)\]\]/` finds in a line, in time that grows with its length alone. */
  private def linksIn(line: String): Vector[Link] =
    @tailrec def from(at: Int, found: Vector[Link]): Vector[Link] =
      val start = line.indexOf(Opening, at)
      val close = if start < 0 then -1 else line.indexOf(Closing, start + Opening.length)
      if close < 0 then found
      else
        val inside = start + Opening.length
        val bar = line.substring(inside, close).indexOf('|')
        val link =
          if bar < 0 then Link(line.substring(inside, close), "")
          else Link(line.substring(inside, inside + bar), line.substring(inside + bar + 1, close))
        from(close + Closing.length, found :+ link)
    from(0, Vector.empty)

  private val Opening = "[["
  private val Closing = "]]"
