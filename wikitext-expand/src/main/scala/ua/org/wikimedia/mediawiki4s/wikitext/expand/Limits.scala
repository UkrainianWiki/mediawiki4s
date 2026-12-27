package ua.org.wikimedia.mediawiki4s.wikitext.expand

/** How far an expansion goes. Past a limit MediaWiki writes a notice in place of the text, and so
  * does an [[Expander]].
  *
  * @param templateDepth
  *   how deep templates may call one another (`$wgMaxTemplateDepth`)
  * @param expandDepth
  *   how deep names, arguments and templates may stand in one another (`$wgMaxPPExpandDepth`). Each
  *   level takes stack, so a far higher one needs a thread with more of it.
  * @param nodes
  *   how many texts are expanded, a name or an argument each (`$wgMaxPPNodeCount`)
  * @param includeBytes
  *   how many bytes of text all calls together may give, and all parameters (`$wgMaxArticleSize`)
  * @param expensive
  *   how many pages `#ifexist` may ask for (`$wgExpensiveParserFunctionLimit`); after that each one
  *   counts as missing
  */
final case class Limits(
    templateDepth: Int,
    expandDepth: Int,
    nodes: Int,
    includeBytes: Long,
    expensive: Int
)

object Limits:

  /** MediaWiki's own, which are Wikimedia's too but for the last, 500 there. */
  val Default: Limits = Limits(
    templateDepth = 100,
    expandDepth = 100,
    nodes = 1_000_000,
    includeBytes = 2_097_152L,
    expensive = 100
  )
