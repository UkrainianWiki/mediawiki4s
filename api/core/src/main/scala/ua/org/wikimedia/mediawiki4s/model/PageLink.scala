package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.modules.BindingSupport.rowReader
import ua.org.wikimedia.mediawiki4s.query.DeclaredKey
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import upickle.default.Reader

import PageKeys.{NsKey, TitleKey}

/** A page a page links to, transcludes or uses as a file: its namespace and prefixed title. */
final case class PageLink(ns: Namespace, title: PageTitle)

object PageLink:
  /** The keys read, in the row. */
  private[mediawiki4s] val keys: Vector[DeclaredKey[?]] = Vector(NsKey, TitleKey)

  given Reader[PageLink] =
    rowReader(row => PageLink(NsKey.required(row), TitleKey.required(row)))
