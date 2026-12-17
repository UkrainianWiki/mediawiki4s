package ua.org.wikimedia.mediawiki4s.wikimedia

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.api.ApiCall
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ApiResponse
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.modules.BindingSupport
import ua.org.wikimedia.mediawiki4s.modules.ModuleUnavailable
import ua.org.wikimedia.mediawiki4s.query.FieldReader
import ua.org.wikimedia.mediawiki4s.query.Fields
import ua.org.wikimedia.mediawiki4s.query.Fields.flag
import ua.org.wikimedia.mediawiki4s.query.Fields.optional
import ua.org.wikimedia.mediawiki4s.query.Fields.required
import ua.org.wikimedia.mediawiki4s.query.Gate
import ua.org.wikimedia.mediawiki4s.query.RowOf
import ua.org.wikimedia.mediawiki4s.record.AccountRecord
import ua.org.wikimedia.mediawiki4s.wikimedia.model.LocalBlock
import ua.org.wikimedia.mediawiki4s.wikimedia.model.MergedAccount
import ua.org.wikimedia.mediawiki4s.wikimedia.model.UnattachedAccount

import BindingSupport.flagOf
import BindingSupport.objectOf
import BindingSupport.optionalKey
import BindingSupport.propParameter
import BindingSupport.requiredKey
import BindingSupport.wholeNumber

/** The parameters of `meta=globaluserinfo` (CentralAuth), generated from the Wikimedia snapshot.
  * https://www.mediawiki.org/wiki/Extension:CentralAuth/API
  *
  * `guiprop` comes from the selected fields; a `prop` set here is not sent and does not change what
  * the selection asks for (`BindingSupport.propParameter`).
  */
export generated.GlobalUserInfoParams

/** Response tier: selected.
  *
  * The global account of a name (or of an id, `GlobalUserInfoParams.id`): a named tuple of the
  * selected fields, or `None` when the server answers `missing`. The server's answer for one name
  * is the account or `missing` and nothing else (an invalid name or an unknown id is the error
  * `invaliduser` or `invaliduserid`), so the result is an `Option`, not a lookup with more cases. A
  * hidden account reads as `missing` to a reader without `centralauth-suppress`, as the server
  * pretends it does not exist. On a wiki without CentralAuth the call fails with
  * `ModuleUnavailable("query+globaluserinfo")`.
  *
  * The fields are decided from CentralAuth's `ApiQueryGlobalUserInfo::execute` on its master branch
  * (what the Wikimedia wikis run; REL1_43 sends the same keys). The local accounts of a name
  * without a global account, which the server lists under `missing` when `unattached` is asked for,
  * are not read; the raw tier has them.
  * {{{
  * wiki.call(GlobalUserInfo.byName("ExampleUser", GlobalUserInfo.identity ++ GlobalUserInfo.merged))
  * }}}
  */
object GlobalUserInfo:

  /** Always sent for an account that exists:
    *   - `id`, `name` and `registration` (`wfTimestamp` turns an account without a recorded date
    *     into the time of the request, so the key is always a timestamp);
    *   - `home`, the home wiki's database name, `None` for an account with no attached wiki
    *     (`CentralAuthUser::getHomeWiki` returns null, which the server sends);
    *   - `locked` and `hidden`, flags the server sets only when they hold; a hidden account is seen
    *     only by a reader with `centralauth-suppress` (others are answered `missing`).
    */
  val identity: Fields[
    "id" *: "name" *: "home" *: "registration" *: "locked" *: "hidden" *: EmptyTuple,
    Long *: String *: Option[String] *: Instant *: Boolean *: Boolean *: EmptyTuple
  ] =
    required[Long]("id", Gate.Always) ++ required[String]("name", Gate.Always) ++
      optional[String]("home", Gate.Always) ++ required[Instant]("registration", Gate.Always) ++
      flag("locked", Gate.Always) ++ flag("hidden", Gate.Always)

  /** `guiprop=groups`: the global groups, empty when there are none. */
  val groups: Fields["groups" *: EmptyTuple, Vector[String] *: EmptyTuple] =
    required[Vector[String]]("groups", Gate.anyOf("groups"))

  /** `guiprop=rights`: the rights of the global groups active on this wiki, empty when there are
    * none.
    */
  val rights: Fields["rights" *: EmptyTuple, Vector[String] *: EmptyTuple] =
    required[Vector[String]]("rights", Gate.anyOf("rights"))

  /** `guiprop=merged`: the attached local accounts; the server always sends the list, empty when
    * none is attached.
    */
  val merged: Fields["merged" *: EmptyTuple, Vector[MergedAccount] *: EmptyTuple] =
    required[Vector[MergedAccount]]("merged", Gate.anyOf("merged"))

  /** `guiprop=unattached`: the local accounts with this name that are not attached; the server
    * always sends the list, empty when there are none.
    */
  val unattached: Fields["unattached" *: EmptyTuple, Vector[UnattachedAccount] *: EmptyTuple] =
    required[Vector[UnattachedAccount]]("unattached", Gate.anyOf("unattached"))

  /** `guiprop=editcount`: the edits on all wikis (`CentralAuthUser::getGlobalEditCount`). */
  val editcount: Fields["editcount" *: EmptyTuple, Long *: EmptyTuple] =
    required[Long]("editcount", Gate.anyOf("editcount"))

  val default: identity.type = identity

  /** The fields an [[AccountRecord]] is made of; convert a row with [[toRecord]]. */
  val recordFields: Fields[
    "id" *: "name" *: "home" *: "registration" *: "locked" *: "hidden" *: "editcount" *: EmptyTuple,
    Long *: String *: Option[String] *: Instant *: Boolean *: Boolean *: Long *: EmptyTuple
  ] = identity ++ editcount

  /** The global account: `globalId` is the CentralAuth id; `localId` is not known from this module.
    * `registered` is what the server sends as the registration, which for an account without a
    * recorded date is CentralAuth's stand-in, the time of the request (`wfTimestamp` of null). An
    * account id inside a `Contributor` is always local, so a caller who matches a contributor with
    * a global account compares names, or looks the name up here.
    */
  def toRecord(row: recordFields.Row): AccountRecord =
    AccountRecord(
      row.name,
      localId = None,
      globalId = Some(row.id),
      registered = Some(row.registration),
      editCount = Some(row.editcount)
    )

  /** The global account named `user`, with [[default]]. */
  def byName(user: String): ApiCall[Option[default.Row]] = byName(user, default)

  /** The global account named `user`, with the selected fields. */
  def byName[N <: Tuple, V <: Tuple](
      user: String,
      fields: Fields[N, V]
  ): ApiCall[Option[RowOf[N, V]]] =
    apply(fields, GlobalUserInfoParams().user(user))

  /** The global account `params` name (`user` or `id`; without either, the session's own). */
  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: GlobalUserInfoParams
  ): ApiCall[Option[RowOf[N, V]]] =
    val meta = GlobalUserInfoParams.meta
    ApiCall(
      ApiRequest(
        "query",
        ("meta" -> Single(meta.name)) +: propParameter(meta, fields, params.toParams)
      )
    )(response => decode(fields, response))

  private def decode[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      response: ApiResponse
  ): Option[RowOf[N, V]] =
    val meta = GlobalUserInfoParams.meta
    ModuleUnavailable.check(meta, response)
    val account = BindingSupport.answerOf(response, "query").value.get(meta.name) match
      case Some(value) => objectOf(value, meta.name)
      case None        =>
        throw IllegalArgumentException(
          s"the answer has no ${meta.name}: ${response.body.toString.take(200)}"
        )
    Option.unless(flagOf(account, "missing"))(fields.decode(account))

  private given FieldReader[MergedAccount] = value =>
    val account = objectOf(value, "merged")
    MergedAccount(
      wiki = requiredKey[String](account, "merged", "wiki"),
      url = requiredKey[String](account, "merged", "url"),
      localId = requiredKey[Long](account, "merged", "id"),
      attached = requiredKey[Instant](account, "merged", "timestamp"),
      method = optionalKey[String](account, "merged", "method"),
      editCount = requiredKey[Long](account, "merged", "editcount"),
      registration = requiredKey[Instant](account, "merged", "registration"),
      groups = groupsOf(account, "merged"),
      blocked = blockOf(account, "merged")
    )

  private given FieldReader[UnattachedAccount] = value =>
    val account = objectOf(value, "unattached")
    UnattachedAccount(
      wiki = requiredKey[String](account, "unattached", "wiki"),
      editCount = requiredKey[Long](account, "unattached", "editcount")(using wholeNumber),
      registration = requiredKey[Instant](account, "unattached", "registration"),
      groups = groupsOf(account, "unattached"),
      blocked = blockOf(account, "unattached")
    )

  /** The local groups; the server sets the key only for an account with groups. */
  private def groupsOf(account: ujson.Obj, where: String): Vector[String] =
    optionalKey[Vector[String]](account, where, "groups").getOrElse(Vector.empty)

  /** The block; the server sets the key only for a block it may disclose. */
  private def blockOf(account: ujson.Obj, where: String): Option[LocalBlock] =
    account.value.get("blocked").filter(_ != ujson.Null).map { value =>
      val block = objectOf(value, s"$where blocked")
      LocalBlock(
        requiredKey[String](block, s"$where blocked", "expiry"),
        requiredKey[String](block, s"$where blocked", "reason")
      )
    }
