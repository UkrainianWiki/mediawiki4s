package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** The calls that stand in a page where the parser reads none:
  *   - among the attributes of an opening tag, which goes on to the next `>` when it lacks its own;
  *   - in the content of a tag that holds no wikitext;
  *   - in what is text, a call that begins there and does not end there: in the content of a tag
  *     that holds wikitext, or in an opening tag whose closing one is missing.
  *
  * No two of the texts that are looked at overlap: a tag in the content of another is a node of its
  * own, and only what is its own is looked at for it.
  */
private[wikitext] object HiddenCalls:

  /** `title` is what is called, and `at` where its braces begin. */
  final case class Hidden(title: PageTitle, at: Int)

  /** Those of `page`, in no order. */
  def in(page: Document): Iterator[Hidden] =
    for
      text <- unread(page)
      (name, calls) <- CallNames.in(text.text).groupBy(_.name)
      title <- TemplateNames.title(Siblings.readFrom(name), page.syntax).iterator
      call <- calls
    yield Hidden(title, text.start + call.start)

  /** A text of the page that begins at `start`, with [[CallNames.Gone]] for what is none in it. */
  private final case class Unread(start: Int, text: String)

  private def unread(page: Document): Iterator[Unread] =
    textsAmong(page, page.nodesWithoutLinks).iterator ++
      page.allWithoutLinks.flatMap(unreadIn(page, _))

  private def unreadIn(page: Document, node: Node): Vector[Unread] = node match
    case Node.Template(_, name, arguments)          => textsOfCall(page, name, arguments)
    case Node.Parameter(_, name, defaults)          => textsOfCall(page, name, defaults)
    case Node.Heading(_, _, children)               => textsAmong(page, children)
    case Node.Extension(span, _, content, children) =>
      // The `>` that ends an opening tag may be that of a comment after a call's name, whose `|` is
      // in the content then. So both are one text.
      val opening = Span(span.start, content.fold(span.end)(_.start))
      val inside = if children.isEmpty then content.map(Node.Text(_)).toVector else children
      textsAmong(page, Node.Text(opening) +: inside)
    case _ => Vector.empty

  private def textsOfCall(
      page: Document,
      name: Part,
      arguments: Vector[Argument]
  ): Vector[Unread] =
    (name +: arguments.flatMap(argument => argument.name.toVector :+ argument.value))
      .flatMap(part => textsAmong(page, part.nodes))

  /** What stands as text between the calls, tags and headings among `nodes`. */
  private def textsAmong(page: Document, nodes: Vector[Node]): Vector[Unread] =
    val (done, last) = nodes.foldLeft((Vector.empty[Unread], Vector.empty[Node])):
      case ((done, last), node: (Node.Text | Node.Comment | Node.Ignored)) => (done, last :+ node)
      case ((done, last), _) => (done ++ joined(page, last), Vector.empty)
    done ++ joined(page, last)

  private def joined(page: Document, nodes: Vector[Node]): Option[Unread] =
    nodes.headOption.map: first =>
      val text = StringBuilder()
      nodes.foreach:
        case Node.Text(span) => text ++= page.text(span)
        case node            => text ++= gone(node.span.end - node.span.start)
      Unread(first.span.start, withoutComments(text.result()))

  private def gone(length: Int): String = CallNames.Gone.toString * length

  /** `text` with [[CallNames.Gone]] for each character of the comments that end in it. */
  private def withoutComments(text: String): String =
    val kept = StringBuilder()
    @tailrec
    def keep(from: Int): Unit =
      val start = text.indexOf(CommentStart, from)
      val end = if start < 0 then -1 else text.indexOf(CommentEnd, start + CommentStart.length)
      if end < 0 then kept ++= text.substring(from): Unit
      else
        val next = end + CommentEnd.length
        kept ++= text.substring(from, start)
        kept ++= gone(next - start)
        keep(next)
    keep(0)
    kept.result()

  private val CommentStart = "<!--"
  private val CommentEnd = "-->"
