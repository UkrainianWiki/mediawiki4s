package ua.org.wikimedia.mediawiki4s.wikitext.html

import ua.org.wikimedia.mediawiki4s.wikitext.expand.{
  Expansion,
  ExpansionSite,
  Limits,
  Notices,
  Quotes
}
import ua.org.wikimedia.mediawiki4s.wikitext.html.tidy.Tidy

/** Makes the HTML of one expanded page, step by step in MediaWiki's order (`Parser::internalParse`
  * and `Parser::internalParseHalfParsed`).
  */
final private[html] class PageRun(site: ExpansionSite, limits: Limits, expansion: Expansion):

  private val filter = TagFilter(site.syntax.words.protocols)
  private val aside = SetAside(expansion.marks, limits, Notices(site.messages), filter.attributes)

  private val switched: Switched =
    val filtered = filter.filtered(expansion.marked, aside.all)
    val tables = TableMarkup(filter.attributes, aside.all).read(filtered)
    Switches(site.syntax.words).read(Rules.read(tables))

  private val anchored: Anchored =
    val text = Quotes.inLines(Headings.ofPage(switched.text))
    HeadingAnchors(switched.ids, aside.all).read(text)

  def headings: Vector[Heading] = anchored.headings

  /** The page without a contents box. */
  lazy val html: String =
    val blocks = Blocks.read(aside.general(anchored.text))
    val whole = aside.general(aside.nowiki(blocks))
    HeadingTags
      .read(Tidy.tidied(whole, FrenchSpaces.armoured))
      .replace(Switches.PlaceOfContents, "")
