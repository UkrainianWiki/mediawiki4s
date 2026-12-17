package ua.org.wikimedia.mediawiki4s.model

import upickle.default.*

case class CategoryMember(pageid: Long, ns: Int, title: String)

object CategoryMember {
  implicit val rw: Reader[CategoryMember] = macroR[CategoryMember]
}
