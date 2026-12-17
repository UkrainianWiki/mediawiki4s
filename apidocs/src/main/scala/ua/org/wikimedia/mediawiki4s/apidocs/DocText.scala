package ua.org.wikimedia.mediawiki4s.apidocs

import java.util.regex.Matcher
import java.util.regex.Pattern

/** A piece of running text of the API's help, as the docs resource holds it. */
enum Inline:
  case Text(text: String)
  case Code(text: String)

  /** A link to another module's help: its `path` and the help's own words for it. */
  case ModuleLink(path: String, label: String)

  /** An external URL, or a wiki page as `{site}:{page}` (`mw:` for mediawiki.org). */
  case Link(target: String, label: String)
  case Emphasis(parts: Vector[Inline])

/** A block of the API's help. */
enum DocBlock:
  case Paragraph(parts: Vector[Inline])

  /** One item of a list. */
  case Item(parts: Vector[Inline])

/** A text of the API's help: blocks of running text, rendered as plain text or as Markdown.
  *
  * Both forms put a blank line between blocks, but one line break between two items of a list, and
  * start an item with `- `. A link to a page of mediawiki.org (`mw:{page}`) is given as its address
  * there; a link to another wiki's page keeps its target as it is.
  */
final case class DocText(blocks: Vector[DocBlock]):

  /** The text as plain text: code as it is, a link as `label (address)` (the address alone when it
    * is the label), a module link as its label and emphasis as its text.
    */
  def plain: String = DocText.render(blocks, DocText.plainInlines)

  /** The text as CommonMark: code in backticks, a link as `[label](address)`, a module link as its
    * path in backticks and emphasis in `*`. Text that Markdown would read as syntax is escaped with
    * a backslash (an `&` too, also in an address, so it never starts a character reference), as is
    * a marker that would start a heading, a list, a code fence or a heading's underline at the
    * start of a line, after up to three spaces. A link whose address Markdown cannot hold as it is
    * (spaces, angle brackets, parentheses, a backslash) or that is not `http` or `https` reads as
    * in `plain`. Code keeps its spaces; a line break in it reads as a space, as Markdown reads it.
    */
  def markdown: String = DocText.render(blocks, DocText.markdownBlock)

object DocText:

  private val ItemMarker = "- "
  private val ItemBreak = "\n"
  private val BlockBreak = "\n\n"
  private val Backtick = '`'
  private val Space = " "
  private val EmphasisMark = "*"
  private val MediaWikiSite = "mw:"
  private val MediaWikiPages = "https://www.mediawiki.org/wiki/"
  private val MarkdownSpecial = "\\`*_[]<>&"
  private val Escape = "\\"
  private val Ampersand = "&"
  private val Blank = ' '
  private val SafeAddress = Pattern.compile("https?://[^\\s<>()\\\\]+")
  private val LineBreak = Pattern.compile("\\r\\n|[\\r\\n]")

  /** A marker that Markdown reads as the start of a block at a line start, after up to three
    * spaces: a heading, a list item, a heading's underline or a code fence.
    */
  private val BlockMarker = Pattern.compile("(?m)^( {0,3})([#+=~-])")
  private val NumberMarker = Pattern.compile("(?m)^( {0,3}[0-9]+)([.)])")

  private def render(blocks: Vector[DocBlock], inlines: Vector[Inline] => String): String =
    blocks.zipWithIndex.map { (block, index) =>
      val separator = (blocks.lift(index - 1), block) match
        case (None, _)                                  => ""
        case (Some(_: DocBlock.Item), _: DocBlock.Item) => ItemBreak
        case _                                          => BlockBreak
      separator + (block match
        case DocBlock.Paragraph(parts) => inlines(parts)
        case DocBlock.Item(parts)      => ItemMarker + inlines(parts))
    }.mkString

  private def plainInlines(parts: Vector[Inline]): String = parts.map {
    case Inline.Text(t)             => t
    case Inline.Code(t)             => t
    case Inline.ModuleLink(_, l)    => l
    case Inline.Link(target, label) => described(label, address(target).getOrElse(target))
    case Inline.Emphasis(inner)     => plainInlines(inner)
  }.mkString

  private def described(label: String, address: String): String =
    if label == address then address else s"$label ($address)"

  /** The running text of a block, which starts a line. */
  private def markdownBlock(parts: Vector[Inline]): String =
    markdownInlines(parts, lineStart = true)

  /** Inline parts as Markdown; `lineStart` tells whether the first starts a line. A later part
    * starts one when the text before it ends with a line break.
    */
  private def markdownInlines(parts: Vector[Inline], lineStart: Boolean): String =
    parts.foldLeft("") { (done, part) =>
      val startsLine =
        if done.isEmpty then lineStart else LineBreak.matcher(done.takeRight(1)).matches()
      done + markdownInline(part, startsLine)
    }

  private def markdownInline(part: Inline, lineStart: Boolean): String = part match
    case Inline.Text(t)             => markdownText(t, lineStart)
    case Inline.Code(t)             => codeSpan(t)
    case Inline.ModuleLink(p, _)    => codeSpan(p)
    case Inline.Link(target, label) =>
      address(target).filter(SafeAddress.matcher(_).matches()) match
        case Some(url) =>
          s"[${markdownText(label, lineStart = false)}](${url.replace(Ampersand, Escape + Ampersand)})"
        case None => markdownText(described(label, address(target).getOrElse(target)), lineStart)
    case Inline.Emphasis(inner) =>
      EmphasisMark + markdownInlines(inner, lineStart = false) + EmphasisMark

  /** The address of a link's target: a page of mediawiki.org as its URL, an `http` or `https`
    * address as it is, `None` for another wiki's page.
    */
  private def address(target: String): Option[String] =
    if target.startsWith(MediaWikiSite) then
      Some(MediaWikiPages + target.drop(MediaWikiSite.length).replace(' ', '_'))
    else Option.when(target.startsWith("http://") || target.startsWith("https://"))(target)

  /** Text with Markdown's syntax escaped, and a block marker at the start of each of its lines: of
    * the first too when `lineStart`.
    */
  private def markdownText(text: String, lineStart: Boolean): String =
    val escaped = text.flatMap(c => if MarkdownSpecial.contains(c) then Escape + c else c.toString)
    val firstBreak = LineBreak.matcher(escaped)
    val from =
      if lineStart then 0 else if firstBreak.find() then firstBreak.end() else escaped.length
    escaped.substring(0, from) + blockStarts(escaped.substring(from))

  private def blockStarts(text: String): String =
    val marked =
      BlockMarker.matcher(text).replaceAll("$1" + Matcher.quoteReplacement(Escape) + "$2")
    NumberMarker.matcher(marked).replaceAll("$1" + Matcher.quoteReplacement(Escape) + "$2")

  /** Code in a run of backticks longer than any inside it, with a space inside the run when the
    * code starts or ends with a backtick, or with a space and is not all spaces (Markdown drops one
    * space at each end of such code). A line break reads as a space, as Markdown reads it, so it
    * never starts a block.
    */
  private def codeSpan(text: String): String =
    val code = LineBreak.matcher(text).replaceAll(Space)
    if code.isEmpty then ""
    else
      val longest = code.split("[^`]+").map(_.length).maxOption.getOrElse(0)
      val fence = Backtick.toString * (longest + 1)
      val spaced = (code.head == Blank || code.last == Blank) && !code.forall(_ == Blank)
      val pad = if code.head == Backtick || code.last == Backtick || spaced then Space else ""
      fence + pad + code + pad + fence
