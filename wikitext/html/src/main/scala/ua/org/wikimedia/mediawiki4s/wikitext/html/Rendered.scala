package ua.org.wikimedia.mediawiki4s.wikitext.html

import ua.org.wikimedia.mediawiki4s.title.{FileName, PageTitle}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy.PlainTree
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Coordinates, Problem, Used}
import ua.org.wikimedia.mediawiki4s.wikitext.html.text.{ArticleText, TextRules, TextWriter}

/** The HTML of a page and what the page tells beside it; an [[HtmlRenderer]] makes it. */
final class Rendered private[html] (
    /** The HTML with the places of what a skin adds. */
    private[html] val withPlaces: String,
    /** What is not as MediaWiki has it, in the order of the page. Its places are those of the
      * page's text without characters of number 0, which no wiki keeps.
      */
    val problems: Vector[Problem],
    /** What the source was asked for: while nothing of it changes, the HTML stays the same. */
    val used: Used,
    /** The sections of the page, one for each heading in its text; those in footnotes are none. */
    val sections: Vector[Section],
    /** The categories that the page is in, by its own links and those of its templates. */
    val categories: Vector[PageCategory],
    /** The pages of the wiki that the page has links to, each once. */
    val links: Vector[PageTitle],
    /** The pages in other languages that the wiki shows beside the page. */
    val languageLinks: Vector[LanguageLink],
    /** The pages of other wikis that the page has links to, each once. */
    val wikiLinks: Vector[WikiLink],
    /** The addresses outside the wiki, each once, as MediaWiki records them. */
    val webLinks: Vector[String],
    /** The files that the page's modules asked about and found, by the names under which they lie,
      * then those that the page shows or leads to by `[[Media:…]]`, each once; of a redirect both
      * its name and that of its target.
      */
    val files: Vector[FileName],
    /** MediaWiki's ids of the switches in the page: `notoc` for `__NOTOC__`. */
    val switches: Set[String],
    /** The title that the page shows for its own, `{{DISPLAYTITLE:…}}`, as HTML: its tags closed,
      * and only those that a title may have.
      */
    val displayTitle: Option[String],
    /** The key by which categories sort the page, `{{DEFAULTSORT:…}}`. */
    val defaultSort: Option[String],
    /** The places that the page tells of (`{{#coordinates:}}`), the primary one first, then the
      * others in the order of the page. Nothing in the HTML has them. A wiki keeps those that are
      * elsewhere than the primary one, so its `prop=coordinates` may have fewer.
      */
    val coordinates: Vector[Coordinates],
    /** What the page shows beside its title, which is not in its HTML: those of one name are one,
      * the last of them in the place of the first.
      */
    val indicators: Vector[Indicator],
    /** The modules of scripts that MediaWiki loads for tags of the page and the HTML does not show:
      * those of its formulas.
      */
    private[wikitext] val scripts: Vector[String]
):

  /** What stands in the page's `<div class="mw-parser-output">`, without that. It has no contents
    * box and no links for editing, which are the skin's: [[HtmlRenderer.viewed]] puts them in.
    */
  val html: String = ContentsBox.without(EditLinks.removed(withPlaces))

  /** Whether the page has a place for a contents box. */
  private[wikitext] def hasContents: Boolean = withPlaces.contains(Switches.PlaceOfContents)

  def headings: Vector[Heading] = sections.map(one => Heading(one.level, one.line, one.anchor))

  private lazy val extract = written(TextRules.Extract)

  /** The text of the page as the wiki's `prop=extracts` gives it ([[text.TextRules.Extract]]). It
    * is made when it is first asked for.
    */
  def plainText: ArticleText = extract

  /** The text of the page by `rules`, made anew at each call. It is text and not HTML: `&lt;` of
    * the page is `<` in it, so it has to be escaped before it is put into a page. What could not be
    * expanded is not in it, by any rules, and [[problems]] tells of it.
    */
  def plainText(rules: TextRules): ArticleText = written(rules)

  private def written(rules: TextRules): ArticleText =
    TextWriter.written(PlainTree.of(html), rules)
