package ua.org.wikimedia.mediawiki4s.wikitext.html

import ua.org.wikimedia.mediawiki4s.title.{FileRules, LinkRules}
import ua.org.wikimedia.mediawiki4s.wikitext.math.Formula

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
  * @param formulas
  *   the mode of its extension Math (`$wgDefaultUserOptions['math']`), which differs in a class
  */
final case class PageRules(
    links: LinkRules,
    references: ReferenceRules,
    files: FileRules,
    styles: StyleRules,
    maps: Option[MapRules],
    formulas: Formula.Mode = Formula.Mode.MathJax
)

object PageRules:

  /** Those of a wiki without maps, whose formulas are as on Wikimedia's wikis. */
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
  */
final case class ReferenceRules(responsive: Boolean, inParts: Boolean)

object ReferenceRules:

  /** Cite's own settings. */
  val Default: ReferenceRules = ReferenceRules(responsive = true, inParts = false)

  /** Those of most Wikipedias. On some of them, and on all Wiktionaries, Wikiquotes and
    * Wikivoyages, lists are `responsive`.
    */
  val Wikimedia: ReferenceRules =
    ReferenceRules(responsive = false, inParts = true)
