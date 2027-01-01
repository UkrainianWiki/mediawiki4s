package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.query.DeclaredKey
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import upickle.default.*

import PageKeys.{NsKey, TitleKey}

/** A page a page links to, transcludes or uses as a file: its namespace and prefixed title. */
final case class PageLink(ns: Namespace, title: PageTitle)

object PageLink:
  /** The keys read, in the row. */
  private[mediawiki4s] val keys: Vector[DeclaredKey[?]] = Vector(NsKey, TitleKey)

  given Reader[PageLink] =
    reader[ujson.Obj].map(row => PageLink(NsKey.required(row), TitleKey.required(row)))
