package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.modules.BindingSupport.rowReader
import ua.org.wikimedia.mediawiki4s.query.DeclaredKey
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import upickle.default.Reader

import PageKeys.TitleKey

/** A language link of a parsed text (`action=parse`, `prop=langlinks`), as
  * `ApiParse::formatLangLinks` builds it.
  *
  * @param lang
  *   the language's prefix of the link
  * @param title
  *   the page there, with the section after a `#` when the link names one
  * @param url
  *   its address; `None` for a title that is not valid, as the names are
  * @param langname
  *   the language's name in the language of the request (`uselang`); `None` when the wiki has none
  * @param autonym
  *   the language's name in the language itself; `None` when the wiki has none
  */
final case class ParsedLanguageLink(
    lang: String,
    title: PageTitle,
    url: Option[String],
    langname: Option[String],
    autonym: Option[String]
)

object ParsedLanguageLink:
  /** The keys read, in the row. */
  private[mediawiki4s] val keys: Vector[DeclaredKey[?]] = Vector(TitleKey)

  given Reader[ParsedLanguageLink] = rowReader: obj =>
    def text(key: String) = obj.value.get(key).map(_.str).filter(_.nonEmpty)
    ParsedLanguageLink(
      obj("lang").str,
      TitleKey.required(obj),
      text("url"),
      text("langname"),
      text("autonym")
    )
