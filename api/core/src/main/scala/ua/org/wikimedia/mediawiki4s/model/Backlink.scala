package ua.org.wikimedia.mediawiki4s.model

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.modules.BindingSupport.{flagOf, readRows, rowReader}
import ua.org.wikimedia.mediawiki4s.query.DeclaredKey
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import upickle.default.Reader
import upickle.implicits.key

import PageKeys.{NsKey, PageIdKey, TitleKey}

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
  /** The keys read, in the row. */
  private[mediawiki4s] val keys: Vector[DeclaredKey[?]] = PageKeys.keys

  given Reader[Backlink] = rowReader(row =>
    Backlink(
      PageIdKey.required(row),
      NsKey.required(row),
      TitleKey.required(row),
      redirect = flagOf(row, "redirect")
    )
  )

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
  private val Via = "redirlinks"

  /** The keys read, in the row. */
  private[mediawiki4s] val keys: Vector[DeclaredKey[?]] =
    PageKeys.keys ++ Backlink.keys.map(_.at(s"$Via[]"))

  given Reader[BacklinkWithVia] = rowReader(row =>
    BacklinkWithVia(
      PageIdKey.required(row),
      NsKey.required(row),
      TitleKey.required(row),
      redirect = flagOf(row, "redirect"),
      via = readRows[Backlink](row, Via)
    )
  )
