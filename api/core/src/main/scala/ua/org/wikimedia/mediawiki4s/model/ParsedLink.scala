package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.modules.BindingSupport.rowReader
import ua.org.wikimedia.mediawiki4s.query.DeclaredKey
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import upickle.default.Reader

import PageKeys.{NsKey, TitleKey}

/** A link or a transclusion of a parsed text (`action=parse`, `prop=links` or `templates`): the
  * target's namespace, its prefixed title, and whether that page exists. The server sends all three
  * for every link (`ApiParse::formatLinks`).
  */
final case class ParsedLink(ns: Namespace, title: PageTitle, exists: Boolean)

object ParsedLink:
  /** The keys read, in the row. */
  private[mediawiki4s] val keys: Vector[DeclaredKey[?]] = Vector(NsKey, TitleKey)

  given Reader[ParsedLink] = rowReader(row =>
    ParsedLink(NsKey.required(row), TitleKey.required(row), exists = row("exists").bool)
  )
