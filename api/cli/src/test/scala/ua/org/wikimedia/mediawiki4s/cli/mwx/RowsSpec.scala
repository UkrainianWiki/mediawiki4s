package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.io.IOException

import scala.collection.mutable

import org.scalatest.EitherValues
import org.scalatest.OptionValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.capabilities.Effect
import sttp.client4.Backend
import sttp.client4.GenericRequest
import sttp.client4.Response
import sttp.client4.wrappers.DelegateBackend
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.ApiError
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ApiRuntime
import ua.org.wikimedia.mediawiki4s.api.Continuation
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.RetryPolicy
import ua.org.wikimedia.mediawiki4s.cli.StopSignal
import ua.org.wikimedia.mediawiki4s.testkit.Reply
import ua.org.wikimedia.mediawiki4s.testkit.ScriptedBackend
import ua.org.wikimedia.mediawiki4s.testkit.Step
import ua.org.wikimedia.mediawiki4s.testkit.TestWiki
import ua.org.wikimedia.mediawiki4s.testkit.VirtualTime

class RowsSpec extends AnyFlatSpec with Matchers with EitherValues with OptionValues:

  private given ApiRuntime[Identity] = VirtualTime[Identity]

  /** No retries: a failure is the read's at once, and no retry notice is logged. */
  private val OneAttempt = RetryPolicy(maxAttempts = 1)

  private def query(params: (String, ParamValue)*): ApiRequest =
    ApiRequest("query", params.toVector)

  private def single(value: String) = ParamValue.Single(value)

  private val allPages = query("list" -> single("allpages"))

  /** A backend that calls `after` once each answer is back. */
  private final class AfterEach(delegate: Backend[Identity], after: () => Unit)
      extends DelegateBackend[Identity, Any](delegate)
      with Backend[Identity]:
    def send[T](request: GenericRequest[T, Any & Effect[Identity]]): Response[T] =
      val response = delegate.send(request)
      after()
      response

  "Rows.mode" should "read the items of one list module" in {
    Rows.mode(allPages, raw = false) shouldBe RowMode.ListItems("allpages")
  }

  it should "read the pages of a generator or a page set" in {
    val generator = query("generator" -> single("allpages"), "prop" -> single("info"))
    Rows.mode(generator, raw = false) shouldBe RowMode.Pages
    Rows.mode(query("titles" -> single("A")), raw = false) shouldBe RowMode.Pages
    Rows.mode(query("pageids" -> single("1")), raw = false) shouldBe RowMode.Pages
    Rows.mode(query("revids" -> single("1")), raw = false) shouldBe RowMode.Pages
    Rows.mode(query("titles" -> single("A"), "list" -> single("allpages")), raw = false) shouldBe
      RowMode.Pages
  }

  it should "read whole responses for another action, --raw, several lists or none" in {
    Rows.mode(ApiRequest("parse", Vector("page" -> single("A"))), raw = false) shouldBe
      RowMode.Responses
    Rows.mode(allPages, raw = true) shouldBe RowMode.Responses
    Rows.mode(
      query("list" -> ParamValue.Multi(Vector("allpages", "allusers"))),
      raw = false
    ) shouldBe
      RowMode.Responses
    Rows.mode(query("list" -> single("allpages|allusers")), raw = false) shouldBe RowMode.Responses
    Rows.mode(query("meta" -> single("siteinfo")), raw = false) shouldBe RowMode.Responses
  }

  /** What a read gave: its rows and how it ended. */
  private final case class Read(
      rows: Vector[ujson.Value],
      ended: Either[(Throwable, ResumeToken), Option[ResumeToken]]
  )

  private def read(
      backend: Backend[Identity],
      request: ApiRequest,
      extent: Extent,
      resume: Option[ResumeToken] = None,
      stop: StopSignal = StopSignal(),
      onRow: ujson.Value => Unit = _ => ()
  ): Read =
    val rows = mutable.ArrayBuffer.empty[ujson.Value]
    val wiki = Wiki[Identity](TestWiki.config.copy(retry = OneAttempt), backend)
    val mode = Rows.mode(request, raw = false)
    val ended = Rows.read(
      wiki,
      request,
      mode,
      extent,
      resume,
      readOf(request),
      stop,
      row => { rows += row; onRow(row) }
    )
    Read(rows.toVector, ended)

  private def readOf(request: ApiRequest): ResumeToken.Read =
    TestReads.anonymous(request, Rows.mode(request, raw = false), Set.empty)

  /** The token of `request`'s read at `continue`, `skip` rows given. */
  private def at(continue: ujson.Obj, skip: Int, request: ApiRequest = allPages): ResumeToken =
    readOf(request).at(
      Option.when(continue.value.nonEmpty)(
        Continuation(continue.value.iterator.map((key, value) => key -> value.str).toMap)
      ),
      skip
    )

  private def items(range: Range): String =
    range.map(n => s"""{"pageid":$n,"title":"P$n"}""").mkString("[", ",", "]")

  private def listAnswer(range: Range, continue: Option[String]): Reply =
    val next = continue.fold("")(c => s""""continue":{"apcontinue":"$c","continue":"-||"},""")
    Reply.json(s"""{$next"batchcomplete":true,"query":{"allpages":${items(range)}}}""")

  private def listStep(reply: Reply, continue: Option[String] = None): Step =
    val keys = continue.toSeq.flatMap(c => Seq("apcontinue" -> c, "continue" -> "-||"))
    Step.api((Seq("action" -> "query", "list" -> "allpages") ++ keys)*)(reply)

  private def titles(read: Read): Vector[String] = read.rows.map(_("title").str)

  "Rows.read" should "stop after --rows inside an answer with the token of that answer" in {
    val backend = ScriptedBackend.sync(listStep(listAnswer(1 to 5, Some("P6"))))
    val got = read(backend, allPages, Extent.Rows(3))
    backend.assertExhausted()
    titles(got) shouldBe Vector("P1", "P2", "P3")
    got.ended.value.value shouldBe at(ujson.Obj(), 3)
  }

  it should "resume a token by asking its answer again, skipping its rows, then go on" in {
    val backend = ScriptedBackend.sync(
      listStep(listAnswer(1 to 5, Some("P6"))),
      listStep(listAnswer(6 to 7, None), Some("P6"))
    )
    val got = read(backend, allPages, Extent.All, Some(at(ujson.Obj(), 3)))
    backend.assertExhausted()
    titles(got) shouldBe Vector("P4", "P5", "P6", "P7")
    got.ended.value shouldBe None
  }

  it should "resume a token with continue keys" in {
    val backend = ScriptedBackend.sync(listStep(listAnswer(6 to 7, None), Some("P6")))
    val token = at(ujson.Obj("apcontinue" -> "P6", "continue" -> "-||"), 1)
    titles(read(backend, allPages, Extent.All, Some(token))) shouldBe Vector("P7")
    backend.assertExhausted()
  }

  it should "read the first answer by default, with the token of the next request" in {
    val backend = ScriptedBackend.sync(listStep(listAnswer(1 to 2, Some("P3"))))
    val got = read(backend, allPages, Extent.FirstAnswer)
    backend.assertExhausted()
    titles(got) shouldBe Vector("P1", "P2")
    got.ended.value.value shouldBe
      at(ujson.Obj("apcontinue" -> "P3", "continue" -> "-||"), 0)
  }

  it should "give no token when --rows ends with the last answer" in {
    val backend = ScriptedBackend.sync(listStep(listAnswer(1 to 2, None)))
    read(backend, allPages, Extent.Rows(2)).ended.value shouldBe None
  }

  it should "give the next request's token when --rows ends with an answer that is not the last" in {
    val backend = ScriptedBackend.sync(listStep(listAnswer(1 to 2, Some("P3"))))
    read(backend, allPages, Extent.Rows(2)).ended.value.value shouldBe
      at(ujson.Obj("apcontinue" -> "P3", "continue" -> "-||"), 0)
  }

  it should "stop before the next request once a stop is requested, with its token" in {
    val stop = StopSignal()
    val backend = ScriptedBackend.sync(listStep(listAnswer(1 to 2, Some("P3"))))
    val got = read(backend, allPages, Extent.All, stop = stop, onRow = _ => stop.requestStop())
    backend.assertExhausted()
    titles(got) shouldBe Vector("P1", "P2")
    got.ended.value.value shouldBe
      at(ujson.Obj("apcontinue" -> "P3", "continue" -> "-||"), 0)
  }

  it should "return a failure with the token of the request that failed, the rows kept" in {
    val error = """{"errors":[{"code":"internal_api_error","text":"Broken.","module":"main"}]}"""
    val backend = ScriptedBackend.sync(
      listStep(listAnswer(1 to 2, Some("P3"))),
      listStep(Reply.json(error), Some("P3"))
    )
    val got = read(backend, allPages, Extent.All)
    backend.assertExhausted()
    titles(got) shouldBe Vector("P1", "P2")
    got.ended.left.value match
      case (failure, token) =>
        failure shouldBe a[ApiError]
        token shouldBe at(ujson.Obj("apcontinue" -> "P3", "continue" -> "-||"), 0)
  }

  it should "return a transport failure of the first request with the token it resumed" in {
    val backend = ScriptedBackend.sync(
      listStep(Reply.fail(IOException("connection reset")), Some("P6"))
    )
    val token = at(ujson.Obj("apcontinue" -> "P6", "continue" -> "-||"), 1)
    read(backend, allPages, Extent.All, Some(token)).ended.left.value match
      case (_, failed) => failed shouldBe token
  }

  private val generator =
    query("generator" -> single("allpages"), "prop" -> single("revisions|imageinfo"))

  private def generatorStep(reply: Reply, continue: (String, String)*): Step =
    Step.api(
      (Seq(
        "action" -> "query",
        "generator" -> "allpages",
        "prop" -> "revisions|imageinfo"
      ) ++ continue)*
    )(reply)

  it should "merge a page whose props span the responses of one batch into one row" in {
    val first =
      """{"continue":{"iistart":"x","continue":"gapcontinue||revisions"},"query":{"pages":[""" +
        """{"pageid":1,"ns":6,"title":"File:A","revisions":[{"revid":10}]},""" +
        """{"ns":0,"title":"Gone","missing":true}]}}"""
    val second =
      """{"batchcomplete":true,"query":{"pages":[""" +
        """{"pageid":1,"ns":6,"title":"File:A","imageinfo":[{"size":5}]},""" +
        """{"ns":0,"title":"Other gone","missing":true}]}}"""
    val backend = ScriptedBackend.sync(
      generatorStep(Reply.json(first)),
      generatorStep(Reply.json(second), "iistart" -> "x", "continue" -> "gapcontinue||revisions")
    )
    val got = read(backend, generator, Extent.All)
    backend.assertExhausted()
    got.rows shouldBe Vector(
      ujson.read(
        """{"pageid":1,"ns":6,"title":"File:A","revisions":[{"revid":10}],"imageinfo":[{"size":5}]}"""
      ),
      ujson.read("""{"ns":0,"title":"Gone","missing":true}"""),
      ujson.read("""{"ns":0,"title":"Other gone","missing":true}""")
    )
    got.ended.value shouldBe None
  }

  it should "concatenate a page's rows of one prop across the responses of a batch" in {
    val first =
      """{"continue":{"rvcontinue":"11","continue":"||"},"query":{"pages":[""" +
        """{"pageid":1,"title":"A","revisions":[{"revid":10}]}]}}"""
    val second =
      """{"batchcomplete":true,"query":{"pages":[""" +
        """{"pageid":1,"title":"A","revisions":[{"revid":11}]}]}}"""
    val backend = ScriptedBackend.sync(
      generatorStep(Reply.json(first)),
      generatorStep(Reply.json(second), "rvcontinue" -> "11", "continue" -> "||")
    )
    read(backend, generator, Extent.All).rows shouldBe Vector(
      ujson.read("""{"pageid":1,"title":"A","revisions":[{"revid":10},{"revid":11}]}""")
    )
  }

  it should "count a batch as one answer, its token the batch's first request" in {
    val first =
      """{"continue":{"rvcontinue":"11","continue":"||"},"query":{"pages":[""" +
        """{"pageid":1,"title":"A"},{"pageid":2,"title":"B"}]}}"""
    val second =
      """{"batchcomplete":true,"continue":{"gapcontinue":"C","continue":"gapcontinue||"},""" +
        """"query":{"pages":[{"pageid":2,"title":"B","revisions":[{"revid":20}]}]}}"""
    val backend = ScriptedBackend.sync(
      generatorStep(Reply.json(first)),
      generatorStep(Reply.json(second), "rvcontinue" -> "11", "continue" -> "||")
    )
    val cut = read(backend, generator, Extent.Rows(1))
    titles(cut) shouldBe Vector("A")
    cut.ended.value.value shouldBe at(ujson.Obj(), 1, generator)
  }

  it should "stop inside a batch with the token of its first request, nothing of it given" in {
    val stop = StopSignal()
    val first =
      """{"continue":{"rvcontinue":"11","continue":"||"},"query":{"pages":[""" +
        """{"pageid":1,"title":"A"}]}}"""
    val scripted = ScriptedBackend.sync(generatorStep(Reply.json(first)))
    val got =
      read(AfterEach(scripted, () => stop.requestStop()), generator, Extent.All, stop = stop)
    scripted.assertExhausted()
    got.rows shouldBe empty
    got.ended.value.value shouldBe at(ujson.Obj(), 0, generator)
  }

  it should "merge a missing title that every response of a batch repeats into one row" in {
    val first =
      """{"continue":{"rvcontinue":"11","continue":"||"},"query":{"pages":[""" +
        """{"pageid":1,"title":"A","revisions":[{"revid":10}]},""" +
        """{"ns":0,"title":"Gone","missing":true}]}}"""
    val second =
      """{"batchcomplete":true,"query":{"pages":[""" +
        """{"pageid":1,"title":"A","revisions":[{"revid":11}]},""" +
        """{"ns":0,"title":"Gone","missing":true}]}}"""
    val backend = ScriptedBackend.sync(
      generatorStep(Reply.json(first)),
      generatorStep(Reply.json(second), "rvcontinue" -> "11", "continue" -> "||")
    )
    read(backend, generator, Extent.All).rows shouldBe Vector(
      ujson.read("""{"pageid":1,"title":"A","revisions":[{"revid":10},{"revid":11}]}"""),
      ujson.read("""{"ns":0,"title":"Gone","missing":true}""")
    )
  }

  it should "resume a token cut inside a batch with no row twice and none lost" in {
    val first =
      """{"continue":{"rvcontinue":"11","continue":"||"},"query":{"pages":[""" +
        """{"pageid":1,"title":"A","revisions":[{"revid":10}]},""" +
        """{"pageid":2,"title":"B"},{"pageid":3,"title":"C"}]}}"""
    val second =
      """{"batchcomplete":true,"continue":{"gapcontinue":"D","continue":"gapcontinue||"},""" +
        """"query":{"pages":[{"pageid":2,"title":"B","revisions":[{"revid":20}]}]}}"""
    val third = """{"batchcomplete":true,"query":{"pages":[{"pageid":4,"title":"D"}]}}"""
    def batchSteps: Vector[Step] = Vector(
      generatorStep(Reply.json(first)),
      generatorStep(Reply.json(second), "rvcontinue" -> "11", "continue" -> "||")
    )
    val whole = read(ScriptedBackend.sync(batchSteps :+ thirdStep(third)*), generator, Extent.All)
    val cutBackend = ScriptedBackend.sync(batchSteps*)
    val cut = read(cutBackend, generator, Extent.Rows(2))
    cutBackend.assertExhausted()
    val token = cut.ended.value.value
    token shouldBe at(ujson.Obj(), 2, generator)
    val restBackend = ScriptedBackend.sync(batchSteps :+ thirdStep(third)*)
    val rest =
      read(restBackend, generator, Extent.All, Some(ResumeToken.decode(token.encode).value))
    restBackend.assertExhausted()
    cut.rows ++ rest.rows shouldBe whole.rows
    titles(whole) shouldBe Vector("A", "B", "C", "D")
  }

  private def thirdStep(body: String): Step =
    generatorStep(Reply.json(body), "gapcontinue" -> "D", "continue" -> "gapcontinue||")
