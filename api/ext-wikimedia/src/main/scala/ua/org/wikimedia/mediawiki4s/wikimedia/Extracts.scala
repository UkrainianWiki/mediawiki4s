package ua.org.wikimedia.mediawiki4s.wikimedia

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.modules.BindingSupport
import ua.org.wikimedia.mediawiki4s.query.{Gate, PropModule}

import BindingSupport.{optionalText, propForm, sized}

/** The parameters of `prop=extracts` (TextExtracts), generated from the Wikimedia snapshot.
  * https://www.mediawiki.org/wiki/Extension:TextExtracts
  */
export generated.ExtractsParams

/** Response tier: fixed.
  *
  * The extract of a page, in a page's row as `(extracts: Option[String])`; HTML unless
  * `ExtractsParams.plaintext` is set. `limit` defaults to `max` (20); the query engine follows the
  * continuation for the pages beyond it. Without `ExtractsParams.intro` the server gives one
  * extract per request when the query has more than one page (with a warning), so the engine then
  * sends a request per page.
  *
  * `None` (TextExtracts' `ApiQueryExtracts::execute`, master): for a page beyond the limit until
  * the continuation brings it (in a fragment), for a page the reader may not read (with a warning),
  * for a missing page, and for an empty extract, which the server sends for a file page and for a
  * page whose text gives none.
  * {{{
  * wiki.query
  *   .titles(Seq(PageTitle("Example")))
  *   .prop(Extracts(ExtractsParams().intro().plaintext()))
  *   .pages
  * }}}
  */
object Extracts:

  def apply(): PropModule["extracts", Option[String], Option[String]] = Prop(ExtractsParams())

  def apply(params: ExtractsParams): PropModule["extracts", Option[String], Option[String]] = Prop(
    params
  )

  private val extract = optionalText("extract", Gate.Always, "extract")

  /** `exlimit=max` unless `params` set a limit. */
  private final class Prop(options: ExtractsParams)
      extends PropModule["extracts", Option[String], Option[String]]:
    def name: "extracts" = "extracts"

    def params: Vector[(String, ParamValue)] =
      val meta = ExtractsParams.meta
      propForm(meta, sized(meta, options.toParams))

    def decode(page: ujson.Obj): Option[String] = extract.decode(page).extract

    /** An absent extract reads as `None`, in a slice too. */
    def decodeSlice(page: ujson.Obj): Option[String] = decode(page)
