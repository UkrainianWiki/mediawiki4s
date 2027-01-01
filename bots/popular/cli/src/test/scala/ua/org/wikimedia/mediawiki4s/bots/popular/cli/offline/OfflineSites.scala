package ua.org.wikimedia.mediawiki4s.bots.popular.cli.offline

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.util.concurrent.{ConcurrentLinkedQueue, CountDownLatch, TimeUnit}

import scala.jdk.CollectionConverters.*
import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.bots.popular.cards.{Face, Fonts}
import ua.org.wikimedia.mediawiki4s.dumps.{DumpSite, SiteLayout}
import ua.org.wikimedia.mediawiki4s.pageviews.{Agent, DumpBytes, DumpFile, DumpSpan}
import ua.org.wikimedia.mediawiki4s.session.UserInfo
import ua.org.wikimedia.mediawiki4s.testkit.{Fixtures, TestSession}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** What the sites a count asks would answer about a small made-up wiki, `fonts` served at their
  * pinned addresses. A request there is no answer for is kept in [[unanswered]].
  */
final class OfflineSites(fonts: Map[Face, Array[Byte]]):
  import OfflineSites.*

  private val missing = ConcurrentLinkedQueue[String]()
  private val writes = ConcurrentLinkedQueue[String]()
  private val held = CountDownLatch(1)
  private val released = CountDownLatch(1)

  def unanswered: Vector[String] = missing.asScala.toVector

  /** What was written: an edited page's title, or a card. */
  def written: Vector[String] = writes.asScala.toVector

  /** Whether a count of [[HeldDay]] has asked for its file, waiting for it. */
  def awaitHeld(seconds: Long): Boolean = held.await(seconds, TimeUnit.SECONDS)

  /** Lets go of a count of [[HeldDay]]. */
  def release(): Unit = released.countDown()

  /** The answer to `asked`; one the stand-in fails to make is kept as unanswered too, with why, so
    * that the bot stops at it rather than retry a broken connection.
    */
  def answer(asked: Asked): Answer =
    val found =
      try
        val agent = asked.headers.getOrElse("user-agent", "")
        if agent == Named then answered(asked).toRight("") else Left(s" (User-Agent: $agent)")
      catch case NonFatal(e) => Left(s" ($e)")
    found match
      case Right(answer) => answer
      case Left(why)     =>
        missing.add(s"${asked.method} ${asked.host}${asked.path}${shown(asked.params)}$why")
        Answer(Unanswered, Map.empty, "no answer".getBytes(UTF_8))

  private def answered(asked: Asked): Option[Answer] = asked.host match
    case "dumps.wikimedia.org"       => dumps(asked)
    case "wikimedia.org"             => views(asked)
    case "upload.wikimedia.org"      => Some(Answer(200, Map("Content-Type" -> "image/png"), Png))
    case "raw.githubusercontent.com" => font(asked)
    case "uk.wikipedia.org"          => api(asked, wiki)
    case "commons.wikimedia.org"     => api(asked, commons)
    case "www.wikidata.org"          => api(asked, wikidata)
    case "meta.wikimedia.org"        =>
      if asked.path == TokenPath then token(asked) else api(asked, _ => None)
    case _ => None

  /** The authorisation server's: a new pair of tokens for the code or for the last one kept. */
  private def token(asked: Asked): Option[Answer] =
    val grant = asked.params.get("grant_type")
    val known = asked.params.get("client_id").contains(ClientId) && (
      grant.contains("authorization_code") && asked.params.get("code").contains(Code) ||
        grant.contains("refresh_token") && asked.params.get("refresh_token").contains(Kept)
    )
    Option.when(asked.method == "POST" && known)(
      json(
        ujson.Obj(
          "token_type" -> "Bearer",
          "expires_in" -> 14400,
          "access_token" -> AccessToken,
          "refresh_token" -> Kept
        )
      )
    )

  /** What a wiki answers an account signed in with [[AccessToken]]; nobody else may write. */
  private def signedIn(asked: Asked): Option[ujson.Value] =
    val bearer = asked.headers.exists((name, value) =>
      name.equalsIgnoreCase("Authorization") && value == s"Bearer $AccessToken"
    )
    val multipart = asked.headers.exists((name, value) =>
      name.equalsIgnoreCase("Content-Type") && value.startsWith("multipart/form-data")
    )
    Option.when(bearer)(asked.params).flatMap { params =>
      (params.get("meta"), params.get("action")) match
        case (Some("userinfo"), _) => Some(ujson.read(TestSession.userInfoJson(User)))
        case (Some("tokens"), _)   =>
          Some(query("tokens" -> ujson.Obj("csrftoken" -> TestSession.CsrfToken)))
        case (_, Some("edit")) =>
          writes.add(params.getOrElse("title", ""))
          Some(
            ujson.Obj(
              "edit" -> ujson.Obj(
                "result" -> "Success",
                "pageid" -> 301,
                "title" -> params.getOrElse("title", ""),
                "contentmodel" -> "wikitext",
                "oldrevid" -> 7001,
                "newrevid" -> 7002,
                "newtimestamp" -> "2026-01-20T00:00:00Z"
              )
            )
          )
        case _ if multipart =>
          writes.add("a card")
          Some(ujson.Obj("upload" -> ujson.Obj("result" -> "Success", "filename" -> "Card.svg")))
        case _ => None
    }

  private def shown(params: Map[String, String]): String =
    if params.isEmpty then ""
    else params.toVector.sorted.map((name, value) => s"$name=$value").mkString("?", "&", "")

  private def dumps(asked: Asked): Option[Answer] =
    if asked.path == path(Day) then Some(file(asked))
    else if asked.path == path(HeldDay) then
      held.countDown()
      released.await()
      Some(file(asked))
    // No database dump: the redirects are read from the wiki.
    else if asked.path.startsWith("/ukwiki/") then
      Some(Answer(404, Map.empty, Array.emptyByteArray))
    else None

  private def file(asked: Asked): Answer =
    val tag = Map("ETag" -> "\"offline\"")
    asked.headers.get("range") match
      case Some(s"bytes=$from-$last") =>
        Answer(206, tag, Dump.slice(from.toInt, last.toInt + 1))
      case _ => Answer(200, tag, Dump)

  private def views(asked: Asked): Option[Answer] =
    def items(views: Int) = json(ujson.Obj("items" -> ujson.Arr(ujson.Obj("views" -> views))))
    if asked.path.startsWith(s"$RestRoot/aggregate/$WikiName/") then Some(items(Total))
    else
      // Every agent's views of a title: its people's and as many again.
      Known
        .find(page =>
          asked.path
            .startsWith(s"$RestRoot/per-article/$WikiName/all-access/all-agents/${page.title}/")
        )
        .map(page => items(2 * (page.desktop + page.mobile)))

  private def font(asked: Asked): Option[Answer] =
    Fonts.All
      .find(pinned => pinned.uri.path.mkString("/", "/", "") == asked.path)
      .flatMap(pinned => fonts.get(pinned.face))
      .map(bytes => Answer(200, Map.empty, bytes))

  private def api(asked: Asked, answers: Map[String, String] => Option[ujson.Value]) =
    Option
      .when(asked.path == "/w/api.php")(asked)
      .flatMap(found => signedIn(found).orElse(answers(found.params)))
      .map(json)

  private def wiki(params: Map[String, String]): Option[ujson.Value] =
    def list(name: String, key: String): Set[String] =
      params.get(name).fold(Set.empty[String])(_.split('|').toSet) -- Set(key)
    val props = list("prop", "")
    if params.get("meta").contains("siteinfo") then
      Some(ujson.read(Fixtures.load("siteinfo", "site")))
    else
      params.get("list") match
        case Some("allredirects") =>
          val rows = Redirects.map(page =>
            ujson.Obj("fromid" -> page.id, "ns" -> 0, "title" -> page.leadsTo)
          )
          Some(query("allredirects" -> ujson.Arr.from(rows)))
        case Some(quiet @ ("recentchanges" | "logevents")) =>
          Some(query(quiet -> ujson.Arr()))
        case Some(_) => None
        case None    =>
          val asked =
            params
              .get("pageids")
              .map(ids => Known.filter(page => ids.split('|').contains(page.id.toString)))
              .orElse(
                params
                  .get("titles")
                  .map(titles =>
                    titles
                      .split('|')
                      .toVector
                      .map(title =>
                        Known.find(_.title == title).getOrElse(Page(0, title, "", 0, 0))
                      )
                  )
              )
          asked.filter(_ => props.nonEmpty || params.contains("titles")).map { pages =>
            val followed =
              if params.contains("redirects") then pages.flatMap(_.target) else Vector.empty
            val rest =
              if params.contains("redirects") then pages.filter(_.target.isEmpty) else pages
            query(
              "redirects" -> ujson.Arr.from(
                pages
                  .filter(p => followed.nonEmpty && p.target.nonEmpty)
                  .map(p => ujson.Obj("from" -> p.title, "to" -> p.leadsTo))
              ),
              "pages" -> ujson.Arr.from((followed ++ rest).distinct.map(pageJson(_, props)))
            )
          }

  private def pageJson(page: Page, props: Set[String]): ujson.Obj =
    if page.title == ListPage then
      ujson.Obj(
        "pageid" -> 301,
        "ns" -> 2,
        "title" -> page.title,
        "lastrevid" -> 7001,
        "revisions" -> ujson.Arr(
          ujson.Obj(
            "revid" -> 7001,
            "parentid" -> 0,
            "timestamp" -> "2026-01-01T00:00:00Z",
            "slots" -> ujson.Obj(
              "main" -> ujson.Obj(
                "contentmodel" -> "wikitext",
                "contentformat" -> "text/x-wiki",
                "content" -> s"Вступ\n${ListMarkers.mkString("\n")}\nКінець"
              )
            )
          )
        )
      )
    else if page.id == 0 then ujson.Obj("ns" -> 0, "title" -> page.title, "missing" -> true)
    else
      val json = ujson.Obj("pageid" -> page.id, "ns" -> 0, "title" -> page.title)
      if props("info") then
        json("contentmodel") = "wikitext"
        json("pagelanguage") = "uk"
        json("pagelanguagehtmlcode") = "uk"
        json("pagelanguagedir") = "ltr"
        json("touched") = "2026-01-02T00:00:00Z"
        json("lastrevid") = 7000 + page.id
        json("length") = 1000
        if page.target.nonEmpty then json("redirect") = true
      if props("redirects") then
        val led = Redirects.filter(_.leadsTo == page.title)
        if led.nonEmpty then
          json("redirects") = ujson.Arr.from(
            led.map(from => ujson.Obj("pageid" -> from.id, "ns" -> 0, "title" -> from.title))
          )
      json

  /** Commons has every logo, and no card yet. */
  private def commons(params: Map[String, String]): Option[ujson.Value] =
    params.get("titles").map { titles =>
      val pages = titles.split('|').toVector.zipWithIndex.map { (title, index) =>
        if params.get("prop").exists(_.contains("imageinfo")) then
          ujson.Obj(
            "pageid" -> (401 + index),
            "ns" -> 6,
            "title" -> title,
            "imagerepository" -> "local",
            "imageinfo" -> ujson.Arr(
              ujson.Obj(
                "thumburl" -> s"https://upload.wikimedia.org/logo-$index.png",
                "thumbwidth" -> 440,
                "thumbheight" -> 402
              )
            )
          )
        else ujson.Obj("ns" -> 6, "title" -> title, "missing" -> true)
      }
      query("pages" -> ujson.Arr.from(pages))
    }

  /** An item for each article, its label the title in lower case, as Wikidata writes them. */
  private def wikidata(params: Map[String, String]): Option[ujson.Value] =
    for
      _ <- params.get("action").filter(_ == "wbgetentities")
      titles <- params.get("titles")
    yield
      val entities =
        titles.split('|').toVector.flatMap(title => Known.find(_.title == title)).map { page =>
          val id = s"Q${page.id}"
          id -> ujson.Obj(
            "type" -> "item",
            "id" -> id,
            "labels" -> ujson.Obj(
              "uk" -> ujson.Obj("language" -> "uk", "value" -> page.title.toLowerCase)
            ),
            "sitelinks" -> ujson.Obj(
              "ukwiki" -> ujson
                .Obj("site" -> "ukwiki", "title" -> page.title, "badges" -> ujson.Arr())
            )
          )
        }
      ujson.Obj("entities" -> ujson.Obj.from(entities), "success" -> 1)

object OfflineSites:

  /** What the bot calls itself when nobody named a contact; the sites answer no other. */
  val Named: String = "mediawiki4s-popular/0.1 (https://github.com/UkrainianWiki/mediawiki4s)"

  /** The status of a request there is no answer for; the bot retries none of its kind. */
  val Unanswered: Int = 410

  val WikiName: String = "uk.wikipedia"
  private val Database = "ukwiki"

  /** The day with views. */
  val Day: LocalDate = LocalDate.of(2026, 1, 15)

  /** The day whose file is asked for and not given while the check goes on. */
  val HeldDay: LocalDate = Day.plusDays(1)

  /** A page of the wiki with the text around a list and the list's markers. */
  val ListPage: String = "Користувач:ExampleUser/Список"

  /** The consumer the bot signs in with, and the code and token of a sign-in with it. */
  val ClientId: String = "0123456789abcdef0123456789abcdef"
  val Code: String = "example-code"
  val Kept: String = "example-refresh"
  private val AccessToken = "example-access"
  private val TokenPath = "/w/rest.php/oauth2/access_token"

  /** Who signs in, with the rights a publication needs. */
  val User: UserInfo = TestSession.user.copy(
    user = UserTarget.Name(UserName("ExampleUser")),
    rights = Set("read", "edit", "createpage", "upload", "reupload", "writeapi")
  )

  private val ListMarkers = Vector("<!-- mediawiki4s-popular -->", "<!-- /mediawiki4s-popular -->")
  private val RestRoot = "/api/rest_v1/metrics/pageviews"

  private final case class Page(id: Int, title: String, leadsTo: String, desktop: Int, mobile: Int):
    def target: Option[Page] = Known.find(_.title == leadsTo)

  private lazy val Known: Vector[Page] = Vector(
    Page(1, "Main Page", "", 50000, 50000),
    Page(101, "Приклад", "", 9000, 3000),
    Page(102, "Зразок", "", 4000, 4000),
    Page(103, "Калина", "", 3000, 2000),
    Page(104, "Річка", "", 1000, 2000),
    Page(105, "Гора", "", 2, 1998),
    Page(201, "Взірець", "Зразок", 500, 1000)
  )

  private def Redirects = Known.filter(_.target.nonEmpty)

  private def Total: Int = Known.map(page => page.desktop + page.mobile).sum

  /** The wiki's rows between two others', whose rows make the file several blocks long. */
  lazy val Dump: Array[Byte] =
    val rows = Known.flatMap { page =>
      val title = page.title.replace(' ', '_')
      Vector("desktop" -> page.desktop, "mobile-web" -> page.mobile)
        .map((access, views) => s"$WikiName $title ${page.id} $access $views A$views")
    }
    val filler = 8000
    DumpBytes.bzip2(
      DumpBytes.rows("aa.example", filler) ++ rows ++ DumpBytes.rows("zz.example", filler)
    )

  /** Writes the run of `date` of the wiki's `page` and `redirect` tables into the folder of dumps
    * `root`, laid out as the dumps' site is.
    */
  def writeTables(root: Path, date: LocalDate): Unit =
    def title(text: String) = text.replace(' ', '_')
    def flag(page: Page) = if page.target.isEmpty then 0 else 1
    val pages = Known.map(page =>
      s"(${page.id},0,'${title(page.title)}',${flag(page)},0,0.5,'20260102000000',NULL," +
        s"${7000 + page.id},1000,'wikitext',NULL)"
    )
    val redirects = Redirects.map(page => s"(${page.id},0,'${title(page.leadsTo)}','','')")
    val folder = Files.createDirectories(SiteLayout.in(root, SiteLayout.run(Database, date)))
    val jobs = Vector("page" -> pages, "redirect" -> redirects).map { (table, rows) =>
      val bytes = DumpSite.done(table, rows.mkString(",")).body.get().readAllBytes()
      val file = Files.write(SiteLayout.in(root, SiteLayout.table(Database, date, table)), bytes)
      // A folder's SHA-1 is not compared, so it is any.
      val described = ujson.Obj("size" -> bytes.length, "sha1" -> "ab01" * 10)
      s"${table}table" -> ujson.Obj(
        "status" -> "done",
        "files" -> ujson.Obj(file.getFileName.toString -> described)
      )
    }
    val status = ujson.Obj("version" -> "0.8", "jobs" -> ujson.Obj.from(jobs))
    Files.writeString(folder.resolve(SiteLayout.StatusName), status.render()): Unit

  /** Where the dumps have a day's file, under their root. */
  def place(day: LocalDate): String =
    s"other/pageview_complete/${DumpFile(DumpSpan.Day(day), Agent.User).path}"

  private def path(day: LocalDate): String = s"/${place(day)}"

  /** A picture's first bytes: the cards hold the logo's bytes as they came. */
  private val Png: Array[Byte] = Array(0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n').map(_.toByte)

  private def query(parts: (String, ujson.Value)*): ujson.Value =
    ujson.Obj("batchcomplete" -> true, "query" -> ujson.Obj.from(parts))

  private def json(value: ujson.Value): Answer =
    Answer(
      200,
      Map("Content-Type" -> "application/json; charset=utf-8"),
      value.render().getBytes(UTF_8)
    )
