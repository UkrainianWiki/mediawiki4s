package ua.org.wikimedia.mediawiki4s.wikitext.html

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.tidy.{Repaired, Tidy}

/** Makes the HTML of one expanded page, which had `length` characters, step by step in MediaWiki's
  * order (`Parser::parse`). `tags` has the texts that its footnotes have made.
  */
final private[html] class PageRun(
    site: ExpansionSite,
    rules: PageRules,
    source: PageSource,
    limits: Limits,
    title: PageTitle,
    expansion: Expansion,
    tags: PageTags,
    length: Int
):

  private val steps = FirstSteps(site, rules, source, limits, title, expansion.marks, tags, length)
  steps.askForFiles(expansion.marked +: (tags.before ++ tags.after).map(_.expanded.text))
  private val before = steps.passages(tags.before, 0)
  private val body = steps.page(expansion, before)
  private val after = steps.passages(tags.after, body.end)

  /** The switches that the page has. */
  def switches: Set[String] = (body +: (before ++ after)).flatMap(_.switches).toSet

  def headings: Vector[Heading] = body.anchored.headings

  def links: PageLinks = steps.links

  private lazy val (linked: String, unknown: Vector[Met]) =
    val whole = body.anchored.text + steps.htmlOf(tags.atEnd)
    steps.holders.filled(Blocks.read(steps.aside.general(whole)))

  private lazy val repaired: Repaired =
    // The words of links came last, so what a <pre> in them holds is put back once more.
    val aside = steps.aside
    Tidy.repaired(aside.nowiki(aside.general(aside.nowiki(linked))), FrenchSpaces.armoured)

  /** The page without a contents box. */
  lazy val html: String =
    HeadingTags.read(repaired.html).replace(Switches.PlaceOfContents, "")

  /** What is not as MediaWiki has it in the page once it is expanded. */
  lazy val problems: Vector[Problem] =
    val formatting = Option.unless(repaired.isWhole)("formatting")
    val limits = (steps.aside.passed ++ formatting)
      .map(name => Problem(Problem.Kind.OverLimit(name), body.places.whole))
    val met = Places.byLink(steps.met ++ unknown)
    val passages = before ++ after
    val shown = passages
      .zip(tags.before ++ tags.after)
      .collect:
        case (one, passage) if passage.isShown => one
    (body +: passages).flatMap(_.problemsOf(met)) ++
      (body +: shown).flatMap(_.places.tags) ++ limits

  /** What the page was made of, `expansion.used` and what its links asked for. */
  lazy val used: Used =
    problems: Unit
    steps.withUsed(expansion.used)
