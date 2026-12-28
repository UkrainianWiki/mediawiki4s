package ua.org.wikimedia.mediawiki4s.wikitext.html

import ua.org.wikimedia.mediawiki4s.title.{LinkRules, Namespace, PageTitle, Title, TitleText}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.tidy.{Repaired, Tidy}

/** Makes the HTML of one expanded page, which had `length` characters, step by step in MediaWiki's
  * order (`Parser::internalParse` and `Parser::internalParseHalfParsed`).
  */
final private[html] class PageRun(
    site: ExpansionSite,
    rules: LinkRules,
    source: PageSource,
    limits: Limits,
    title: PageTitle,
    expansion: Expansion,
    length: Int
):

  private val places = Places(expansion, length)
  private val filter = TagFilter(site.syntax.words.protocols)
  private val aside = SetAside(expansion.marks, limits, Notices(site.messages), filter.attributes)
  private val titles = Titles(site.syntax.titles)
  private val holders = LinkHolders(site, rules, titles, source)
  private val protocols = Protocols(site.syntax.words.protocols)
  private val page = titles.parsed(title).getOrElse(Title(Namespace.Main, TitleText(title.value)))
  private val internal =
    InternalLinks(page, site, rules, protocols, titles, holders, expansion.marks.item)
  private val web = WebLinks(page, site, rules)
  private val external =
    ExternalLinks(protocols, web, Numbers.onPage(page, site.general.lang, _))
  private val free = FreeLinks(protocols, web, site, rules.magicLinks)

  private val switched: Switched =
    val filtered = filter.filtered(places.text, aside.all)
    val tables = TableMarkup(filter.attributes, aside.all).read(filtered)
    Switches(site.syntax.words).read(Rules.read(tables))

  private val withHeadings: String = Headings.ofPage(switched.text)

  private val anchored: Anchored =
    val linked = Quotes.inLines(internal.read(withHeadings))
    val text = free.read(Protocols.bare(external.read(linked)))
    HeadingAnchors(switched.ids, inside => aside.all(holders.words(inside))).read(text)

  /** The switches that the page has. */
  def switches: Set[String] = switched.ids

  def headings: Vector[Heading] = anchored.headings

  def links: PageLinks = internal.linksWith(web.addresses)

  private lazy val (linked: String, unknown: Vector[Met]) =
    holders.filled(Blocks.read(aside.general(anchored.text)))

  private lazy val repaired: Repaired =
    // The words of links came last, so what a <pre> in them holds is put back once more.
    Tidy.repaired(aside.nowiki(aside.general(aside.nowiki(linked))), FrenchSpaces.armoured)

  /** The page without a contents box. */
  lazy val html: String =
    HeadingTags.read(repaired.html).replace(Switches.PlaceOfContents, "")

  /** What is not as MediaWiki has it in the page once it is expanded. */
  lazy val problems: Vector[Problem] =
    val formatting = Option.unless(repaired.isWhole)("formatting")
    val limits = (aside.passed ++ formatting)
      .map(name => Problem(Problem.Kind.OverLimit(name), places.whole))
    places.of(internal.problems ++ unknown, withHeadings) ++ places.tags ++ limits

  /** What the page was made of, `expansion.used` and what its links asked for. */
  lazy val used: Used =
    problems: Unit
    holders.withUsed(expansion.used)
