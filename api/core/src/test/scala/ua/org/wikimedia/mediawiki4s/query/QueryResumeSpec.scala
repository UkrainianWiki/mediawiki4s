package ua.org.wikimedia.mediawiki4s.query

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.{Continuation, ParamValue, WikiMark}
import ua.org.wikimedia.mediawiki4s.testkit.*
import sttp.shared.Identity

/** The consumer's view: store `continuation.params`, build everything again on another `Wiki` of
  * the same address.
  */
class QueryResumeSpec extends AnyFlatSpec with Matchers:

  private val Key = QueryRun.ChunkKey
  private val numbered = (1 to 120).map(i => s"T$i")

  private def q(pairs: (String, String)*)(reply: Reply): Step =
    Step.api(("action" -> "query") +: pairs*)(reply)

  private def pagesReply(titles: Seq[String]): Reply =
    Reply.json(QueryTestKit.pagesJson(titles))

  private def setup(steps: Step*): (ScriptedBackend[Identity], Wiki[Identity]) =
    val backend = ScriptedBackend.sync(steps*)
    (backend, Wiki(TestWiki.config, backend))

  private val alphaParams = Seq("prop" -> "alpha", "alphax" -> "1")

  private def titlesStep(titles: Seq[String]) =
    q(alphaParams :+ ("titles" -> titles.mkString("|"))*)(pagesReply(titles))

  private def noReservedKey(backend: ScriptedBackend[Identity]) =
    backend.sent.foreach(_.params.keySet should contain noneOf (Key, WikiMark.Key))

  "A stored continuation" should "resume a batched title query in a fresh pager" in {
    val (backend1, wiki1) = setup(titlesStep(numbered.take(50)))
    val first = wiki1.query
      .titles(numbered.map(PageTitle(_)))
      .prop(QueryTestKit.counter("alpha"))
      .batches
      .step(None)
    val saved: Map[String, String] = first.next.get.params
    saved shouldBe Map(Key -> "50", WikiMark.Key -> "https://example.org/w/api.php")
    backend1.assertExhausted()
    noReservedKey(backend1)

    val (backend2, wiki2) =
      setup(titlesStep(numbered.slice(50, 100)), titlesStep(numbered.drop(100)))
    val pager =
      wiki2.query.titles(numbered.map(PageTitle(_))).prop(QueryTestKit.counter("alpha")).batches
    val second = pager.step(Some(Continuation(saved)))
    second.items.head.pages.flatMap(_.title) shouldBe numbered.slice(50, 100)
    val third = pager.step(second.next)
    third.items.head.pages.flatMap(_.title) shouldBe numbered.drop(100)
    third.next shouldBe None
    backend2.assertExhausted()
    noReservedKey(backend2)
  }

  it should "resume a generator query" in {
    val gen = Seq("generator" -> "categorymembers", "gcmtitle" -> "Category:Example")
    val reply = Reply.json(
      """{"continue":{"gcmcontinue":"page|4142|7","continue":"gcmcontinue||"},""" +
        """"batchcomplete":true,"query":{"pages":[{"pageid":1,"ns":0,"title":"Example A"}]}}"""
    )
    val module = ListModule.generator(
      "categorymembers",
      Vector("cmtitle" -> ParamValue.Single("Category:Example"))
    )(_("title").str)
    val (backend1, wiki1) = setup(q(gen ++ alphaParams*)(reply))
    val first = wiki1.query.generator(module).prop(QueryTestKit.counter("alpha")).batches.step(None)
    val saved = first.next.get.params
    saved should contain("gcmcontinue" -> "page|4142|7")
    noReservedKey(backend1)

    val (backend2, wiki2) = setup(
      q(
        gen ++ alphaParams ++ Seq("gcmcontinue" -> "page|4142|7", "continue" -> "gcmcontinue||")*
      )(pagesReply(Seq("Example B")))
    )
    val second =
      wiki2.query
        .generator(module)
        .prop(QueryTestKit.counter("alpha"))
        .batches
        .step(Some(Continuation(saved)))
    second.items.head.pages.flatMap(_.title) shouldBe Vector("Example B")
    second.next shouldBe None
    backend2.assertExhausted()
    noReservedKey(backend2)
  }
