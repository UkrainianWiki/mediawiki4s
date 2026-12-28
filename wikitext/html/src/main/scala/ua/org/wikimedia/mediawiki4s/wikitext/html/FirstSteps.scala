package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.util.IdentityHashMap

import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, Title, TitleText}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.PageTags.{Part, Passage}
import ua.org.wikimedia.mediawiki4s.wikitext.html.files.{PageFiles, Pictures}

/** The steps that each text of a page goes through by itself, the page's own and those that its
  * tags have made (`Parser::internalParse`). What they find is the page's: the links of all texts
  * are asked about at once, and those without words counted on from one text to the next.
  */
final private[html] class FirstSteps(
    site: ExpansionSite,
    rules: PageRules,
    source: PageSource,
    limits: Limits,
    title: PageTitle,
    marks: Marks,
    tags: PageTags,
    length: Int
):

  import FirstSteps.*

  private val filter = TagFilter(site.syntax.words.protocols)
  val aside: SetAside =
    SetAside(
      marks,
      limits,
      Notices(site.messages),
      filter.attributes,
      tags.partsOf(_).map(parts => () => htmlOf(parts))
    )
  private val tables = TableMarkup(filter.attributes, aside.all)
  private val switches = Switches(site.syntax.words)
  private val titles = Titles(site.syntax.titles)
  val holders: LinkHolders = LinkHolders(site, rules.links, titles, source)
  private val protocols = Protocols(site.syntax.words.protocols)
  private val page = titles.parsed(title).getOrElse(Title(Namespace.Main, TitleText(title.value)))
  private val web = WebLinks(page, site, rules.links)
  private val external =
    ExternalLinks(protocols, web, Numbers.onPage(page, site.general.lang, _))
  private val files = PageFiles(source, titles)
  private val pictures =
    val links = LinkHtml(site, rules.links, titles, holders.notices)
    Pictures(rules.files, site, files, protocols, titles, holders, links, web, aside.all)
  private val internal =
    InternalLinks(
      page,
      site,
      rules.links,
      protocols,
      titles,
      holders,
      pictures,
      external.read,
      marks.item
    )
  private val free = FreeLinks(protocols, web, site, rules.links.magicLinks)

  private val htmlOfPassage = IdentityHashMap[Passage, String]

  /** Asks at once about the files that `texts` seem to show. */
  def askForFiles(texts: Vector[String]): Unit = files.ask(texts.flatMap(internal.filesIn))

  /** `used` and what the links and the files of the texts read so far were asked for. */
  def withUsed(used: Used): Used = files.withUsed(holders.withUsed(used))

  /** Where the texts read so far lead to. */
  def links: PageLinks = internal.linksWith(web.addresses)

  /** What is not as MediaWiki has it in the links read so far. */
  def met: Vector[Met] = internal.problems

  def htmlOf(parts: Vector[Part]): String =
    parts
      .map:
        case Part.Html(html)    => html
        case Part.Text(passage) => Option(htmlOfPassage.get(passage)).getOrElse("")
      .mkString

  /** Reads the page's own text, after the texts `before` that its tags have made. */
  def page(expansion: Expansion, before: Vector[HalfParsed]): HalfParsed =
    // That one of them forbids a contents box, or has the place for it, is not forgotten.
    val switches = before.flatMap(_.switches).filter(OfContents).toSet
    val first = before.lastOption.fold(0)(_.end)
    read(expansion.marked, expansion.pieces, first, own => own ++ switches)

  /** Reads `passages` in their order: what stands for a tag in one was made before. */
  def passages(all: Vector[Passage], first: Int): Vector[HalfParsed] =
    all
      .scanLeft(Option.empty[HalfParsed]): (before, passage) =>
        val from = before.fold(first)(_.end)
        val made = read(passage.expanded.text, passage.expanded.pieces, from, _ => WithoutContents)
        htmlOfPassage.put(passage, made.anchored.text): Unit
        Some(made)
      .flatten

  /** `ofHeadings` gives the switches by which the contents box goes, by those of the text. */
  private def read(
      text: String,
      parts: Vector[Piece],
      first: Int,
      ofHeadings: Set[String] => Set[String]
  ): HalfParsed =
    val places = Places(marks, text, parts, length)
    val filtered = filter.filtered(places.text, aside.all)
    val switched = switches.read(Rules.read(tables.read(filtered)))
    val withHeadings = Headings.ofPage(switched.text)
    val linked = Quotes.inLines(internal.read(withHeadings, first))
    val whole = free.read(Protocols.bare(external.read(linked)))
    val anchored =
      HeadingAnchors(ofHeadings(switched.ids), inside => aside.all(holders.words(inside)))
        .read(whole)
    HalfParsed(places, switched.ids, withHeadings, anchored, first)

private[html] object FirstSteps:

  /** The switches of a text that has no contents box. */
  private val WithoutContents = Set("toc")

  private val OfContents = Set("toc", "notoc")

  /** A text after the first steps. `withHeadings` is what its links were read in, the first of them
    * the page's one of number `first`.
    */
  final case class HalfParsed(
      places: Places,
      switches: Set[String],
      withHeadings: String,
      anchored: Anchored,
      first: Int
  ):

    /** The number of the first link after this text. */
    def end: Int = first + Places.links(withHeadings)

    /** Those of `met` that stand in this text. */
    def problemsOf(met: Places.Links): Vector[Problem] = places.of(met, withHeadings, first)
