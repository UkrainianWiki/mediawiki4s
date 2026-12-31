package ua.org.wikimedia.mediawiki4s.bots.metrics.reads

import java.util.Locale

import scala.annotation.tailrec
import scala.util.matching.Regex

/** What the text of an article cites.
  *
  * @param works
  *   how many sources it names, each text once: a footnote with a text of its own, an entry of a
  *   section of literature or sources, and one of a section of links that describes a printed work.
  *   A footnote of a group is a comment and no source
  * @param uses
  *   how many footnotes and short citations it has, those that repeat a source among them, but no
  *   footnote of a group and none that names what the text does not have
  * @param links
  *   how many other entries its sections of external links have
  */
private[metrics] final case class Citations(works: Int, uses: Int, links: Int)

private[metrics] object Citations:

  val Nothing: Citations = Citations(0, 0, 0)

  /** Whether the headings of the wiki's language are known. Without them the entries of an
    * article's sections are missed.
    */
  def knows(wiki: String): Boolean = Known(wiki.takeWhile(_ != '.'))

  /** What `wikitext`, an article of `wiki`, cites. It is read as text, without the templates being
    * expanded: a source that a template brings is not seen. Comments and `<nowiki>` are left out.
    */
  def of(wiki: String, wikitext: String): Citations =
    val text = without(wikitext, elements(wikitext, Unread))
    val footnotes = elements(text, Footnote)
    // What a list of a group holds is of that group, whether it says so or not.
    val ofGroups = elements(text, FootnoteList).filter(_.isGrouped)
    val sources = elements(without(text, ofGroups), Footnote).filter(_.isSource)
    val named = sources.flatMap(_.body).map(oneLine)
    val names = sources.flatMap(_.name).toSet
    val prose = without(text, footnotes)
    // A list of footnotes says what those of the text cite, and is no use of it.
    val shown = without(text, elements(text, FootnoteList))
    val sections = if knows(wiki) then entries(withoutBreaks(prose)) else Sections()
    Citations(
      (named.filterNot(ShortAlone.matches(_)) ++ sections.works).distinct.size,
      elements(shown, Footnote).count(of =>
        of.isSource || (!of.isGrouped && of.name.exists(names))
      ) + Short.findAllIn(prose).size,
      sections.links.distinct.size
    )

  private def oneLine(text: String): String = Blanks.replaceAllIn(text, " ").trim

  private val Blanks = """\s+""".r

  /** A comment, or a tag with its `attributes` and what it holds, `None` for one that closes
    * itself. It stands from `start` to `end`.
    */
  private final case class Element(
      start: Int,
      end: Int,
      attributes: String,
      body: Option[String]
  ):

    /** Whether it is a footnote of a group, which is a comment and no source. */
    def isGrouped: Boolean = valueOf("group").nonEmpty

    /** Whether it is a footnote with a text of its own that is no comment. */
    def isSource: Boolean = !isGrouped && body.exists(!_.isBlank)

    /** What a footnote is called, by which others repeat it. */
    def name: Option[String] = valueOf("name")

    private def valueOf(attribute: String): Option[String] =
      Attribute
        .findAllMatchIn(attributes.stripSuffix("/"))
        .find(_.group("name").equalsIgnoreCase(attribute))
        .map(found => oneLine(Quotes.replaceAllIn(found.group("value"), "")))
        .filter(_.nonEmpty)

  /** An attribute with its value, which may be quoted and then hold anything. */
  private val Attribute =
    """(?<![\w-])(?<name>[\w-]++)\s*+=\s*+(?<value>"[^"]*+"|'[^']*+'|\S*+)""".r
  private val Quotes = """^["']|["']$""".r

  private val Unread = """(?i)<(?:!--|(?<name>nowiki|pre)(?![\w-])(?<attributes>[^<>]*+)>)""".r
  private val Footnote = """(?i)<(?<name>ref)(?![\w-])(?<attributes>[^<>]*+)>""".r
  private val FootnoteList = """(?i)<(?<name>references)(?![\w-])(?<attributes>[^<>]*+)>""".r

  private val CommentEnd = "-->"

  /** The elements that `opening` finds, none inside another. A tag that is never closed is none,
    * and no other of its name after it is looked at twice, so a text full of them takes no longer.
    */
  private def elements(text: String, opening: Regex): Vector[Element] =
    val tag = opening.pattern.matcher(text)

    @tailrec
    def after(at: Int, unclosed: Set[String], found: Vector[Element]): Vector[Element] =
      if !tag.find(at) then found
      else if Option(tag.group("name")).isEmpty then
        val closed = text.indexOf(CommentEnd, tag.end)
        val end = if closed < 0 then text.length else closed + CommentEnd.length
        after(end, unclosed, found :+ Element(tag.start, end, "", Some("")))
      else
        val name = tag.group("name").toLowerCase(Locale.ROOT)
        val attributes = tag.group("attributes")
        if attributes.endsWith("/") then
          after(tag.end, unclosed, found :+ Element(tag.start, tag.end, attributes, None))
        else if unclosed(name) then after(tag.end, unclosed, found)
        else
          val closing = Closing(name).pattern.matcher(text)
          if closing.find(tag.end) then
            val body = text.substring(tag.end, closing.start)
            after(
              closing.end,
              unclosed,
              found :+ Element(tag.start, closing.end, attributes, Some(body))
            )
          else after(tag.end, unclosed + name, found)
    after(0, Set.empty, Vector.empty)

  private val Closing: Map[String, Regex] =
    Vector("nowiki", "pre", "ref", "references")
      .map(name => name -> s"(?i)</$name\\s*+>".r)
      .toMap

  /** `text` with a space in the place of each of `elements`. */
  private def without(text: String, elements: Vector[Element]): String =
    val starts = 0 +: elements.map(_.end)
    val ends = elements.map(_.start) :+ text.length
    starts.zip(ends).map(text.substring(_, _)).mkString(" ")

  /** A template that cites by the author and the year what is described elsewhere. */
  private val Short = """(?i)\{\{\s*+(?:sfn\w*|harv\w*|r)\s*+\|""".r
  private val ShortAlone =
    """(?i)(?:\{\{\s*+(?:sfn\w*+|harv\w*+)\s*+\|[^{}]*+\}\}[\s.;,]*+)++""".r

  /** `text` with each template on one line, so that an entry is one line too. */
  private def withoutBreaks(text: String): String =
    val (_, templates) =
      Braces.findAllMatchIn(text).foldLeft((List.empty[Int], List.empty[(Int, Int)])) {
        case ((open, closed), found) if found.matched == "{{" => (found.start :: open, closed)
        case ((from :: open, closed), found)                  =>
          (open, (from, found.end) :: closed.dropWhile((start, _) => start > from))
        case (unopened, _) => unopened
      }
    val (rest, parts) = templates.foldLeft((text.length, List.empty[String])) {
      case ((until, after), (from, end)) =>
        (from, text.substring(from, end).replace('\n', ' ') :: text.substring(end, until) :: after)
    }
    (text.substring(0, rest) :: parts).mkString

  private val Braces = """\{\{|\}\}""".r

  /** What a section lists. */
  private enum Kind:
    case Works, Links

  /** The entries found up to a line, and the sections that the line is in, the innermost first: the
    * level of each heading that told a kind, and the kind.
    */
  private final case class Sections(
      open: List[(Int, Kind)] = Nil,
      works: Vector[String] = Vector.empty,
      links: Vector[String] = Vector.empty
  ):

    /** What the section of the line lists: a heading that tells none divides the section it is in.
      */
    def kind: Option[Kind] = open.headOption.map((_, kind) => kind)

    def under(level: Int, heading: String): Sections =
      val around = open.dropWhile((of, _) => of >= level)
      copy(open = kindOf(heading).fold(around)(kind => (level, kind) :: around))

    def and(entry: String): Sections = kind match
      case Some(Kind.Works)                                        => copy(works = works :+ entry)
      case Some(Kind.Links) if Printed.findFirstIn(entry).nonEmpty => copy(works = works :+ entry)
      case Some(Kind.Links)                                        => copy(links = links :+ entry)
      case None                                                    => this

  /** Each line is read with single spaces, so that no pattern has many ways to read a run of them.
    */
  private def entries(text: String): Sections =
    text.linesIterator.map(oneLine).foldLeft(Sections()) { (sections, line) =>
      line match
        case Heading(marks, heading)                     => sections.under(marks.length, heading)
        case Titled(heading) if kindOf(heading).nonEmpty => sections.under(LowestLevel, heading)
        case _                                           =>
          if sections.kind.isEmpty then sections else entry(line).fold(sections)(sections.and)
    }

  private val Heading = """(={1,6}) ?(.*?) ?\1""".r

  /** A line that a page shows as a heading without making it one. */
  private val Titled = """(?:;|''') ?([^';]++)(?:''')?[ :]*+""".r
  private val LowestLevel = 7

  /** The source or the link that `line` of a list is: each line with a bullet, and one without only
    * when something shows that it describes a publication.
    */
  private def entry(line: String): Option[String] =
    val isListed = Bullet.findPrefixOf(line).nonEmpty
    val plain =
      if isListed then Bullet.replaceFirstIn(line, "") else PageLinks.replaceAllIn(line, "").trim
    val described = plain match
      case Template(values) => values
      case other            => other
    Option.when(
      plain.length >= ShortestEntry && !Markup.matches(plain) &&
        (isListed || Publication.findFirstIn(described).nonEmpty)
    )(plain)

  private val Bullet = """[*#][*#:; ]*+""".r

  /** Categories and links to other languages, which stand below the last section. */
  private val PageLinks = """\[\[[^\[\]:|]++:[^\[\]]*+\]\]""".r

  /** One template: a year in its name, as of a table of an event, describes no publication. */
  private val Template = """(?s)\{\{[^{}|]*((?:\|.*)?)\}\}""".r

  /** A line of a table or of a template that is never closed. */
  private val Markup = """[|!}].*|\{\|.*""".r
  private val Publication = """(?i)(?<!\d)(?:1[5-9]|20)\d\d(?!\d)|https?://|\bISBN\b""".r

  /** What only a printed work is described by: a template for one, an ISBN or its pages. An initial
    * before a year, or a village after one, is written as pages are, and is none.
    */
  private val Printed =
    val gap = "(?:\\s|&nbsp;|&#x20;){0,3}+"
    val year = "(?:1[5-9]|20)\\d\\d(?!\\d)"
    ("(?iu)\\{\\{\\s*+(?:книга|публікація|стаття|cite (?:book|journal))\\s*+\\||" +
      "(?<!\\p{L})ISBN(?!\\p{L})|" +
      s"(?<!\\p{L})(?:с|сс|стор|p|pp)\\.$gap(?!$year)\\d|" +
      s"(?<!\\d)(?!$year)\\d++${gap}с\\.(?!$gap(?-i:\\p{Lu}\\p{Ll}))").r

  /** In characters; what is shorter is a stray word or a template that shows the footnotes. */
  private val ShortestEntry = 16

  /** The words of a language's headings: those that name `works` or `links`, and those that may
    * stand `beside` them.
    */
  private final case class Words(works: Set[String], links: Set[String], beside: Set[String])

  private def words(text: String): Set[String] = text.split(' ').toSet

  private val Languages: Map[String, Words] = Map(
    "en" -> Words(
      words("references sources source bibliography literature notes footnotes citations reading"),
      words("links"),
      words("and further external works cited general selected primary secondary other")
    ),
    "uk" -> Words(
      words("література літератури джерела джерело джерел бібліографія примітки виноски"),
      words("посилання ресурси"),
      words(
        "та і й з до рекомендована додаткова додаткові основна основні використана використані " +
          "використаної використаних список архівні друковані електронні наукова зовнішні інтернет інші " +
          "інформації"
      )
    )
  )

  private val WorksWords = Languages.values.flatMap(_.works).toSet
  private val LinksWords = Languages.values.flatMap(_.links).toSet
  private val AllWords = Languages.values.flatMap(_.beside).toSet ++ WorksWords ++ LinksWords

  /** Only together: works alone are those of the person that the article is about. */
  private val WorksCited = words("works cited")

  /** Those of `Languages`, and the Wikipedia in simple English. */
  private val Known = Languages.keySet + "simple"
  private val Word = """[\p{L}\p{N}]+""".r

  /** What the section of a heading lists; `None` when the heading has any word that is not known,
    * as a chapter on somebody's literature has.
    */
  private def kindOf(heading: String): Option[Kind] =
    val said = Word.findAllIn(heading.toLowerCase(Locale.ROOT)).toSet
    if !said.subsetOf(AllWords) then None
    else if said.exists(WorksWords) || WorksCited.subsetOf(said) then Some(Kind.Works)
    else if said.exists(LinksWords) then Some(Kind.Links)
    else None

/** What an edit did to the sources of an article.
  *
  * @param begins
  *   whether it began the article
  * @param added
  *   by how many the article has more sources than before, 0 when it has fewer; one put in the
  *   place of another is none
  * @param cites
  *   whether the article has more footnotes and short citations than before
  * @param links
  *   whether it has more entries of external links
  */
final case class SourceChange(begins: Boolean, added: Int, cites: Boolean, links: Boolean)
    derives upickle.default.ReadWriter:

  /** Whether a text that was there before got a source, a new one or one that it had already. */
  private[metrics] def hasSource: Boolean = !begins && (added > 0 || cites)

  /** As [[hasSource]], and also whether it began the article with a source. */
  private[metrics] def givesSource: Boolean = hasSource || begins && added > 0

object SourceChange:

  /** That of an edit of a page that is no article. */
  val Nothing: SourceChange = SourceChange(begins = false, 0, cites = false, links = false)

  /** For an article of `wiki`, from the text `before` the edit, `None` for one that began the page,
    * to the one `after` it.
    */
  private[metrics] def between(
      wiki: String,
      before: Option[String],
      after: String
  ): SourceChange =
    val had = before.fold(Citations.Nothing)(Citations.of(wiki, _))
    val has = Citations.of(wiki, after)
    SourceChange(
      before.isEmpty,
      (has.works - had.works).max(0),
      has.uses > had.uses,
      has.links > had.links
    )
