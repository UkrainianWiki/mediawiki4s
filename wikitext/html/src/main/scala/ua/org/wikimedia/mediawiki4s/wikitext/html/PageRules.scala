package ua.org.wikimedia.mediawiki4s.wikitext.html

import ua.org.wikimedia.mediawiki4s.title.LinkRules

/** What a wiki decides about its pages.
  *
  * @param links
  *   its rules of links (`wiki.site.linkRules`)
  */
final case class PageRules(links: LinkRules, references: ReferenceRules)

/** How a wiki shows footnotes, the settings of its extension Cite.
  *
  * @param responsive
  *   whether a list of them may stand in columns where `<references>` does not tell
  *   (`$wgCiteResponsiveReferences`); a wiki tells it as `citeresponsivereferences` among the
  *   general facts of `meta=siteinfo`
  */
final case class ReferenceRules(responsive: Boolean)

object ReferenceRules:

  /** Cite's own settings. */
  val Default: ReferenceRules = ReferenceRules(responsive = true)

  /** Those of most Wikipedias. Some of them, and all Wiktionaries, Wikiquotes and Wikivoyages, have
    * [[Default]].
    */
  val Wikimedia: ReferenceRules = ReferenceRules(responsive = false)
