package ua.org.wikimedia.mediawiki4s.testkit

import scala.collection.immutable.SortedMap

import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.session.{Credentials, RateLimit, UserInfo}
import ua.org.wikimedia.mediawiki4s.{Wiki, WikiConfig}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** Scripted logins for offline tests: the steps of a bot-password login, a csrf token, and a test
  * wiki that has logged in. Every value is an obvious fake.
  */
object TestSession:

  /** The bot-password user name, `{account}@{bot name}`. */
  val BotUser: String = "ExampleAdmin@ExampleBot"

  /** The bot password of `BotUser`: an obvious fake. */
  val Password: String = "not-a-real-password"

  /** `BotUser` with `Password`, as the login steps of [[login]] expect them. */
  val credentials: Credentials.BotPassword = Credentials.BotPassword(BotUser, Password)

  /** The login token of the login steps, with the `+\` suffix MediaWiki gives every token. */
  val LoginToken: String = "login-1+\\"

  /** The csrf token [[csrf]] answers by default and [[Step.write]] expects, with the `+\` suffix
    * MediaWiki gives every token.
    */
  val CsrfToken: String = "csrf-1+\\"

  /** The session cookie the login token step sets, as the wiki's requests send it back. */
  val SessionCookie: String = "examplewiki_session=s1"

  /** The user's rate limit of edits: 90 in 60 seconds. */
  private val EditHits = 90
  private val EditSeconds = 60

  /** The logged-in user: an administrator with `apihighlimits`. */
  val user: UserInfo = UserInfo(
    id = Some(UserId(1)),
    user = UserTarget.Name(UserName("ExampleAdmin")),
    groups = Set("*", "user", "sysop"),
    rights = Set("read", "edit", "upload", "writeapi", "apihighlimits"),
    rateLimits = Map("edit" -> Map("user" -> RateLimit(EditHits, EditSeconds)))
  )

  /** A `meta=userinfo` answer that reads back as `user`. */
  def userInfoJson(user: UserInfo = user): String =
    val info = ujson.Obj(
      "id" -> ujson.Num(user.id.fold(0L)(_.value).toDouble),
      "name" -> user.user.wire,
      "groups" -> ujson.Arr.from(user.groups.toSeq.sorted.map(ujson.Str(_))),
      "rights" -> ujson.Arr.from(user.rights.toSeq.sorted.map(ujson.Str(_))),
      "ratelimits" -> ujson.Obj.from(SortedMap.from(user.rateLimits).map { (action, groups) =>
        action -> ujson.Obj.from(SortedMap.from(groups).map { (group, limit) =>
          group -> ujson.Obj("hits" -> limit.hits, "seconds" -> limit.seconds)
        })
      })
    )
    user.user match
      case UserTarget.Temp(_)                         => info("temp") = true
      case UserTarget.Ip(_) | UserTarget.Interwiki(_) => info("anon") = true
      case UserTarget.Name(_)                         => ()
    ujson.write(ujson.Obj("batchcomplete" -> true, "query" -> ujson.Obj("userinfo" -> info)))

  /** The three requests of a bot-password login with `credentials`: the login token (which sets
    * `SessionCookie`), `action=login`, and the identity check answering `user`.
    */
  def login(user: UserInfo = user): Seq[Step] =
    val loginToken = ujson.Obj(
      "batchcomplete" -> true,
      "query" -> ujson.Obj("tokens" -> ujson.Obj("logintoken" -> LoginToken))
    )
    val success = ujson.Obj(
      "login" -> ujson.Obj(
        "result" -> "Success",
        "lguserid" -> ujson.Num(user.id.fold(0L)(_.value).toDouble),
        "lgusername" -> user.user.wire
      )
    )
    Seq(
      Step.api("action" -> "query", "meta" -> "tokens", "type" -> "login")(
        Reply.jsonWithCookies(ujson.write(loginToken), s"$SessionCookie; path=/; HttpOnly")
      ),
      Step.api(
        "action" -> "login",
        "lgname" -> BotUser,
        "lgpassword" -> Password,
        "lgtoken" -> LoginToken
      )(Reply.json(ujson.write(success))),
      Step.api("action" -> "query", "meta" -> "userinfo", "uiprop" -> "groups|rights|ratelimits")(
        Reply.json(userInfoJson(user))
      )
    )

  /** A logged-in request for a csrf token, answering `token`. */
  def csrf(token: String = CsrfToken): Step =
    val answer = ujson.Obj(
      "batchcomplete" -> true,
      "query" -> ujson.Obj("tokens" -> ujson.Obj("csrftoken" -> token))
    )
    Step.user("action" -> "query", "meta" -> "tokens", "type" -> "csrf")(
      Reply.json(ujson.write(answer))
    )

  /** A logged-in read of `title`'s current text, as `wiki.pages.text` (and so `save` and `edit`)
    * sends it, answering `reply`.
    */
  def readText(title: String)(reply: Reply): Step =
    Step.user(
      "action" -> "query",
      "prop" -> "revisions",
      "rvprop" -> "content|ids|timestamp",
      "rvslots" -> "main",
      "titles" -> title
    )(reply)

  /** An answer to [[readText]]: the page exists in namespace 0 and its current revision `revId`,
    * saved at `timestamp` (ISO 8601), holds `content` as wikitext.
    */
  def pageJson(
      title: String,
      pageId: PageId,
      revId: RevisionId,
      timestamp: String,
      content: String
  ): String =
    val main = ujson.Obj(
      "contentmodel" -> "wikitext",
      "contentformat" -> "text/x-wiki",
      "content" -> content
    )
    val revision = ujson.Obj(
      "revid" -> ujson.Num(revId.value.toDouble),
      "parentid" -> 0,
      "timestamp" -> timestamp,
      "slots" -> ujson.Obj("main" -> main)
    )
    val page = ujson.Obj(
      "pageid" -> ujson.Num(pageId.value.toDouble),
      "ns" -> 0,
      "title" -> title,
      "revisions" -> ujson.Arr(revision)
    )
    ujson.write(
      ujson.Obj("batchcomplete" -> true, "query" -> ujson.Obj("pages" -> ujson.Arr(page)))
    )

  /** An answer to [[readText]]: the page does not exist. */
  def missingJson(title: String): String =
    val page = ujson.Obj("ns" -> 0, "title" -> title, "missing" -> true)
    ujson.write(
      ujson.Obj("batchcomplete" -> true, "query" -> ujson.Obj("pages" -> ujson.Arr(page)))
    )

  /** A wiki on `TestWiki.config` that has logged in with `credentials`; `steps` follow the login.
    */
  def loggedIn(steps: Step*): LoggedIn = loggedIn(TestWiki.config)(steps*)

  /** A wiki on `config` that has logged in with `credentials`; `steps` follow the login. */
  def loggedIn(config: WikiConfig)(steps: Step*): LoggedIn =
    val backend = ScriptedBackend.sync((login() ++ steps)*)
    val time = VirtualTime[Identity]
    val wiki = Wiki(config, backend)(using time)
    wiki.session.login(credentials): Unit
    LoggedIn(wiki, backend, time)

/** A test wiki that has logged in, its backend and its virtual time. */
final case class LoggedIn(
    wiki: Wiki[Identity],
    backend: ScriptedBackend[Identity],
    time: VirtualTime[Identity]
):

  /** The requests sent after the three of the login. */
  def sent: Vector[SentRequest] = backend.sent.drop(TestSession.login().size)
