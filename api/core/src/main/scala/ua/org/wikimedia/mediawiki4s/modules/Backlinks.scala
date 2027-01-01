package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Flag
import ua.org.wikimedia.mediawiki4s.model.{Backlink, BacklinkWithVia}
import ua.org.wikimedia.mediawiki4s.query.{DeclaredKey, GeneratorModule, ListModule}
import ua.org.wikimedia.mediawiki4s.title.{PageRef, PageTitle}
import upickle.default.Reader

import BindingSupport.{readObject, sized, wireName}

/** The parameters of `list=backlinks`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Backlinks
  *
  * `blredirect` chooses the entry point: [[Backlinks.apply]] refuses it and
  * [[Backlinks.throughRedirects]] sends it.
  */
export generated.BacklinksParams

/** Response tier: fixed (`model.Backlink`, `model.BacklinkWithVia`).
  *
  * The pages that link to a page (`bltitle` or `blpageid`), in page id order (by namespace first
  * when `blnamespace` names more than one). One value is a `list=backlinks` call for `wiki.pager`
  * and the page set of `wiki.query.generator`.
  *
  *   - [[apply]]: one row per linking page, a redirect among them marked as such ([[Backlink]]).
  *   - [[throughRedirects]] (`blredirect`): each redirect also with the pages that link to the
  *     target through it ([[BacklinkWithVia]]); as a generator, those pages are in the page set
  *     too. MediaWiki halves the limit with `blredirect` (`max` is 250, 2,500 with
  *     `apihighlimits`), and the limit also caps the pages behind the redirects of one batch. When
  *     those overflow, the next batch answers the same linking pages again, each redirect with the
  *     next part of its `via`: a page can come in more than one batch, and a redirect's pages are
  *     those of all its rows.
  */
object Backlinks:

  /** Of both rows: the one with `via` has the keys of the other and more. */
  private[mediawiki4s] val keys: Vector[DeclaredKey[?]] =
    Backlink.keys ++ BacklinkWithVia.keys

  private val meta = BacklinksParams.meta

  /** The pages that link to `title`, `bllimit=max`. */
  def apply(title: PageTitle): ListModule[Backlink] & GeneratorModule =
    apply(BacklinksParams(PageRef.page(title)))

  /** `bllimit=max` is sent unless `params` set a limit. Params that set `blredirect` fail inside
    * `F` with `IllegalArgumentException`, before anything is sent: use [[throughRedirects]].
    */
  def apply(params: BacklinksParams): ListModule[Backlink] & GeneratorModule =
    list[Backlink](plain(params))

  /** The pages that link to `title`, directly or through a redirect: `blredirect`, `bllimit=max`.
    */
  def throughRedirects(title: PageTitle): ListModule[BacklinkWithVia] & GeneratorModule =
    throughRedirects(BacklinksParams(PageRef.page(title)))

  /** `params` with `blredirect` (in place when they set it), and `bllimit=max` unless they set a
    * limit.
    */
  def throughRedirects(params: BacklinksParams): ListModule[BacklinkWithVia] & GeneratorModule =
    list[BacklinkWithVia](ParamsSupport.put(sized(meta, params.toParams), redirect, Flag))

  private def redirect: String = wireName(meta, "redirect")

  private def list[A: Reader](params: => Vector[(String, ParamValue)]) =
    ListModule.generator(meta.name, params)(readObject[A](meta.name, _))

  private def plain(params: BacklinksParams): Vector[(String, ParamValue)] =
    if params.contains(redirect) then
      throw IllegalArgumentException(
        s"$redirect is set: Backlinks.apply reads no pages behind a redirect; use " +
          "Backlinks.throughRedirects for them"
      )
    sized(meta, params.toParams)
