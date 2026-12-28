package ua.org.wikimedia.mediawiki4s.wikitext.expand

import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** A page to expand and the texts of the other pages of its wiki, a line of what
  * `scripts/wikitext-truth.sh expand` reads.
  */
final case class PageCase(id: String, title: String, text: String, pages: Map[String, String]):

  def source: PageSource = PageSource.of(pages.map((name, text) => PageTitle(name) -> text))

  def toJson: ujson.Obj = ujson.Obj(
    "id" -> id,
    "title" -> title,
    "text" -> text,
    "pages" -> ujson.Obj.from(
      pages.toVector.sortBy((name, _) => name).map((name, text) => name -> ujson.Str(text))
    )
  )
