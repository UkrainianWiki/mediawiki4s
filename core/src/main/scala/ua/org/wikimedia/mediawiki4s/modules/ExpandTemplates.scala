package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.ApiCall
import ua.org.wikimedia.mediawiki4s.query.Fields
import ua.org.wikimedia.mediawiki4s.query.Fields.flag
import ua.org.wikimedia.mediawiki4s.query.Fields.optional
import ua.org.wikimedia.mediawiki4s.query.Fields.required
import ua.org.wikimedia.mediawiki4s.query.Gate
import ua.org.wikimedia.mediawiki4s.query.RowOf

import BindingSupport.answerObjectOf
import BindingSupport.propParameter

/** The parameters of `action=expandtemplates`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Expandtemplates
  *
  * `prop` comes from the selected fields; a `prop` set here is not sent and does not change what
  * the selection asks for. It does one thing: a value it names that the stock metadata lacks (an
  * extension's) is accepted in the selection, which otherwise refuses a value the metadata does not
  * list (`BindingSupport.propParameter`).
  */
export generated.ExpandTemplatesParams

/** Response tier: selected.
  *
  * A wikitext with its templates, parser functions and variables expanded: the row is a named tuple
  * of the selected fields of the `expandtemplates` object. Without a `prop` the module answers in a
  * deprecated form, so `ExpandTemplates(text)` selects [[wikitext]].
  *
  * The props without a field here (`categories`, `properties`, `modules`, `jsconfigvars`,
  * `encodedjsconfigvars`, `parsetree`) are read with `wiki.request`, the raw tier. Failures are
  * `ApiError`s (`invalidtitle`, `nosuchrevid`).
  * {{{
  * wiki.call(ExpandTemplates("{{PAGENAME}}")).wikitext
  * }}}
  */
object ExpandTemplates:

  /** `prop=wikitext`: the expanded wikitext, sent whenever asked for. */
  val wikitext: Fields["wikitext" *: EmptyTuple, String *: EmptyTuple] =
    required[String]("wikitext", Gate.anyOf("wikitext"))

  /** `prop=ttl`: the seconds after which the expansion is out of date, `None` when the output keeps
    * the default expiry (the server sends it only when the frame's TTL is set,
    * `ApiExpandTemplates::execute`). Selected alone without it, the answer is `[]`, read as an
    * empty object (`BindingSupport.answerObjectOf`).
    */
  val ttl: Fields["ttl" *: EmptyTuple, Option[Long] *: EmptyTuple] =
    optional[Long]("ttl", Gate.anyOf("ttl"))

  /** `prop=volatile`: the output varies between calls and must not be reused; the server sends
    * `true` or `false` whenever asked for.
    */
  val volatile: Fields["volatile" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("volatile", Gate.anyOf("volatile"))

  /** `text` expanded, with [[wikitext]] selected. */
  def apply(text: String): ApiCall[wikitext.Row] = apply(text, wikitext)

  /** `text` expanded. */
  def apply[N <: Tuple, V <: Tuple](text: String, fields: Fields[N, V]): ApiCall[RowOf[N, V]] =
    apply(fields, ExpandTemplatesParams(text))

  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: ExpandTemplatesParams
  ): ApiCall[RowOf[N, V]] =
    val meta = ExpandTemplatesParams.meta
    ApiCall(meta.request(propParameter(meta, fields, params.toParams)))(response =>
      fields.decode(answerObjectOf(response.body("expandtemplates"), meta.name))
    )
