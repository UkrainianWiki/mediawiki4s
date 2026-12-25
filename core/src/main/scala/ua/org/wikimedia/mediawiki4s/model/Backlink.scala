package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import upickle.default.*
import upickle.implicits.key

/** A page that links to the target of `list=backlinks`: its id, namespace and prefixed title, which
  * the server sends for every row, and whether it is a redirect (the server sends `redirect` only
  * for a redirect: `ApiQueryBacklinks::runFirstQuery`).
  */
final case class Backlink(
    @key("pageid") pageId: PageId,
    ns: Namespace,
    title: PageTitle,
    redirect: Boolean = false
)

object Backlink:
  given Reader[Backlink] = macroR[Backlink]

/** A row of `Backlinks.throughRedirects` (`blredirect`): a page that links to the target, as
  * [[Backlink]], and `via`, the pages that link to the target through it.
  *
  * Only a redirect has pages behind it: `via` is empty for a page that is not a redirect and for a
  * redirect that no page links to (the server sends `redirlinks` only when there is at least one:
  * `ApiQueryBacklinks::runSecondQuery` and `run`). A page in `via` can itself be a redirect; the
  * server follows one level only.
  */
final case class BacklinkWithVia(
    @key("pageid") pageId: PageId,
    ns: Namespace,
    title: PageTitle,
    redirect: Boolean = false,
    @key("redirlinks") via: Vector[Backlink] = Vector.empty
)

object BacklinkWithVia:
  given Reader[BacklinkWithVia] = macroR[BacklinkWithVia]
