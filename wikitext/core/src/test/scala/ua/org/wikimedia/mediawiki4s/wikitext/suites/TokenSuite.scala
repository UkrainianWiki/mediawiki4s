package ua.org.wikimedia.mediawiki4s.wikitext.suites

import java.nio.charset.StandardCharsets.UTF_8
import java.util.Locale

import ua.org.wikimedia.mediawiki4s.wikitext.WikiSyntax

import Constructs.*
import TokenReader.{Element, TokenText}

/** The tests of mwparserfromhell's tokenizer: texts, each with the tokens that it reads them as. */
object TokenSuite:

  /** A case is named by its file and its own name, `file/name`; the second one of a name in a file
    * has `#2` after it.
    */
  final case class Case(name: String, input: String, expected: TokenText):

    def constructs(syntax: WikiSyntax): Constructs = constructsOf(expected, syntax)

    /** The last stage that reads what the case has, `None` when the parser reads all of it. */
    def stage(syntax: WikiSyntax): Option[Int] =
      expected.elements.flatMap(stageOf(expected.text, _, syntax)).maxOption

  def cases(files: Map[String, Array[Byte]]): Vector[Case] =
    files.toVector
      .sortBy((file, _) => file)
      .flatMap((file, bytes) => casesIn(file.stripSuffix(".mwtest"), String(bytes, UTF_8)))

  /** The cases of a file, parted by lines of `---`, with a line for each of their fields. */
  def casesIn(file: String, text: String): Vector[Case] =
    val read = text
      .split("\n---\n")
      .toVector
      .map: test =>
        val fields = test.linesIterator.collect { case Field(key, value) =>
          key -> value.trim
        }.toMap
        Case(
          s"$file/${fields("name")}",
          PythonTokens.unescaped(unquoted(fields("input"))),
          TokenReader.read(PythonTokens.read(fields("output")))
        )
    read.zipWithIndex.map: (test, n) =>
      val before = read.take(n).count(_.name == test.name)
      if before == 0 then test else test.copy(name = s"${test.name}#${before + 1}")

  /** One case has its input without quotes. */
  private def unquoted(input: String): String =
    if input.startsWith("\"") && input.endsWith("\"") then input.substring(1, input.length - 1)
    else input

  private val Field = "(name|label|input|output):(.*)".r

  // What the tokens say

  private def constructsOf(expected: TokenText, syntax: WikiSyntax): Constructs =
    import expected.text
    def all[A](opening: String)(construct: Element => A): Vector[A] =
      expected.elements.filter(_.opening.name == opening).map(construct)
    def beginning(it: Element) = it.start + it.opening.text("level").toIntOption.getOrElse(0)
    Constructs(
      templates = all("TemplateOpen")(call(text, _)),
      parameters = all("ArgumentOpen"): it =>
        val (name, default) = twoParts(text, it, "{{{")
        Parameter(name, default)
      ,
      comments = all("CommentStart")(it => text.substring(it.start + "<!--".length, it.contentEnd)),
      headings = all("HeadingStart"): it =>
        Heading(it.opening.text("level").toInt, text.substring(beginning(it), it.contentEnd)),
      links = all("WikilinkOpen"): it =>
        val (target, label) = twoParts(text, it, "[[")
        Link(target, label)
      ,
      tags = expected.elements
        .filter(isExtension(text, _, syntax))
        .map(it => Tag(tagName(text, it), content(text, it))),
      tables = expected.elements
        .filter(it => isOfTable(it) && (nameOf(text, it) != "tr" || hasCell(expected, it)))
        .map(tablePart(text, _)),
      webLinks = all("ExternalLinkOpen"): it =>
        val (address, label) = twoParts(text, it, if it.opening.flag("brackets") then "[" else "")
        Link(address, label.map(_.trim).filter(_.nonEmpty))
      ,
      elements = expected.elements
        .filter(it => isTag(it) && markup(it).isEmpty && !isExtension(text, it, syntax))
        .filterNot(_.opening.flag("invalid"))
        .map(it => HtmlElement(tagName(text, it), attributes(text, it))),
      emphasis = expected.elements
        .filter(isQuotes)
        .map(it => Emphasised(isBold = markup(it).exists(_.length > 2), contentOf(text, it)))
    )

  /** Whether `''` or `'''` makes the element. */
  private def isQuotes(it: Element): Boolean = isTag(it) && markup(it).exists(_.startsWith("''"))

  private def contentOf(text: String, it: Element): Option[String] =
    val from = it.marks.find(_.token.name == "TagCloseOpen").fold(it.start)(_.end)
    Some(text.substring(from, it.contentEnd))

  // Tables

  private def isOfTable(it: Element): Boolean = isTag(it) && markup(it).exists(TableMarks)

  private val TableMarks = Set("{|", "|-", "|", "||", "!", "!!")

  /** The element that a mark of a table stands for: `||` in a line of `!` is a header's. */
  private def nameOf(text: String, it: Element): String = markup(it) match
    case Some("{|") => "table"
    case Some("|-") => "tr"
    case _          =>
      val line = text.substring(text.lastIndexOf('\n', it.start - 1) + 1, it.start + 1)
      if line.trim.startsWith("!") then "th" else "td"

  /** MediaWiki makes no row of a `|-` without cells, and neither does the parser. */
  private def hasCell(all: TokenText, row: Element): Boolean = all.elements.exists: it =>
    isOfTable(it) && nameOf(
      all.text,
      it
    ) != "tr" && it.start > row.start && it.start < row.contentEnd

  private def tablePart(text: String, it: Element): TablePart =
    val name = nameOf(text, it)
    val from = it.start + markup(it).fold(0)(_.length)
    val opened = it.marks.find(_.token.name == "TagCloseOpen")
    TablePart(
      name,
      opened.fold("")(mark => text.substring(from, mark.start).trim),
      Option.when(name != "table" && name != "tr")(
        text.substring(opened.fold(from)(_.end), it.contentEnd).trim
      )
    )

  /** What stands before the first mark of an element and what after it. */
  private def twoParts(text: String, it: Element, opening: String): (String, Option[String]) =
    val from = it.start + opening.length
    it.marks.headOption match
      case None       => (text.substring(from, it.contentEnd), None)
      case Some(mark) =>
        (text.substring(from, mark.start), Some(text.substring(mark.end, it.contentEnd)))

  private def call(text: String, it: Element): Call =
    val (equals, bars) = it.marks.partition(_.token.name == "TemplateParamEquals")
    val ends = bars.drop(1).map(_.start) :+ it.contentEnd
    val values = bars
      .zip(ends)
      .map: (bar, end) =>
        equals.find(mark => mark.start >= bar.end && mark.start < end) match
          case Some(mark) =>
            Value(Some(text.substring(bar.end, mark.start)), text.substring(mark.end, end))
          case None => Value(None, text.substring(bar.end, end))
    val nameEnd = bars.headOption.fold(it.contentEnd)(_.start)
    Call(text.substring(it.start + "{{".length, nameEnd), values)

  // Tags

  private def isTag(it: Element): Boolean = it.opening.name == "TagOpenOpen"

  private def markup(it: Element): Option[String] = it.opening.argument("wiki_markup")

  private def tagName(text: String, it: Element): String =
    val end = it.marks.headOption.fold(it.contentEnd)(_.start)
    text.substring(it.start + "<".length, end).trim.toLowerCase(Locale.ROOT)

  private def attributes(text: String, it: Element): Vector[(String, Option[String])] =
    val ends = it.marks.drop(1).map(_.start) :+ it.contentEnd
    it.marks
      .zip(ends)
      .collect:
        case (mark, end) if mark.token.name == "TagAttrStart" =>
          val (name, value) = text.substring(mark.end, end).span(_ != '=')
          val said = value.drop(1).trim
          val isQuoted = Vector("\"", "'")
            .exists(quote => said.length > 1 && said.startsWith(quote) && said.endsWith(quote))
          val plain = if isQuoted then said.drop(1).dropRight(1) else said
          name.trim
            .toLowerCase(Locale.ROOT) -> Option.unless(plain.exists("&<{".contains(_)))(plain)

  /** What stands between the opening and the closing tag. */
  private def content(text: String, it: Element): Option[String] =
    for
      opened <- it.marks.find(_.token.name == "TagCloseOpen")
      closing <- it.marks.find(_.token.name == "TagOpenClose")
    yield text.substring(opened.end, closing.start)

  private def isExtension(text: String, it: Element, syntax: WikiSyntax): Boolean =
    isTag(it) && markup(it).isEmpty && syntax.words.extensionTags(tagName(text, it))

  /** The stage that reads the element, `None` for one that is read already. */
  private def stageOf(text: String, it: Element, syntax: WikiSyntax): Option[Int] =
    it.opening.name match
      case "HTMLEntityStart" => Some(Inline)
      case "TagOpenOpen"     =>
        markup(it) match
          case Some(mark) if TableMarks(mark) || isQuotes(it) => None
          case Some(_)                                        => Some(Blocks)
          case None                                           =>
            // Those of an extension's tag are not read yet.
            val hasAttributes = it.marks.exists(_.token.name == "TagAttrStart")
            Option.when(hasAttributes && isExtension(text, it, syntax))(Inline)
      case _ => None

  private val Inline = 2
  private val Blocks = 3
