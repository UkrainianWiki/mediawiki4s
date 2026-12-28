package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, Title, TitleText}
import ua.org.wikimedia.mediawiki4s.wikitext.{Siblings, Wikitext}

/** Fills in the templates of a wiki's pages as MediaWiki 1.47 does, without the wiki: the pages
  * come from `source`. No page makes it fail: what cannot be expanded here is left as it is
  * written, and a [[Problem]] tells where and why. Only what `source` throws passes through.
  *
  * It keeps the templates that it has read apart, so use one for all pages of a wiki; `source` is
  * asked for their texts at every expansion. Several threads may use it at once.
  *
  * @param scripting
  *   runs the modules that `{{#invoke:…}}` calls; with it `source` may be asked on another thread
  *   than the caller's, which waits meanwhile
  * @param tags
  *   is told of each tag while the page is expanded
  */
final class Expander(
    wiki: ExpansionSite,
    source: PageSource,
    limits: Limits,
    scripting: Scripting,
    tags: TagReader
):

  /** One that tells nobody of the tags. */
  def this(site: ExpansionSite, source: PageSource, limits: Limits, scripting: Scripting) =
    this(site, source, limits, scripting, TagReader.None)

  /** One without modules. */
  def this(site: ExpansionSite, source: PageSource, limits: Limits) =
    this(site, source, limits, Scripting.None)

  /** One with [[Limits.Default]]. */
  def this(site: ExpansionSite, source: PageSource) = this(site, source, Limits.Default)

  /** The wiki's own texts, in which nothing can be taken for the mark of a tag. */
  private[wikitext] val site: ExpansionSite = wiki.copy(
    general = wiki.general.copy(sitename = Siblings.readFrom(wiki.general.sitename)),
    messages = wiki.messages.view.mapValues(Siblings.readFrom).toMap
  )
  private val titles = Titles(site.syntax.titles)
  private val templates = TemplateCache(site.syntax)

  /** Expands `text`, the wikitext of the page `title`, as it is at the time `at`. */
  def expand(title: PageTitle, text: String, at: Instant): Expansion =
    val page = titles
      .parsed(title)
      .getOrElse(Title(Namespace.Main, TitleText(Siblings.readFrom(title.value))))
    val pages = Templates(source, templates, site, titles)
    val run = Run(site, page, titles, pages, limits, at, scripting, tags)
    scripting.expanding(run.expansion(Wikitext.parse(Siblings.readFrom(text), site.syntax)))
