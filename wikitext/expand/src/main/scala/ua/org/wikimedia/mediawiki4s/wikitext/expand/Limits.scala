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
  * @param unstripDepth
  *   how deep tags may stand in one another when they are written out, as `#tag` can make them
  * @param unstripBytes
  *   how many bytes all tags together may have when they are written out
  * @param coordinates
  *   how many places a page may tell of (`$wgMaxCoordinatesPerPage`)
  * @param messages
  *   how many different messages a page may ask its [[PageSource]] for, which MediaWiki does not
  *   bound: each may be a request to a wiki
  */
final case class Limits(
    templateDepth: Int,
    expandDepth: Int,
    nodes: Int,
    includeBytes: Long,
    expensive: Int,
    unstripDepth: Int,
    unstripBytes: Long,
    coordinates: Int,
    messages: Int
):

  /** How long a text may be that is held but is no template's, which MediaWiki does not bound. */
  private[expand] def mostText: Long = includeBytes * Limits.HeldTimes

object Limits:

  /** How many times `includeBytes` a text that no limit of MediaWiki counts may have. */
  private val HeldTimes = 20

  /** MediaWiki's own, which are Wikimedia's too but for `expensive`, 500 there, and for
    * `coordinates`, which are Wikimedia's: MediaWiki's own are 500.
    */
  val Default: Limits = Limits(
    templateDepth = 100,
    expandDepth = 100,
    nodes = 1_000_000,
    includeBytes = 2_097_152L,
    expensive = 100,
    unstripDepth = 20,
    unstripBytes = 5_000_000L,
    coordinates = 2_000,
    messages = 1_000
  )

  /** For pages that MediaWiki cuts because they are long, as lists of many rows and pages of many
    * galleries: some five to fifty times as much of everything but depth. A page made to do harm is
    * still stopped, after more time and memory than with [[Default]].
    */
  val Large: Limits = Default.copy(
    nodes = 5_000_000,
    includeBytes = 10_485_760L,
    expensive = 5_000,
    messages = 5_000,
    unstripBytes = 50_000_000L
  )
