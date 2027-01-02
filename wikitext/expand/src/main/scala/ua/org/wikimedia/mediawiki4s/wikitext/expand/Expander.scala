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
  */
final class Expander(
    wiki: ExpansionSite,
    source: PageSource,
    limits: Limits,
    scripting: Scripting
):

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
  private val titles = Titles.of(site)
  private val templates = TemplateCache(site.syntax)

  /** Expands `text`, the wikitext of the page `title`, as it is at the time `at`. A page that asks
    * for its `{{REVISIONID}}` gets a [[Problem]]: the other form tells it.
    */
  def expand(title: PageTitle, text: String, at: Instant): Expansion =
    expansionOf(title, text, at, None, Purpose.Text(keepsComments = false))

  /** The same, of a text that is saved or not. */
  def expand(title: PageTitle, text: String, at: Instant, state: PageState): Expansion =
    expansionOf(title, text, at, Some(state), Purpose.Text(keepsComments = false))

  /** The same for `purpose`. */
  private[wikitext] def expansionOf(
      title: PageTitle,
      text: String,
      at: Instant,
      state: Option[PageState],
      purpose: Purpose
  ): Expansion =
    val (expansion, _) =
      expand(title, text, at, state, purpose, _ => TagsOfPage.Ignored)
    expansion

  /** The same; what `begin` makes for the page is told of its tags, and given back.
    */
  private[wikitext] def expand[Tags <: TagsOfPage](
      title: PageTitle,
      text: String,
      at: Instant,
      state: Option[PageState],
      purpose: Purpose,
      begin: TagPage => Tags
  ): (Expansion, Tags) =
    val page = titles
      .parsed(title)
      .getOrElse(Title(Namespace.Main, TitleText(Siblings.readFrom(title.value))))
    val messages = Messages(site, source, limits)
    val pages = Templates(source, templates, site, titles, messages, limits)
    val run =
      Run(site, page, titles, pages, messages, limits, at, state, scripting, purpose, text)
    val tags = begin(TagPage(run))
    val document = Wikitext.parse(Siblings.readFrom(text), site.syntax)
    (scripting.expanding(run.expansion(document, tags)), tags)
