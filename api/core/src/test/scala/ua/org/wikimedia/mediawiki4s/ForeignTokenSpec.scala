package ua.org.wikimedia.mediawiki4s

import scala.concurrent.duration.*
import scala.concurrent.{Await, ExecutionContext, Future}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.UriContext
import sttp.model.Uri
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.modules.AllPages
import ua.org.wikimedia.mediawiki4s.query.{QueryRun, QueryTestKit}
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** A continuation of every pager of a `Wiki`, given to another `Wiki`. */
class ForeignTokenSpec extends AnyFlatSpec with Matchers:

  private given ExecutionContext = ExecutionContext.global

  private val Address = "https://example.org/w/api.php"
  private val OtherAddress = "https://de.example.org/w/api.php"
  private val Timeout = 10.seconds

  private def configOf(endpoint: Uri): WikiConfig = TestWiki.config.copy(endpoint = endpoint)
  private val other = configOf(uri"https://de.example.org/w/api.php")
  private val respelled = configOf(uri"https://EXAMPLE.org:443/w/api.php")

  private val names = (1 to 51).map(i => s"T$i")
  private val titles = names.map(PageTitle(_))

  /** A pager with the requests of its first step and of the step after it. */
  private final case class Case(
      name: String,
      pager: Wiki[Identity] => Pager[Identity, ?],
      first: Step,
      second: Step
  )

  private def q(pairs: (String, String)*)(reply: Reply): Step =
    Step.api(("action" -> "query") +: pairs*)(reply)

  private def titlesStep(some: Seq[String]): Step =
    q("titles" -> some.mkString("|"))(Reply.json(QueryTestKit.pagesJson(some)))

  private val textParams = Seq(
    "prop" -> "revisions",
    "rvprop" -> "content|ids|timestamp",
    "rvslots" -> "main"
  )

  private def textsStep(some: Seq[String]): Step =
    val pages = some.zipWithIndex.map { (title, i) =>
      ujson.Obj(
        "pageid" -> (i + 1),
        "ns" -> 0,
        "title" -> title,
        "revisions" -> ujson.Arr(
          ujson.Obj(
            "revid" -> (i + 101),
            "parentid" -> 0,
            "timestamp" -> "2026-01-01T00:00:00Z",
            "slots" -> ujson.Obj(
              "main" -> ujson.Obj(
                "contentmodel" -> "wikitext",
                "contentformat" -> "text/x-wiki",
                "content" -> "text"
              )
            )
          )
        )
      )
    }
    val body = ujson.Obj("batchcomplete" -> true, "query" -> ujson.Obj("pages" -> pages))
    q(textParams :+ ("titles" -> some.mkString("|"))*)(Reply.json(ujson.write(body)))

  private val position = Map("apcontinue" -> "B", "continue" -> "-||")

  private def listed(next: Map[String, String]): Reply =
    val body = ujson.Obj(
      "batchcomplete" -> true,
      "query" -> ujson.Obj(
        "allpages" -> ujson.Arr(ujson.Obj("pageid" -> 1, "ns" -> 0, "title" -> "A"))
      )
    )
    if next.nonEmpty then
      body("continue") = ujson.Obj.from(next.map((key, value) => key -> ujson.Str(value)))
    Reply.json(ujson.write(body))

  private val listParams = Seq("list" -> "allpages", "aplimit" -> "max")
  private val firstList = q(listParams*)(listed(position))
  private val secondList = q(listParams ++ position*)(listed(Map.empty))

  private val rawRequest = ApiRequest(
    "query",
    Vector(
      "list" -> ParamValue.Single("allpages"),
      "aplimit" -> ParamValue.Single("max")
    )
  )

  private val (some, rest) = names.splitAt(50)

  private val cases = Vector(
    Case("batches", _.query.titles(titles).batches, titlesStep(some), titlesStep(rest)),
    Case("pages", _.query.titles(titles).pages, titlesStep(some), titlesStep(rest)),
    Case("fragments", _.query.titles(titles).fragments, titlesStep(some), titlesStep(rest)),
    Case("a typed list", _.pager(AllPages()), firstList, secondList),
    Case("a raw request", _.pager(rawRequest), firstList, secondList),
    Case("pages.texts", _.pages.texts(titles), textsStep(some), textsStep(rest)),
    Case("a mapped list", _.pager(AllPages()).map(identity), firstList, secondList)
  )

  /** The continuation that the first step of `of` leaves on `example.org`. */
  private def tokenOf(of: Case): Continuation =
    val backend = ScriptedBackend.sync(of.first)
    val next = of.pager(Wiki(TestWiki.config, backend)).step(None).next
    backend.assertExhausted()
    next.getOrElse(fail("the first step left no continuation"))

  private def each(check: Case => Any): Unit =
    cases.foreach(of => withClue(s"${of.name}: ")(check(of)))

  "A token" should "name its wiki, from every pager" in each { of =>
    tokenOf(of).params(WikiMark.Key) shouldBe Address
  }

  it should "resume on another Wiki of the same address, also spelled another way" in each { of =>
    for config <- Seq(TestWiki.config, respelled) do
      val backend = ScriptedBackend.sync(of.second)
      val batch = of.pager(Wiki(config, backend)).step(Some(tokenOf(of)))
      batch.items should not be empty
      batch.next shouldBe None
      backend.assertExhausted()
  }

  it should "be refused by another wiki, which is sent nothing" in each { of =>
    val backend = ScriptedBackend.sync()
    val pager = of.pager(Wiki(other, backend))
    intercept[IllegalArgumentException](pager.step(Some(tokenOf(of)))).getMessage should (
      include(WikiMark.Key) and include(Address) and include(OtherAddress)
    )
    backend.sent shouldBe empty
  }

  it should "be refused inside F" in {
    val token = Some(WikiMark(TestWiki.config.endpoint).marked(Continuation(position)))
    val backend = ScriptedBackend.future()
    val wiki = Wiki(other, backend)
    val steps: Seq[Future[Batch[?]]] = Seq(
      wiki.pager(AllPages()).step(token),
      wiki.pager(rawRequest).step(token),
      wiki.query.titles(titles).batches.step(token),
      wiki.pages.texts(titles).step(token)
    )
    for step <- steps do
      intercept[IllegalArgumentException](Await.result(step, Timeout)).getMessage should
        include(WikiMark.Key)
    backend.sent shouldBe empty
  }

  it should "be refused as another wiki's also when its position is malformed" in {
    val token = WikiMark(other.endpoint).marked(Continuation(Map(QueryRun.ChunkKey -> "x")))
    val backend = ScriptedBackend.sync()
    val pager = Wiki(TestWiki.config, backend).query.titles(titles).batches
    intercept[IllegalArgumentException](pager.step(Some(token))).getMessage should
      include("de.example.org")
    backend.sent shouldBe empty
  }

  it should "never send its key" in each { of =>
    val backend = ScriptedBackend.sync(of.first, of.second)
    of.pager(Wiki(TestWiki.config, backend)).all should not be empty
    backend.assertExhausted()
    backend.sent.foreach(_.params.keySet should not contain WikiMark.Key)
  }

  "A continuation without the key" should "resume" in {
    val backend = ScriptedBackend.sync(secondList)
    val pager = Wiki(TestWiki.config, backend).pager(AllPages())
    pager.step(Some(Continuation(position))).items should have size 1
    backend.assertExhausted()
  }

  it should "fail with DecodeError when the answer does not advance" in {
    val backend = ScriptedBackend.sync(q(listParams ++ position*)(listed(position)))
    val pager = Wiki(TestWiki.config, backend).pager(AllPages())
    a[DecodeError] should be thrownBy pager.step(Some(Continuation(position)))
    backend.sent should have size 1
  }

  "A list whose answers do not advance" should "fail with DecodeError on its second step" in {
    val backend = ScriptedBackend.sync(firstList, q(listParams ++ position*)(listed(position)))
    a[DecodeError] should be thrownBy Wiki(TestWiki.config, backend).pager(AllPages()).all
    backend.sent should have size 2
  }

  it should "fail so too when its continue object is empty" in {
    val stuck = q(listParams*)(Reply.json("""{"continue":{},"query":{"allpages":[]}}"""))
    val backend = ScriptedBackend.sync(stuck, stuck)
    a[DecodeError] should be thrownBy Wiki(TestWiki.config, backend).pager(AllPages()).all
    backend.sent should have size 2
  }

  "An answer's continuation" should "stay the server's, without the key" in {
    val backend = ScriptedBackend.sync(firstList)
    val batch = Wiki(TestWiki.config, backend).pager(rawRequest).step(None)
    batch.items.map(_.continuation.map(_.params)) shouldBe Vector(Some(position))
    batch.next.map(_.params) shouldBe Some(position + (WikiMark.Key -> Address))
  }
