package ua.org.wikimedia.mediawiki4s.model

import upickle.default.*
import upickle.implicits.key

/** A page of a list (`list=allpages`): its id, namespace and prefixed title, each of which the
  * server sends for every row (`ApiQueryAllPages::run`).
  */
final case class PageRef(@key("pageid") pageId: Long, ns: Int, title: String)

object PageRef:
  given Reader[PageRef] = macroR[PageRef]
