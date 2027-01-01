package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.model.EmbeddedInPage
import ua.org.wikimedia.mediawiki4s.query.{DeclaredKey, GeneratorModule, ListModule}
import ua.org.wikimedia.mediawiki4s.title.{PageRef, PageTitle}
import upickle.default.reader

import BindingSupport.sized

/** The parameters of `list=embeddedin`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Embeddedin
  */
export generated.EmbeddedInParams

/** Response tier: fixed (`model.EmbeddedInPage`).
  *
  * The rows of the list; as a generator, the pages with the chosen props.
  */
object EmbeddedIn:

  private[mediawiki4s] val keys: Vector[DeclaredKey[?]] = EmbeddedInPage.keys

  private val pages = reader[EmbeddedInPage]

  /** `eilimit=max` is sent unless `params` set a limit. */
  def apply(params: EmbeddedInParams): ListModule[EmbeddedInPage] & GeneratorModule =
    val meta = EmbeddedInParams.meta
    ListModule.generator(meta.name, sized(meta, params.toParams))(_.transform(pages))

  /** The pages that transclude `title`, `eilimit=max`. */
  def apply(title: PageTitle): ListModule[EmbeddedInPage] & GeneratorModule =
    apply(EmbeddedInParams(PageRef.page(title)))
