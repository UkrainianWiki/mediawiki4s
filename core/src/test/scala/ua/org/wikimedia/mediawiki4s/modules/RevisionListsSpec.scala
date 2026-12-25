package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.{ApiError, Wiki, WikiError}
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ApiResponse, PagedCall}
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.model.{PageRevisions, SearchAnswer}
import ua.org.wikimedia.mediawiki4s.testkit.*

import java.time.Instant
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.UserName

/** `AllRevisions`, `Revisions.historyWithPage` and `Search.answers`, with `PagedCall.posted`. */
class RevisionListsSpec extends AnyFlatSpec with Matchers:

  private def at(text: String) = Instant.parse(text)

  private def response(json: String): ApiResponse = ApiResponse(ujson.read(json), Nil, None, true)

  private val rows = Revisions.ids ++ Revisions.timestamp

  "AllRevisions" should "group each answer's revisions by page and follow arvcontinue" in {
    val list = Seq(
      "action" -> "query",
      "list" -> "allrevisions",
      "arvprop" -> "ids|timestamp",
      "arvstart" -> "2026-12-01T00:00:00Z",
      "arvdir" -> "newer",
      "arvlimit" -> "max"
    )
    val first =
      """{"continue":{"arvcontinue":"20261202000000|103","continue":"-||"},"query":{"allrevisions":[""" +
        """{"pageid":11,"ns":0,"title":"Example","revisions":[{"revid":101,"parentid":0,"timestamp":"2026-12-01T01:00:00Z"},{"revid":102,"parentid":101,"timestamp":"2026-12-01T02:00:00Z"}]},""" +
        """{"pageid":12,"ns":2,"title":"User:ExampleUser","revisions":[{"revid":103,"parentid":0,"timestamp":"2026-12-01T03:00:00Z"}]}]}}"""
    val second =
      """{"batchcomplete":true,"query":{"allrevisions":[{"pageid":11,"ns":0,"title":"Example","revisions":[{"revid":104,"parentid":102,"timestamp":"2026-12-02T00:00:00Z"}]}]}}"""
    val backend = ScriptedBackend.sync(
      Step.api(list*)(Reply.json(first)),
      Step.api(list ++ Seq("arvcontinue" -> "20261202000000|103", "continue" -> "-||")*)(
        Reply.json(second)
      )
    )
    val params = AllRevisionsParams()
      .start(at("2026-12-01T00:00:00Z"))
      .dir(AllRevisionsParams.Dir.Newer)
    val pages = Wiki(TestWiki.config, backend).pager(AllRevisions(rows, params)).all
    pages.map(p => (p.pageId, p.ns, p.title, p.revisions.map(_.revid))) shouldBe Vector(
      (PageId(11), Namespace.Main, "Example", Vector(RevisionId(101), RevisionId(102))),
      (PageId(12), Namespace.User, "User:ExampleUser", Vector(RevisionId(103))),
      (PageId(11), Namespace.Main, "Example", Vector(RevisionId(104)))
    )
    pages.head.revisions.head.parentid shouldBe None
    backend.assertExhausted()
  }

  it should "send arvslots=main with content, and a generator without the selection" in {
    AllRevisions(Revisions.ids ++ Revisions.content).params.toMap.get("arvslots") shouldBe
      Some(Multi(Seq("main")))
    AllRevisions
      .byUser(UserName("ExampleUser"), Revisions.content)
      .generatorParams
      .map(_(0)) shouldBe
      Vector("generator", "garvuser", "garvlimit")
  }

  "Revisions.historyWithPageById" should "give each answer with the page it belongs to" in {
    val history = Seq(
      "action" -> "query",
      "prop" -> "revisions",
      "pageids" -> "11",
      "rvprop" -> "ids|timestamp",
      "rvdir" -> "newer",
      "rvlimit" -> "max"
    )
    val first =
      """{"continue":{"rvcontinue":"20261201020000|102","continue":"||"},"query":{"pages":[{"pageid":11,"ns":0,"title":"Example","revisions":[{"revid":101,"parentid":0,"timestamp":"2026-12-01T01:00:00Z"}]}]}}"""
    val second =
      """{"batchcomplete":true,"query":{"pages":[{"pageid":11,"ns":0,"title":"Example","revisions":[{"revid":102,"parentid":101,"timestamp":"2026-12-01T02:00:00Z"}]}]}}"""
    val backend = ScriptedBackend.sync(
      Step.api(history*)(Reply.json(first)),
      Step.api(history ++ Seq("rvcontinue" -> "20261201020000|102", "continue" -> "||")*)(
        Reply.json(second)
      )
    )
    val call =
      Revisions.historyWithPageById(
        PageId(11L),
        rows,
        RevisionsParams().dir(RevisionsParams.Dir.Newer)
      )
    Wiki(TestWiki.config, backend)
      .pager(call)
      .all
      .map(p => (p.title, p.revisions.map(_.revid))) shouldBe
      Vector(("Example", Vector(RevisionId(101))), ("Example", Vector(RevisionId(102))))
    backend.assertExhausted()
  }

  it should "give nothing for a special page, which has no history" in {
    val special = response(
      """{"query":{"pages":[{"ns":-1,"title":"Special:Version","special":true}]}}"""
    )
    Revisions
      .historyWithPage(PageTitle("Special:Version"), rows)
      .decodeBatch(special) shouldBe Vector.empty
  }

  it should "give nothing for a missing page, and a page whose rows are filtered out without rows" in {
    val missing = response("""{"query":{"pages":[{"pageid":11,"missing":true}]}}""")
    Revisions.historyWithPageById(PageId(11L), rows).decodeBatch(missing) shouldBe Vector.empty
    val filtered = response(
      """{"query":{"pages":[{"pageid":11,"ns":0,"title":"Example"}]}}"""
    )
    Revisions.historyWithPage(PageTitle("Example"), rows).decodeBatch(filtered) shouldBe
      Vector(PageRevisions(PageId(11L), Namespace.Main, PageTitle("Example"), Vector.empty))
  }

  "Search.answers" should "give each answer with the engine's count, posted when asked" in {
    val search = Seq(
      "action" -> "query",
      "list" -> "search",
      "srprop" -> "",
      "srsearch" -> "\"example phrase\"",
      "srlimit" -> "max"
    )
    val first =
      """{"continue":{"sroffset":2,"continue":"-||"},"warnings":[{"code":"truncatedresult","text":"x","module":"result"}],""" +
        """"query":{"searchinfo":{"totalhits":3,"approximate_totalhits":true},"search":[{"ns":0,"title":"A","pageid":1},{"ns":0,"title":"B","pageid":2}]}}"""
    val second =
      """{"batchcomplete":true,"query":{"searchinfo":{"totalhits":3},"search":[{"ns":0,"title":"C","pageid":3}]}}"""
    val backend = ScriptedBackend.sync(
      Step.api(search*)(Reply.json(first)),
      Step.api(search ++ Seq("sroffset" -> "2", "continue" -> "-||")*)(Reply.json(second))
    )
    val answers = Wiki(TestWiki.config, backend)
      .pager(Search.answers("\"example phrase\"", Search.page).posted)
      .all
    answers.map(a => (a.hits.map(_.title), a.totalHits, a.approximate, a.truncated)) shouldBe
      Vector((Vector("A", "B"), Some(3L), true, true), (Vector("C"), Some(3L), false, false))
    backend.sent.map(_.method) shouldBe Vector("POST", "POST")
    backend.assertExhausted()
  }

  it should "read an answer without searchinfo as no count, and refuse info without totalhits" in {
    Search.answers("x", Search.page).decodeBatch(response("""{"query":{"search":[]}}""")) shouldBe
      Vector(SearchAnswer(Vector.empty, None, false, false))
    val params = SearchParams("x").info(SearchParams.Info.Suggestion)
    the[IllegalArgumentException] thrownBy Search.answers(Search.page, params).request should
      have message "srinfo must name totalhits for Search.answers"
  }

  "Search.answers" should "accept srinfo in MediaWiki's U+001F form, and refuse it without totalhits" in {
    val alt = "\u001f"
    val form = SearchParams("x").param("srinfo", Single(s"${alt}totalhits${alt}suggestion"))
    Search.answers(Search.page, form).request.params.toMap.get("srinfo") shouldBe
      Some(Single(s"${alt}totalhits${alt}suggestion"))
    val without = SearchParams("x").param("srinfo", Single(s"${alt}suggestion${alt}rewrittenquery"))
    an[IllegalArgumentException] should be thrownBy Search.answers(Search.page, without).request
  }

  "BindingSupport.valuesOf" should "read a multi-value as MediaWiki's ParamValidator does" in {
    val alt = "\u001f"
    BindingSupport.valuesOf(Single("a|b")) shouldBe Seq("a", "b")
    BindingSupport.valuesOf(Single(s"${alt}a|b${alt}c")) shouldBe Seq("a|b", "c")
    BindingSupport.valuesOf(Single("")) shouldBe Seq.empty
    BindingSupport.valuesOf(Single(alt)) shouldBe Seq.empty
    BindingSupport.valuesOf(Multi(Seq("a", "b"))) shouldBe Seq("a", "b")
  }

  "PagedCall.posted" should "keep the call's decoding and its error mapping" in {
    val unavailable = ModuleUnavailable("query+example")
    val call = new PagedCall[Int]:
      def request: ApiRequest = ApiRequest("query")
      def decodeBatch(response: ApiResponse): Vector[Int] = Vector(1)
      override def mapError(error: WikiError): WikiError = unavailable
    val posted = call.posted
    (posted.request.post, call.request.post) shouldBe (true, false)
    posted.decodeBatch(response("{}")) shouldBe Vector(1)
    posted.mapError(ApiError("badvalue", "x")) shouldBe unavailable
  }
