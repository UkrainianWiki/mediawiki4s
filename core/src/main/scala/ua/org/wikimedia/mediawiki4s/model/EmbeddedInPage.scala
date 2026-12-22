package ua.org.wikimedia.mediawiki4s.model

import upickle.default.*
import ua.org.wikimedia.mediawiki4s.id.PageId

/** A page that embeds a template or file; `redirect` is set by the server only for a redirect. */
final case class EmbeddedInPage(pageid: PageId, ns: Int, title: String, redirect: Boolean = false)

object EmbeddedInPage:
  given Reader[EmbeddedInPage] = macroR[EmbeddedInPage]
