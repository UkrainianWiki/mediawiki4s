package ua.org.wikimedia.mediawiki4s.oracle

import java.util.concurrent.atomic.AtomicLong

import scala.concurrent.duration.Duration

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.Backend
import sttp.client4.GenericRequest
import sttp.client4.Response
import sttp.client4.testing.BackendStub
import sttp.client4.testing.ResponseStub
import sttp.client4.testing.StubBody
import sttp.model.StatusCode
import sttp.monad.IdentityMonad
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.oracle.scan.{ExchangeLog, Layer, SeedAttempts}
import ua.org.wikimedia.mediawiki4s.testkit.TestWiki

/** The real [[Seeder]] under [[SeedAttempts.tolerant]], offline: a wiki that saves every edit but
  * those of one title, and refuses everything else, so that every other step fails at once.
  */
class TolerantSeederSpec extends AnyFlatSpec with Matchers:

  private val Run = "1700000000-abcd"
  private val Prefix = s"Oracle $Run/"
  private val Ordinary = s"${Prefix}Ordinary"
  private val Creation = s"${Prefix}Creation"

  /** Answers by the request's parameters: a token, a page that does not exist yet, a saved edit
    * (refused as protected for `refused`), and the code `unscripted` for anything else.
    */
  private final class Responder(refused: String):
    private val revisions = AtomicLong(0)

    val backend: Backend[Identity] =
      BackendStub[Identity](IdentityMonad).whenAnyRequest.thenRespondF(
        (request: GenericRequest[?, ?]) => answer(request)
      )

    private def answer(request: GenericRequest[?, ?]): Response[StubBody] =
      val params = ExchangeLog.params(request).toMap
      def has(name: String, value: String): Boolean =
        params.get(name).exists(_.split('|').contains(value))
      val body =
        if has("meta", "tokens") then ujson.Obj("query" -> ujson.Obj("tokens" -> tokens))
        else if has("prop", "revisions") && params.contains("titles") then missing(params("titles"))
        else if has("action", "edit") && params.get("title").contains(refused) then protectedPage
        else if has("action", "edit") then saved(params.getOrElse("title", ""))
        else unscripted
      ResponseStub
        .adjust(ujson.write(body), StatusCode.Ok, Nil)
        .copy(request = request.onlyMetadata)

    private val tokens = ujson.Obj("csrftoken" -> "+\\")

    private def missing(title: String): ujson.Value =
      ujson.Obj(
        "batchcomplete" -> true,
        "query" -> ujson.Obj(
          "pages" -> ujson.Arr(ujson.Obj("ns" -> 0, "title" -> title, "missing" -> true))
        )
      )

    private def saved(title: String): ujson.Value =
      val id = revisions.incrementAndGet()
      ujson.Obj(
        "edit" -> ujson.Obj(
          "new" -> true,
          "result" -> "Success",
          "pageid" -> id.toDouble,
          "title" -> title,
          "contentmodel" -> "wikitext",
          "oldrevid" -> 0,
          "newrevid" -> id.toDouble,
          "newtimestamp" -> "2026-01-02T03:04:05Z"
        )
      )

    private def error(code: String, text: String, module: String): ujson.Value =
      ujson.Obj(
        "errors" -> ujson.Arr(ujson.Obj("code" -> code, "text" -> text, "module" -> module))
      )

    private val protectedPage = error("protectedpage", "This page has been protected.", "edit")
    private val unscripted = error("unscripted", "Not answered offline.", "main")

  private lazy val seeded: Seeded =
    val log = ExchangeLog(Responder(Ordinary).backend)
    val config = TestWiki.config.copy(anonymousWrites = true, writeInterval = Duration.Zero)
    def wiki() = Wiki(config, log)
    Seeder(wiki(), wiki(), wiki(), wiki(), wiki(), wiki(), wiki(), SeedAttempts.tolerant(log))
      .seed(Run)

  "A tolerant seeding" should "record the gap of a state whose first write fails" in {
    val gap = seeded.gaps.find(_.step == Catalogue.OrdinaryPage.name)
    gap.map(_.states) shouldBe Some(Vector(Catalogue.OrdinaryPage))
    gap.map(_.layer) shouldBe Some(Layer.Write)
    gap.flatMap(_.code) shouldBe Some("protectedpage")
    gap.flatMap(_.exchange).flatMap(_.params.toMap.get("title")) shouldBe Some(Ordinary)
    seeded.titles.get(Ordinary) shouldBe None
  }

  it should "still seed the states after it" in {
    seeded.titles.get(Creation) shouldBe Some(Catalogue.Creation)
    seeded.revisions.values.toSet should contain(Catalogue.Creation)
    seeded.gaps.map(_.step) should not contain Catalogue.Creation.name
  }

  it should "name a state's log step after the state" in {
    val logs = seeded.gaps.filter(_.step == s"${Catalogue.Creation.name} logs")
    logs.map(_.states) shouldBe Vector(Vector(Catalogue.Creation))
    logs.flatMap(_.code) shouldBe Vector("unscripted")
  }

  it should "skip the shared steps that fail, and keep the names without an account" in {
    seeded.gaps.map(_.step) should contain allOf (
      Seeder.PurgeLinksStep,
      Seeder.AwaitPurgeStep,
      Seeder.AwaitIndexStep,
      Seeder.ChangesStep
    )
    seeded.users.get(s"Oracle $Run nobody") shouldBe Some(Catalogue.MissingUser)
  }
