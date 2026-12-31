package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.Siblings
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.styles.StyleSheets
import ua.org.wikimedia.mediawiki4s.wikitext.html.tags.{Extensions, PageFacts, TagExtension}

/** Makes the HTML of a wiki's pages as MediaWiki 1.47 does, without the wiki: the templates and
  * what is known of the pages behind links come from `source`. No page makes it fail: what is not
  * supported is shown as it is written, and a [[Problem]] tells where and why. Only what `source`
  * throws passes through.
  *
  * The HTML holds no tag, attribute or address that MediaWiki does not let a page have.
  *
  * It keeps the templates that it has read apart, so use one for all pages of a wiki; `source` is
  * asked for their texts for every page. Several threads may use it at once.
  *
  * @param scripting
  *   runs the modules that `{{#invoke:…}}` calls; with it `source` may be asked on another thread
  *   than the caller's, which waits meanwhile
  */
final class HtmlRenderer private[html] (
    site: ExpansionSite,
    rules: PageRules,
    source: PageSource,
    limits: Limits,
    scripting: Scripting,
    extensions: Vector[TagExtension]
):

  def this(
      site: ExpansionSite,
      rules: PageRules,
      source: PageSource,
      limits: Limits,
      scripting: Scripting
  ) = this(site, rules, source, limits, scripting, Extensions.of(site, rules, source))

  /** One without modules. */
  def this(site: ExpansionSite, rules: PageRules, source: PageSource, limits: Limits) =
    this(site, rules, source, limits, Scripting.None)

  /** One with [[Limits.Default]]. */
  def this(site: ExpansionSite, rules: PageRules, source: PageSource) =
    this(site, rules, source, Limits.Default)

  private val expander =
    Expander(site.copy(files = Some(rules.files)), source, limits, scripting)

  private val titles = Titles(expander.site.syntax.titles)
  private val switches = Switches(site.syntax.words)
  private val views = PageViews(expander.site)

  private val known = Extensions.checked(extensions)
  private val sheets = StyleSheets(rules.styles, StyleSheets.Most)

  /** The HTML of `text`, the wikitext of the page `title`, as it is at the time `at`. A page that
    * asks for its `{{REVISIONID}}`, as most citations do, gets a [[Problem]]: the other form tells
    * it.
    */
  def render(title: PageTitle, text: String, at: Instant): Rendered =
    rendered(title, text, at, None)

  /** The same, of a text that is saved or not. */
  def render(title: PageTitle, text: String, at: Instant, state: PageState): Rendered =
    rendered(title, text, at, Some(state))

  /** MediaWiki's ids of the switches in `text`, one that is expanded. */
  private[wikitext] def switchesOf(text: String): Set[String] = switches.read(text).ids

  /** `html` in the `<div>` that a page has around it, of the class `name`. */
  private[wikitext] def wrapped(html: String, name: String): String = views.wrapped(html, name)

  /** The HTML of `page` with what `view` asks for of all that a skin adds. */
  def viewed(page: Rendered, view: PageView): String = views.html(page, view)

  /** The one that the page `name` is written in. */
  private def languageOf(name: PageTitle): String =
    val language = expander.site.general.lang
    titles.parsed(name).fold(language)(LanguageRules.codeOf(_, language))

  private def rendered(
      title: PageTitle,
      text: String,
      at: Instant,
      state: Option[PageState]
  ): Rendered =
    val written = text.replace("\u0000", "")
    val name = PageTitle(Siblings.readFrom(title.value))
    val revision = state.collect { case saved: PageState.Saved => saved.revision }
    val (expansion, tags) =
      expander.expand(
        name,
        written,
        at,
        state,
        Purpose.Html,
        PageTags(
          _,
          expander.site,
          rules.references,
          rules.formulas,
          PageFacts(name, revision, languageOf(name)),
          sheets,
          known
        )
      )
    val page = PageRun(
      expander.site,
      rules,
      source,
      limits,
      name,
      expansion,
      tags,
      written.length
    )
    val led = page.links
    Rendered(
      page.html,
      (expansion.problems ++ page.problems).distinct.sortBy(_.call.start),
      page.used,
      page.sections,
      led.categories,
      led.pages,
      led.languages,
      led.wikis,
      led.web,
      led.files,
      page.switches,
      expansion.displayTitle,
      expansion.defaultSort.map(Marks.removed),
      expansion.coordinates.map(_.withoutMarks),
      page.indicators,
      tags.formulas.scripts
    )
