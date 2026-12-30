package ua.org.wikimedia.mediawiki4s.wikitext.html

/** What a page shows beside its title, `<indicator name="…">…</indicator>`, as the star of a
  * featured article: where it stands is the skin's. `html` is as safe as that of the page.
  *
  * @param name
  *   tells it from the page's others; any text, so to be escaped where it is written
  */
final case class Indicator(name: String, html: String)
