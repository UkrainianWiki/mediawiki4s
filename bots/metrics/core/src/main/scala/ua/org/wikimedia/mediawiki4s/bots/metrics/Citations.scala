package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.util.Locale

/** What the text of an article cites.
  *
  * @param works
  *   how many sources it names, each text once: a footnote with a text of its own, an entry of a
  *   section of literature or sources, and one of a section of links that describes a printed work.
  *   A footnote of a group is a comment and no source
  * @param uses
  *   how many footnotes and short citations it has, those that repeat a source among them
  * @param links
  *   how many other entries its sections of external links have
  */
private[metrics] final case class Citations(works: Int, uses: Int, links: Int)

private[metrics] object Citations:

  val Nothing: Citations = Citations(0, 0, 0)

  /** Whether the headings of the wiki's language are known. Without them the entries of an
    * article's sections would be missed.
    */
  def knows(wiki: String): Boolean = Languages.contains(wiki.takeWhile(_ != '.'))

  /** What `wikitext` cites. It is read as text, without the templates being expanded: a source that
    * a template brings is not seen. Comments and `<nowiki>` are left out.
    */
  def of(wikitext: String): Citations =
    val text = Unread.replaceAllIn(wikitext, " ")
    val footnotes = Footnote.findAllMatchIn(text).toVector
    val named = footnotes
      .collect {
        case Footnote(attributes, text) if !Grouped.matches(Option(attributes).getOrElse("")) =>
          Option(text).map(oneLine)
      }
      .flatten
      .filterNot(body => body.isEmpty || ShortAlone.matches(body))
    val sections = entries(withoutBreaks(Footnote.replaceAllIn(text, " ")))
    Citations(
      (named ++ sections.works).distinct.size,
      footnotes.size + Short.findAllIn(text).size,
      sections.links.distinct.size
    )

  private def oneLine(text: String): String = Blanks.replaceAllIn(text, " ").trim

  private val Blanks = """\s+""".r
  private val Unread =
    """(?is)<!--.*?(?:-->|\z)|<(nowiki|pre)\b[^<>]*+(?<!/)>.*?</\1\s*>""".r

  /** `<ref>…</ref>`, by its attributes and its text, or `<ref … />`. */
  private val Footnote =
    """(?is)<ref(?=[\s/>])(?:([^<>]*+)(?<!/)>(.*?)</ref\s*>|[^<>]*+(?<=/)>)""".r
  private val Grouped = """(?is)(?:.*\s)?group\s*=.*""".r

  /** A template that cites by the author and the year what is described elsewhere. */
  private val Short = """(?i)\{\{\s*(?:sfn\w*|harv\w*|r)\s*\|""".r
  private val ShortAlone = """(?i)\{\{\s*(?:sfn\w*|harv\w*)\s*\|[^{}]*\}\}[\s.;,]*""".r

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

  /** The entries found up to a line, and the section of the line: the level of the heading that
    * told its kind.
    */
  private final case class Sections(
      level: Int = 0,
      kind: Option[Kind] = None,
      works: Vector[String] = Vector.empty,
      links: Vector[String] = Vector.empty
  ):

    /** A heading of a lower level without a kind of its own divides the section it is in. */
    def under(level: Int, heading: String): Sections =
      kindOf(heading) match
        case None if kind.nonEmpty && level > this.level => this
        case found                                       => copy(level = level, kind = found)

    def and(entry: String): Sections = kind match
      case Some(Kind.Works)                                        => copy(works = works :+ entry)
      case Some(Kind.Links) if Printed.findFirstIn(entry).nonEmpty => copy(works = works :+ entry)
      case Some(Kind.Links)                                        => copy(links = links :+ entry)
      case None                                                    => this

  private def entries(text: String): Sections =
    text.linesIterator.foldLeft(Sections()) { (sections, line) =>
      line match
        case Heading(marks, heading)                     => sections.under(marks.length, heading)
        case Titled(heading) if kindOf(heading).nonEmpty => sections.under(LowestLevel, heading)
        case _                                           =>
          if sections.kind.isEmpty then sections else entry(line).fold(sections)(sections.and)
    }

  private val Heading = """(={1,6})\s*(.*?)\s*\1\s*""".r

  /** A line that a page shows as a heading without making it one. */
  private val Titled = """(?:;|''')\s*([^';]+?)\s*(?:''')?\s*:?\s*""".r
  private val LowestLevel = 7

  /** The source or the link that `line` of a list is: each line with a bullet, and one without only
    * when something shows that it describes a publication.
    */
  private def entry(line: String): Option[String] =
    val isListed = Bullet.findPrefixOf(line).nonEmpty
    val text =
      if isListed then Bullet.replaceFirstIn(line, "") else PageLinks.replaceFirstIn(line, "")
    val described = text.trim match
      case Template(values) => values
      case other            => other
    val plain = oneLine(text)
    Option.when(
      plain.length >= ShortestEntry && !Markup.matches(plain) &&
        (isListed || Publication.findFirstIn(described).nonEmpty)
    )(plain)

  private val Bullet = """\s*[*#][*#:;\s]*""".r

  /** Categories and links to other languages, which stand below the last section. */
  private val PageLinks = """(?:\s*\[\[[^\[\]:|]+:[^\[\]]*\]\])+""".r

  /** One template: a year in its name, as of a table of an event, describes no publication. */
  private val Template = """(?s)\{\{[^{}|]*((?:\|.*)?)\}\}""".r

  /** A line of a table or of a template that is never closed. */
  private val Markup = """[|!}].*|\{\|.*""".r
  private val Publication = """(?i)(?<!\d)(?:1[5-9]|20)\d\d(?!\d)|https?://|\bISBN\b""".r

  /** What only a printed work is described by: a template for one, an ISBN or its pages. */
  private val Printed =
    ("(?iu)\\{\\{\\s*(?:книга|публікація|стаття|cite (?:book|journal))\\s*\\||(?<!\\p{L})ISBN(?!\\p{L})|" +
      "(?<!\\p{L})(?:с|сс|стор|p|pp)\\.(?:\\s|&nbsp;|&#x20;)*\\d|\\d(?:\\s|&nbsp;|&#x20;)*с\\.").r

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
          "використаних список архівні друковані електронні наукова зовнішні інтернет інші " +
          "інформації"
      )
    )
  )

  private val WorksWords = Languages.values.flatMap(_.works).toSet
  private val LinksWords = Languages.values.flatMap(_.links).toSet
  private val AllWords = Languages.values.flatMap(_.beside).toSet ++ WorksWords ++ LinksWords
  private val Word = """[\p{L}\p{N}]+""".r

  /** What the section of a heading lists; `None` when the heading has any word that is not known,
    * as a chapter on somebody's literature has.
    */
  private def kindOf(heading: String): Option[Kind] =
    val said = Word.findAllIn(heading.toLowerCase(Locale.ROOT)).toSet
    if !said.subsetOf(AllWords) then None
    else if said.exists(WorksWords) then Some(Kind.Works)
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

  /** From the text `before` the edit, `None` for one that began the page, to the one `after` it. */
  private[metrics] def between(before: Option[String], after: String): SourceChange =
    val had = before.fold(Citations.Nothing)(Citations.of)
    val has = Citations.of(after)
    SourceChange(
      before.isEmpty,
      (has.works - had.works).max(0),
      has.uses > had.uses,
      has.links > had.links
    )
