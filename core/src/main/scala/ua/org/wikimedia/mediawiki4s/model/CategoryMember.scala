package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.title.Namespace
import upickle.default.*

case class CategoryMember(pageid: PageId, ns: Namespace, title: String)

object CategoryMember {
  implicit val rw: Reader[CategoryMember] = macroR[CategoryMember]
}
