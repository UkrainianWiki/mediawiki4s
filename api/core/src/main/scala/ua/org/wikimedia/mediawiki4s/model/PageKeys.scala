package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.query.DeclaredKey
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}

/** The keys by which most answers name a page, in the row that holds them: its id, its namespace
  * and its prefixed title. A row with some of them declares those it reads.
  */
private[mediawiki4s] object PageKeys:

  val PageIdKey: DeclaredKey[PageId] = DeclaredKey[PageId]("pageid")
  val NsKey: DeclaredKey[Namespace] = DeclaredKey[Namespace]("ns")
  val TitleKey: DeclaredKey[PageTitle] = DeclaredKey[PageTitle]("title")

  /** All three. */
  val keys: Vector[DeclaredKey[?]] = Vector(PageIdKey, NsKey, TitleKey)
