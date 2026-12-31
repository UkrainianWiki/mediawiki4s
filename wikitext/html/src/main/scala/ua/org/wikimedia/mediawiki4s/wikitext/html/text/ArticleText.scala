package ua.org.wikimedia.mediawiki4s.wikitext.html.text

/** The text of a page, whole and in its parts. It is text and not HTML: a `<` in it is one that the
  * page shows.
  *
  * @param text
  *   all of it, with the headings as the rules write them
  * @param introduction
  *   what stands before the first heading
  * @param sections
  *   one for each heading in the text, in the order of the page
  */
final class ArticleText private[text] (
    val text: String,
    val introduction: String,
    val sections: Vector[TextSection]
)

/** A section of the text of a page.
  *
  * @param level
  *   that of its heading, 1 to 6 as in `<h2>`
  * @param text
  *   what it says itself, without its heading and without the sections below it, which follow it
  */
final case class TextSection(level: Int, heading: String, text: String)
