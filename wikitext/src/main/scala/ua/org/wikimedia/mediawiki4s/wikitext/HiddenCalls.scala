package ua.org.wikimedia.mediawiki4s.wikitext

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** The calls that a page hides in its tags, where the parser reads none: among the attributes of an
  * opening tag, which goes on to the next `>` when it lacks its own, and in the content of a tag
  * that holds no wikitext. A call may begin in a tag and end after it, so only its beginning is
  * looked for: `{{` and a name with a `|` or a `}}` after it.
  *
  * No two of the texts that are looked at overlap: a tag in the content of another is a node of its
  * own, and only its own opening tag is looked at for it.
  */
private[wikitext] object HiddenCalls:

  /** `title` is what is called, and `tag` where the opening tag or the content begins. */
  final case class Hidden(title: PageTitle, tag: Int)

  /** Those of `page` in the order of the text, each template once for a tag. */
  def in(page: Document): Iterator[Hidden] =
    for
      tag <- page.allWithoutLinks.collect { case tag: Node.Extension => tag }
      span <- unread(tag)
      title <- called(withoutComments(page.text(span)), page.syntax)
    yield Hidden(title, span.start)

  private def unread(tag: Node.Extension): Vector[Span] =
    val opening = Span(tag.span.start, tag.content.fold(tag.span.end)(_.start))
    opening +: tag.content.filter(_ => tag.children.isEmpty).toVector

  private def called(text: String, syntax: WikiSyntax): Vector[PageTitle] =
    Called
      .findAllMatchIn(text)
      .map(_.group(1))
      .distinct
      .flatMap(name => TemplateNames.title(Siblings.readFrom(name), syntax))
      .toVector
      .distinct

  /** A name with a call or a parameter in it is left out, as only the wiki can tell it. */
  private val Called = """\{\{([^{}|]++)(?=\||\}\})""".r

  /** `text` without the comments that end in it. */
  private def withoutComments(text: String): String =
    val kept = StringBuilder()
    @tailrec
    def keep(from: Int): Unit =
      val start = text.indexOf(CommentStart, from)
      val end = if start < 0 then -1 else text.indexOf(CommentEnd, start + CommentStart.length)
      if end < 0 then kept ++= text.substring(from): Unit
      else
        kept ++= text.substring(from, start)
        keep(end + CommentEnd.length)
    keep(0)
    kept.result()

  private val CommentStart = "<!--"
  private val CommentEnd = "-->"
