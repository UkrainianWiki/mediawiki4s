package ua.org.wikimedia.mediawiki4s.bots.ui

import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class GuardSpec extends AnyFlatSpec with Matchers:

  private val token = "0123456789abcdef0123456789abcdef"
  private val port = 4321
  private val own = Some("127.0.0.1:4321")

  private def bodyText(body: Vector[Byte]): String = String(body.toArray, UTF_8)

  private def bytes(text: String): Vector[Byte] = text.getBytes(UTF_8).toVector

  /** Routes that answer with what reached them, and only a POST under `count`; every path takes
    * every method but `count`.
    */
  private val echo: Routes = new Routes:
    def apply(request: Request): Response =
      if request.path == Vector("count") && request.method == Method.Get then
        Response.refused(405, "post only")
      else
        Response.refused(
          200,
          s"${request.method.toString} ${request.path.mkString("|")} ${bodyText(request.body)}"
        )
    def allowed(path: Vector[String]): Vector[Method] =
      if path == Vector("count") then Vector(Method.Post) else Method.values.toVector

  private val checks = Guard(token, port, echo)

  /** The guard's answer to a request whose body is `body`. */
  private def guard(method: String, path: String, host: Option[String], body: String): Response =
    checks(method, path, host, None, Right(bytes(body)))

  private def text(response: Response): String = String(response.body, UTF_8)

  "Guard" should "answer 404 without the token" in {
    for path <- Vector("/", "", "/count", s"/x/$token/") do
      guard("GET", path, own, "").status shouldBe 404
  }

  it should "answer 404 for a wrong token" in {
    val wrong = Vector("f" * 32, token.dropRight(1), token + "0", token.toUpperCase)
    for other <- wrong do guard("GET", s"/$other/", own, "").status shouldBe 404
  }

  it should "answer 404 for an empty first segment or the token percent-encoded" in {
    val encoded = token.map(c => f"%%${c.toInt}%02X").mkString
    // The token starts with 0, which is %30.
    for path <- Vector(s"//$token/", s"/$encoded/", s"/%30${token.drop(1)}/") do
      guard("GET", path, own, "").status shouldBe 404
  }

  it should "answer 421 for another Host" in {
    val others = Vector(
      Some("evil.example:4321"),
      Some("localhost:4321"),
      Some("127.0.0.1"),
      Some("127.0.0.1:4322"),
      Some("127.0.0.1:80"),
      None
    )
    for host <- others do guard("GET", s"/$token/", host, "").status shouldBe 421
  }

  it should "answer 404 without the token whatever the Host is" in {
    guard("GET", "/", Some("evil.example:4321"), "").status shouldBe 404
  }

  it should "answer 405 for a method other than GET, POST or PUT" in {
    for method <- Vector("DELETE", "HEAD", "OPTIONS", "get", "put") do
      val refused = guard(method, s"/$token/", own, "")
      refused.status shouldBe 405
      refused.headers shouldBe Vector("Allow" -> "GET, POST, PUT")
  }

  it should "answer another method with the methods the routes give for the path, else 404" in {
    val posted = new Routes:
      def apply(request: Request): Response = echo(request)
      def allowed(path: Vector[String]): Vector[Method] =
        if path == Vector("count") then Vector(Method.Post) else Vector.empty
    val guard = Guard(token, port, posted)
    val refused = guard("DELETE", s"/$token/count", own, None, Right(Vector.empty))
    refused.status shouldBe 405
    refused.headers shouldBe Vector("Allow" -> "POST")
    guard("DELETE", s"/$token/nothing", own, None, Right(Vector.empty)).status shouldBe 404
  }

  it should "pass on the routes' 405 for a GET of a route that is only posted" in {
    guard("GET", s"/$token/count", own, "").status shouldBe 405
  }

  it should "give the routes the path after the token" in {
    text(guard("GET", s"/$token/", own, "")) shouldBe "Get  "
    text(guard("GET", s"/$token/assets/page.css", own, "")) shouldBe
      "Get assets|page.css "
  }

  it should "send a GET of the token without its closing slash to the address with it" in {
    // The page's addresses are relative, so they resolve under the token only after the slash.
    val response = guard("GET", s"/$token", own, "")
    response.status shouldBe 303
    response.headers shouldBe Vector("Location" -> s"/$token/")
  }

  it should "answer 404 for a POST or a PUT of the token without its closing slash" in {
    guard("POST", s"/$token", own, "a=b").status shouldBe 404
    guard("PUT", s"/$token", own, "a=b").status shouldBe 404
  }

  it should "check the Host before sending anything elsewhere" in {
    guard("GET", s"/$token", Some("evil.example:4321"), "").status shouldBe 421
  }

  it should "decode each segment of the path, with + staying a plus" in {
    text(guard("GET", s"/$token/a%2Fb/c+d/%C3%A9", own, "")) shouldBe "Get a/b|c+d|é "
  }

  it should "answer 400 for a path with a malformed escape or bytes that are not UTF-8" in {
    guard("GET", s"/$token/a%2", own, "").status shouldBe 400
    guard("GET", s"/$token/%FF", own, "").status shouldBe 400
  }

  /** The request the routes got from a guard over them, `None` when it answered by itself. */
  private def sent(
      method: String,
      path: String,
      contentType: Option[String],
      body: Vector[Byte]
  ): Option[Request] =
    val reached = AtomicReference(Option.empty[Request])
    val recording = new Routes:
      def apply(request: Request): Response =
        reached.set(Some(request))
        echo(request)
      def allowed(path: Vector[String]): Vector[Method] = echo.allowed(path)
    Guard(token, port, recording)(method, path, own, contentType, Right(body)): Unit
    reached.get

  it should "give the routes the body's bytes and its content type as they came" in {
    val body = bytes("{\"reason\":\"причина\"}")
    for (wire, method) <- Vector("POST" -> Method.Post, "PUT" -> Method.Put) do
      sent(wire, s"/$token/api/x", Some("application/json"), body) shouldBe
        Some(Request(method, Vector("api", "x"), own, Some("application/json"), body))
  }

  it should "give the routes a body as it came, escapes and bytes that are not UTF-8 too" in {
    val body = bytes("a=%E") :+ 0xff.toByte
    sent("POST", s"/$token/count", None, body).map(_.body) shouldBe Some(body)
  }

  it should "not read the body of a GET" in {
    sent("GET", s"/$token/", None, bytes("a=b")).map(_.body) shouldBe Some(Vector.empty)
  }

  it should "not read the body without the token, for another Host or method or path" in {
    val reads = AtomicInteger()
    def body: Either[Response, Vector[Byte]] =
      reads.incrementAndGet()
      Left(Response.refused(413, "the form is too large"))
    def answered(method: String, path: String, host: Option[String]): Int =
      checks(method, path, host, None, body).status
    val elsewhere = Some("evil.example:4321")
    for method <- Vector("POST", "PUT") do
      answered(method, "/", own) shouldBe 404
      answered(method, s"/${"f" * 32}/count", own) shouldBe 404
      answered(method, s"/$token/count", elsewhere) shouldBe 421
      answered(method, s"/$token/a%2", own) shouldBe 400
      answered(method, s"/$token", own) shouldBe 404
    answered("DELETE", s"/$token/count", own) shouldBe 405
    answered("GET", s"/$token/", own) shouldBe 200
    reads.get shouldBe 0
    // A guarded POST or PUT reads it, and a body refused stays refused.
    answered("POST", s"/$token/count", own) shouldBe 413
    answered("PUT", s"/$token/count", own) shouldBe 413
    reads.get shouldBe 2
  }

  "A response" should "name the methods an address takes" in {
    def said(methods: Method*) = text(Response.notAllowed(methods*))
    said(Method.Get) shouldBe "this address takes only GET"
    said(Method.Get, Method.Post) shouldBe "this address takes only GET and POST"
    said(Method.values.toVector*) shouldBe "this address takes only GET, POST and PUT"
  }

  it should "carry its content type" in {
    val page = Response.html(200, "<p>é</p>")
    page.contentType shouldBe "text/html; charset=utf-8"
    text(page) shouldBe "<p>é</p>"
    val json = Response.json(409, "{\"why\":\"é\"}")
    json.status shouldBe 409
    json.contentType shouldBe "application/json; charset=utf-8"
    text(json) shouldBe "{\"why\":\"é\"}"
    Response.asset("text/css", Array.emptyByteArray).status shouldBe 200
    Response.refused(404, "no").contentType shouldBe "text/plain; charset=utf-8"
  }
