package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import upickle.default.*

/** A page that embeds a template or file; `redirect` is set by the server only for a redirect. */
final case class EmbeddedInPage(
    pageid: PageId,
    ns: Namespace,
    title: PageTitle,
    redirect: Boolean = false
)

object EmbeddedInPage:
  given Reader[EmbeddedInPage] = macroR[EmbeddedInPage]
