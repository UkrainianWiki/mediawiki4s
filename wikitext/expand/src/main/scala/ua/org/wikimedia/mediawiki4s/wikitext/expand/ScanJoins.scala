package ua.org.wikimedia.mediawiki4s.wikitext.expand

/** What `<pages>` of ProofreadPage writes where one scan ends and the next begins, which a wiki's
  * settings say and its `siteinfo` does not.
  *
  * @param separator
  *   what stands between two scans, HTML (`$wgProofreadPagePageSeparator`)
  * @param joiner
  *   what at the end of a scan joins a word that is cut there: then neither it nor the separator is
  *   shown (`$wgProofreadPagePageJoiner`)
  */
final case class ScanJoins(separator: String, joiner: String)

object ScanJoins:

  /** The extension's own: a blank, and a hyphen joins. */
  val Default: ScanJoins = ScanJoins("&#32;", "-")

  /** Those of the wiki `wikiId` of Wikimedia (`wikiid` among the general facts of `meta=siteinfo`,
    * `jawikisource`).
    */
  def on(wikiId: String): ScanJoins = OfWikis.getOrElse(wikiId, Default)

  /** `wgProofreadPagePageSeparator` and `wgProofreadPagePageJoiner` in Wikimedia's
    * `InitialiseSettings.php` on 2027-01-02.
    */
  private val OfWikis = Map(
    "jawikisource" -> Default.copy(separator = ""),
    "thwikisource" -> Default.copy(separator = ""),
    "zhwikisource" -> ScanJoins("", "__PAGEJOIN__")
  )
