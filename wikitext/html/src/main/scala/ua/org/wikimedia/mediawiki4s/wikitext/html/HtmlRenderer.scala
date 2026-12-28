package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.title.{LinkRules, PageTitle}
import ua.org.wikimedia.mediawiki4s.wikitext.Siblings
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*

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
  * @param links
  *   the wiki's rules of links (`wiki.site.linkRules`)
  * @param scripting
  *   runs the modules that `{{#invoke:…}}` calls; with it `source` may be asked on another thread
  *   than the caller's, which waits meanwhile
  */
final class HtmlRenderer(
    site: ExpansionSite,
    links: LinkRules,
    source: PageSource,
    limits: Limits,
    scripting: Scripting
):

  /** One without modules. */
  def this(site: ExpansionSite, links: LinkRules, source: PageSource, limits: Limits) =
    this(site, links, source, limits, Scripting.None)

  /** One with [[Limits.Default]]. */
  def this(site: ExpansionSite, links: LinkRules, source: PageSource) =
    this(site, links, source, Limits.Default)

  private val expander = Expander(site, source, limits, scripting)

  /** The HTML of `text`, the wikitext of the page `title`, as it is at the time `at`. */
  def render(title: PageTitle, text: String, at: Instant): Rendered =
    val written = text.replace("\u0000", "")
    val name = PageTitle(Siblings.readFrom(title.value))
    val expansion = expander.expand(name, written, at)
    val page = PageRun(expander.site, links, source, limits, name, expansion, written.length)
    val led = page.links
    Rendered(
      page.html,
      (expansion.problems ++ page.problems).distinct.sortBy(_.call.start),
      page.used,
      page.headings,
      led.categories,
      led.pages,
      led.languages,
      led.web,
      page.switches,
      expansion.displayTitle,
      expansion.defaultSort.map(Marks.removed)
    )
