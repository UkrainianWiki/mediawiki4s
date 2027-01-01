package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Flag
import ua.org.wikimedia.mediawiki4s.model.ActiveUser
import ua.org.wikimedia.mediawiki4s.query.Fields.required
import ua.org.wikimedia.mediawiki4s.query.{DeclaredKey, Fields, Gate, ListModule, RowOf}

import BindingSupport.{objectOf, propParameter, selectedList, sized, wireName}

/** The parameters of `list=allusers`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Allusers
  *
  * `auprop` comes from the selected fields; a `prop` set here is not sent and does not change what
  * the selection asks for. It does one thing: a value it names that the stock metadata lacks (an
  * extension's) is accepted in the selection, which otherwise refuses a value the metadata does not
  * list (`BindingSupport.propParameter`).
  */
export generated.AllUsersParams

/** Response tier: selected.
  *
  * Lists the registered users in name order; a row is a named tuple of the selected fields. The
  * fields are those of [[Users]] that `auprop` knows (`identity`, `editcount`, `registration`,
  * `groups`, `implicitgroups`, `rights`, `block` and `tempexpired`; `emailable` and `gender` are
  * `list=users` only). MediaWiki continues the list with `aufrom`; it is not a generator.
  */
object AllUsers:

  /** Of the block, which [[Users]] reads. */
  private[mediawiki4s] val keys: Vector[DeclaredKey[?]] =
    Vector(Users.BlockIdKey, Users.BlockedByKey)

  val identity: Users.identity.type = Users.identity
  val editcount: Users.editcount.type = Users.editcount
  val registration: Users.registration.type = Users.registration
  val groups: Users.groups.type = Users.groups
  val implicitgroups: Users.implicitgroups.type = Users.implicitgroups
  val rights: Users.rights.type = Users.rights
  val block: Users.block.type = Users.block
  val tempexpired: Users.tempexpired.type = Users.tempexpired

  private val recentactions: Fields["recentactions" *: EmptyTuple, Int *: EmptyTuple] =
    required[Int]("recentactions", Gate.Always)

  /** Every user, `identity` only, `aulimit=max`. */
  def apply(): ListModule[Users.default.Row] = apply(Users.default)

  def apply[N <: Tuple, V <: Tuple](fields: Fields[N, V]): ListModule[RowOf[N, V]] =
    apply(fields, AllUsersParams())

  /** `aulimit=max` is sent unless `params` sets a limit. */
  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: AllUsersParams
  ): ListModule[RowOf[N, V]] =
    selectedList(AllUsersParams.meta, fields, sized(AllUsersParams.meta, params.toParams))

  /** Only active users (`auactiveusers`), each with the number of its recent actions; `identity`
    * only, `aulimit=max`.
    */
  def active(): ListModule[ActiveUser[Users.default.Row]] = active(Users.default)

  /** Only active users (`auactiveusers`), each with the number of its recent actions; the user data
    * from `fields`, `aulimit=max`.
    */
  def active[N <: Tuple, V <: Tuple](fields: Fields[N, V]): ListModule[ActiveUser[RowOf[N, V]]] =
    active(fields, AllUsersParams())

  /** Only active users (`auactiveusers`), each with the number of its recent actions; the user data
    * from `fields`, `aulimit=max` unless `params` set a limit.
    */
  def active[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: AllUsersParams
  ): ListModule[ActiveUser[RowOf[N, V]]] =
    ListModule("allusers", activeParams(fields, params)) { item =>
      val obj = objectOf(item, "allusers")
      ActiveUser(fields.decode(obj), recentactions.decode(obj).recentactions)
    }

  /** `auprop` from the fields, the params' own with `aulimit=max` unless they set a limit, then
    * `auactiveusers` (in place when the params set it), as `sized(params).activeusers()` would.
    */
  private def activeParams(
      fields: Fields[?, ?],
      params: AllUsersParams
  ): Vector[(String, ParamValue)] =
    val meta = AllUsersParams.meta
    val active = wireName(meta, "activeusers")
    propParameter(meta, fields, ParamsSupport.put(sized(meta, params.toParams), active, Flag))
