package ua.org.wikimedia.mediawiki4s

import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.concurrent.{Await, ExecutionContext, Future}
import scala.concurrent.duration.*
import ua.org.wikimedia.mediawiki4s.modules.EmbeddedIn
import ua.org.wikimedia.mediawiki4s.query.PageResult.*
import ua.org.wikimedia.mediawiki4s.query.QueryTestKit
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}

class PageOpsSpec extends AnyFlatSpec with Matchers:

  private given ExecutionContext = ExecutionContext.global

  private def text(titles: String)(reply: Reply): Step =
    Step.api(
      "action" -> "query",
      "prop" -> "revisions",
      "rvprop" -> "content|ids|timestamp",
      "rvslots" -> "main",
      "titles" -> titles
    )(reply)

  private def exists(titles: String)(reply: Reply): Step =
    Step.api("action" -> "query", "titles" -> titles)(reply)

  private val at = Instant.parse("2026-01-01T00:00:00Z")

  private val one =
    """{"batchcomplete":true,"query":{"pages":[{"pageid":101,"ns":0,"title":"Example","revisions":[{"revid":201,"parentid":200,"timestamp":"2026-01-01T00:00:00Z","slots":{"main":{"contentmodel":"wikitext","contentformat":"text/x-wiki","content":"Example text"}}}]}]}}"""

  private def pages(items: String*): Reply =
    Reply.json(s"""{"batchcomplete":true,"query":{"pages":[${items.mkString(",")}]}}""")

  private def gone(titles: Seq[String]): Reply =
    pages(titles.map(t => s"""{"ns":0,"title":"$t","missing":true}""")*)

  private def sync(steps: Step*) =
    val backend = ScriptedBackend.sync(steps*)
    (backend, Wiki(TestWiki.config, backend))

  private def await[A](f: Future[A]): A = Await.result(f, 10.seconds)

  "text" should "return the current revision's text" in {
    val (backend, wiki) = sync(text("Example")(Reply.json(one)))
    wiki.pages.text(PageTitle("Example")) shouldBe Some(
      PageText(PageId(101L), PageTitle("Example"), RevisionId(201), at, "Example text")
    )
    backend.assertExhausted()
  }

  it should "be None for a missing page and fail for a title that is none" in {
    val (backend, wiki) = sync(
      text("NoSuchPageXyz123")(gone(Seq("NoSuchPageXyz123"))),
      text("Bad<Title")(Reply.json(QueryTestKit.pagesJson(Nil, Some("Bad<Title"))))
    )
    wiki.pages.text(PageTitle("NoSuchPageXyz123")) shouldBe None
    val error = intercept[ApiError](wiki.pages.text(PageTitle("Bad<Title")))
    error.code shouldBe "invalidtitle"
    error.info should include("Bad<Title")
    backend.assertExhausted()
  }

  it should "be None for a known page without a local row" in {
    val (backend, wiki) = sync(
      text("File:Shared.jpg")(
        pages("""{"ns":6,"title":"File:Shared.jpg","missing":true,"known":true}""")
      )
    )
    wiki.pages.text(PageTitle("File:Shared.jpg")) shouldBe None
    backend.assertExhausted()
  }

  it should "fail with invalidtitle for a special page and an interwiki title" in {
    val (backend, wiki) = sync(
      text("Special:RecentChanges")(
        pages("""{"ns":-1,"title":"Special:RecentChanges","special":true}""")
      ),
      text("w:Foo")(
        Reply.json("""{"batchcomplete":true,"query":{"interwiki":[{"title":"w:Foo","iw":"w"}]}}""")
      )
    )
    val special = intercept[ApiError](wiki.pages.text(PageTitle("Special:RecentChanges")))
    special.code shouldBe "invalidtitle"
    special.info should include("Special:RecentChanges")
    val interwiki = intercept[ApiError](wiki.pages.text(PageTitle("w:Foo")))
    interwiki.code shouldBe "invalidtitle"
    interwiki.info should include("w:Foo")
    backend.assertExhausted()
  }

  it should "fail with DecodeError when a found page has no readable text" in {
    val noContent = one.replace(""","content":"Example text"""", "")
    noContent should not include "content\""
    val (backend, wiki) = sync(text("Example")(Reply.json(noContent)))
    val error = intercept[DecodeError](wiki.pages.text(PageTitle("Example")))
    error.detail should include("Example")
    backend.assertExhausted()
  }

  it should "fail with DecodeError when a found page has no revision or a revision without revid" in {
    val (backend, wiki) = sync(
      text("Example")(pages("""{"pageid":101,"ns":0,"title":"Example","revisions":[]}""")),
      text("Example")(Reply.json(one.replace(""""revid":201,""", "")))
    )
    intercept[DecodeError](wiki.pages.text(PageTitle("Example"))).detail should include("Example")
    intercept[DecodeError](wiki.pages.text(PageTitle("Example"))).detail should include("Example")
    backend.assertExhausted()
  }

  it should "fail inside a Future" in {
    val backend = ScriptedBackend.future(
      text("Bad<Title")(Reply.json(QueryTestKit.pagesJson(Nil, Some("Bad<Title"))))
    )
    val wiki = Wiki(TestWiki.config, backend)
    val result = wiki.pages.text(PageTitle("Bad<Title"))
    intercept[ApiError](await(result)).code shouldBe "invalidtitle"
    backend.assertExhausted()
  }

  it should "end the invalid-title message once, with or without the server's reason" in {
    val (backend, wiki) = sync(
      text("Bad<Title")(
        pages(
          """{"title":"Bad<Title","invalidreason":{"code":"title-invalid-characters","text":"The title contains \"<\"."},"invalid":true}"""
        )
      ),
      text("Bad<Title")(Reply.json(QueryTestKit.pagesJson(Nil, Some("Bad<Title")))),
      text("Bad<Title")(pages("""{"title":"Bad<Title","invalid":true}"""))
    )
    intercept[ApiError](wiki.pages.text(PageTitle("Bad<Title"))).info shouldBe
      "Bad title \"Bad<Title\": The title contains \"<\"."
    intercept[ApiError](wiki.pages.text(PageTitle("Bad<Title"))).info shouldBe
      "Bad title \"Bad<Title\": bad title."
    intercept[ApiError](
      wiki.pages.text(PageTitle("Bad<Title"))
    ).info shouldBe "Bad title \"Bad<Title\"."
    backend.assertExhausted()
  }

  "texts" should "batch by the multi-value limit" in {
    val titles = (1 to 51).map(i => s"T$i")
    val (backend, wiki) = sync(
      text(titles.take(50).mkString("|"))(gone(titles.take(50))),
      text("T51")(Reply.json(one))
    )
    val r = wiki.pages.texts(titles.map(PageTitle(_))).all
    r should have size 51
    r.last.map(_.content) should matchPattern {
      case Found(PageId(101L), Namespace.Main, PageTitle("Example"), "Example text", _) =>
    }
    backend.assertExhausted()
  }

  it should "turn a known page into a missing one and pass the other cases through" in {
    val (backend, wiki) = sync(
      text("File:Shared.jpg|Special:RecentChanges|Bad<Title|w:Foo")(
        Reply.json(
          """{"batchcomplete":true,"query":{"interwiki":[{"title":"w:Foo","iw":"w"}],"pages":[{"ns":6,"title":"File:Shared.jpg","missing":true,"known":true},{"ns":-1,"title":"Special:RecentChanges","special":true},{"title":"Bad<Title","invalidreason":{"code":"title-invalid-characters","text":"bad title"},"invalid":true}]}}"""
        )
      )
    )
    wiki.pages
      .texts(
        Seq(
          PageTitle("File:Shared.jpg"),
          PageTitle("Special:RecentChanges"),
          PageTitle("Bad<Title"),
          PageTitle("w:Foo")
        )
      )
      .all shouldBe Vector(
      Missing(Some(PageTitle("File:Shared.jpg")), None),
      Special(PageTitle("Special:RecentChanges")),
      Invalid(PageTitle("Bad<Title"), Some("bad title")),
      Interwiki(PageTitle("w:Foo"), "w")
    )
    backend.assertExhausted()
  }

  "exists" should "answer once for two spellings of one title" in {
    val (backend, wiki) = sync(
      exists("Main Page|NoSuchPageXyz123|Bad<Title")(
        Reply.json(
          """{"batchcomplete":true,"query":{"pages":[{"pageid":101,"ns":0,"title":"Main Page"},{"ns":0,"title":"NoSuchPageXyz123","missing":true},{"title":"Bad<Title","invalidreason":{"code":"title-invalid-characters","text":"bad title"},"invalid":true}]}}"""
        )
      )
    )
    wiki.pages.exists(
      Seq(
        PageTitle("Main_Page"),
        PageTitle("Main Page"),
        PageTitle("NoSuchPageXyz123"),
        PageTitle("Bad<Title")
      )
    ) shouldBe
      Map(
        PageTitle("Main Page") -> true,
        PageTitle("NoSuchPageXyz123") -> false,
        PageTitle("Bad<Title") -> false
      )
    backend.assertExhausted()
  }

  it should "be empty without a request for no titles" in {
    val (backend, wiki) = sync()
    wiki.pages.exists(Nil) shouldBe empty
    backend.sent shouldBe empty
    backend.assertExhausted()
  }

  it should "answer once for a title given twice" in {
    val (backend, wiki) = sync(
      exists("Example")(pages("""{"pageid":101,"ns":0,"title":"Example"}"""))
    )
    wiki.pages.exists(Seq(PageTitle("Example"), PageTitle("Example"))) shouldBe Map(
      PageTitle("Example") -> true
    )
    backend.assertExhausted()
  }

  it should "count a known page, but not an interwiki title or a special page" in {
    val (backend, wiki) = sync(
      exists("File:Shared.jpg|w:Foo|Special:RecentChanges")(
        Reply.json(
          """{"batchcomplete":true,"query":{"interwiki":[{"title":"w:Foo","iw":"w"}],"pages":[{"ns":6,"title":"File:Shared.jpg","missing":true,"known":true},{"ns":-1,"title":"Special:RecentChanges","special":true}]}}"""
        )
      )
    )
    wiki.pages.exists(
      Seq(PageTitle("File:Shared.jpg"), PageTitle("w:Foo"), PageTitle("Special:RecentChanges"))
    ) shouldBe
      Map(
        PageTitle("File:Shared.jpg") -> true,
        PageTitle("w:Foo") -> false,
        PageTitle("Special:RecentChanges") -> false
      )
    backend.assertExhausted()
  }

  it should "answer for the titles of every batch" in {
    val titles = (1 to 51).map(i => s"T$i")
    val (backend, wiki) = sync(
      exists(titles.take(50).mkString("|"))(gone(titles.take(50))),
      exists("t51")(
        Reply.json(
          """{"batchcomplete":true,"query":{"normalized":[{"fromencoded":false,"from":"t51","to":"T51"}],"pages":[{"pageid":151,"ns":0,"title":"T51"}]}}"""
        )
      )
    )
    val input = (titles.take(50) :+ "t51").map(PageTitle(_))
    wiki.pages.exists(input) shouldBe
      (titles.take(50).map(PageTitle(_) -> false) :+ (PageTitle("t51") -> true)).toMap
    backend.assertExhausted()
  }

  "revisionIds" should "list the latest revision of each generated page" in {
    val (backend, wiki) = sync(
      Step.api(
        "action" -> "query",
        "generator" -> "embeddedin",
        "geititle" -> "Template:Example",
        "geilimit" -> "max",
        "prop" -> "revisions",
        "rvprop" -> "ids|timestamp"
      )(
        pages(
          """{"pageid":101,"ns":0,"title":"Example","revisions":[{"revid":201,"parentid":200,"timestamp":"2026-01-01T00:00:00Z"}]}""",
          """{"ns":0,"title":"Gone","missing":true}"""
        )
      )
    )
    wiki.pages.revisionIds(EmbeddedIn(PageTitle("Template:Example"))).all shouldBe
      Vector(PageRevision(PageId(101L), PageTitle("Example"), RevisionId(201), at))
    backend.assertExhausted()
  }

  private def revision(revid: Int, content: Option[String] = None): String =
    val slots = content.fold("")(c =>
      s""","slots":{"main":{"contentmodel":"wikitext","contentformat":"text/x-wiki","content":"$c"}}"""
    )
    s"""{"revid":$revid,"parentid":${revid - 1},"timestamp":"2026-01-01T00:00:00Z"$slots}"""

  "text" should "give a redirect page's own text, since no redirects is sent" in {
    val (backend, wiki) = sync(
      text("Redirect")(
        pages(
          s"""{"pageid":102,"ns":0,"title":"Redirect","redirect":true,"revisions":[${revision(
              202,
              Some("#REDIRECT [[Example]]")
            )}]}"""
        )
      )
    )
    wiki.pages.text(PageTitle("Redirect")) shouldBe
      Some(
        PageText(PageId(102L), PageTitle("Redirect"), RevisionId(202), at, "#REDIRECT [[Example]]")
      )
    backend.assertExhausted()
  }

  it should "name the page when the current revision's text is hidden" in {
    val hidden = one.replace(
      """{"contentmodel":"wikitext","contentformat":"text/x-wiki","content":"Example text"}""",
      """{"texthidden":true}"""
    )
    hidden should include("texthidden")
    val (backend, wiki) = sync(text("Example")(Reply.json(hidden)))
    val error = intercept[DecodeError](wiki.pages.text(PageTitle("Example")))
    error.detail should include("\"Example\"")
    error.detail should include("hidden or missing")
    backend.assertExhausted()
  }

  it should "return the page a title normalises to" in {
    val (backend, wiki) = sync(
      text("main Page")(
        Reply.json(
          s"""{"batchcomplete":true,"query":{"normalized":[{"fromencoded":false,"from":"main Page","to":"Main Page"}],"pages":[{"pageid":101,"ns":0,"title":"Main Page","revisions":[${revision(
              201,
              Some("Main text")
            )}]}]}}"""
        )
      )
    )
    wiki.pages.text(PageTitle("main Page")) shouldBe Some(
      PageText(PageId(101L), PageTitle("Main Page"), RevisionId(201), at, "Main text")
    )
    backend.assertExhausted()
  }

  "texts" should "send nothing and give nothing for no titles" in {
    val (backend, wiki) = sync()
    wiki.pages.texts(Nil).all shouldBe empty
    backend.sent shouldBe empty
    backend.assertExhausted()
  }

  "exists" should "follow a converted title onto an existing page" in {
    val (backend, wiki) = sync(
      exists("Pryklad")(
        Reply.json(
          """{"batchcomplete":true,"query":{"converted":[{"from":"Pryklad","to":"Приклад"}],"pages":[{"pageid":103,"ns":0,"title":"Приклад"}]}}"""
        )
      )
    )
    wiki.pages.exists(Seq(PageTitle("Pryklad"))) shouldBe Map(PageTitle("Pryklad") -> true)
    backend.assertExhausted()
  }

  it should "key a normalised missing title by the input as given" in {
    val (backend, wiki) = sync(
      exists("no such page")(
        Reply.json(
          """{"batchcomplete":true,"query":{"normalized":[{"fromencoded":false,"from":"no such page","to":"No such page"}],"pages":[{"ns":0,"title":"No such page","missing":true}]}}"""
        )
      )
    )
    wiki.pages.exists(Seq(PageTitle("no such page"))) shouldBe Map(
      PageTitle("no such page") -> false
    )
    backend.assertExhausted()
  }

  private val decomposed = "Cafe\u0301"
  private val composed = "Caf\u00e9"

  "exists" should "send the NFC form of a decomposed title and key the answer by the input" in {
    val (backend, wiki) =
      sync(exists(composed)(pages(s"""{"pageid":104,"ns":0,"title":"$composed"}""")))
    wiki.pages.exists(Seq(PageTitle(decomposed))) shouldBe Map(PageTitle(decomposed) -> true)
    backend.assertExhausted()
  }

  it should "send one title for two spellings with the same NFC form and answer for both" in {
    val (backend, wiki) =
      sync(exists(composed)(pages(s"""{"pageid":104,"ns":0,"title":"$composed"}""")))
    wiki.pages.exists(Seq(PageTitle(decomposed), PageTitle(composed))) shouldBe
      Map(PageTitle(decomposed) -> true, PageTitle(composed) -> true)
    backend.assertExhausted()
  }

  "revisionIds" should "follow the generator's continuation" in {
    val base = Seq(
      "action" -> "query",
      "generator" -> "embeddedin",
      "geititle" -> "Template:Example",
      "geilimit" -> "max",
      "prop" -> "revisions",
      "rvprop" -> "ids|timestamp"
    )
    val (backend, wiki) = sync(
      Step.api(base*)(
        Reply.json(
          s"""{"batchcomplete":true,"continue":{"geicontinue":"0|102","continue":"geicontinue||"},"query":{"pages":[{"pageid":101,"ns":0,"title":"Example","revisions":[${revision(
              201
            )}]}]}}"""
        )
      ),
      Step.api((base ++ Seq("geicontinue" -> "0|102", "continue" -> "geicontinue||"))*)(
        pages(s"""{"pageid":102,"ns":0,"title":"Second","revisions":[${revision(202)}]}""")
      )
    )
    wiki.pages.revisionIds(EmbeddedIn(PageTitle("Template:Example"))).all shouldBe Vector(
      PageRevision(PageId(101L), PageTitle("Example"), RevisionId(201), at),
      PageRevision(PageId(102L), PageTitle("Second"), RevisionId(202), at)
    )
    backend.assertExhausted()
  }
