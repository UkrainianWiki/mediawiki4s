package ua.org.wikimedia.mediawiki4s.wikimedia

import ua.org.wikimedia.mediawiki4s.WikiError
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ApiResponse
import ua.org.wikimedia.mediawiki4s.api.PagedCall
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Multi
import ua.org.wikimedia.mediawiki4s.modules.BindingSupport
import ua.org.wikimedia.mediawiki4s.modules.ModuleUnavailable
import ua.org.wikimedia.mediawiki4s.query.Fields
import ua.org.wikimedia.mediawiki4s.query.Fields.flag
import ua.org.wikimedia.mediawiki4s.query.Fields.required
import ua.org.wikimedia.mediawiki4s.query.Gate
import ua.org.wikimedia.mediawiki4s.query.RowOf

import BindingSupport.objectOf
import BindingSupport.propParameter
import BindingSupport.sized
import BindingSupport.wireName

/** The parameters of `action=sitematrix` (SiteMatrix), generated from the Wikimedia snapshot.
  * https://www.mediawiki.org/wiki/Extension:SiteMatrix/API
  *
  * `siteprop` comes from the selected fields and `langprop` is always `site`: a value of either set
  * here is not sent. `type`, `state` and `limit` are sent as set; `continue` is the pager's.
  */
export generated.SiteMatrixParams

/** Response tier: selected.
  *
  * The wikis of a farm, those of the language groups first and then the special ones, each a named
  * tuple of the selected fields: a `PagedCall` for `wiki.pager`, which follows SiteMatrix's older
  * `query-continue` (`smcontinue`) as it follows `continue`. Every form sends `smlimit=max` (5,000
  * language groups and special wikis together, for every user), unless the params set a limit. The
  * language groups' own fields (their names, direction) are not read: the raw tier has them. On a
  * wiki without SiteMatrix the pager fails with `ModuleUnavailable("sitematrix")`.
  *
  * The fields are decided from SiteMatrix's `ApiSiteMatrix::execute` on its master branch (commit
  * `d2d1a5a`, 2026-12-15): the server builds every site property and keeps those `siteprop` asks
  * for, so a selected field is always sent; the states are keys the server sets to `true` only when
  * they hold, and only a special wiki can be private, fishbowl or not global.
  * {{{
  * wiki.pager(SiteMatrix(SiteMatrix.dbname ++ SiteMatrix.url ++ SiteMatrix.states)).all
  * }}}
  */
object SiteMatrix:

  /** `smsiteprop=url`: the wiki's canonical address (`https://uk.wikipedia.org`). */
  val url: Fields["url" *: EmptyTuple, String *: EmptyTuple] =
    required[String]("url", Gate.anyOf("url"))

  /** `smsiteprop=dbname`: the wiki's database name (`ukwiki`), its id across the farm. */
  val dbname: Fields["dbname" *: EmptyTuple, String *: EmptyTuple] =
    required[String]("dbname", Gate.anyOf("dbname"))

  /** `smsiteprop=code`: the project's code in its language group (`wiki`, `wiktionary`), or a
    * special wiki's own code (`commons`).
    */
  val code: Fields["code" *: EmptyTuple, String *: EmptyTuple] =
    required[String]("code", Gate.anyOf("code"))

  /** `smsiteprop=lang`: the wiki's content language code. */
  val lang: Fields["lang" *: EmptyTuple, String *: EmptyTuple] =
    required[String]("lang", Gate.anyOf("lang"))

  /** `smsiteprop=sitename`: the wiki's name (`Вікіпедія`). */
  val sitename: Fields["sitename" *: EmptyTuple, String *: EmptyTuple] =
    required[String]("sitename", Gate.anyOf("sitename"))

  /** Always sent when they hold, whatever `siteprop` is: `closed` (read-only), `restricted` (the
    * key `private`: read only by its members), `fishbowl` (edited only by its members) and
    * `nonglobal` (outside the global accounts); the last three only for a special wiki.
    */
  val states: Fields[
    "closed" *: "restricted" *: "fishbowl" *: "nonglobal" *: EmptyTuple,
    Boolean *: Boolean *: Boolean *: Boolean *: EmptyTuple
  ] =
    flag("closed", Gate.Always) ++ flag("restricted", Gate.Always, "private") ++
      flag("fishbowl", Gate.Always) ++ flag("nonglobal", Gate.Always)

  /** The server's default site props, `url|dbname|code|sitename`, with the states. */
  val default: Fields[
    ("url", "dbname", "code", "sitename", "closed", "restricted", "fishbowl", "nonglobal"),
    (String, String, String, String, Boolean, Boolean, Boolean, Boolean)
  ] = url ++ dbname ++ code ++ sitename ++ states

  /** Every wiki, with [[default]]. */
  def apply(): PagedCall[default.Row] = apply(default)

  /** Every wiki, with the selected fields. */
  def apply[N <: Tuple, V <: Tuple](fields: Fields[N, V]): PagedCall[RowOf[N, V]] =
    apply(fields, SiteMatrixParams())

  /** The wikis `params` select (`type`, `state`), with the selected fields. */
  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: SiteMatrixParams
  ): PagedCall[RowOf[N, V]] =
    val meta = SiteMatrixParams.meta
    new PagedCall[RowOf[N, V]]:
      def request: ApiRequest =
        val langprop = wireName(meta, "langprop")
        val own = params.toParams.filterNot((name, _) => name == langprop)
        meta.request(
          sized(
            meta,
            propParameter(meta, "siteprop", fields, own) :+ (langprop -> Multi(Seq(Site)))
          )
        )
      def decodeBatch(response: ApiResponse): Vector[RowOf[N, V]] =
        SiteMatrix.decode(fields, response)
      override def mapError(error: WikiError): WikiError = ModuleUnavailable.fromError(meta)(error)

  /** The `langprop` value that brings a language group's sites. */
  private val Site = "site"

  private val Count = "count"
  private val Specials = "specials"

  private def decode[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      response: ApiResponse
  ): Vector[RowOf[N, V]] =
    val meta = SiteMatrixParams.meta
    val matrix = objectOf(
      response.body.objOpt.flatMap(_.get(meta.name)).getOrElse {
        throw IllegalArgumentException(
          s"the answer has no ${meta.name}: ${ApiResponse.shown(response.body)}"
        )
      },
      meta.name
    )
    def sitesOf(list: ujson.Value, where: String) = list match
      case ujson.Arr(items) => items.iterator.map(s => fields.decode(objectOf(s, where))).toVector
      case other            =>
        throw IllegalArgumentException(s"$where is not an array: ${ApiResponse.shown(other)}")
    val languages = matrix.value.iterator
      .collect {
        case (key, group) if key != Count && key != Specials =>
          objectOf(group, s"${meta.name} $key").value.get(Site).fold(Vector.empty)(sitesOf(_, Site))
      }
      .flatten
      .toVector
    languages ++ matrix.value.get(Specials).fold(Vector.empty)(sitesOf(_, Specials))
