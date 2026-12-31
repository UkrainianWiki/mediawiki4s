package ua.org.wikimedia.mediawiki4s.wikitext.html

import ua.org.wikimedia.mediawiki4s.id.RevisionId
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy.{Repaired, Tidy}
import ua.org.wikimedia.mediawiki4s.wikitext.html.math.Formulas
import ua.org.wikimedia.mediawiki4s.wikitext.html.styles.TemplateStyles

/** Makes the HTML of one expanded page, which had `length` characters, step by step in MediaWiki's
  * order (`Parser::parse`). `tags` has the texts that its footnotes have made; `revision` is that
  * of a text that is saved.
  */
final private[html] class PageRun(
    site: ExpansionSite,
    rules: PageRules,
    source: PageSource,
    limits: Limits,
    title: PageTitle,
    revision: Option[RevisionId],
    expansion: Expansion,
    tags: PageTags,
    length: Int
):

  import PageRun.*

  private val steps =
    FirstSteps(site, rules, source, limits, title, revision, expansion, tags, length)
  steps.askForFiles(expansion.marked, tags.before ++ tags.after)
  private val before = steps.passages(tags.before, 0)
  private val body = steps.page(expansion, before)
  private val after = steps.passages(tags.after, body.end)

  /** The switches that the page has. */
  def switches: Set[String] = (body +: (before ++ after)).flatMap(_.switches).toSet

  lazy val sections: Vector[Section] =
    withoutFormulas.zip(lines.texts).map((one, line) => one.copy(line = line))

  private lazy val withoutFormulas: Vector[Section] =
    Sections.of(body.anchored.headings, title, expansion.sections)

  private lazy val lines: Formulas.Shown = tags.formulas.inLines(withoutFormulas.map(_.line))

  def links: PageLinks = steps.pageLinks

  /** The page after its links are filled in, what these lack, and its indicators. */
  private lazy val (linked: String, unknown: Vector[Met], beside: Vector[(String, Repaired)]) =
    // The titles and the indicators come first, so that what their links lack is told with that of
    // the page's.
    val withMapIds = steps.mapIds: title =>
      // The ids are made of the titles, so nothing may be in them that stands for a formula.
      tags.formulas.shown(Php.trimmed(withoutParagraph(repairedApart(title).html)))
    val beside = ofNames.map: (name, text) =>
      val whole = repairedApart(steps.htmlOf(Vector(PageTags.Part.Of(text))))
      name -> whole.copy(html = withMapIds(withoutParagraph(whole.html)))
    val (whole, unknown) = afterFirst(body.anchored.text + steps.htmlOf(tags.atEnd))
    (withMapIds(whole), unknown, beside)

  /** The indicators of the page: the last of a name in the place of the first. */
  private def ofNames: Vector[(String, PageTags.Passage)] =
    val last = tags.indicators.toMap
    tags.indicators.map((name, _) => name).distinct.map(name => name -> last(name))

  /** A text that MediaWiki parses to its end by itself (`Parser::recursiveTagParseFully`). */
  private def repairedApart(text: String): Repaired =
    val (whole, _) = afterFirst(text)
    Tidy.repaired(whole, FrenchSpaces.armoured)

  /** `text`, which the first steps have read, with its blocks and its links
    * (`Parser::internalParseHalfParsed`).
    */
  private def afterFirst(text: String): (String, Vector[Met]) =
    val aside = steps.aside
    // The words of links come last, so what a <pre> in them holds is put back once more.
    steps.holders.filled(Blocks.read(aside.general(text))): text =>
      aside.nowiki(aside.general(aside.nowiki(text)))

  private lazy val repaired: Repaired =
    Tidy.repaired(linked, FrenchSpaces.armoured)

  /** The page and its indicators, in which no style stands twice. */
  private lazy val shown: Formulas.Shown =
    tags.formulas.shown(
      TemplateStyles
        .withoutRepeated(repaired.html +: beside.map((_, one) => one.html))
        .map(HeadingTags.read)
    )

  /** The page with the places of its contents box and of the links for editing. */
  def html: String = shown.texts.head

  def indicators: Vector[Indicator] =
    beside
      .zip(shown.texts.tail)
      .map:
        case ((name, _), html) => Indicator(name, ContentsBox.without(EditLinks.removed(html)))

  /** What is not as MediaWiki has it in the page once it is expanded. */
  lazy val problems: Vector[Problem] =
    val formatting =
      Option.unless((repaired +: beside.map((_, one) => one)).forall(_.isWhole))("formatting")
    val formulas = Option.unless(shown.areAll && lines.areAll)("formulas")
    val limits = (steps.aside.passed ++ formatting ++ formulas)
      .map(name => Problem(Problem.Kind.OverLimit(name), body.places.whole))
    val met = Places.byLink(steps.met ++ unknown)
    val texts = body +: (before ++ after)
    texts.flatMap(_.problemsOf(met)) ++
      texts.filter(_.isShown).flatMap(_.places.tags(steps.problemsOf)) ++ limits

  /** What the page was made of, `expansion.used` and what its links asked for. */
  lazy val used: Used =
    problems: Unit
    steps.withUsed(expansion.used)

private object PageRun:

  /** `html` without a paragraph around the whole of it (`Parser::stripOuterParagraph`). */
  private def withoutParagraph(html: String): String =
    val end = html.stripSuffix("\n")
    val inside = Option.when(end.startsWith(Opening) && end.endsWith(Closing)):
      end.substring(Opening.length, end.length - Closing.length).stripSuffix("\n")
    inside.filterNot(_.contains(Closing)).getOrElse(html)

  private val Opening = "<p>"
  private val Closing = "</p>"
