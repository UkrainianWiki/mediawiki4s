package ua.org.wikimedia.mediawiki4s.wikitext.expand

/** The messages of MediaWiki's extension ProofreadPage 1.47 about `<pages>` in English, taken from
  * its `i18n/en.json`; the extension is under GPL-2.0-or-later.
  */
private[wikitext] object ScanMessages:

  val NotAllowed: String = "proofreadpage_pagesnotallowed"
  val NoIndex: String = "proofreadpage_index_expected"
  val NoSuchIndex: String = "proofreadpage_nosuch_index"
  val NoNumber: String = "proofreadpage_number_expected"
  val InvalidInterval: String = "proofreadpage_invalid_interval"
  val TooLarge: String = "proofreadpage_interval_too_large"

  val English: Map[String, String] = Map(
    NotAllowed -> "Error: The pages tag cannot be used in the Page: and Index: namespaces",
    NoIndex -> "Error: Index expected",
    NoSuchIndex -> "Error: No such index",
    NoNumber -> "Error: Numeric value expected",
    InvalidInterval -> "Error: Invalid interval",
    TooLarge -> "Error: Interval too large"
  )

  val Keys: Vector[String] = English.keys.toVector
