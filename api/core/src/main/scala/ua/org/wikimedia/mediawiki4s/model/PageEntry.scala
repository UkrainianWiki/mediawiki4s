package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.query.DeclaredKey
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import upickle.default.*

import PageKeys.{NsKey, PageIdKey, TitleKey}

/** A page of a list (`list=allpages`): its id, namespace and prefixed title, each of which the
  * server sends for every row (`ApiQueryAllPages::run`).
  */
final case class PageEntry(pageId: PageId, ns: Namespace, title: PageTitle)

object PageEntry:
  /** The keys read, in the row. */
  private[mediawiki4s] val keys: Vector[DeclaredKey[?]] = PageKeys.keys

  given Reader[PageEntry] = reader[ujson.Obj].map(row =>
    PageEntry(PageIdKey.required(row), NsKey.required(row), TitleKey.required(row))
  )
