package ua.org.wikimedia.mediawiki4s.session

import scala.util.Try

import ua.org.wikimedia.mediawiki4s.DecodeError
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Multi
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ApiResponse}
import ua.org.wikimedia.mediawiki4s.id.UserId
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.modules.BindingSupport
import ua.org.wikimedia.mediawiki4s.query.DeclaredKey
import ua.org.wikimedia.mediawiki4s.user.UserTarget

/** At most `hits` actions in `seconds`. */
final case class RateLimit(hits: Int, seconds: Int)

/** Who the session is and what it may do, from `meta=userinfo`.
  *
  * @param id
  *   the user's id; none for an anonymous session, whose id the wiki sends as 0
  * @param user
  *   who the session is, by the wiki's flags: an account ([[UserTarget.Name]], or
  *   [[UserTarget.Temp]] for a temporary one), or for an anonymous session the client's address
  *   ([[UserTarget.Ip]]); its `account` is `None` exactly for an anonymous session
  * @param rateLimits
  *   action -> limit group -> limit, as the wiki reports them for this user
  */
final case class UserInfo(
    id: Option[UserId],
    user: UserTarget.Actor,
    groups: Set[String],
    rights: Set[String],
    rateLimits: Map[String, Map[String, RateLimit]]
):

  /** Whether the user has the right. MediaWiki's own are cases of [[UserRight]]; an extension's is
    * `UserRight.of(name)`, those of CentralAuth in the Wikimedia pack's `CentralAuthRights`.
    */
  def hasRight(right: UserRight): Boolean = rights.contains(right.wire)

  def inGroup(group: UserGroup): Boolean = groups.contains(group.wire)

  /** The higher API limits (`apihighlimits`: 500 values per multi-value parameter instead of 50).
    */
  def highLimits: Boolean = hasRight(UserRight.Apihighlimits)

  /** How many values this user may send in one multi-value parameter (`ids`, `titles`, …):
    * [[UserInfo.HighMultiValueLimit]] with `apihighlimits`, else [[UserInfo.MultiValueLimit]].
    */
  def multiValueLimit: Int =
    if highLimits then UserInfo.HighMultiValueLimit else UserInfo.MultiValueLimit

object UserInfo:

  /** The values of one multi-value parameter a user may send without `apihighlimits` (MediaWiki's
    * `ApiBase::LIMIT_SML1`, its `lowlimit` in `paraminfo`).
    */
  val MultiValueLimit: Int = 50

  /** The same with `apihighlimits` (`ApiBase::LIMIT_SML2`, its `highlimit` in `paraminfo`). */
  val HighMultiValueLimit: Int = 500

  private[mediawiki4s] val request: ApiRequest = ApiRequest(
    "query",
    "meta" -> Multi(Seq("userinfo")),
    "uiprop" -> Multi(Seq("groups", "rights", "ratelimits"))
  )

  private[mediawiki4s] val IdKey: DeclaredKey[UserId] = DeclaredKey[UserId]("id")

  /** An account's name, or the client's address for an anonymous session: `anon` and `temp` beside
    * it tell which ([[decode]]).
    */
  private[mediawiki4s] val NameKey: DeclaredKey[UserTarget.Actor] =
    DeclaredKey[UserTarget.Actor]("name")(using BindingSupport.actorText)

  /** Reads `query.userinfo`. `id` and `name` are required (an `id` of 0 reads as `None`); absent
    * groups or rights are empty; rate limits that are not an object are none, and a limit without
    * numeric `hits` and `seconds` is skipped.
    *
    * The rate limits are read leniently on purpose, although `ApiQueryUserInfo::getRateLimits`
    * always sends `hits` and `seconds` for every limit it lists: this decoder runs on every login
    * and every `userInfo`, so one malformed limit must not break the session.
    */
  private[mediawiki4s] def decode(response: ApiResponse): UserInfo =
    def missing(what: String): Nothing =
      throw DecodeError(s"no $what in the userinfo response", new NoSuchElementException(what))
    val info = response.body.objOpt
      .flatMap(_.get("query"))
      .flatMap(_.objOpt)
      .flatMap(_.get("userinfo"))
      .flatMap(_.objOpt)
      .getOrElse(missing("query.userinfo"))
    def strings(key: String): Set[String] =
      info.get(key).flatMap(_.arrOpt).fold(Set.empty)(_.flatMap(_.strOpt).toSet)
    def objects(value: ujson.Value): Map[String, ujson.Value] =
      value.objOpt.fold(Map.empty)(_.toMap)
    def limit(value: ujson.Value): Option[RateLimit] =
      for
        fields <- value.objOpt
        hits <- fields.get("hits").flatMap(_.numOpt)
        seconds <- fields.get("seconds").flatMap(_.numOpt)
      yield RateLimit(hits.toInt, seconds.toInt)
    val rateLimits = info.get("ratelimits").fold(Map.empty)(objects).map { (action, groups) =>
      action -> objects(groups).flatMap((group, value) => limit(value).map(group -> _))
    }
    val held = ujson.Obj(info)
    // an id of 0 is a session without an account, an absent one a malformed answer
    val id =
      if Try(IdKey.required(held)).isSuccess then IdKey.optionalId(held) else missing("id")
    UserInfo(
      id = id,
      user = BindingSupport.actorOf(
        Try(NameKey.required(held).wire).getOrElse(missing("name")),
        anon = BindingSupport.flagSet(info.get("anon")),
        temp = BindingSupport.flagSet(info.get("temp"))
      ),
      groups = strings("groups"),
      rights = strings("rights"),
      rateLimits = rateLimits
    )
