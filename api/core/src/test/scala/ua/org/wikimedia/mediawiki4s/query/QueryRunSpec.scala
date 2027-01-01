package ua.org.wikimedia.mediawiki4s.query

import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.concurrent.{Await, ExecutionContext}
import scala.concurrent.duration.*
import scala.compiletime.testing.typeCheckErrors
import ua.org.wikimedia.mediawiki4s.{ApiError, DecodeError, Wiki}
import ua.org.wikimedia.mediawiki4s.api.{Continuation, ParamValue, WikiMark}
import ua.org.wikimedia.mediawiki4s.modules.{ImageInfo, Info, ModuleUnavailable, Revisions}
import ua.org.wikimedia.mediawiki4s.testkit.*
import sttp.shared.Identity
import PageResult.*
import QueryTestKit.*
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}

class QueryRunSpec extends AnyFlatSpec with Matchers:

  private given ExecutionContext = ExecutionContext.global

  /** A query step: `action=query` plus `pairs`. */
  private def q(pairs: (String, String)*)(reply: Reply): Step =
    Step.api(("action" -> "query") +: pairs*)(reply)

  private def fixture(name: String): Reply = Reply.fixture("/query", name)

  private val ab = Seq("prop" -> "alpha|beta", "alphax" -> "1", "betax" -> "1")
  private val abTitles = ab :+ ("titles" -> "Example A|Example B")

  private def two(w: Wiki[Identity]) =
    w.query
      .titles(Seq(PageTitle("Example A"), PageTitle("Example B")))
      .prop(counter("alpha"))
      .prop(counter("beta"))

  private val three = Seq(
    q(abTitles*)(fixture("three_part1")),
    q(abTitles ++ Seq("betacontinue" -> "b1", "continue" -> "||alpha")*)(fixture("three_part2")),
    q(abTitles ++ Seq("betacontinue" -> "b2", "continue" -> "||alpha")*)(fixture("three_part3"))
  )

  private val allMissing = Seq(
    q("generator" -> "links", "gpllimit" -> "max", "prop" -> "alpha", "alphax" -> "1")(
      fixture("all_missing1")
    ),
    q(
      "generator" -> "links",
      "gpllimit" -> "max",
      "prop" -> "alpha",
      "alphax" -> "1",
      "gplcontinue" -> "1|0|Example_C",
      "continue" -> "gplcontinue||"
    )(fixture("all_missing2"))
  )

  private def setup(steps: Step*): (ScriptedBackend[Identity], Wiki[Identity]) =
    val backend = ScriptedBackend.sync(steps*)
    (backend, Wiki(TestWiki.config, backend))

  private def obj(pairs: (String, ujson.Value)*): ujson.Obj = ujson.Obj.from(pairs)

  private def answer(pages: Seq[ujson.Obj], continue: Option[ujson.Obj]): Reply =
    val status = continue.fold(obj("batchcomplete" -> true))(c => obj("continue" -> c))
    Reply.json(
      ujson.write(ujson.Obj.from(status.value ++ obj("query" -> obj("pages" -> pages)).value))
    )

  private val recordingTitles = Seq("prop" -> "recording")

  /** Page "A" in two answers: key `a` with a continuation, then key `b` with `batchcomplete`. */
  private def twoAnswers(module: Recording) =
    val page = obj("pageid" -> 1, "ns" -> 0, "title" -> "A")
    val (backend, wiki) = setup(
      q(recordingTitles :+ ("titles" -> "A")*)(
        answer(
          Seq(obj((page.value.toSeq :+ ("a" -> ujson.Num(1)))*)),
          Some(obj("rcontinue" -> "x", "continue" -> "||"))
        )
      ),
      q(recordingTitles ++ Seq("titles" -> "A", "rcontinue" -> "x", "continue" -> "||")*)(
        answer(Seq(obj((page.value.toSeq :+ ("b" -> ujson.Num(2)))*)), None)
      )
    )
    (backend, wiki.query.titles(Seq(PageTitle("A"))).prop(module))

  "pages" should "decode a found page once, from all the answers of its batch" in {
    val module = Recording()
    val (backend, query) = twoAnswers(module)
    val found = query.pages.all
    found.map(_.title) shouldBe Vector(Some("A"))
    module.decoded shouldBe Vector(
      obj("pageid" -> 1, "ns" -> 0, "title" -> "A", "a" -> 1, "b" -> 2)
    )
    module.sliced shouldBe empty
    backend.assertExhausted()
  }

  it should "decode only found pages" in {
    val module = Recording()
    val (backend, wiki) = setup(
      q(recordingTitles :+ ("titles" -> "A|B|C|Special:D")*)(
        answer(
          Seq(
            obj("pageid" -> 1, "ns" -> 0, "title" -> "A"),
            obj("ns" -> 0, "title" -> "B", "missing" -> true),
            obj("title" -> "C", "invalid" -> true),
            obj("ns" -> -1, "title" -> "Special:D", "special" -> true)
          ),
          None
        )
      )
    )
    wiki.query
      .titles(Seq(PageTitle("A"), PageTitle("B"), PageTitle("C"), PageTitle("Special:D")))
      .prop(module)
      .pages
      .all
      .map(_.title) shouldBe
      Vector(Some("A"), Some("B"), Some("C"), Some("Special:D"))
    module.decoded.map(_("title").str) shouldBe Vector("A")
    backend.assertExhausted()
  }

  it should "read a known page with decodeSlice" in {
    val module = Recording()
    val raw = obj("ns" -> 6, "title" -> "File:Shared.png", "missing" -> true, "known" -> true)
    val (backend, wiki) = setup(
      q(recordingTitles :+ ("titles" -> "File:Shared.png")*)(answer(Seq(raw), None))
    )
    wiki.query.titles(Seq(PageTitle("File:Shared.png"))).prop(module).pages.all shouldBe
      Vector(
        PageResult.Known(Namespace.File, PageTitle("File:Shared.png"), Tuple1(Ran.Sliced), raw)
      )
    module.decoded shouldBe empty
    backend.assertExhausted()
  }

  it should "fail the step inside F when decode fails at batchcomplete" in {
    val module = new Recording(_.value.get("title").contains(ujson.Str("A")))
    val (backend, wiki) = setup(
      q(recordingTitles :+ ("titles" -> "A")*)(
        answer(Seq(obj("pageid" -> 1, "ns" -> 0, "title" -> "A")), None)
      )
    )
    val error =
      intercept[DecodeError](wiki.query.titles(Seq(PageTitle("A"))).prop(module).pages.all)
    error.getMessage shouldBe "prop recording could not decode page \"A\", pageid 1: x is absent"
    backend.assertExhausted()
  }

  "fragments" should "give each answer's pages as PageFragments read with decodeSlice" in {
    val module = Recording()
    val (backend, query) = twoAnswers(module)
    query.fragments.all.map(_.page.title) shouldBe Vector(Some("A"), Some("A"))
    module.decoded shouldBe empty
    module.sliced.size shouldBe 2
    backend.assertExhausted()
  }

  it should "not compile where a PageResult is expected" in {
    val errors = typeCheckErrors(
      """val p: PageResult[Any, Any] = PageFragment(PageResult.Missing(None, None))"""
    )
    errors should not be empty
    val message = errors.map(_.message).mkString("\n")
    message should include("Found:")
    message should include("PageFragment")
    message should include("Required:")
    message should include("PageResult")
    typeCheckErrors(
      """val p: PageFragment[Any] = PageFragment(PageResult.Missing(None, None))"""
    ) shouldBe empty
  }

  it should "not read info.touched of a fragment's Found page as an Instant" in {
    // A fragment is one answer's piece: its info cells are Options, None where the answer did not
    // carry the field.
    val errors = typeCheckErrors(
      """def touched(w: Wiki[Identity]): Vector[Instant] =
        |  w.query.titles(Seq(PageTitle("A"))).prop(Info()).fragments.all.collect {
        |    case PageFragment(Found(_, _, _, props, _)) => props.info.touched
        |  }""".stripMargin
    )
    errors should not be empty
    val message = errors.map(_.message).mkString("\n")
    message should include("Option[java.time.Instant]")
    message should include("Required: java.time.Instant")
    typeCheckErrors(
      """def touched(w: Wiki[Identity]): Vector[Option[Instant]] =
        |  w.query.titles(Seq(PageTitle("A"))).prop(Info()).fragments.all.collect {
        |    case PageFragment(Found(_, _, _, props, _)) => props.info.touched
        |  }""".stripMargin
    ) shouldBe empty
  }

  "pages" should "merge a page that arrives in three fragments, one of them without the prop" in {
    val (backend, wiki) = setup(three*)
    val result = two(wiki).pages.all
    result.map(_.title) shouldBe Vector(Some("Example A"), Some("Example B"))
    result(0) match
      case Found(PageId(1L), Namespace.Main, PageTitle("Example A"), p, raw) =>
        (p.alpha, p.beta) shouldBe (Vector(1), Vector(10, 11))
        raw("beta").arr.map(_.num.toInt) shouldBe Seq(10, 11)
      case other => fail(s"not the found page A: $other")
    result(1) match
      case Found(PageId(2L), Namespace.Main, PageTitle("Example B"), p, _) =>
        (p.alpha, p.beta) shouldBe (Vector(2), Vector(20))
      case other => fail(s"not the found page B: $other")
    backend.assertExhausted()
  }

  "fragments" should "emit what each response holds" in {
    val (backend, wiki) = setup(three*)
    val f = two(wiki).fragments.all
    f should have size 6
    f(2) match
      case PageFragment(Found(PageId(1L), _, PageTitle("Example A"), p, _)) => p.beta shouldBe empty
      case other => fail(s"not page A of the second response: $other")
    backend.assertExhausted()
  }

  "batches" should "answer once for two spellings of one title" in {
    val (backend, wiki) = setup(
      q("prop" -> "alpha", "alphax" -> "1", "titles" -> "main Page|Main Page", "redirects" -> "")(
        fixture("normalized")
      )
    )
    val b = wiki.query
      .titles(Seq(PageTitle("main Page"), PageTitle("Main Page")))
      .redirects()
      .prop(counter("alpha"))
      .batches
      .all
    b should have size 1
    b.head.pages.map(_.title) shouldBe Vector(Some(PageTitle("Example Home")))
    b.head.titles.resolve(PageTitle("main Page")) shouldBe PageTitle("Example Home")
    b.head.titles.resolve(PageTitle("Main Page")) shouldBe PageTitle("Example Home")
    backend.assertExhausted()
  }

  "pages" should "report every page of an all-missing generator batch and go on" in {
    val (backend, wiki) = setup(allMissing*)
    wiki.query.generator(links).prop(counter("alpha")).pages.all shouldBe Vector(
      Missing(Some(PageTitle("Example A")), None),
      Missing(Some(PageTitle("Example B")), None),
      Missing(Some(PageTitle("Example C")), None)
    )
    backend.assertExhausted()
  }

  it should "batch 51 titles and report the one invalid title once" in {
    val input = (1 to 9).map(i => s"T$i") ++ Seq("Bad<Title") ++ (10 to 50).map(i => s"T$i")
    val (backend, wiki) = setup(
      q("titles" -> input.take(50).mkString("|"))(
        Reply.json(pagesJson(input.take(50).filterNot(_ == "Bad<Title"), Some("Bad<Title")))
      ),
      q("titles" -> "T50")(Reply.json(pagesJson(Seq("T50"))))
    )
    val r = wiki.query.titles(input.map(PageTitle(_))).pages.all
    r should have size 51
    r.count(_.isInstanceOf[Found[?]]) shouldBe 50
    r.collect { case i: Invalid => i } shouldBe Vector(
      Invalid(PageTitle("Bad<Title"), Some("bad title"))
    )
    backend.assertExhausted()
  }

  it should "give an invalid title without a reason None and not fail its batch" in {
    val (backend, wiki) = setup(
      q("titles" -> "Example A|Bad<Title")(
        Reply.json(
          """{"batchcomplete":true,"query":{"pages":[{"pageid":1,"ns":0,"title":"Example A"},""" +
            """{"title":"Bad<Title","invalid":true}]}}"""
        )
      )
    )
    val r = wiki.query.titles(Seq(PageTitle("Example A"), PageTitle("Bad<Title"))).pages.all
    r.map(_.title) shouldBe Vector(Some("Example A"), Some("Bad<Title"))
    r(1) shouldBe Invalid(PageTitle("Bad<Title"), None)
    backend.assertExhausted()
  }

  it should "request the next generator batch only when the first is used up" in {
    val (backend, wiki) = setup(allMissing*)
    wiki.query.generator(links).prop(counter("alpha")).pages.take(2) should have size 2
    backend.sent should have size 1
  }

  it should "fail with DecodeError when a continuation repeats inside a batch" in {
    val (backend, wiki) = setup(
      three(0),
      three(1),
      q(abTitles ++ Seq("betacontinue" -> "b2", "continue" -> "||alpha")*)(fixture("three_part2"))
    )
    intercept[DecodeError](two(wiki).pages.all).getMessage should include("did not advance")
    backend.sent should have size 3
  }

  "fragments" should "fail with DecodeError when a response repeats the continuation it was sent" in {
    val (backend, wiki) = setup(
      q(abTitles ++ Seq("betacontinue" -> "b1", "continue" -> "||alpha")*)(fixture("three_part1"))
    )
    val sent = Continuation(Map("betacontinue" -> "b1", "continue" -> "||alpha"))
    intercept[DecodeError](two(wiki).fragments.step(Some(sent))).getMessage should include(
      "did not advance"
    )
    backend.assertExhausted()
  }

  "pages" should "classify special, shared and interwiki results" in {
    val (backend, wiki) = setup(
      q(
        "prop" -> "alpha",
        "alphax" -> "1",
        "titles" -> "Special:Version|File:Shared.jpg|w:Example"
      )(fixture("mixed"))
    )
    val r = wiki.query
      .titles(
        Seq(PageTitle("Special:Version"), PageTitle("File:Shared.jpg"), PageTitle("w:Example"))
      )
      .prop(counter("alpha"))
      .pages
      .all
    r should have size 3
    r(0) shouldBe Special(PageTitle("Special:Version"))
    r(1) match
      case Known(Namespace.File, PageTitle("File:Shared.jpg"), p, _) => p.alpha shouldBe Vector(5)
      case other => fail(s"not the shared file: $other")
    r(2) shouldBe Interwiki(PageTitle("w:Example"), "w")
    backend.assertExhausted()
  }

  it should "keep missing page ids apart and treat a response without query as no pages" in {
    val (backend, wiki) = setup(
      q("pageids" -> "999999998|999999999")(Reply.fixture("/revisions", "missing_pageids")),
      q("titles" -> "A")(Reply.fixture("/revisions", "no_query"))
    )
    wiki.query.pageIds(Seq(PageId(999999998L), PageId(999999999L))).pages.all shouldBe Vector(
      Missing(None, Some(PageId(999999998L))),
      Missing(None, Some(PageId(999999999L)))
    )
    wiki.query.titles(Seq(PageTitle("A"))).pages.all shouldBe empty
    backend.assertExhausted()
  }

  it should "fail inside F without a page set, and send nothing for an empty one" in {
    val (backend, wiki) = setup()
    val p = wiki.query.prop(counter("alpha")).pages
    an[IllegalArgumentException] should be thrownBy p.all
    wiki.query.titles(Seq.empty[PageTitle]).pages.all shouldBe empty
    backend.sent shouldBe empty
    val future = Wiki(TestWiki.config, ScriptedBackend.future())
    val result = future.query.pages.all
    an[IllegalArgumentException] should be thrownBy Await.result(result, 5.seconds)
  }

  it should "turn a decoder failure into DecodeError and pass an API error through" in {
    val boom = new PropModule["boom", Int, Int]:
      def name: "boom" = "boom"
      def params: Vector[(String, ParamValue)] = Vector.empty
      def decode(page: ujson.Obj): Int = throw new IllegalStateException("no boom")
      def decodeSlice(page: ujson.Obj): Int = decode(page)
    val (backend, wiki) = setup(
      q("prop" -> "boom", "titles" -> "A")(Reply.json(pagesJson(Seq("A")))),
      q("titles" -> "A|B")(Reply.fixture("/errors", "invalidparammix"))
    )
    a[DecodeError] should be thrownBy wiki.query.titles(Seq(PageTitle("A"))).prop(boom).pages.all
    intercept[ApiError](
      wiki.query.titles(Seq(PageTitle("A"), PageTitle("B"))).pages.all
    ).code shouldBe
      "invalidparammix"
    backend.assertExhausted()
  }

  it should "carry the warnings of its responses" in {
    val (backend, wiki) = setup(
      q("titles" -> "A")(Reply.fixture("/warnings", "unrecognizedvalues"))
    )
    wiki.query.titles(Seq(PageTitle("A"))).batches.step(None).warnings.map(_.code) shouldBe
      List("unrecognizedvalues")
    backend.assertExhausted()
  }

  "titleMap" should "send the page set without props" in {
    val (backend, wiki) = setup(
      q("titles" -> "main Page|Main Page", "redirects" -> "")(fixture("normalized"))
    )
    wiki.query
      .titles(Seq(PageTitle("main Page"), PageTitle("Main Page")))
      .redirects()
      .prop(counter("alpha"))
      .titleMap
      .resolve(PageTitle("main Page")) shouldBe PageTitle("Example Home")
    backend.assertExhausted()
  }

  private val Key = QueryRun.ChunkKey

  /** What every continuation of `TestWiki.config`'s wiki holds. */
  private val OfThisWiki = WikiMark.Key -> "https://example.org/w/api.php"
  private val numbered = (1 to 120).map(i => s"T$i")
  private val numberedTitles = numbered.map(PageTitle(_))

  /** A response with the pages `titles` (page id = the number in the title) and `extra`. */
  private def numberedJson(
      titles: Seq[String],
      continue: Option[ujson.Obj] = None,
      alpha: Map[String, Int] = Map.empty
  ): Reply =
    val pages = titles.map { t =>
      val page = ujson.Obj("pageid" -> t.drop(1).toInt, "ns" -> 0, "title" -> t)
      alpha.get(t).foreach(a => page("alpha") = ujson.Arr(a))
      page
    }
    val body = continue.fold(ujson.Obj("batchcomplete" -> true))(c => ujson.Obj("continue" -> c))
    body("query") = ujson.Obj("pages" -> pages)
    Reply.json(ujson.write(body))

  private val alphaParams = Seq("prop" -> "alpha", "alphax" -> "1")

  "A continuation" should "hold the offset of the next chunk at a chunk boundary" in {
    val (backend, wiki) =
      setup(q("titles" -> numbered.take(50).mkString("|"))(numberedJson(numbered.take(50))))
    wiki.query.titles(numberedTitles.take(51)).batches.step(None).next.map(_.params) shouldBe
      Some(Map(Key -> "50", OfThisWiki))
    backend.assertExhausted()
  }

  // The limit is varied through a module's pageLimit: a first pager whose chunks hold 20 titles,
  // then an equal wire query whose chunks hold 50 (the multi-value limit), as when the limit grows.
  it should "resume from its offset when the chunk size has grown, skipping no title" in {
    val (backend1, wiki1) = setup(
      q(alphaParams :+ ("titles" -> numbered.take(20).mkString("|"))*)(
        numberedJson(numbered.take(20))
      )
    )
    val first =
      wiki1.query.titles(numberedTitles).prop(counter("alpha", Some(20))).batches.step(None)
    val saved = first.next.get.params
    saved shouldBe Map(Key -> "20", OfThisWiki)
    backend1.assertExhausted()
    val (backend2, wiki2) = setup(
      q(alphaParams :+ ("titles" -> numbered.slice(20, 70).mkString("|"))*)(
        numberedJson(numbered.slice(20, 70))
      )
    )
    val second =
      wiki2.query
        .titles(numberedTitles)
        .prop(counter("alpha"))
        .batches
        .step(Some(Continuation(saved)))
    second.items.head.pages.flatMap(_.title) shouldBe numberedTitles.slice(20, 70)
    second.next.map(_.params) shouldBe Some(Map(Key -> "70", OfThisWiki))
    backend2.assertExhausted()
  }

  it should "resume a chunk in progress with the same titles under another chunk size" in {
    val (backend, wiki) = setup(
      q(
        alphaParams ++ Seq(
          "titles" -> numbered.take(50).mkString("|"),
          "alphacontinue" -> "a1",
          "continue" -> "||"
        )*
      )(numberedJson(numbered.take(50)))
    )
    val token = Continuation(Map(Key -> "0:50", "alphacontinue" -> "a1", "continue" -> "||"))
    val step =
      wiki.query.titles(numberedTitles).prop(counter("alpha", Some(20))).batches.step(Some(token))
    step.items.head.pages should have size 50
    step.next.map(_.params) shouldBe Some(Map(Key -> "50", OfThisWiki))
    backend.assertExhausted()
  }

  it should "fail inside F for a malformed position and send nothing" in {
    val (backend, wiki) = setup()
    for value <- Seq("x", "-1", "9999", "0:0", "40:50", "0/bogus", "/partial") do
      val pager = wiki.query.titles(numberedTitles.take(51)).batches
      val e = intercept[IllegalArgumentException](pager.step(Some(Continuation(Map(Key -> value)))))
      e.getMessage should (include(Key) and include(value))
    for value <- Seq("0/bogus", "/partial", "0:0/partial", "0/partial/partial") do
      val pager = wiki.query.titles(numberedTitles.take(51)).fragments
      val e = intercept[IllegalArgumentException](pager.step(Some(Continuation(Map(Key -> value)))))
      e.getMessage should (include(Key) and include(value))
    backend.sent shouldBe empty
  }

  it should "resume a page-id set from its offset, on another Wiki of the same address" in {
    val ids = (1L to 51L).map(PageId(_))
    val (backend1, wiki1) =
      setup(q("pageids" -> (1 to 50).mkString("|"))(numberedJson(numbered.take(50))))
    val saved = wiki1.query.pageIds(ids).batches.step(None).next.get.params
    saved shouldBe Map(Key -> "50", OfThisWiki)
    backend1.assertExhausted()
    val (backend2, wiki2) = setup(q("pageids" -> "51")(numberedJson(Seq("T51"))))
    val resumed = wiki2.query.pageIds(ids).pages.step(Some(Continuation(saved))).items
    resumed.collect { case Found(id, _, _, _, _) => id } shouldBe Vector(PageId(51))
    backend2.assertExhausted()
  }

  "A continuation that fragments takes inside a batch" should "be marked and refused by pages and batches inside F" in {
    val (backend, wiki) = setup(three(0))
    val token = two(wiki).fragments.step(None).next.get
    token.params shouldBe
      Map("betacontinue" -> "b1", "continue" -> "||alpha", Key -> "0:2/partial", OfThisWiki)
    backend.assertExhausted()
    for pager <- Seq(two(wiki).pages, two(wiki).batches) do
      val e = intercept[IllegalArgumentException](pager.step(Some(token)))
      e.getMessage should (include(Key) and include("0:2/partial") and include("fragments only"))
    backend.sent should have size 1

    val generated = Continuation(Map("continue" -> "||alpha", Key -> "0/partial"))
    val gen = wiki.query.generator(links).prop(counter("alpha"))
    intercept[IllegalArgumentException](gen.pages.step(Some(generated))).getMessage should
      include("0/partial")
    backend.sent should have size 1
  }

  it should "resume fragments" in {
    val (backend, wiki) = setup(three(1), three(2))
    val token =
      Continuation(Map("betacontinue" -> "b1", "continue" -> "||alpha", Key -> "0:2/partial"))
    val second = two(wiki).fragments.step(Some(token))
    second.items.map(_.page.title) shouldBe Vector(Some("Example A"), Some("Example B"))
    second.next.map(_.params) shouldBe
      Some(Map("betacontinue" -> "b2", "continue" -> "||alpha", Key -> "0:2/partial", OfThisWiki))
    val third = two(wiki).fragments.step(second.next)
    third.items.collect { case PageFragment(Found(PageId(1L), _, _, p, _)) => p.beta } shouldBe
      Vector(Vector(11))
    third.next shouldBe None
    backend.assertExhausted()
  }

  "A continuation that fragments takes at a batch boundary" should "resume pages" in {
    val (backend1, wiki1) =
      setup(q("titles" -> numbered.take(50).mkString("|"))(numberedJson(numbered.take(50))))
    val explicit = wiki1.query.titles(numberedTitles.take(51)).fragments.step(None).next.get
    explicit.params shouldBe Map(Key -> "50", OfThisWiki)
    backend1.assertExhausted()
    val (backend2, wiki2) = setup(q("titles" -> "T51")(numberedJson(Seq("T51"))))
    wiki2.query
      .titles(numberedTitles.take(51))
      .pages
      .step(Some(explicit))
      .items
      .flatMap(_.title) shouldBe
      Vector("T51")
    backend2.assertExhausted()

    val (backend3, wiki3) = setup(allMissing*)
    val generated = wiki3.query.generator(links).prop(counter("alpha")).fragments.step(None).next
    generated.map(_.params.get(Key)) shouldBe Some(Some("0"))
    wiki3.query.generator(links).prop(counter("alpha")).pages.step(generated).items shouldBe
      Vector(Missing(Some(PageTitle("Example C")), None))
    backend3.assertExhausted()
  }

  "batches" should "give no batch for an empty explicit page set, sending nothing" in {
    val (backend, wiki) = setup()
    wiki.query.titles(Seq.empty[PageTitle]).batches.all shouldBe empty
    wiki.query.pageIds(Nil).prop(counter("alpha")).batches.step(None).items shouldBe empty
    backend.sent shouldBe empty
    backend.assertExhausted()
  }

  it should "reject a chunk size that overflows the page set, sending nothing" in {
    val (backend, wiki) = setup()
    val value = "1:2147483647"
    val pager = wiki.query.titles(numberedTitles.take(51)).batches
    val e = intercept[IllegalArgumentException](pager.step(Some(Continuation(Map(Key -> value)))))
    e.getMessage should (include(Key) and include(value))
    backend.sent shouldBe empty
  }

  "A chunk size below 1" should "fail inside F on every pager and in requests, sending nothing" in {
    val (backend, wiki) = setup()
    val query = wiki.query.titles(numberedTitles.take(3)).prop(counter("alpha", Some(0)))
    for pager <- Seq(query.batches, query.pages, query.fragments) do
      intercept[IllegalArgumentException](pager.step(None)).getMessage should include(
        "chunk size 0"
      )
    intercept[IllegalArgumentException](query.requests(50)).getMessage should include(
      "chunk size 0"
    )
    intercept[IllegalArgumentException](
      wiki.query.titles(numberedTitles.take(3)).requests(-1)
    ).getMessage should include("chunk size -1")
    backend.sent shouldBe empty
  }

  "pages" should "name the page whose decoding failed" in {
    val picky = new PropModule["picky", Int, Int]:
      def name: "picky" = "picky"
      def params: Vector[(String, ParamValue)] = Vector.empty
      def decode(page: ujson.Obj): Int =
        if page("title").str == "Example B" then throw new IllegalStateException("bad") else 0
      def decodeSlice(page: ujson.Obj): Int = decode(page)
    val titles = Seq("Example A", "Example B", "Example C")
    val (backend, wiki) =
      setup(q("prop" -> "picky", "titles" -> titles.mkString("|"))(Reply.json(pagesJson(titles))))
    val e =
      intercept[DecodeError](wiki.query.titles(titles.map(PageTitle(_))).prop(picky).pages.all)
    e.getMessage should (include("picky") and include("Example B") and not include "Example A")
    backend.assertExhausted()
  }

  "fragments" should "turn a slice decoder failure into DecodeError naming the module" in {
    val beta = counter("beta")
    val failing = new PropModule["beta", Vector[Int], Vector[Int]]:
      def name: "beta" = "beta"
      def params: Vector[(String, ParamValue)] = beta.params
      def decode(page: ujson.Obj): Vector[Int] = beta.decode(page)
      def decodeSlice(page: ujson.Obj): Vector[Int] = throw new IllegalStateException("no slice")
    val (backend, wiki) = setup(three.take(1)*)
    val query =
      wiki.query
        .titles(Seq(PageTitle("Example A"), PageTitle("Example B")))
        .prop(counter("alpha"))
        .prop(failing)
    intercept[DecodeError](query.fragments.step(None)).getMessage should
      (include("prop beta could not decode") and include("no slice"))
    backend.assertExhausted()
  }

  "pages" should "decode nothing with a module's slice decoder for a found page" in {
    val beta = counter("beta")
    val failing = new PropModule["beta", Vector[Int], Vector[Int]]:
      def name: "beta" = "beta"
      def params: Vector[(String, ParamValue)] = beta.params
      def decode(page: ujson.Obj): Vector[Int] = beta.decode(page)
      def decodeSlice(page: ujson.Obj): Vector[Int] = throw new IllegalStateException("no slice")
    val (backend, wiki) = setup(three*)
    val query =
      wiki.query
        .titles(Seq(PageTitle("Example A"), PageTitle("Example B")))
        .prop(counter("alpha"))
        .prop(failing)
    query.pages.all.map(_.title) shouldBe Vector(Some("Example A"), Some("Example B"))
    backend.assertExhausted()
  }

  it should "finish a chunk's prop continuation before the next chunk starts" in {
    val chunk = numbered.take(50)
    val titles = alphaParams :+ ("titles" -> chunk.mkString("|"))
    val (backend, wiki) = setup(
      q(titles*)(
        numberedJson(
          chunk,
          Some(ujson.Obj("alphacontinue" -> "a1", "continue" -> "||")),
          Map("T1" -> 1)
        )
      ),
      q(titles ++ Seq("alphacontinue" -> "a1", "continue" -> "||")*)(
        numberedJson(chunk, alpha = Map("T1" -> 2, "T50" -> 50))
      ),
      q(alphaParams :+ ("titles" -> "T51")*)(numberedJson(Seq("T51"), alpha = Map("T51" -> 51)))
    )
    val r = wiki.query.titles(numberedTitles.take(51)).prop(counter("alpha")).pages.all
    r.flatMap(_.title) shouldBe numberedTitles.take(51)
    val alphas = r.collect { case Found(_, _, t, p, _) if p.alpha.nonEmpty => t -> p.alpha }
    alphas shouldBe Vector("T1" -> Vector(1, 2), "T50" -> Vector(50), "T51" -> Vector(51))
    backend.assertExhausted()
  }

  it should "read a response with continue and no pages as no pages so far" in {
    val (backend, wiki) = setup(
      q("generator" -> "links", "gpllimit" -> "max", "prop" -> "alpha", "alphax" -> "1")(
        Reply.json(
          """{"continue":{"gplcontinue":"1|0|Example_C","continue":"gplcontinue||"},"query":{}}"""
        )
      ),
      allMissing(1)
    )
    wiki.query.generator(links).prop(counter("alpha")).pages.all shouldBe
      Vector(Missing(Some(PageTitle("Example C")), None))
    backend.assertExhausted()
  }

  private def alphaDecliner = decliner("alpha", Set("alphastart"))
  private val linksAlpha =
    Seq("generator" -> "links", "gpllimit" -> "max", "prop" -> "alpha", "alphax" -> "1")

  /** A page object with an id, a title and, when given, an `alpha` value. */
  private def page(id: Int, title: String, alpha: Option[Int] = None): String =
    s"""{"pageid":$id,"ns":0,"title":"$title"${alpha.fold("")(a => s""","alpha":[$a]""")}}"""

  /** A response with `head` (such as a continue object) before `query.pages`. */
  private def reply(head: String, pages: String*): Reply =
    Reply.json(s"""{$head"query":{"pages":[${pages.mkString(",")}]}}""")

  private val declinedHead = """"continue":{"alphastart":"x","continue":"||"},"""

  "A declined continuation" should "end an explicit one-title chunk without another request" in {
    val (backend, wiki) = setup(
      q(alphaParams :+ ("titles" -> "Example A")*)(
        reply(declinedHead, page(1, "Example A", Some(1)))
      )
    )
    wiki.query.titles(Seq(PageTitle("Example A"))).prop(alphaDecliner).pages.all match
      case Vector(Found(PageId(1L), Namespace.Main, PageTitle("Example A"), p, _)) =>
        p.alpha shouldBe Vector(1)
      case other => fail(s"not one found page: $other")
    backend.assertExhausted()
  }

  it should "not fetch more for the last title of 51" in {
    val (backend, wiki) = setup(
      q(alphaParams :+ ("titles" -> numbered.take(50).mkString("|"))*)(
        numberedJson(numbered.take(50))
      ),
      q(alphaParams :+ ("titles" -> "T51")*)(
        numberedJson(
          Seq("T51"),
          Some(ujson.Obj("alphastart" -> "x", "continue" -> "||")),
          Map("T51" -> 51)
        )
      )
    )
    val r = wiki.query.titles(numberedTitles.take(51)).prop(alphaDecliner).pages.all
    r.flatMap(_.title) shouldBe numberedTitles.take(51)
    backend.sent should have size 2
    backend.assertExhausted()
  }

  it should "mark the module finished and ask once more for a generator batch" in {
    val (backend, wiki) = setup(
      q(linksAlpha*)(reply(declinedHead, page(1, "P1", Some(1)))),
      q(linksAlpha :+ ("continue" -> "||alpha")*)(
        reply(
          """"batchcomplete":true,""" +
            """"continue":{"gcmcontinue":"page|4142|7","continue":"gcmcontinue||"},""",
          page(1, "P1")
        )
      ),
      q(linksAlpha ++ Seq("gcmcontinue" -> "page|4142|7", "continue" -> "gcmcontinue||")*)(
        reply(""""batchcomplete":true,""", page(2, "P2", Some(2)))
      )
    )
    wiki.query.generator(links).prop(alphaDecliner).pages.all.map {
      case Found(id, _, title, p, _) => (id, title, p.alpha)
      case other                     => fail(s"not a found page: $other")
    } shouldBe Vector((1L, "P1", Vector(1)), (2L, "P2", Vector(2)))
    backend.assertExhausted()
  }

  it should "keep the generator's current keys and the finished list" in {
    val (backend, wiki) = setup(
      q(linksAlpha*)(
        reply(
          """"continue":{"alphastart":"x","gcmcontinue":"page|1|1","continue":"gcmcontinue||info"},""",
          page(1, "P1", Some(1))
        )
      ),
      q(linksAlpha ++ Seq("gcmcontinue" -> "page|1|1", "continue" -> "gcmcontinue||info|alpha")*)(
        reply(""""batchcomplete":true,""", page(1, "P1"))
      )
    )
    wiki.query.generator(links).prop(alphaDecliner).pages.all.flatMap(_.title) shouldBe
      Vector("P1")
    backend.assertExhausted()
  }

  it should "go on while another prop module continues" in {
    val base = ab :+ ("titles" -> "Example A")
    val (backend, wiki) = setup(
      q(base*)(
        Reply.json(
          """{"continue":{"alphastart":"x","betacontinue":"2","continue":"||"},"query":{"pages":""" +
            """[{"pageid":1,"ns":0,"title":"Example A","alpha":[1],"beta":[10]}]}}"""
        )
      ),
      q(base ++ Seq("betacontinue" -> "2", "continue" -> "||alpha")*)(
        Reply.json(
          """{"batchcomplete":true,"query":{"pages":""" +
            """[{"pageid":1,"ns":0,"title":"Example A","beta":[11]}]}}"""
        )
      )
    )
    wiki.query
      .titles(Seq(PageTitle("Example A")))
      .prop(alphaDecliner)
      .prop(counter("beta"))
      .pages
      .all match
      case Vector(Found(PageId(1L), Namespace.Main, PageTitle("Example A"), p, _)) =>
        (p.alpha, p.beta) shouldBe (Vector(1), Vector(10, 11))
      case other => fail(s"not one found page: $other")
    backend.assertExhausted()
  }

  it should "fail with DecodeError when continue has no finished list" in {
    val (backend, wiki) = setup(
      q(alphaParams :+ ("titles" -> "Example A")*)(
        reply(""""continue":{"alphastart":"x","continue":"odd"},""", page(1, "Example A"))
      ),
      q(alphaParams :+ ("titles" -> "Example A")*)(
        reply(""""continue":{"alphastart":"x"},""", page(1, "Example A"))
      )
    )
    def run = wiki.query.titles(Seq(PageTitle("Example A"))).prop(alphaDecliner).pages.all
    intercept[DecodeError](run).getMessage should (include("alpha") and include("odd"))
    intercept[DecodeError](run).getMessage should (include("alpha") and include("no continue"))
    backend.assertExhausted()
  }

  it should "hand fragments the rewritten continuation" in {
    val (backend, wiki) = setup(q(linksAlpha*)(reply(declinedHead, page(1, "P1", Some(1)))))
    val step = wiki.query.generator(links).prop(alphaDecliner).fragments.step(None)
    // the response did not complete its batch, so the continuation is marked
    step.next.map(_.params) shouldBe
      Some(Map("continue" -> "||alpha", Key -> "0/partial", OfThisWiki))
    backend.assertExhausted()
  }

  it should "still fail when the rewritten continuation does not advance" in {
    val (backend, wiki) = setup(
      q(linksAlpha*)(reply(declinedHead, page(1, "P1", Some(1)))),
      q(linksAlpha :+ ("continue" -> "||alpha")*)(
        reply(""""continue":{"continue":"||alpha"},""", page(1, "P1"))
      )
    )
    intercept[DecodeError](
      wiki.query.generator(links).prop(alphaDecliner).pages.all
    ).getMessage should include("did not advance")
    backend.assertExhausted()
  }

  private def unrecognized(name: String) =
    Reply.json(
      s"""{"batchcomplete":true,"warnings":[{"code":"unrecognizedvalues","text":"x","data":{"values":["$name"]},"module":"query"}],"query":{"pages":[{"pageid":1,"ns":0,"title":"A"}]}}"""
    )

  "a prop the wiki does not have" should "fail the query with ModuleUnavailable" in {
    val (backend, wiki) = setup(
      q("prop" -> "extracts", "titles" -> "A", "extractsx" -> "1")(unrecognized("extracts"))
    )
    the[ModuleUnavailable] thrownBy wiki.query
      .titles(Seq(PageTitle("A")))
      .prop(counter("extracts"))
      .pages
      .all shouldBe ModuleUnavailable("query+extracts")
    backend.assertExhausted()
  }

  it should "fail for a generator the wiki does not have, with the wiki's error as the cause" in {
    val (backend, wiki) = setup(
      q("generator" -> "links", "gpllimit" -> "max")(
        Reply.json("""{"errors":[{"code":"badgenerator","text":"x","module":"query"}]}""")
      )
    )
    val failure = the[ModuleUnavailable] thrownBy wiki.query.generator(links).pages.all
    failure shouldBe ModuleUnavailable("query+links")
    failure.getCause shouldBe a[ApiError]
    backend.assertExhausted()
  }

  it should "leave another error of a generator query alone" in {
    val (backend, wiki) = setup(
      q("generator" -> "links", "gpllimit" -> "max")(
        Reply.json("""{"errors":[{"code":"badvalue","text":"x","module":"query"}]}""")
      )
    )
    val failure = the[ApiError] thrownBy wiki.query.generator(links).pages.all
    failure.code shouldBe "badvalue"
    backend.assertExhausted()
  }

  it should "name the first prop in request order when two are unavailable" in {
    val (backend, wiki) = setup(
      q("prop" -> "alpha|beta", "alphax" -> "1", "betax" -> "1", "titles" -> "A")(
        Reply.json(
          """{"batchcomplete":true,"warnings":[{"code":"unrecognizedvalues","text":"x","data":{"values":["beta","alpha"]},"module":"query"}],"query":{"pages":[{"pageid":1,"ns":0,"title":"A"}]}}"""
        )
      )
    )
    the[ModuleUnavailable] thrownBy wiki.query
      .titles(Seq(PageTitle("A")))
      .prop(counter("alpha"))
      .prop(counter("beta"))
      .pages
      .all shouldBe ModuleUnavailable("query+alpha")
    backend.assertExhausted()
  }

  private val infoRevisions = Seq("prop" -> "info|revisions", "rvprop" -> "ids")

  /** Page 101: its `info` and revision 5001 in the first answer, which continues `rvcontinue`;
    * revision 5002 alone in the second, with `batchcomplete`.
    */
  private def infoThenRevisions =
    val page = Seq[(String, ujson.Value)]("pageid" -> 101, "ns" -> 0, "title" -> "Example page")
    val info = Seq[(String, ujson.Value)](
      "contentmodel" -> "wikitext",
      "pagelanguage" -> "en",
      "touched" -> "2026-01-01T00:00:00Z",
      "lastrevid" -> 5002,
      "length" -> 1234
    )
    def revisions(id: Long) = "revisions" -> ujson.Arr(obj("revid" -> id, "parentid" -> 0))
    val (backend, wiki) = setup(
      q(infoRevisions :+ ("titles" -> "Example page")*)(
        answer(
          Seq(obj((page ++ info :+ revisions(5001))*)),
          Some(obj("rvcontinue" -> "5002", "continue" -> "||"))
        )
      ),
      q(
        infoRevisions ++ Seq(
          "titles" -> "Example page",
          "rvcontinue" -> "5002",
          "continue" -> "||"
        )*
      )(answer(Seq(obj((page :+ revisions(5002))*)), None))
    )
    (
      backend,
      wiki.query.titles(Seq(PageTitle("Example page"))).prop(Info()).prop(Revisions(Revisions.ids))
    )

  "Info in pages" should "read info plain when a later answer lacks it" in {
    val (backend, query) = infoThenRevisions
    query.pages.all match
      case Vector(Found(_, _, _, props, _)) =>
        (props.info.lastrevid, props.revisions.map(_.revid)) shouldBe (
          RevisionId(5002),
          Vector(RevisionId(5001), RevisionId(5002))
        )
      case other => fail(s"not one found page: $other")
    backend.assertExhausted()
  }

  "Info in fragments" should "give a continuation answer's info as None in fragments" in {
    val (backend, query) = infoThenRevisions
    query.fragments.all match
      case Vector(first, PageFragment(Found(_, _, _, props, _))) =>
        props.info.touched shouldBe None
        first.page match
          case Found(_, _, _, firstProps, _) =>
            firstProps.info.touched shouldBe Some(Instant.parse("2026-01-01T00:00:00Z"))
          case other => fail(s"not a found page: $other")
      case other => fail(s"not two fragments of a found page: $other")
    backend.assertExhausted()
  }

  "Info in pages" should "read a shared file as Known with its imageinfo" in {
    val raw = obj(
      "ns" -> 6,
      "title" -> "File:Shared.png",
      "missing" -> true,
      "known" -> true,
      "contentmodel" -> "wikitext",
      "pagelanguage" -> "en",
      "imagerepository" -> "shared",
      "imageinfo" -> ujson.Arr(obj("size" -> 4096, "width" -> 64, "height" -> 32))
    )
    val (backend, wiki) = setup(
      q(
        "prop" -> "info|imageinfo",
        "iiprop" -> "size",
        "titles" -> "File:Shared.png"
      )(answer(Seq(raw), None))
    )
    wiki.query
      .titles(Seq(PageTitle("File:Shared.png")))
      .prop(Info())
      .prop(ImageInfo(ImageInfo.size))
      .pages
      .all match
      case Vector(Known(_, _, props, _)) =>
        (props.info.touched, props.info.lastrevid, props.imageinfo.map(_.bytes)) shouldBe (
          None,
          None,
          Vector(Some(4096L))
        )
      case other => fail(s"not one known page: $other")
    backend.assertExhausted()
  }
