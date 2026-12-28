package ua.org.wikimedia.mediawiki4s.wikitext

/** The characters that a text of a wiki writes as codes, read as MediaWiki reads them. */
object CharacterReferences:

  /** `text` with `&#58;`, `&#x3A;` and `&colon;` as `:`. The names are those of HTML and two of
    * MediaWiki's own, and each code needs its `;`. A name that no character has stays as it is
    * written, and a number that none has becomes U+FFFD. A text is decoded once: `&amp;amp;` gives
    * `&amp;`.
    */
  def decoded(text: String): String = Escapes.referencesDecoded(text)

  /** `target`, of a link `[[target]]`, with `%3A` as `:` too. These are read first, as the bytes of
    * UTF-8, so `%26%2358%3B` is `:` as well. In the name of a template `%3A` means nothing.
    */
  def decodedInTarget(target: String): String = decoded(Escapes.percentDecoded(target))
