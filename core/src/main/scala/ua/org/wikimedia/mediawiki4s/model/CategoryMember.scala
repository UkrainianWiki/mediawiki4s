package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import upickle.default.*

case class CategoryMember(pageid: PageId, ns: Int, title: String)

object CategoryMember {
  implicit val rw: Reader[CategoryMember] = macroR[CategoryMember]
}
