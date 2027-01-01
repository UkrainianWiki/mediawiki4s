package ua.org.wikimedia.mediawiki4s.wikisource

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.modules.BindingSupport
import ua.org.wikimedia.mediawiki4s.query.{DeclaredKey, KeyFailure, PropModule}
import ua.org.wikimedia.mediawiki4s.title.CategoryName
import ua.org.wikimedia.mediawiki4s.wikisource.model.PageStatus

import BindingSupport.{objectOf, requiredKey}
import WikisourceReaders.given

/** The parameters of `prop=proofread` (ProofreadPage), generated from the Wikisource snapshot; it
  * has none of its own. https://www.mediawiki.org/wiki/Extension:ProofreadPage
  */
export generated.ProofreadParams

/** Response tier: fixed (`model.PageStatus`).
  *
  * The level of a scanned page now, in a page's row as `(proofread: Option[PageStatus])`. On a wiki
  * without ProofreadPage the query fails with `ModuleUnavailable("query+proofread")`.
  *
  * `None` (`ApiQueryProofread::execute`, master) for a page of another namespace than the scanned
  * pages' ([[ProofreadInfo]] tells it) and for one whose level the wiki does not know; a page not
  * begun is a missing page. By the same source the wiki also leaves out, and does not tell, a
  * status that no longer fits in a nearly full answer: ask for the pages' texts in a query of their
  * own.
  * {{{
  * wiki.query
  *   .generator(ProofreadPagesInIndex(PageTitle("Index:Example.djvu")))
  *   .prop(Proofread())
  *   .pages
  * }}}
  */
object Proofread:

  private[mediawiki4s] val CategoryKey: DeclaredKey[CategoryName] =
    DeclaredKey[CategoryName]("proofread.quality_text")

  def apply(): PropModule["proofread", Option[PageStatus], Option[PageStatus]] =
    Prop(ProofreadParams())

  def apply(
      params: ProofreadParams
  ): PropModule["proofread", Option[PageStatus], Option[PageStatus]] = Prop(params)

  private final class Prop(options: ProofreadParams)
      extends PropModule["proofread", Option[PageStatus], Option[PageStatus]]:
    def name: "proofread" = "proofread"

    def params: Vector[(String, ParamValue)] = options.toParams

    def decode(page: ujson.Obj): Option[PageStatus] =
      page.value.get(name).filter(_ != ujson.Null).map { value =>
        val status = objectOf(value, name)
        KeyFailure.within(name)(
          PageStatus(
            requiredKey[PageLevel](status, name, "quality"),
            CategoryKey.required(status)
          )
        )
      }

    /** An absent status reads as `None`, in a slice too. */
    def decodeSlice(page: ujson.Obj): Option[PageStatus] = decode(page)
