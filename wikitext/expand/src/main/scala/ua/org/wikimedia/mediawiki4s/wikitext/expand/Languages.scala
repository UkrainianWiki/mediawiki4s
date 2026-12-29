package ua.org.wikimedia.mediawiki4s.wikitext.expand

/** What some languages have of their own in MediaWiki 1.47, by the wiki's language code. */
private[expand] object Languages:

  /** Those written in several scripts or spellings, in which a page is looked for by its names in
    * the others too (`LanguageConverterFactory`).
    */
  private val WithVariants: Set[String] =
    Set("ban", "crh", "gan", "iu", "ku", "mni", "sh", "shi", "sr", "tg", "tly", "uz") ++
      Set("wuu", "zgh", "zh")

  def hasVariants(language: String): Boolean = WithVariants(language)
