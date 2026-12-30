package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import upickle.default.*
import upickle.implicits.key

/** A page of a list (`list=allpages`): its id, namespace and prefixed title, each of which the
  * server sends for every row (`ApiQueryAllPages::run`).
  */
final case class PageEntry(@key("pageid") pageId: PageId, ns: Namespace, title: PageTitle)

object PageEntry:
  given Reader[PageEntry] = macroR[PageEntry]
