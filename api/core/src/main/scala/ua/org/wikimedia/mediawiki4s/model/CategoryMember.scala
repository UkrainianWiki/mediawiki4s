package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.query.DeclaredKey
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import upickle.default.*

import PageKeys.{NsKey, PageIdKey, TitleKey}

case class CategoryMember(pageid: PageId, ns: Namespace, title: PageTitle)

object CategoryMember {

  /** The keys read, in the row. */
  private[mediawiki4s] val keys: Vector[DeclaredKey[?]] = PageKeys.keys

  implicit val rw: Reader[CategoryMember] = reader[ujson.Obj].map(row =>
    CategoryMember(PageIdKey.required(row), NsKey.required(row), TitleKey.required(row))
  )
}
