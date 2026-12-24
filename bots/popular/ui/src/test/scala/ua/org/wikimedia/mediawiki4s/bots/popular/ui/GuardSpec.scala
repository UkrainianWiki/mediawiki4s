package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.atomic.AtomicInteger

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class GuardSpec extends AnyFlatSpec with Matchers:

  private val token = "0123456789abcdef0123456789abcdef"
  private val port = 4321
  private val own = Some("127.0.0.1:4321")

  /** Routes that answer with what reached them, and only a POST under `count`; every path takes
    * both methods but `count`.
    */
  private val echo: Routes = new Routes:
    def apply(request: Request): Response =
      if request.path == Vector("count") && request.method == Method.Get then
        Response.refused(405, "post only")
      else
        Response.refused(
          200,
          s"${request.method.toString} ${request.path.mkString("|")} ${request.fields.toString}"
        )
    def allowed(path: Vector[String]): Vector[Method] =
      if path == Vector("count") then Vector(Method.Post) else Method.values.toVector

  private val checks = Guard(token, port, echo)

  /** The guard's answer to a request whose body is `body`. */
  private def guard(method: String, path: String, host: Option[String], body: String): Response =
    checks(method, path, host, Right(body))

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

  it should "answer 405 for a method other than GET or POST" in {
    for method <- Vector("PUT", "DELETE", "HEAD", "OPTIONS", "get") do
      val refused = guard(method, s"/$token/", own, "")
      refused.status shouldBe 405
      refused.headers shouldBe Vector("Allow" -> "GET, POST")
  }

  it should "answer another method with the methods the routes give for the path, else 404" in {
    val posted = new Routes:
      def apply(request: Request): Response = echo(request)
      def allowed(path: Vector[String]): Vector[Method] =
        if path == Vector("count") then Vector(Method.Post) else Vector.empty
    val guard = Guard(token, port, posted)
    val refused = guard("PUT", s"/$token/count", own, Right(""))
    refused.status shouldBe 405
    refused.headers shouldBe Vector("Allow" -> "POST")
    guard("PUT", s"/$token/nothing", own, Right("")).status shouldBe 404
  }

  it should "pass on the routes' 405 for a GET of a route that is only posted" in {
    guard("GET", s"/$token/count", own, "").status shouldBe 405
  }

  it should "give the routes the path after the token" in {
    text(guard("GET", s"/$token/", own, "")) shouldBe "Get  Vector()"
    text(guard("GET", s"/$token/assets/page.css", own, "")) shouldBe
      "Get assets|page.css Vector()"
  }

  it should "send a GET of the token without its closing slash to the address with it" in {
    // The page's addresses are relative, so they resolve under the token only after the slash.
    val response = guard("GET", s"/$token", own, "")
    response.status shouldBe 303
    response.headers shouldBe Vector("Location" -> s"/$token/")
  }

  it should "answer 404 for a POST of the token without its closing slash" in {
    guard("POST", s"/$token", own, "a=b").status shouldBe 404
  }

  it should "check the Host before sending anything elsewhere" in {
    guard("GET", s"/$token", Some("evil.example:4321"), "").status shouldBe 421
  }

  it should "decode each segment of the path, with + staying a plus" in {
    text(guard("GET", s"/$token/a%2Fb/c+d/%C3%A9", own, "")) shouldBe "Get a/b|c+d|é Vector()"
  }

  it should "answer 400 for a path with a malformed escape or bytes that are not UTF-8" in {
    guard("GET", s"/$token/a%2", own, "").status shouldBe 400
    guard("GET", s"/$token/%FF", own, "").status shouldBe 400
  }

  it should "give the routes a POST's fields" in {
    text(guard("POST", s"/$token/count", own, "a=1&b=x+y")) shouldBe
      "Post count Vector((a,1), (b,x y))"
  }

  it should "answer 400 with the form's reason for a body that is not urlencoded" in {
    val response = guard("POST", s"/$token/count", own, "a=%E")
    response.status shouldBe 400
    text(response) shouldBe "the form has a malformed % escape"
  }

  it should "not read the body of a GET" in {
    text(guard("GET", s"/$token/", own, "a=%E")) shouldBe "Get  Vector()"
  }

  it should "check the token, the Host and the method before it reads the body" in {
    val reads = AtomicInteger()
    def body: Either[Response, String] =
      reads.incrementAndGet()
      Left(Response.refused(413, "the form is too large"))
    checks("POST", "/", own, body).status shouldBe 404
    checks("POST", s"/$token/count", Some("evil.example:4321"), body).status shouldBe 421
    checks("PUT", s"/$token/count", own, body).status shouldBe 405
    checks("POST", s"/$token", own, body).status shouldBe 404
    checks("GET", s"/$token/", own, body).status shouldBe 200
    reads.get shouldBe 0
    // A guarded POST reads it, and a body refused stays refused.
    checks("POST", s"/$token/count", own, body).status shouldBe 413
    reads.get shouldBe 1
  }

  "A request" should "give the first value of a field as sent" in {
    val request = Request(Method.Post, Vector.empty, own, Vector("a" -> " x ", "a" -> "y"))
    request.field("a") shouldBe Some(" x ")
    request.field("b") shouldBe None
  }

  "A response" should "carry its content type" in {
    val page = Response.page(200, html"<p>${"é"}</p>")
    page.contentType shouldBe "text/html; charset=utf-8"
    text(page) shouldBe "<p>é</p>"
    Response.asset("text/css", Array.emptyByteArray).status shouldBe 200
    Response.refused(404, "no").contentType shouldBe "text/plain; charset=utf-8"
  }
