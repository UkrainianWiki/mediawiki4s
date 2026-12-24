package ua.org.wikimedia.mediawiki4s

import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}
import scala.util.Try

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.capabilities.Effect
import sttp.client4.{Backend, DefaultSyncBackend, GenericRequest, Response, StringBody}
import sttp.client4.wrappers.DelegateBackend
import sttp.model.HeaderNames
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}

/** The two repairs against the disposable wiki. `badtoken`: the first csrf token the wiki hands out
  * is replaced by a stale one on its way back, so the first edit is refused and the session must
  * fetch a new token and send the edit again. A lost session: the first edit goes out without its
  * `Cookie` header, so the wiki sees no session and the session must log in again and send the edit
  * again. No assertion compares, prints or interpolates a token or a cookie.
  */
class RepairContainerSpec extends AnyFlatSpec with Matchers:

  /** Counts the csrf token requests and replaces the answer to the first by a stale token. */
  private final class TamperOnce(delegate: Backend[Identity] = DefaultSyncBackend())
      extends DelegateBackend[Identity, Any](delegate)
      with Backend[Identity]:
    private val fetches = new AtomicInteger(0)

    def csrfFetches: Int = fetches.get

    def send[T](request: GenericRequest[T, Any & Effect[Identity]]): Response[T] =
      val response = delegate.send(request)
      if !request.uri.toString.contains("type=csrf") then response
      else if fetches.incrementAndGet() > 1 then response
      else
        response.body match
          case _: String => response.copy(body = TamperOnce.Stale.asInstanceOf[T])
          case _         => response

  private object TamperOnce:
    val Stale = """{"batchcomplete":true,"query":{"tokens":{"csrftoken":"stale+\\"}}}"""

  "badtoken" should "be repaired against a real wiki" taggedAs Container in {
    val tamper = TamperOnce()
    val wiki = ContainerWiki.loggedIn(tamper)
    val edit = ApiRequest(
      "edit",
      Vector("title" -> Single(ContainerWiki.uniqueTitle("Repair").value), "text" -> Single("x")),
      write = true,
      token = Some("csrf")
    )
    wiki.request(edit).body("edit")("result").str shouldBe "Success"
    tamper.csrfFetches shouldBe 2
  }

  /** Sends the first `action=edit` without its `Cookie` header, as if the session had expired on
    * the wiki; counts the edits and the logins sent and keeps the error code the wiki answered that
    * edit with.
    */
  private final class DropCookieOnce(delegate: Backend[Identity] = DefaultSyncBackend())
      extends DelegateBackend[Identity, Any](delegate)
      with Backend[Identity]:
    private val edits = new AtomicInteger(0)
    private val logins = new AtomicInteger(0)
    private val code = AtomicReference(Option.empty[String])

    /** The first error code of the answer to the edit sent without cookies. */
    def droppedAnswer: Option[String] = code.get

    def editsSent: Int = edits.get
    def loginsSent: Int = logins.get

    def send[T](request: GenericRequest[T, Any & Effect[Identity]]): Response[T] =
      val action = request.body match
        case StringBody(body, _, _) => body.split('&').find(_.startsWith("action=")).getOrElse("")
        case _                      => ""
      if action == "action=login" then logins.incrementAndGet()
      if action == "action=edit" && edits.incrementAndGet() == 1 then
        val response =
          delegate.send(request.withHeaders(request.headers.filterNot(_.is(HeaderNames.Cookie))))
        val answered = response.body match
          case body: String =>
            Try(ujson.read(body)("errors")(0)("code").str).toOption
          case _ => None
        code.set(answered)
        response
      else delegate.send(request)

  "a lost session" should "be repaired against a real wiki: one new login, the edit saved once" taggedAs Container in {
    val drop = DropCookieOnce()
    val wiki = ContainerWiki.loggedIn(drop)
    val title = ContainerWiki.uniqueTitle("Lost")
    val edit = ApiRequest(
      "edit",
      Vector("title" -> Single(title.value), "text" -> Single("x")),
      write = true,
      token = Some("csrf")
    )
    wiki.request(edit).body("edit")("result").str shouldBe "Success"
    // The wiki checks the assertion before the token: the session is lost, not the token.
    drop.droppedAnswer shouldBe Some("assertuserfailed")
    (drop.loginsSent, drop.editsSent) shouldBe (2, 2)
    val revisions = wiki
      .request(
        ApiRequest(
          "query",
          "prop" -> Multi(Seq("revisions")),
          "titles" -> Single(title.value),
          "rvprop" -> Multi(Seq("ids")),
          "rvlimit" -> Single("max")
        )
      )
      .body("query")("pages")(0)("revisions")
      .arr
    revisions should have size 1
  }
