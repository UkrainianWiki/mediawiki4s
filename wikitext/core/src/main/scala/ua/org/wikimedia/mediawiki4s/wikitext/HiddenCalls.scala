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
      reading <- text.readings.distinct
      (name, calls) <- CallNames.in(reading).groupBy(_.name)
      title <- TemplateNames.title(Siblings.readFrom(name), page.syntax).iterator
      call <- calls
    yield Hidden(title, text.span.start + call.start)

  /** A text of the page in `span`, with [[CallNames.Gone]] for what is none in it. It has two
    * readings, since an opening tag ends at the first `>`, in a comment too: in `<ref name="<!--">`
    * no comment begins, while `{{a <!-- <b>c</b> -->|` calls `a`. What either has is a call.
    */
  private final case class Unread(span: Span, readings: Vector[String])

  private def unread(page: Document): Iterator[Unread] =
    textsAmong(page, page.nodesWithoutLinks).iterator ++
      page.allWithoutLinks.flatMap(unreadIn(page, _))

  private def unreadIn(page: Document, node: Node): Vector[Unread] = node match
    case Node.Template(_, name, arguments)                => textsOfCall(page, name, arguments)
    case Node.Parameter(_, name, defaults)                => textsOfCall(page, name, defaults)
    case Node.Heading(_, _, _, children)                  => textsAmong(page, children)
    case Node.Extension(span, _, Some(content), children) =>
      // The `>` that ends an opening tag may be that of a comment after a call's name, whose `|` is
      // in the content then. So both are one text.
      val opening = Span(span.start, content.start)
      if children.isEmpty then
        val whole = Span(span.start, content.end)
        val apart = withoutComments(page.text(opening), TagEnd) +
          withoutComments(page.text(content), CommentEnd)
        Vector(Unread(whole, Vector(apart, withoutComments(page.text(whole), CommentEnd))))
      else textsAmong(page, Node.Text(opening) +: children)
    case _ => Vector.empty

  private def textsOfCall(
      page: Document,
      name: Part,
      arguments: Vector[Argument]
  ): Vector[Unread] =
    (name +: arguments.map(_.value)).flatMap(textsToEnd(page, _)) ++
      arguments.flatMap(_.name).flatMap(part => textsAmong(page, part.nodes))

  /** The texts of a call's name or of a value, the last one with the `|` or `}}` after it: a call
    * may begin there by its name alone.
    */
  private def textsToEnd(page: Document, part: Part): Vector[Unread] =
    val end = part.span.end
    val mark = if page.source.startsWith("|", end) then "|" else "}}"
    textsAmong(page, part.nodes).map: text =>
      if text.span.end == end then text.copy(readings = text.readings.map(_ + mark)) else text

  /** What stands as text between the calls, tags and headings among `nodes`. A tag that closes
    * itself is in it, since the `/>` may be in a comment that ends after it.
    */
  private def textsAmong(page: Document, nodes: Vector[Node]): Vector[Unread] =
    val (done, last) = nodes.foldLeft((Vector.empty[Unread], Vector.empty[Node])):
      case ((done, last), node: (Node.Text | Node.Comment | Node.Ignored)) => (done, last :+ node)
      case ((done, last), Node.Extension(span, _, None, _)) => (done, last :+ Node.Text(span))
      case ((done, last), _) => (done ++ joined(page, last), Vector.empty)
    done ++ joined(page, last)

  private def joined(page: Document, nodes: Vector[Node]): Option[Unread] =
    def read(ofText: String => String): String =
      nodes
        .map:
          case Node.Text(span) => ofText(page.text(span))
          case node            => gone(node.span.end - node.span.start)
        .mkString
    for
      first <- nodes.headOption
      last <- nodes.lastOption
    yield
      val readings =
        Vector(read(withoutComments(_, TagEnd)), withoutComments(read(identity), CommentEnd))
      Unread(Span(first.span.start, last.span.end), readings)

  private def gone(length: Int): String = CallNames.Gone.toString * length

  /** `text` with [[CallNames.Gone]] for each character of the comments that end in it, each at the
    * next `end`: a [[CommentEnd]] or only its `>`. A comment that has another `end` before its own
    * is none.
    */
  private def withoutComments(text: String, end: String): String =
    val kept = StringBuilder()
    @tailrec
    def keep(from: Int): Unit =
      val start = text.indexOf(CommentStart, from)
      val inside = start + CommentStart.length
      val found = if start < 0 then -1 else text.indexOf(end, inside)
      if found < 0 then kept ++= text.substring(from): Unit
      else
        val next = found + end.length
        val isComment = next - CommentEnd.length >= inside &&
          text.startsWith(CommentEnd, next - CommentEnd.length)
        kept ++= text.substring(from, start)
        kept ++= (if isComment then gone(next - start) else text.substring(start, next))
        keep(next)
    keep(0)
    kept.result()

  private val TagEnd = ">"
  private val CommentStart = "<!--"
  private val CommentEnd = "-->"
