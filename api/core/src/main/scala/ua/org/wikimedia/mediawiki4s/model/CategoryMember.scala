package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.modules.BindingSupport.rowReader
import ua.org.wikimedia.mediawiki4s.query.DeclaredKey
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import upickle.default.Reader

import PageKeys.{NsKey, PageIdKey, TitleKey}

case class CategoryMember(pageid: PageId, ns: Namespace, title: PageTitle)

object CategoryMember {

  /** The keys read, in the row. */
  private[mediawiki4s] val keys: Vector[DeclaredKey[?]] = PageKeys.keys

  implicit val rw: Reader[CategoryMember] = rowReader(row =>
    CategoryMember(PageIdKey.required(row), NsKey.required(row), TitleKey.required(row))
  )
}
