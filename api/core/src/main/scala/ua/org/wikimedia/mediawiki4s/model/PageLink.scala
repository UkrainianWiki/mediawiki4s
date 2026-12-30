package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import upickle.default.*

/** A page a page links to, transcludes or uses as a file: its namespace and prefixed title. */
final case class PageLink(ns: Namespace, title: PageTitle)

object PageLink:
  given Reader[PageLink] = macroR[PageLink]
