package ua.org.wikimedia.mediawiki4s.oracle

import java.util.concurrent.atomic.{AtomicLong, AtomicReference}

import scala.concurrent.duration.Duration

import sttp.client4.Backend
import sttp.client4.GenericRequest
import sttp.client4.Response
import sttp.client4.testing.{BackendStub, ResponseStub, StubBody}
import sttp.model.StatusCode
import sttp.monad.IdentityMonad
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.oracle.scan.ExchangeLog
import ua.org.wikimedia.mediawiki4s.session.Credentials
import ua.org.wikimedia.mediawiki4s.testkit.{TestSession, TestWiki}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** A made-up wiki that answers the writes of the recorded modules' states, and the reads they wait
  * for, by the request's parameters; anything else is refused with the code `unscripted`, so that a
  * tolerant seeding skips the other steps. It keeps every write it was asked.
  */
final class SeededWiki:

  private type Params = Map[String, String]

  private val ids = AtomicLong(0)
  private val saved = AtomicReference(Vector.empty[(String, Long)])
  private val asked = AtomicReference(Vector.empty[Params])

  /** The parameters of every request of `action`, in order. */
  def requests(action: String): Vector[Params] =
    asked.get.filter(_.get("action").contains(action))

  /** The id of the first save of `title`, which [[info]] gives as its page's. */
  def firstSave(title: String): Long =
    saved.get.collectFirst { case (`title`, id) => id }.getOrElse(Seeded.NoId)

  /** A wiki logged in as `name`, without a pause between writes, and its exchanges. */
  def loggedIn(name: String): Wiki[Identity] = loggedIn(name, backend(name))

  /** The same, its requests through `through`. */
  def loggedIn(name: String, through: Backend[Identity]): Wiki[Identity] =
    val wiki = Wiki(TestWiki.config.copy(writeInterval = Duration.Zero), through)
    wiki.session.login(Credentials.BotPassword(s"$name@ExampleBot", TestSession.Password))
    wiki

  def backend(name: String): Backend[Identity] =
    BackendStub[Identity](IdentityMonad).whenAnyRequest.thenRespondF(
      (request: GenericRequest[?, ?]) => respond(name, request)
    )

  private def respond(name: String, request: GenericRequest[?, ?]): Response[StubBody] =
    val params = ExchangeLog.params(request).toMap
    asked.updateAndGet(_ :+ params)
    ResponseStub
      .adjust(ujson.write(answer(name, params)), StatusCode.Ok, Nil)
      .copy(request = request.onlyMetadata)

  private def answer(name: String, params: Params): ujson.Value =
    def text(key: String): String = params.getOrElse(key, "")
    text("action") match
      case "login"          => done("login", "result" -> "Success", "lgusername" -> name)
      case "edit"           => edit(text("title"))
      case "watch"          => watch(text("titles"), params.get("expiry"))
      case "protect"        => protect(text("title"), text("protections"), text("expiry"))
      case "delete"         => done("delete", "title" -> text("title"), "logid" -> next())
      case "block"          => done("block", "user" -> text("user"), "id" -> next())
      case "upload"         => upload(text("filename"))
      case "revisiondelete" => hidden(text("ids"))
      case "query"          => query(name, params)
      case _                => unscripted

  private def next(): ujson.Num = ujson.Num(ids.incrementAndGet().toDouble)

  private def done(action: String, fields: (String, ujson.Value)*): ujson.Value =
    ujson.Obj(action -> ujson.Obj.from(fields))

  private def save(title: String): Long =
    val id = ids.incrementAndGet()
    saved.updateAndGet(_ :+ (title -> id))
    id

  private def edit(title: String): ujson.Value =
    val id = save(title).toDouble
    done(
      "edit",
      "new" -> true,
      "result" -> "Success",
      "pageid" -> id,
      "title" -> title,
      "contentmodel" -> "wikitext",
      "oldrevid" -> 0,
      "newrevid" -> id,
      "newtimestamp" -> SeededWiki.Time
    )

  private def watch(title: String, expiry: Option[String]): ujson.Value =
    val page = ujson.Obj("title" -> title, "watched" -> true)
    expiry.foreach(value => page("expiry") = value)
    ujson.Obj("watch" -> ujson.Arr(page))

  private def protect(title: String, protections: String, expiry: String): ujson.Value =
    val applied = protections.split('|').toVector.map { protection =>
      val (action, level) = protection.span(_ != '=')
      ujson.Obj(action -> level.drop(1), "expiry" -> expiry)
    }
    done("protect", "title" -> title, "protections" -> ujson.Arr.from(applied))

  private def upload(fileName: String): ujson.Value =
    save(s"File:$fileName")
    done("upload", "result" -> "Success", "filename" -> fileName)

  private def hidden(ids: String): ujson.Value =
    val items = ids
      .split('|')
      .toVector
      .map(id => ujson.Obj("status" -> "Success", "id" -> id.toDouble, "userhidden" -> true))
    done("revisiondelete", "status" -> "Success", "items" -> ujson.Arr.from(items))

  private def query(name: String, params: Params): ujson.Value =
    def has(key: String, value: String): Boolean =
      params.get(key).exists(_.split('|').contains(value))
    if has("meta", "tokens") then tokens(params.getOrElse("type", "csrf"))
    else if has("meta", "userinfo") then
      ujson.read(
        TestSession.userInfoJson(
          TestSession.user.copy(user = UserTarget.Name(UserName(name)))
        )
      )
    else if has("list", "recentchanges") then listed("recentchanges", changes(params("rctitle")))
    else if has("list", "watchlist") then listed("watchlist", watched)
    else if has("list", "blocks") then
      listed("blocks", Vector(ujson.Obj("id" -> next(), "partial" -> true)))
    else if has("list", "logevents") then
      listed(
        "logevents",
        Vector(ujson.Obj("logid" -> next(), "type" -> "block", "action" -> "block"))
      )
    else if has("prop", "imageinfo") then page(params("titles"), "imageinfo", versions)
    else if has("prop", "info") then info(params("titles").split('|').toVector)
    else if has("prop", "revisions") then revisions(params("titles"))
    else unscripted

  private def tokens(types: String): ujson.Value =
    val named = types.split('|').map(kind => s"${kind}token" -> ujson.Str("+\\"))
    ujson.Obj("query" -> ujson.Obj("tokens" -> ujson.Obj.from(named)))

  private def listed(list: String, rows: Vector[ujson.Value]): ujson.Value =
    ujson.Obj("batchcomplete" -> true, "query" -> ujson.Obj(list -> ujson.Arr.from(rows)))

  private def changes(title: String): Vector[ujson.Value] =
    saved.get.collect { case (`title`, id) =>
      ujson.Obj("rcid" -> next(), "pageid" -> 1, "revid" -> id.toDouble, "old_revid" -> 0)
    }

  private def watched: Vector[ujson.Value] =
    saved.get
      .map((title, _) => title)
      .distinct
      .map(title => ujson.Obj("title" -> title, "notificationtimestamp" -> SeededWiki.Time))

  private val versions: Vector[ujson.Value] =
    Vector(ujson.Obj(), ujson.Obj("archivename" -> "20260102030405!Example.png"))

  /** A file's description page has the revisions its uploads made; another page is not there, so
    * that every edit creates it.
    */
  private def revisions(title: String): ujson.Value =
    if title.startsWith(Seeder.FilePrefix) then
      val rows = saved.get.collect { case (`title`, id) =>
        ujson.Obj("revid" -> id.toDouble, "parentid" -> 0)
      }
      page(title, "revisions", rows)
    else
      val missing = ujson.Obj("ns" -> 0, "title" -> title, "missing" -> true)
      listed("pages", Vector(missing))

  private def page(title: String, key: String, rows: Vector[ujson.Value]): ujson.Value =
    listed(
      "pages",
      Vector(ujson.Obj("pageid" -> 1, "ns" -> 6, "title" -> title, key -> ujson.Arr.from(rows)))
    )

  /** The saved pages among `titles`, each with the id of its first save and of its latest. */
  private def info(titles: Vector[String]): ujson.Value =
    val rows = saved.get.groupMap((title, _) => title)((_, id) => id).collect {
      case (title, ids) if titles.contains(title) =>
        ujson.Obj(
          "title" -> title,
          "pageid" -> ids.head.toDouble,
          "lastrevid" -> ids.last.toDouble
        )
    }
    listed("pages", rows.toVector)

  private val unscripted: ujson.Value =
    ujson.Obj(
      "errors" -> ujson.Arr(
        ujson.Obj("code" -> "unscripted", "text" -> "Not answered offline.", "module" -> "main")
      )
    )

object SeededWiki:
  val Time = "2026-01-02T03:04:05Z"
