package ua.org.wikimedia.mediawiki4s.wikimedia

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ApiResponse
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.modules.BindingSupport
import ua.org.wikimedia.mediawiki4s.modules.ModuleUnavailable
import ua.org.wikimedia.mediawiki4s.query.Fields
import ua.org.wikimedia.mediawiki4s.query.Fields.computed
import ua.org.wikimedia.mediawiki4s.query.Fields.flag
import ua.org.wikimedia.mediawiki4s.query.Fields.required
import ua.org.wikimedia.mediawiki4s.query.Gate
import ua.org.wikimedia.mediawiki4s.query.ListModule
import ua.org.wikimedia.mediawiki4s.query.RowOf

import BindingSupport.optionalText
import BindingSupport.selectedList
import BindingSupport.sized

/** The parameters of `list=abuselog` (AbuseFilter), generated from the Wikimedia snapshot.
  * https://www.mediawiki.org/wiki/Extension:AbuseFilter/API
  *
  * `aflprop` comes from the selected fields; a `prop` set here is not sent and does not change what
  * the selection asks for (`BindingSupport.propParameter`).
  */
export generated.AbuseLogParams

/** Response tier: selected.
  *
  * The entries of the abuse log, newest first: a named tuple of the selected fields per entry.
  * Every form sends `afllimit=max` unless the params set a limit. An entry the reader may not see
  * (`SpecialAbuseLog::getEntryVisibilityForUser`) is left out by the server, not sent empty. On a
  * wiki without AbuseFilter the pager fails with `ModuleUnavailable("query+abuselog")`.
  *
  * The fields are decided from AbuseFilter's `QueryAbuseLog::execute` on its master branch (commit
  * `86b31a6`) and on REL1_43 (commit `95a7be2`): each prop's keys are set whenever the prop is
  * asked for, except `revid` (only for an entry tied to a revision, and `""` on REL1_43 to a reader
  * without the right to see the filter's details), `filter_id` (`""` to a reader who may not see
  * the filter's details) and `details` (`[]` to such a reader, read as `{}`). A central wiki's
  * `wiki` prop is not read: the raw tier has it.
  * {{{
  * wiki.pager(AbuseLog.byUser("ExampleUser", AbuseLog.ids)).all.map(_.map(_.id))
  * }}}
  */
object AbuseLog:

  /** `aflprop=ids`: the entry's id, and the filter's id (a global filter's as `global-{id}`),
    * `None` when the reader may not see the filter's details.
    */
  val ids: Fields["id" *: "filterId" *: EmptyTuple, Long *: Option[String] *: EmptyTuple] =
    required[Long]("id", Gate.anyOf("ids")) ++ optionalText(
      "filterId",
      Gate.anyOf("ids"),
      "filter_id"
    )

  /** `aflprop=filter`: the filter's description, as the reader may see it. */
  val filter: Fields["filter" *: EmptyTuple, String *: EmptyTuple] =
    required[String]("filter", Gate.anyOf("filter"))

  /** `aflprop=user`: the name (or the address) of the user whose action matched. */
  val user: Fields["user" *: EmptyTuple, String *: EmptyTuple] =
    required[String]("user", Gate.anyOf("user"))

  /** `aflprop=title`: the namespace and prefixed title of the page acted on. */
  val title: Fields["ns" *: "title" *: EmptyTuple, Int *: String *: EmptyTuple] =
    required[Int]("ns", Gate.anyOf("title")) ++ required[String]("title", Gate.anyOf("title"))

  /** `aflprop=action`: what the user did (`edit`, `move`, `upload`, `createaccount`, …). */
  val action: Fields["action" *: EmptyTuple, String *: EmptyTuple] =
    required[String]("action", Gate.anyOf("action"))

  /** `aflprop=result`: the actions the filter took (`warn`, `disallow`, …), empty when none; the
    * server sends them as one comma-separated text.
    */
  val result: Fields["result" *: EmptyTuple, Vector[String] *: EmptyTuple] =
    computed("result", Gate.anyOf("result")) { entry =>
      entry.value.get("result") match
        case Some(ujson.Str(text)) => text.split(',').toVector.filter(_.nonEmpty)
        case other                 =>
          throw IllegalArgumentException(s"key result is not a text: ${ApiResponse.shown(other)}")
    }

  /** `aflprop=timestamp`. */
  val timestamp: Fields["timestamp" *: EmptyTuple, Instant *: EmptyTuple] =
    required[Instant]("timestamp", Gate.anyOf("timestamp"))

  /** `aflprop=hidden`: the entry is hidden (`afl_deleted`); the server sends `true` or `false`. */
  val hidden: Fields["hidden" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("hidden", Gate.anyOf("hidden"))

  /** `aflprop=revid`: the revision the entry is tied to, `None` for an entry tied to none (the
    * server leaves the key out when `afl_rev_id` is null), and `None` also for REL1_43's `""` to a
    * reader who may not see the filter's details.
    */
  val revid: Fields["revid" *: EmptyTuple, Option[Long] *: EmptyTuple] =
    BindingSupport.optionalBy("revid", Gate.anyOf("revid"), "revid") {
      case ujson.Str("") => None
      case other         => Some(BindingSupport.wholeNumber.read(other))
    }

  /** `aflprop=details`: the variables the filter saw, as the server exports them: always an object,
    * `{}` when the reader may not see the filter's details (the server's `[]`); a protected
    * variable's value is `""` when the reader may not see it.
    */
  val details: Fields["details" *: EmptyTuple, ujson.Obj *: EmptyTuple] =
    computed("details", Gate.anyOf("details")) { entry =>
      BindingSupport.answerObjectOf(
        entry.value.getOrElse("details", throw IllegalArgumentException("key details is absent")),
        "abuselog"
      )
    }

  /** The server's default props: `ids|user|title|action|result|timestamp|hidden|revid`. */
  val default: Fields[
    ("id", "filterId", "user", "ns", "title", "action", "result", "timestamp", "hidden", "revid"),
    (
        Long,
        Option[String],
        String,
        Int,
        String,
        String,
        Vector[String],
        Instant,
        Boolean,
        Option[Long]
    )
  ] = ids ++ user ++ title ++ action ++ result ++ timestamp ++ hidden ++ revid

  /** The whole log, with [[default]]. */
  def apply(): ListModule[default.Row] = apply(default)

  /** The whole log, with the selected fields. */
  def apply[N <: Tuple, V <: Tuple](fields: Fields[N, V]): ListModule[RowOf[N, V]] =
    apply(fields, AbuseLogParams())

  /** The entries `params` select (`user`, `title`, `filter`, `start`, `end`, …). */
  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: AbuseLogParams
  ): ListModule[RowOf[N, V]] =
    val meta = AbuseLogParams.meta
    val list = selectedList(meta, fields, sized(meta, params.toParams))
    new ListModule[RowOf[N, V]]:
      def name: String = list.name
      def params: Vector[(String, ParamValue)] = list.params
      def request: ApiRequest = list.request
      def decodeBatch(response: ApiResponse): Vector[RowOf[N, V]] =
        ModuleUnavailable.check(meta, response)
        list.decodeBatch(response)

  /** The entries of the user (or address) `user`, with [[default]]. */
  def byUser(user: String): ListModule[default.Row] = byUser(user, default)

  /** The entries of the user (or address) `user`, with the selected fields. */
  def byUser[N <: Tuple, V <: Tuple](user: String, fields: Fields[N, V]): ListModule[RowOf[N, V]] =
    apply(fields, AbuseLogParams().user(user))
