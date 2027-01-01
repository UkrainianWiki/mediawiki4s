package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.modules.BindingSupport.rowReader
import ua.org.wikimedia.mediawiki4s.query.DeclaredKey
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import upickle.default.Reader

import PageKeys.TitleKey

/** A link of a parsed text to a page of another wiki (`action=parse`, `prop=iwlinks`), as
  * `ApiParse::formatIWLinks` builds it.
  *
  * @param prefix
  *   the other wiki's interwiki prefix
  * @param title
  *   the page with that prefix; `None`, as the address, for a title that is not valid
  */
final case class ParsedWikiLink(prefix: String, title: Option[PageTitle], url: Option[String])

object ParsedWikiLink:
  /** The keys read, in the row. */
  private[mediawiki4s] val keys: Vector[DeclaredKey[?]] = Vector(TitleKey)

  given Reader[ParsedWikiLink] = rowReader: obj =>
    ParsedWikiLink(
      obj("prefix").str,
      TitleKey.optional(obj),
      obj.value.get("url").map(_.str)
    )
