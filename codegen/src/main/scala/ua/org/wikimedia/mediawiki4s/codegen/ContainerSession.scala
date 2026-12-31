package ua.org.wikimedia.mediawiki4s.codegen

import java.nio.charset.StandardCharsets

import scala.collection.mutable

import sttp.client4.{Response, SttpClientException, SyncBackend, asInputStreamAlways, basicRequest}
import sttp.model.Uri

/** A session with the test container for the probe of the groups: POST requests of
  * `errorformat=raw`, its cookies kept and sent back, its tokens asked for once per login.
  *
  * Its requests write to the container (a probe that passes does what its module does), so it is
  * made only for a loopback endpoint ([[Main.snapshotGroups]]). A login error names the status the
  * wiki answered, never the account or the password.
  */
final class ContainerSession(endpoint: Uri, agent: String, backend: SyncBackend) extends ProbeWiki:
  private val cookies = mutable.LinkedHashMap.empty[String, String]
  private val tokens = mutable.Map.empty[String, String]

  /** Logs in through `clientlogin`; a status other than `PASS` fails with a `CrawlError`. */
  def login(user: String, password: String): Unit =
    val token = this.token("login")
    val answer = post(
      Seq(
        "action" -> "clientlogin",
        "username" -> user,
        "password" -> password,
        "logintoken" -> token,
        "loginreturnurl" -> ContainerSession.ReturnUrl
      )
    )
    val status = answer.obj.get("clientlogin").flatMap(_.obj.get("status")).collect {
      case ujson.Str(s) => s
    }
    if !status.contains("PASS") then
      throw CrawlError(
        s"the container refused the login: status ${Shown(status.getOrElse("none"))}"
      )
    tokens.clear()

  /** Whether the session is logged in (`meta=userinfo`'s id is not 0). */
  def loggedIn: Boolean =
    val info = post(Seq("action" -> "query", "meta" -> "userinfo"))
    info.obj
      .get("query")
      .flatMap(_.obj.get("userinfo"))
      .flatMap(_.obj.get("id"))
      .exists(_.num != 0)

  /** The wiki's MediaWiki version, from `siteinfo`'s generator (as the crawl reads it). */
  def version: String =
    Crawler
      .versionOf(post(Seq("action" -> "query", "meta" -> "siteinfo")))
      .fold(reason => throw CrawlError(reason), identity)

  def send(module: SnapshotModule, params: Map[String, String]): Option[ProbeError] =
    val action =
      module.group.filter(_ => module.path.startsWith(ContainerSession.QueryPrefix)) match
        case Some(group) =>
          Seq("action" -> "query", group -> module.name) ++
            Option.when(group == "prop")("titles" -> ContainerSession.Page)
        case None => Seq("action" -> module.path)
    // a `token` with a token type is the session's; a required one without (checktoken's)
    // takes the csrf token; an optional one without (watchlist's) is not the session's
    val token = module.parameters
      .find(_.name == "token")
      .flatMap(p =>
        p.tokenType
          .orElse(Option.when(p.required)(ContainerSession.Csrf))
          .map(kind => (module.prefix + p.name) -> this.token(kind))
      )
    answer(action ++ params.toSeq.sorted ++ token) match
      case Right(Some(json)) => ContainerSession.firstError(json)
      // a feed answers in its own format; another module's answer that is not JSON is unread
      case Right(None) if module.parameters.exists(_.name == ContainerSession.FeedFormat) => None
      case Right(None) => Some(ProbeError("not-json", "", Vector.empty))
      case Left(code)  => Some(ProbeError(s"http-$code", "", Vector.empty))

  private def token(kind: String): String =
    tokens.getOrElseUpdate(
      kind, {
        val answer = post(Seq("action" -> "query", "meta" -> "tokens", "type" -> kind))
        answer.obj
          .get("query")
          .flatMap(_.obj.get("tokens"))
          .flatMap(_.obj.get(s"${kind}token"))
          .collect { case ujson.Str(s) => s }
          .getOrElse(throw CrawlError(s"the container gave no $kind token"))
      }
    )

  /** The answer to a request of the session's own (a token, the login, the version): one that is
    * not a success fails.
    */
  private def post(params: Seq[(String, String)]): ujson.Value =
    answer(params).fold(
      code =>
        // the action and the module only: the other values may be the password
        val asked =
          params.collect { case (k @ ("action" | "list" | "prop" | "meta"), v) => s"$k=$v" }
        throw CrawlError(s"HTTP $code for ${asked.mkString("&")}")
      ,
      _.getOrElse(throw CrawlError("the reply is not JSON"))
    )

  /** The answer's JSON, also of a status other than a success when it holds errors (a module may
    * answer a bad value with 400, as `cspreport` does); none for a success in a module's own format
    * (a feed); the status otherwise.
    */
  private def answer(params: Seq[(String, String)]): Either[Int, Option[ujson.Value]] =
    val form = params ++ ContainerSession.Format
    val response =
      try
        basicRequest
          .post(endpoint)
          .header("User-Agent", agent)
          .cookies(cookies.toSeq*)
          .body(form, StandardCharsets.UTF_8.name)
          .followRedirects(false)
          .response(asInputStreamAlways(Crawler.readLimited(_, CrawlLimits.Default.maxBodyBytes)))
          .send(backend)
      catch case e: SttpClientException => throw CrawlError(Crawler.unreachable(endpoint, e))
    keep(response)
    val json =
      try Some(ujson.read(response.body))
      catch case _: Exception => None
    json match
      case Some(value) if response.code.isSuccess                      => Right(Some(value))
      case Some(value) if ContainerSession.firstError(value).isDefined => Right(Some(value))
      case _ if response.code.isSuccess                                => Right(None)
      case _                                                           => Left(response.code.code)

  private def keep(response: Response[?]): Unit =
    response.cookies.foreach {
      case Right(cookie) => cookies.update(cookie.name, cookie.value)
      case Left(_)       => ()
    }

object ContainerSession:
  private val Format = Seq("format" -> "json", "formatversion" -> "2", "errorformat" -> "raw")
  private val ReturnUrl = "http://localhost/"
  private val FeedFormat = "feedformat"
  private val Csrf = "csrf"
  private val QueryPrefix = "query+"
  private val Page = "Main Page"
  private val Var = "</?var>".r

  /** The answer's first error, its parameters read as names: a list's items, a plain string, a
    * `plaintext` text; `<var>` taken off; none for a number.
    */
  private[codegen] def firstError(answer: ujson.Value): Option[ProbeError] =
    for
      errors <- answer.objOpt.flatMap(_.get("errors")).flatMap(_.arrOpt)
      error <- errors.headOption.flatMap(_.objOpt)
    yield ProbeError(
      error.get("code").flatMap(_.strOpt).getOrElse(""),
      error.get("key").flatMap(_.strOpt).getOrElse(""),
      error.get("params").flatMap(_.arrOpt).toVector.flatten.map(names)
    )

  private def names(value: ujson.Value): Vector[String] =
    value match
      case ujson.Str(s)      => Vector(Var.replaceAllIn(s, ""))
      case ujson.Arr(items)  => items.toVector.flatMap(names)
      case ujson.Obj(fields) =>
        fields.get("list").orElse(fields.get("plaintext")).toVector.flatMap(names)
      case _ => Vector.empty
