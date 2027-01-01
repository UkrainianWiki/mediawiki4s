package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.model.PageEntry
import ua.org.wikimedia.mediawiki4s.query.{DeclaredKey, GeneratorModule, ListModule}

import BindingSupport.{readObject, sized}

/** The parameters of `list=allpages`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Allpages
  */
export generated.AllPagesParams

/** Response tier: fixed (`model.PageEntry`).
  *
  * The pages of one namespace (the main namespace unless the params set `apnamespace`) in title
  * order. The subpages of a page are its prefix in its namespace, without the namespace's name:
  * `AllPages(AllPagesParams().prefix("Example page/").namespace(Namespace.User))` lists
  * `User:Example page/…`.
  *
  * One value is a `list=allpages` call for `wiki.pager` and the page set of `wiki.query.generator`.
  * As a generator it cannot resolve redirects: MediaWiki refuses `generator=allpages` with
  * `redirects` (`apierror-allpages-generator-redirects`).
  */
object AllPages:

  private[mediawiki4s] val keys: Vector[DeclaredKey[?]] = PageEntry.keys

  /** The pages of the main namespace, `aplimit=max`. */
  def apply(): ListModule[PageEntry] & GeneratorModule = apply(AllPagesParams())

  /** `aplimit=max` is sent unless `params` set a limit. */
  def apply(params: AllPagesParams): ListModule[PageEntry] & GeneratorModule =
    val meta = AllPagesParams.meta
    ListModule.generator(meta.name, sized(meta, params.toParams))(
      readObject[PageEntry](meta.name, _)
    )
