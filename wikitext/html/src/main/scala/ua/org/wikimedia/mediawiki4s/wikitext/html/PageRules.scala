package ua.org.wikimedia.mediawiki4s.wikitext.html

import ua.org.wikimedia.mediawiki4s.title.{FileRules, LinkRules}

/** What a wiki decides about its pages.
  *
  * @param links
  *   its rules of links (`wiki.site.linkRules`)
  * @param references
  *   how it shows footnotes, the settings of its extension Cite
  * @param files
  *   where its files are and in which sizes it shows them (`wiki.site.fileRules`)
  * @param styles
  *   what the style sheets of its templates may ask for
  * @param maps
  *   how it shows maps, `None` for a wiki without them
  */
final case class PageRules(
    links: LinkRules,
    references: ReferenceRules,
    files: FileRules,
    styles: StyleRules,
    maps: Option[MapRules]
)

object PageRules:

  /** Those of a wiki without maps. */
  def apply(
      links: LinkRules,
      references: ReferenceRules,
      files: FileRules,
      styles: StyleRules
  ): PageRules = PageRules(links, references, files, styles, None)

/** How a wiki shows footnotes, the settings of its extension Cite.
  *
  * @param responsive
  *   whether a list of them may stand in columns where `<references>` does not tell
  *   (`$wgCiteResponsiveReferences`); a wiki tells it as `citeresponsivereferences` among the
  *   general facts of `meta=siteinfo`
  * @param inParts
  *   whether a footnote may give only a part of another one, `<ref name="…" details="p. 5"/>`
  *   (`$wgCiteSubReferencing`). It is shown here without its part, and a problem tells so
  * @param ownDigits
  *   whether they are numbered in the digits of the wiki's language where it has its own
  *   (`$wgTranslateNumerals`). A wiki does not tell it in its `siteinfo`; `{{formatnum:1}}` shows
  *   it
  */
final case class ReferenceRules(responsive: Boolean, inParts: Boolean, ownDigits: Boolean)

object ReferenceRules:

  /** Cite's own settings. */
  val Default: ReferenceRules = ReferenceRules(responsive = true, inParts = false, ownDigits = true)

  /** Those of most Wikipedias. On some of them, and on all Wiktionaries, Wikiquotes and
    * Wikivoyages, lists are `responsive`.
    */
  val Wikimedia: ReferenceRules =
    ReferenceRules(responsive = false, inParts = true, ownDigits = true)

  /** [[Wikimedia]] for the wiki `wikiId` (`wikiid` among the general facts of `meta=siteinfo`,
    * `arwiki`), without `ownDigits` where Wikimedia has turned them off.
    */
  def ofWikimedia(wikiId: String): ReferenceRules =
    Wikimedia.copy(ownDigits = !PlainDigits(wikiId))

  /** `wgTranslateNumerals` in Wikimedia's `InitialiseSettings.php` on 2026-12-29. */
  private val PlainDigits = Set(
    "arwiki",
    "arwikibooks",
    "arwikinews",
    "arwikiquote",
    "arwikisource",
    "arwikiversity",
    "arwiktionary",
    "aswiki",
    "bhwiki",
    "hiwiki",
    "hiwikiversity",
    "kswiki",
    "lowiki",
    "mlwiki",
    "sdwiki",
    "tewiki",
    "tewikibooks",
    "tewikiquote",
    "tewiktionary"
  )
