package ua.org.wikimedia.mediawiki4s.modules

import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.compiletime.testing.typeCheckErrors
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.{ApiError, DecodeError, Wiki}
import ua.org.wikimedia.mediawiki4s.api.PagedCall
import ua.org.wikimedia.mediawiki4s.model.RevisionSlot
import ua.org.wikimedia.mediawiki4s.query.{PropModule, QueryTestKit}
import ua.org.wikimedia.mediawiki4s.query.PageResult.*
import ua.org.wikimedia.mediawiki4s.record.Contributor
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

class RevisionsSpec extends AnyFlatSpec with Matchers:

  private val token = "20231027145510|1182154321"

  private val meta =
    Revisions.ids ++ Revisions.timestamp ++ Revisions.user ++ Revisions.userid ++ Revisions.comment

  private def base(pairs: (String, String)*)(reply: Reply) =
    Step.api(
      Seq(
        "action" -> "query",
        "prop" -> "revisions",
        "rvprop" -> "comment|ids|timestamp|user|userid"
      ) ++ pairs*
    )(reply)

  private def withContent(pairs: (String, String)*)(reply: Reply) =
    Step.api(
      Seq(
        "action" -> "query",
        "prop" -> "revisions",
        "rvprop" -> "comment|content|ids|timestamp|user|userid",
        "rvslots" -> "main"
      ) ++ pairs*
    )(reply)

  private def cont(value: String): Seq[(String, String)] =
    Seq("rvcontinue" -> value, "continue" -> "||")
  private val cont: Seq[(String, String)] = cont(token)

  private def fixture(name: String) = Reply.fixture("/revisions", name)
  private def page1With(value: String) =
    Reply.json(Fixtures.load("/revisions", "page1").replace(token, value))

  private def setup(steps: Step*): (ScriptedBackend[Identity], Wiki[Identity]) =
    val backend = ScriptedBackend.sync(steps*)
    (backend, Wiki(TestWiki.config, backend))

  private def revs(w: Wiki[Identity]) =
    w.query.titles(Seq(PageTitle("Main Page"))).prop(Revisions(meta))

  "Revisions" should "merge a page's revisions across the continuation" in {
    val script = Seq(
      base("titles" -> "Main Page")(fixture("page1")),
      base(Seq("titles" -> "Main Page") ++ cont*)(fixture("page2"))
    )
    val (backend, wiki) = setup(script*)
    revs(wiki).pages.all match
      case Vector(Found(PageId(15580374L), Namespace.Main, PageTitle("Main Page"), p, _)) =>
        p.revisions.map(_.revid) shouldBe Vector(RevisionId(1182154321L), RevisionId(1182154000L))
        p.revisions.head.timestamp shouldBe Instant.parse("2023-10-27T14:55:10Z")
        (p.revisions.head.user, p.revisions.head.parentid) shouldBe
          (Some(UserTarget.Name(UserName("ExampleUser"))), Some(RevisionId(1182154000L)))
        (p.revisions.head.userid, p.revisions.head.comment) shouldBe
          (Some(UserId(12345)), Some("Fixed a typo"))
      case other => fail(s"not one found page: $other")
    backend.assertExhausted()

    val (again, wiki2) = setup(script*)
    revs(wiki2).fragments.all should have size 2
    again.assertExhausted()
  }

  it should "select pages by id" in {
    val (backend, wiki) = setup(
      base("pageids" -> "15580374")(fixture("page1")),
      base(Seq("pageids" -> "15580374") ++ cont*)(fixture("page2"))
    )
    wiki.query.pageIds(Seq(PageId(15580374L))).prop(Revisions(meta)).pages.all.head match
      case Found(_, _, _, p, _) => p.revisions should have size 2
      case other                => fail(s"not a found page: $other")
    backend.assertExhausted()
  }

  it should "ask for content with rvslots=main and read the main slot" in {
    val (backend, wiki) = setup(withContent("titles" -> "A")(fixture("page2")))
    wiki.query
      .titles(Seq(PageTitle("A")))
      .prop(Revisions(meta ++ Revisions.content))
      .pages
      .all
      .head match
      case Found(_, _, _, p, _) =>
        p.revisions.head.content shouldBe Some("This is the previous content...")
      case other => fail(s"not a found page: $other")
    backend.assertExhausted()
  }

  it should "send no rvslots without content, and give the row no content field" in {
    val (backend, wiki) = setup(base("titles" -> "A")(fixture("page2_no_content")))
    wiki.query.titles(Seq(PageTitle("A"))).prop(Revisions(meta)).pages.all should have size 1
    backend.assertExhausted()
    val errors = typeCheckErrors(
      "revs(wiki).pages.all.collect { case Found(_, _, _, p, _) => p.revisions.head.content }"
    )
    errors should not be empty
    errors.head.message should include("value content is not a member of")
    typeCheckErrors(
      "revs(wiki).pages.all.collect { case Found(_, _, _, p, _) => p.revisions.head.comment }"
    ) shouldBe empty
  }

  it should "read every slot when slots are selected and keep the caller's rvslots" in {
    val (backend, wiki) = setup(
      Step.api(
        "action" -> "query",
        "prop" -> "revisions",
        "rvprop" -> "content|ids",
        "rvslots" -> "*",
        "titles" -> "A"
      )(fixture("page2"))
    )
    val module = Revisions(Revisions.ids ++ Revisions.slots, RevisionsParams().slots("*"))
    wiki.query.titles(Seq(PageTitle("A"))).prop(module).pages.all.head match
      case Found(_, _, _, p, _) =>
        p.revisions.head.slots("main").content shouldBe Some("This is the previous content...")
        p.revisions.head.slots("main") shouldBe
          RevisionSlot(None, None, Some("This is the previous content..."))
      case other => fail(s"not a found page: $other")
    backend.assertExhausted()
  }

  it should "give None and a true flag for a suppressed user and comment" in {
    val (backend, wiki) =
      setup(base("titles" -> "main Page|NoSuchPageXyz123|Bad<Title")(fixture("missing")))
    val result = wiki.query
      .titles(Seq(PageTitle("main Page"), PageTitle("NoSuchPageXyz123"), PageTitle("Bad<Title")))
      .prop(Revisions(meta ++ Revisions.userhidden ++ Revisions.commenthidden))
      .pages
      .all
    result should have size 3
    result(0) match
      case Found(PageId(11791L), Namespace.Main, PageTitle("Main Page"), p, _) =>
        val r = p.revisions.head
        (r.revid, r.user, r.comment, r.userhidden, r.commenthidden) shouldBe
          (RevisionId(1), None, None, true, true)
      case other => fail(s"not the found page: $other")
    result(1) shouldBe Missing(Some(PageTitle("NoSuchPageXyz123")), None)
    result(2) match
      case Invalid(title0, reason) =>
        title0 shouldBe PageTitle("Bad<Title")
        reason.get should include("invalid characters")
      case other => fail(s"not the invalid page: $other")
    backend.assertExhausted()
  }

  it should "read pages that have no revisions as empty, one Missing per title" in {
    val generated = Seq(
      "generator" -> "links",
      "gpllimit" -> "max"
    )
    val (backend, wiki) = setup(
      base(generated*)(Reply.fixture("/query", "all_missing1")),
      base(
        generated ++ Seq("gplcontinue" -> "1|0|Example_C", "continue" -> "gplcontinue||")*
      )(Reply.fixture("/query", "all_missing2"))
    )
    wiki.query.generator(QueryTestKit.links).prop(Revisions(meta)).pages.all shouldBe Vector(
      Missing(Some(PageTitle("Example A")), None),
      Missing(Some(PageTitle("Example B")), None),
      Missing(Some(PageTitle("Example C")), None)
    )
    backend.assertExhausted()
  }

  it should "read a parentid or userid of 0 as None" in {
    val (backend, wiki) = setup(base("titles" -> "A")(fixture("first_and_anonymous")))
    wiki.query.titles(Seq(PageTitle("A"))).prop(Revisions(meta)).pages.all match
      case Vector(Found(_, _, _, p, _)) =>
        val (anonymous, first) = p.revisions match
          case Vector(anonymous, first) => (anonymous, first)
          case other                    => fail(s"not two revisions: $other")
        (first.revid, first.parentid, first.userid, first.user) shouldBe
          (
            RevisionId(2000),
            None,
            Some(UserId(12345)),
            Some(UserTarget.Name(UserName("ExampleUser")))
          )
        (anonymous.revid, anonymous.parentid, anonymous.userid, anonymous.user) shouldBe
          (RevisionId(2001), Some(RevisionId(2000)), None, Some(UserTarget.Ip("192.0.2.1")))
      case other => fail(s"not one found page: $other")
    backend.assertExhausted()
  }

  it should "read the user as the actor the server's flags say, and a hidden one as None" in {
    def user(json: String) = Revisions.user.decode(ujson.read(json).obj).user
    user("""{"user":"Example_User"}""") shouldBe Some(UserTarget.Name(UserName("Example User")))
    user("""{"user":"192.0.2.1","anon":true}""") shouldBe Some(UserTarget.Ip("192.0.2.1"))
    user("""{"user":"2001:db8::1","anon":true}""") shouldBe Some(UserTarget.Ip("2001:db8::1"))
    user("""{"user":"imported>Example","anon":true}""") shouldBe
      Some(UserTarget.Interwiki("imported>Example"))
    user("""{"user":"~2026-12345-6","temp":true}""") shouldBe
      Some(UserTarget.Temp(UserName("~2026-12345-6")))
    user("""{"userhidden":true}""") shouldBe None
    user("""{"anon":true}""") shouldBe None
    (the[IllegalArgumentException] thrownBy user("""{"user":5}""")).getMessage should
      startWith("field user: key user:")
    def slice(json: String) = Revisions.user.decodeSlice(ujson.read(json).obj).user
    slice("""{"revid":5}""") shouldBe None
    slice("""{"anon":true}""") shouldBe Some(None)
    slice("""{"user":"ExampleUser"}""") shouldBe Some(
      Some(UserTarget.Name(UserName("ExampleUser")))
    )
    typeCheckErrors("Revisions.anon") should not be empty
    typeCheckErrors("Revisions.temp") should not be empty
  }

  it should "record an imported author as unregistered" in {
    val row = Revisions.recordFields.decode(
      ujson
        .read(
          """{"revid":508,"timestamp":"2026-01-02T03:04:05Z","size":42,"user":"imported>Example","userid":0,"anon":true}"""
        )
        .obj
    )
    row.user shouldBe Some(UserTarget.Interwiki("imported>Example"))
    Revisions.toRecord(row).contributor shouldBe Some(Contributor.Unregistered("imported>Example"))
  }

  it should "still record a userid of 0 as an unregistered name" in {
    val row = Revisions.recordFields.decode(
      ujson
        .read(
          """{"revid":505,"timestamp":"2026-01-02T03:04:05Z","size":42,"user":"ImportedName","userid":0}"""
        )
        .obj
    )
    Revisions.toRecord(row).contributor shouldBe Some(Contributor.Unregistered("ImportedName"))
  }

  it should "give no content for a hidden main slot and flag the slot" in {
    val (backend, wiki) = setup(
      Step.api(
        "action" -> "query",
        "prop" -> "revisions",
        "rvprop" -> "content|ids",
        "rvslots" -> "main",
        "titles" -> "A"
      )(fixture("text_hidden"))
    )
    val module = Revisions(Revisions.ids ++ Revisions.content ++ Revisions.slots)
    wiki.query.titles(Seq(PageTitle("A"))).prop(module).pages.all match
      case Vector(Found(_, _, _, p, _)) =>
        p.revisions.head.content shouldBe None
        p.revisions.head.slots shouldBe
          Map("main" -> RevisionSlot(Some("wikitext"), None, None, texthidden = true))
      case other => fail(s"not one found page: $other")
    backend.assertExhausted()
  }

  private val sizeAndTags = Revisions.ids ++ Revisions.size ++ Revisions.tags

  private def sizeAndTagsStep(revision: String) =
    Step.api(
      "action" -> "query",
      "prop" -> "revisions",
      "rvprop" -> "ids|size|tags",
      "titles" -> "A"
    )(
      Reply.json(
        s"""{"batchcomplete":true,"query":{"pages":[{"pageid":7,"ns":0,"title":"A","revisions":[$revision]}]}}"""
      )
    )

  private def sizeAndTagsOf(revision: String) =
    val (backend, wiki) = setup(sizeAndTagsStep(revision))
    val pages = wiki.query.titles(Seq(PageTitle("A"))).prop(Revisions(sizeAndTags)).pages.all
    backend.assertExhausted()
    pages

  it should "read size and tags as plain values, no tags as an empty list" in {
    sizeAndTagsOf(
      """{"revid":2002,"parentid":2001,"size":42,"tags":["mw-undo","mw-reverted"]}"""
    ) match
      case Vector(Found(_, _, _, p, _)) =>
        val r = p.revisions.head
        (r.revid, r.bytes, r.tags) shouldBe (
          RevisionId(2002),
          42L,
          Vector("mw-undo", "mw-reverted")
        )
      case other => fail(s"not one found page: $other")
    sizeAndTagsOf("""{"revid":2003,"parentid":2002,"size":0,"tags":[]}""") match
      case Vector(Found(_, _, _, p, _)) =>
        (p.revisions.head.bytes, p.revisions.head.tags) shouldBe (0L, Vector.empty)
      case other => fail(s"not one found page: $other")
  }

  it should "fail with DecodeError when a revision lacks size or tags" in {
    intercept[DecodeError](
      sizeAndTagsOf("""{"revid":2002,"parentid":2001,"tags":[]}""")
    ).getMessage should
      include("key size is absent")
    intercept[DecodeError](
      sizeAndTagsOf("""{"revid":2002,"parentid":2001,"size":42}""")
    ).getMessage should
      include("key tags is absent")
  }

  it should "refuse a limit on a prop inside F" in {
    val (backend, wiki) = setup()
    val pager =
      wiki.query.titles(Seq(PageTitle("A"))).prop(Revisions(meta, RevisionsParams().limit(5))).pages
    intercept[IllegalArgumentException](pager.all).getMessage should include("Revisions.history")
    backend.sent shouldBe empty
    backend.assertExhausted()
  }

  it should "refuse a direction on a prop inside F" in {
    val (backend, wiki) = setup()
    val pager =
      wiki.query
        .titles(Seq(PageTitle("A")))
        .prop(Revisions(meta, RevisionsParams().dir(RevisionsParams.Dir.Newer)))
        .pages
    val error = intercept[IllegalArgumentException](pager.all)
    error.getMessage should include("rvdir")
    error.getMessage should include("Revisions.history")
    backend.sent shouldBe empty
    backend.assertExhausted()
  }

  it should "refuse every other single-page parameter on a prop inside F" in {
    // paraminfo marks these single-page only (`singlepageonly`); `rvtag` is not, so it passes.
    val at = Instant.parse("2026-01-01T00:00:00Z")
    val singlePage = Seq(
      "rvstart" -> RevisionsParams().start(RevisionsParams.Start.At(at)),
      "rvend" -> RevisionsParams().end(RevisionsParams.End.At(at)),
      "rvstartid" -> RevisionsParams().start(RevisionsParams.Start.From(RevisionId(1))),
      "rvendid" -> RevisionsParams().end(RevisionsParams.End.To(RevisionId(1))),
      "rvuser" -> RevisionsParams().users(UserFilter.Only(UserName("ExampleUser"))),
      "rvexcludeuser" -> RevisionsParams().users(UserFilter.Except(UserName("ExampleUser")))
    )
    val (backend, wiki) = setup()
    singlePage.foreach { (name, params) =>
      val pager = wiki.query.titles(Seq(PageTitle("A"))).prop(Revisions(meta, params)).pages
      val error = intercept[IllegalArgumentException](pager.all)
      error.getMessage should include(name)
      error.getMessage should include("Revisions.history")
    }
    backend.sent shouldBe empty
    backend.assertExhausted()
    val (tagged, tagWiki) = setup(
      base("titles" -> "A|B", "rvtag" -> "example")(
        Reply.json("""{"batchcomplete":true,"query":{"pages":[]}}""")
      )
    )
    val withTag = Revisions(meta, RevisionsParams().tag("example"))
    tagWiki.query.titles(Seq(PageTitle("A"), PageTitle("B"))).prop(withTag).pages.all shouldBe empty
    tagged.assertExhausted()
  }

  it should "lower the page batch to 50 when content is selected" in {
    val (backend, wiki) = setup()
    Revisions(meta).pageLimit shouldBe None
    Revisions(meta ++ Revisions.content).pageLimit shouldBe Some(50)
    val titles = (1 to 120).map(_.toString)
    val withContent =
      wiki.query.titles(titles.map(PageTitle(_))).prop(Revisions(meta ++ Revisions.content))
    withContent.requests(500) should have size 3
    wiki.query
      .titles(titles.map(PageTitle(_)))
      .prop(Revisions(meta))
      .requests(500) should have size 1
    backend.sent shouldBe empty
    backend.assertExhausted()
  }

  it should "surface invalidparammix as ApiError" in {
    val (backend, wiki) =
      setup(base("titles" -> "A|B")(Reply.fixture("/errors", "invalidparammix")))
    val error = intercept[ApiError](
      wiki.query.titles(Seq(PageTitle("A"), PageTitle("B"))).prop(Revisions(meta)).pages.all
    )
    error.code shouldBe "invalidparammix"
    error.info should include("rvlimit")
    backend.assertExhausted()
  }

  it should "give each selection exactly its row type" in {
    val all = meta ++ Revisions.parsedcomment ++ Revisions.sha1 ++ Revisions.userhidden ++
      Revisions.commenthidden ++ Revisions.size ++ Revisions.flags ++
      Revisions.tags ++ Revisions.content ++ Revisions.slots
    summon[
      all.Row =:= (
          revid: RevisionId,
          parentid: Option[RevisionId],
          timestamp: Instant,
          user: Option[UserTarget.Actor],
          userid: Option[UserId],
          comment: Option[String],
          parsedcomment: Option[String],
          sha1: Option[String],
          userhidden: Boolean,
          commenthidden: Boolean,
          bytes: Long,
          minor: Boolean,
          tags: Vector[String],
          content: Option[String],
          slots: Map[String, RevisionSlot]
      )
    ]
    val module: PropModule[
      "revisions",
      Vector[(revid: RevisionId, parentid: Option[RevisionId])],
      Vector[(revid: RevisionId, parentid: Option[RevisionId])]
    ] = Revisions(Revisions.ids)
    val history: PagedCall[(revid: RevisionId, parentid: Option[RevisionId])] =
      Revisions.history(PageTitle("A"), Revisions.ids)
    (module.name, history.request.action) shouldBe ("revisions", "query")
  }

  "history" should "stop after one request when one revision is taken" in {
    val (backend, wiki) =
      setup(base("titles" -> "Main Page", "rvlimit" -> "1")(fixture("page1")))
    wiki
      .pager(Revisions.history(PageTitle("Main Page"), meta, RevisionsParams().limit(1)))
      .take(1)
      .map(_.revid) shouldBe Vector(RevisionId(1182154321L))
    backend.sent should have size 1
  }

  it should "follow the continuation only until 3 revisions are held" in {
    val first = Seq("pageids" -> "15580374", "rvlimit" -> "3")
    val (backend, wiki) = setup(
      base(first*)(fixture("page1")),
      base(first ++ cont*)(page1With("T2")),
      base(first ++ cont("T2")*)(page1With("T3"))
    )
    wiki
      .pager(Revisions.historyById(PageId(15580374L), meta, RevisionsParams().limit(3)))
      .take(3) should have size 3
    backend.assertExhausted()
  }

  it should "ask for the server ceiling when no size is given" in {
    val (backend, wiki) =
      setup(base("titles" -> "Main Page", "rvlimit" -> "max")(fixture("page2")))
    wiki.pager(Revisions.history(PageTitle("Main Page"), meta)).all should have size 1
    backend.assertExhausted()
  }

  it should "give no items for a missing page or a response without pages" in {
    val (backend, wiki) = setup(
      base("pageids" -> "999999999", "rvlimit" -> "max")(fixture("missing_pageid")),
      base("titles" -> "A", "rvlimit" -> "max")(fixture("no_query"))
    )
    wiki.pager(Revisions.historyById(PageId(999999999L), meta)).all shouldBe empty
    wiki.pager(Revisions.history(PageTitle("A"), meta)).all shouldBe empty
    backend.assertExhausted()
  }

  it should "send the params' own rvdir and rvlimit=max" in {
    val (backend, wiki) = setup(
      base("titles" -> "Main Page", "rvlimit" -> "max", "rvdir" -> "newer")(fixture("page2"))
    )
    wiki
      .pager(
        Revisions
          .history(
            PageTitle("Main Page"),
            meta,
            RevisionsParams().limitMax().dir(RevisionsParams.Dir.Newer)
          )
      )
      .all should have size 1
    backend.assertExhausted()
  }

  it should "refuse a caller's rvcontinue in the prop form inside F, sending nothing" in {
    val (backend, wiki) = setup()
    val pager =
      wiki.query
        .titles(Seq(PageTitle("A")))
        .prop(Revisions(meta, RevisionsParams().continue("1|2")))
        .pages
    intercept[IllegalArgumentException](pager.all).getMessage shouldBe
      "rvcontinue is set: the query engine continues prop=revisions itself; resume a query from " +
      "its pager's continuation instead"
    backend.sent shouldBe empty
    backend.assertExhausted()
  }
