package ua.org.wikimedia.mediawiki4s.wikitext.expand

/** The messages of MediaWiki's extension ImageMap 1.47 in English, taken from its `i18n/en.json`;
  * the extension is under GPL-2.0-or-later.
  */
private[wikitext] object ImageMapMessages:

  val NoImage: String = "imagemap_no_image"
  val InvalidImage: String = "imagemap_invalid_image"
  val NoLink: String = "imagemap_no_link"
  val InvalidTitle: String = "imagemap_invalid_title"
  val MissingNumber: String = "imagemap_missing_coord"
  val UnknownShape: String = "imagemap_unrecognised_shape"
  val InvalidNumber: String = "imagemap_invalid_coord"
  val InvalidPlace: String = "imagemap_invalid_desc"
  val OddNumbers: String = "imagemap_poly_odd"

  /** Where the sign that leads to the file's page may stand, in the wiki's own words. */
  val Places: String = "imagemap_desc_types"

  val English: Map[String, String] = Map(
    NoImage -> "Error: Must specify an image in the first line.",
    InvalidImage -> "Error: Image is invalid or non-existent.",
    NoLink -> "Error: No valid link was found at the end of line $1.",
    InvalidTitle -> "Error: Invalid title in link at line $1.",
    MissingNumber -> "Error: Not enough coordinates for shape at line $1.",
    UnknownShape ->
      ("Error: Unrecognized shape at line $1, each line must start with one of: " +
        "<code>default</code>, <code>rect</code>, <code>circle</code> or <code>poly</code>."),
    InvalidNumber -> "Error: Invalid coordinate at line $1, must be a number.",
    InvalidPlace -> "Error: Invalid desc specification, must be one of: <code>$1</code>.",
    OddNumbers -> "Error: Found poly with odd number of coordinates on line $1",
    Places -> "top-right, bottom-right, bottom-left, top-left, none"
  )

  val Keys: Vector[String] = English.keys.toVector
