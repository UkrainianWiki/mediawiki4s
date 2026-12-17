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
    * a backslash, and a link whose address Markdown cannot hold as it is (spaces, angle brackets,
    * parentheses, a backslash) or that is not `http` or `https` reads as in `plain`.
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
  private val MarkdownSpecial = "\\`*_[]<>"
  private val Escape = "\\"
  private val SafeAddress = Pattern.compile("https?://[^\\s<>()\\\\]+")
  private val BlockMarker = Pattern.compile("^([#+-])")
  private val NumberMarker = Pattern.compile("^([0-9]+)([.)])")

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

  /** The running text of a block: as `markdownInlines`, with a marker at its start that Markdown
    * would read as a heading or a list escaped.
    */
  private def markdownBlock(parts: Vector[Inline]): String =
    parts.headOption match
      case Some(Inline.Text(t)) => blockStart(escape(t)) + markdownInlines(parts.tail)
      case _                    => markdownInlines(parts)

  private def markdownInlines(parts: Vector[Inline]): String = parts.map {
    case Inline.Text(t)             => escape(t)
    case Inline.Code(t)             => codeSpan(t)
    case Inline.ModuleLink(p, _)    => codeSpan(p)
    case Inline.Link(target, label) =>
      address(target).filter(SafeAddress.matcher(_).matches()) match
        case Some(url) => s"[${escape(label)}]($url)"
        case None      => escape(described(label, address(target).getOrElse(target)))
    case Inline.Emphasis(inner) => EmphasisMark + markdownInlines(inner) + EmphasisMark
  }.mkString

  /** The address of a link's target: a page of mediawiki.org as its URL, an `http` or `https`
    * address as it is, `None` for another wiki's page.
    */
  private def address(target: String): Option[String] =
    if target.startsWith(MediaWikiSite) then
      Some(MediaWikiPages + target.drop(MediaWikiSite.length).replace(' ', '_'))
    else Option.when(target.startsWith("http://") || target.startsWith("https://"))(target)

  private def escape(text: String): String =
    text.flatMap(c => if MarkdownSpecial.contains(c) then Escape + c else c.toString)

  private def blockStart(text: String): String =
    val marked = BlockMarker.matcher(text).replaceFirst(Matcher.quoteReplacement(Escape) + "$1")
    NumberMarker.matcher(marked).replaceFirst("$1" + Matcher.quoteReplacement(Escape) + "$2")

  /** Code in a run of backticks longer than any inside it, with a space inside the run when the
    * code starts or ends with a backtick.
    */
  private def codeSpan(code: String): String =
    if code.isEmpty then ""
    else
      val longest = code.split("[^`]+").map(_.length).maxOption.getOrElse(0)
      val fence = Backtick.toString * (longest + 1)
      val pad = if code.head == Backtick || code.last == Backtick then Space else ""
      fence + pad + code + pad + fence
