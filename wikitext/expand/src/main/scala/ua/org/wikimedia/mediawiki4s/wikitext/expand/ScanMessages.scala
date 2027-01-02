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

  /** The fields of an index page, one to a line, on a wiki without a page that says it in JSON. */
  val Fields: String = "proofreadpage_index_attributes"

  /** Those of them that the header of a work has. */
  val FieldsOfHeader: String = "proofreadpage_js_attributes"

  /** What a new scan has above and below its text, which the header of a work gets too. */
  val Above: String = "proofreadpage_default_header"
  val Below: String = "proofreadpage_default_footer"

  val English: Map[String, String] = Map(
    NotAllowed -> "Error: The pages tag cannot be used in the Page: and Index: namespaces",
    NoIndex -> "Error: Index expected",
    NoSuchIndex -> "Error: No such index",
    NoNumber -> "Error: Numeric value expected",
    InvalidInterval -> "Error: Invalid interval",
    TooLarge -> "Error: Interval too large",
    Fields -> ("Author\nTitle\nYear|Year of publication\nPublisher\nSource\nImage|Cover image\n" +
      "Pages||20\nRemarks||10"),
    FieldsOfHeader -> "Author Title Year Publisher",
    Above -> "",
    Below -> "<references/>"
  )

  val Keys: Vector[String] = English.keys.toVector
