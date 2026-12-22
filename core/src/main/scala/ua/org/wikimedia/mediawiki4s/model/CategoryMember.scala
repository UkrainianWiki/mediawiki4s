package ua.org.wikimedia.mediawiki4s.model

import upickle.default.*
import ua.org.wikimedia.mediawiki4s.id.PageId

case class CategoryMember(pageid: PageId, ns: Int, title: String)

object CategoryMember {
  implicit val rw: Reader[CategoryMember] = macroR[CategoryMember]
}
