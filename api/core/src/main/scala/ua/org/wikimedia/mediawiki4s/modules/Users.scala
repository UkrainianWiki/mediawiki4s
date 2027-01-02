package ua.org.wikimedia.mediawiki4s.modules

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.api.ApiResponse
import ua.org.wikimedia.mediawiki4s.id.{BlockId, UserId}
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.model.{UserBlock, UserLookup}
import ua.org.wikimedia.mediawiki4s.query.Fields.{computed, flag, optional, required}
import ua.org.wikimedia.mediawiki4s.query.{DeclaredKey, Fields, Gate, ListModule, RowOf}
import ua.org.wikimedia.mediawiki4s.record.AccountRecord
import ua.org.wikimedia.mediawiki4s.session.UserInfo.HighMultiValueLimit
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

import BindingSupport.{objectOf, propParameter, wireName}

/** The parameters of `list=users`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Users
  *
  * `usprop` comes from the selected fields; a `prop` set here is not sent and does not change what
  * the selection asks for. It does one thing: a value it names that the stock metadata lacks (an
  * extension's) is accepted in the selection, which otherwise refuses a value the metadata does not
  * list (`BindingSupport.propParameter`).
  */
export generated.UsersParams

/** Response tier: selected.
  *
  * Looks users up by name or id. A row of the pager is a [[UserLookup]]: `Found` holds the selected
  * fields as a named tuple, `MissingName`, `MissingId` and `Invalid` the rest. MediaWiki does not
  * continue the list and it is not a generator.
  *
  * The fields are shared with [[AllUsers]], which sends the same property values as `auprop`.
  * {{{
  * wiki.pager(Users.byNames(Seq(UserName("ExampleUser")), Users.identity ++ Users.editcount)).all
  * }}}
  */
object Users:

  private[mediawiki4s] val UserIdKey: DeclaredKey[UserId] = DeclaredKey[UserId]("userid")
  private[mediawiki4s] val NameKey: DeclaredKey[UserName] = DeclaredKey[UserName]("name")
  private[mediawiki4s] val BlockIdKey: DeclaredKey[BlockId] = DeclaredKey[BlockId]("blockid")

  /** Who blocked the user: not always an account here, since CentralAuth's suppression blocks by a
    * user of another wiki (`CentralAuthUser::doLocalSuppression`), written `{prefix}>{name}`.
    */
  private[mediawiki4s] val BlockedByKey: DeclaredKey[UserTarget.Actor] =
    DeclaredKey[UserTarget.Actor]("blockedby")(using BindingSupport.actorText)

  /** Always sent for a found user: the id and the name. */
  val identity: Fields["userid" *: "name" *: EmptyTuple, UserId *: UserName *: EmptyTuple] =
    required[UserId]("userid", Gate.Always) ++ required[UserName]("name", Gate.Always)

  /** `prop=editcount`. */
  val editcount: Fields["editcount" *: EmptyTuple, Long *: EmptyTuple] =
    required[Long]("editcount", Gate.anyOf("editcount"))

  /** `prop=registration`: `None` for an account for which the wiki has no date: `list=users` sends
    * null, `list=allusers` the empty string.
    */
  val registration: Fields["registration" *: EmptyTuple, Option[Instant] *: EmptyTuple] =
    computed("registration", Gate.anyOf("registration"))(readRegistration)

  /** `prop=groups`. */
  val groups: Fields["groups" *: EmptyTuple, Vector[String] *: EmptyTuple] =
    required[Vector[String]]("groups", Gate.anyOf("groups"))

  /** `prop=implicitgroups`: the groups the user belongs to without being a member. */
  val implicitgroups: Fields["implicitgroups" *: EmptyTuple, Vector[String] *: EmptyTuple] =
    required[Vector[String]]("implicitgroups", Gate.anyOf("implicitgroups"))

  /** `prop=rights`. */
  val rights: Fields["rights" *: EmptyTuple, Vector[String] *: EmptyTuple] =
    required[Vector[String]]("rights", Gate.anyOf("rights"))

  /** `usprop=emailable`: whether the user can receive email. */
  val emailable: Fields["emailable" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("emailable", Gate.anyOf("emailable"))

  /** `usprop=gender`: `male`, `female` or `unknown`. */
  val gender: Fields["gender" *: EmptyTuple, String *: EmptyTuple] =
    required[String]("gender", Gate.anyOf("gender"))

  /** `prop=blockinfo`: the block the user is under, `None` for a user who is not blocked. Its
    * `autoblocking` (since 1.46) and `hidden` (since 1.47) are read from keys older wikis do not
    * send ([[UserBlock]]).
    */
  val block: Fields["block" *: EmptyTuple, Option[UserBlock] *: EmptyTuple] =
    computed("block", Gate.anyOf("blockinfo"))(readBlock)

  /** `prop=tempexpired` (since MediaWiki 1.46; new to the library with the 1.47 reference): whether
    * a temporary account has expired. `ApiQueryUsers::execute` and `ApiQueryAllUsers::execute` send
    * the key for every account when the prop is asked: `true` or `false`
    * (`TempUserDetailsLookup::isExpired`) for a temporary account, `null` for any other
    * (`TempUserConfig::isTempName` false), which reads as `None`; a wiki before 1.46 does not know
    * the value and sends no key, also `None`. An `Option`, not a flag: `false` is a value the
    * server sends (a temporary account still active), which a flag would merge with "not a
    * temporary account".
    */
  val tempexpired: Fields["tempexpired" *: EmptyTuple, Option[Boolean] *: EmptyTuple] =
    optional[Boolean]("tempexpired", Gate.anyOf("tempexpired"))

  val default: identity.type = identity

  /** The fields an [[AccountRecord]] is made of; convert a row with [[toRecord]]. */
  val recordFields: Fields[
    "userid" *: "name" *: "registration" *: "editcount" *: EmptyTuple,
    UserId *: UserName *: Option[Instant] *: Long *: EmptyTuple
  ] = identity ++ registration ++ editcount

  /** The local account: `localId` is this wiki's user id; the global id is not known from this
    * module.
    */
  def toRecord(row: recordFields.Row): AccountRecord =
    AccountRecord(
      row.name,
      localId = Some(row.userid),
      globalId = None,
      registered = row.registration,
      editCount = Some(row.editcount)
    )

  /** The users that `params` name (`users`, `userids`); the count is not checked. */
  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: UsersParams
  ): ListModule[UserLookup[RowOf[N, V]]] =
    ListModule("users", propParameter(UsersParams.meta, fields, params.toParams))(lookup(fields, _))

  /** The users with these names, with `identity`. One request takes 50 names, or 500 from an
    * account with `apihighlimits` (`session.UserInfo.multiValueLimit`): split a longer list by the
    * session's limit. The wiki refuses more than the account may send, as an `ApiError`
    * (`toomanyvalues`), and answers for none of them. For no name and for more than 500 the call
    * fails inside the pager, sending nothing.
    */
  def byNames(names: Seq[UserName]): ListModule[UserLookup[default.Row]] =
    byNames(names, default)

  def byNames[N <: Tuple, V <: Tuple](
      names: Seq[UserName],
      fields: Fields[N, V]
  ): ListModule[UserLookup[RowOf[N, V]]] =
    ListModule("users", propParameter(UsersParams.meta, fields, named(names).toParams))(
      lookup(fields, _)
    )

  private def named(names: Seq[UserName]): UsersParams =
    val users = wireName(UsersParams.meta, "users")
    if names.isEmpty then
      throw IllegalArgumentException(s"$users is empty: give Users.byNames at least one name")
    if names.size > HighMultiValueLimit then
      throw IllegalArgumentException(
        s"$users has ${names.size} names, at most $HighMultiValueLimit in one request: " +
          "split them over several requests"
      )
    UsersParams().which(UsersParams.Which.Names(names.map(_.value)))

  private def lookup[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      item: ujson.Value
  ): UserLookup[RowOf[N, V]] =
    val obj = objectOf(item, "users")
    if present(obj, "invalid") then UserLookup.Invalid(key(obj, "name").str)
    else if present(obj, "missing") then
      NameKey.optional(obj) match
        case Some(name) => UserLookup.MissingName(name)
        case None       => UserLookup.MissingId(UserIdKey.required(obj))
    else UserLookup.Found(fields.decode(obj))

  private def present(obj: ujson.Obj, key: String): Boolean =
    obj.value.get(key).exists(v => v != ujson.False && v != ujson.Null)

  private def key(obj: ujson.Obj, name: String): ujson.Value =
    obj.value.get(name).filter(_ != ujson.Null).getOrElse {
      throw IllegalArgumentException(s"users: item has no $name: ${ApiResponse.shown(obj)}")
    }

  private def readRegistration(obj: ujson.Obj): Option[Instant] =
    obj.value.get("registration").collect {
      case ujson.Str(text) if text.nonEmpty => Instant.parse(text)
    }

  /** Who blocked the account; an empty `blockedby` reads as nobody. */
  private def readBlocker(obj: ujson.Obj): Option[UserName] =
    BlockedByKey.optional(obj).map(_.wire).filter(_.nonEmpty).map(UserName(_))

  /** A block is present when the item has `blockexpiry`; `blockid` may be null, `blockedby` empty.
    * `blockautoblocking` (since 1.46) and `blockhidden` (since 1.47) are absent from older answers:
    * [[UserBlock]] says how each reads then.
    */
  private def readBlock(obj: ujson.Obj): Option[UserBlock] =
    obj.value.get("blockexpiry").filter(_ != ujson.Null).map { expiry =>
      UserBlock(
        BlockIdKey.optional(obj),
        readBlocker(obj),
        obj("blockreason").str,
        Instant.parse(obj("blockedtimestamp").str),
        expiry.str,
        obj.value.get("blockautoblocking").collect { case ujson.Bool(on) => on },
        present(obj, "blockhidden")
      )
    }
