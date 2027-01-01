package ua.org.wikimedia.mediawiki4s.modules

import scala.compiletime.testing.typeCheckErrors
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.{DecodeError, Wiki}
import ua.org.wikimedia.mediawiki4s.api.{ApiResponse, ParamValue}
import ua.org.wikimedia.mediawiki4s.model.DeletedPage
import ua.org.wikimedia.mediawiki4s.query.{Fields, Gate, ListModule}
import ua.org.wikimedia.mediawiki4s.query.PageResult.Found
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, TitleText}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

class DeletedRevisionsSpec extends AnyFlatSpec with Matchers:

  private def reply(name: String) = Reply.fixture("/oversight", name)

  "Revisions" should "read texthidden and suppressed" in {
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "query",
        "prop" -> "revisions",
        "revids" -> "7002",
        "rvprop" -> "content|ids",
        "rvslots" -> "main"
      )(reply("revisions-hidden"))
    )
    val wiki = Wiki(TestWiki.config, backend)
    val fields = Revisions.ids ++ Revisions.content ++ Revisions.texthidden ++ Revisions.suppressed
    wiki.query.revIds(Seq(RevisionId(7002))).prop(Revisions(fields)).pages.all match
      case Vector(Found(_, _, _, props, _)) =>
        val row = props.revisions.head
        (row.revid, row.texthidden, row.suppressed, row.content) shouldBe
          (RevisionId(7002), true, true, None)
      case other => fail(s"not one found page: $other")
    backend.assertExhausted()
  }

  it should "read a revision without the keys as not hidden and not suppressed" in {
    val row = (Revisions.texthidden ++ Revisions.suppressed)
      .decode(ujson.read("""{"revid": 7001, "slots": {"main": {"content": "Example text"}}}""").obj)
    (row.texthidden, row.suppressed) shouldBe (false, false)
  }

  it should "ask for the prop that brings each flag" in {
    Revisions.texthidden.values shouldBe Set("content")
    Revisions.suppressed.values shouldBe Set("user")
    (Revisions.suppressed ++ Revisions.comment).values shouldBe Set("comment")
  }

  it should "take slotsha1 as a prop that brings suppressed, as the server does" in {
    val slotSha1Flag = Fields.flag("slotsha1hidden", Gate.anyOf("slotsha1"))
    (slotSha1Flag ++ Revisions.suppressed).values shouldBe Set("slotsha1")
  }

  "AllDeletedRevisions" should "group deleted revisions by page" in {
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "query",
        "list" -> "alldeletedrevisions",
        "adruser" -> "ExampleUser",
        "adrprop" -> "comment|ids",
        "adrlimit" -> "max"
      )(reply("alldeletedrevisions"))
    )
    val wiki = Wiki(TestWiki.config, backend)
    val fields = Revisions.ids ++ Revisions.comment
    wiki.pager(AllDeletedRevisions.byUser(UserName("ExampleUser"), fields)).all shouldBe Vector(
      DeletedPage(
        None,
        Namespace.Main,
        PageTitle("Example page"),
        Vector((7101L, None, Some("Example summary")))
      )
    )
    backend.assertExhausted()
  }

  it should "read a page id of 0, null or none as no page, and another as the page" in {
    def pageId(field: String) =
      AllDeletedRevisions
        .byUser(UserName("ExampleUser"), Revisions.ids)
        .decodeBatch(
          ApiResponse(
            ujson.read(
              s"""{"query":{"alldeletedrevisions":[{$field"ns":0,"title":"A","revisions":[]}]}}"""
            ),
            Nil,
            None,
            true
          )
        )
        .map(_.pageId)
    for field <- Seq("", """"pageid":0,""", """"pageid":null,""") do
      withClue(field)(pageId(field) shouldBe Vector(None))
    pageId(""""pageid":7,""") shouldBe Vector(Some(PageId(7)))
  }

  it should "fail with DecodeError when a page lacks its title" in {
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "query",
        "list" -> "alldeletedrevisions",
        "adruser" -> "ExampleUser",
        "adrprop" -> "ids",
        "adrlimit" -> "max"
      )(
        Reply.json(
          """{"batchcomplete":true,"query":{"alldeletedrevisions":[{"pageid":0,"ns":0,"revisions":[{"revid":7101,"parentid":0}]}]}}"""
        )
      )
    )
    val wiki = Wiki(TestWiki.config, backend)
    intercept[DecodeError](
      wiki.pager(AllDeletedRevisions.byUser(UserName("ExampleUser"), Revisions.ids)).all
    ).getMessage should include("key title is absent")
    backend.assertExhausted()
  }

  it should "fail with DecodeError when a page lacks its namespace" in {
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "query",
        "list" -> "alldeletedrevisions",
        "adruser" -> "ExampleUser",
        "adrprop" -> "ids",
        "adrlimit" -> "max"
      )(
        Reply.json(
          """{"batchcomplete":true,"query":{"alldeletedrevisions":[{"pageid":0,"title":"Example page","revisions":[{"revid":7101,"parentid":0}]}]}}"""
        )
      )
    )
    val wiki = Wiki(TestWiki.config, backend)
    intercept[DecodeError](
      wiki.pager(AllDeletedRevisions.byUser(UserName("ExampleUser"), Revisions.ids)).all
    ).getMessage should include("key ns is absent")
    backend.assertExhausted()
  }

  it should "read one page's deleted revisions" in {
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "query",
        "list" -> "alldeletedrevisions",
        "adrfrom" -> "ExampleUser",
        "adrto" -> "ExampleUser",
        "adrnamespace" -> "2",
        "adrprop" -> "ids",
        "adrlimit" -> "max"
      )(reply("alldeletedrevisions"))
    )
    val wiki = Wiki(TestWiki.config, backend)
    wiki
      .pager(AllDeletedRevisions.ofPage(Namespace.User, TitleText("ExampleUser"), Revisions.ids))
      .all should have size 1
    backend.assertExhausted()
  }

  it should "send adrslots=main with content, and read the content from slots.main" in {
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "query",
        "list" -> "alldeletedrevisions",
        "adruser" -> "ExampleUser",
        "adrprop" -> "content|ids",
        "adrslots" -> "main",
        "adrlimit" -> "max"
      )(reply("alldeletedrevisions-content"))
    )
    val wiki = Wiki(TestWiki.config, backend)
    val fields = Revisions.ids ++ Revisions.content ++ Revisions.texthidden
    val rows =
      wiki
        .pager(AllDeletedRevisions.byUser(UserName("ExampleUser"), fields))
        .all
        .flatMap(_.revisions)
    rows.map(row => (row.revid, row.content, row.texthidden)) shouldBe Vector(
      (RevisionId(7102), Some("Example deleted text"), false),
      (RevisionId(7101), None, true)
    )
    backend.assertExhausted()
  }

  it should "send adrslots=main from every entry point whose selection needs slot data" in {
    val main = Some(ParamValue.Multi(Seq("main")))
    def slotsOf(module: ListModule[?]) = module.params.toMap.get("adrslots")
    slotsOf(AllDeletedRevisions.byUser(UserName("ExampleUser"), Revisions.content)) shouldBe main
    slotsOf(
      AllDeletedRevisions.ofPage(Namespace.User, TitleText("ExampleUser"), Revisions.texthidden)
    ) shouldBe main
    slotsOf(
      AllDeletedRevisions(
        Revisions.slots,
        AllDeletedRevisionsParams().user(UserName("ExampleUser"))
      )
    ) shouldBe main
    slotsOf(AllDeletedRevisions.byUser(UserName("ExampleUser"), Revisions.ids)) shouldBe None
    slotsOf(
      AllDeletedRevisions(
        Revisions.content,
        AllDeletedRevisionsParams().user(UserName("ExampleUser")).slotsAll()
      )
    ) shouldBe Some(ParamValue.Single("*"))
  }

  it should "send a page's text without its namespace as adrfrom and adrto" in {
    val params = AllDeletedRevisions
      .ofPage(Namespace.File, TitleText("Example.jpg"), Revisions.ids)
      .params
      .toMap
    params("adrfrom") shouldBe ParamValue.Single("Example.jpg")
    params("adrto") shouldBe ParamValue.Single("Example.jpg")
    params("adrnamespace") shouldBe ParamValue.Multi(Seq("6"))
  }

  it should "send a text with its own colon as it is" in {
    val params =
      AllDeletedRevisions
        .ofPage(Namespace.Main, TitleText("Example: page"), Revisions.ids)
        .params
        .toMap
    params("adrfrom") shouldBe ParamValue.Single("Example: page")
  }

  "AllDeletedRevisions.ofPage" should "take a namespace, not a number" in {
    typeCheckErrors(
      "AllDeletedRevisions.ofPage(6, TitleText(\"X\"), Revisions.ids)"
    ) should not be empty
    typeCheckErrors(
      "AllDeletedRevisions.ofPage(Namespace.File, \"File:X\", Revisions.ids)"
    ) should not be empty
    typeCheckErrors(
      "AllDeletedRevisions.ofPage(Namespace.File, TitleText(\"X\"), Revisions.ids)"
    ) shouldBe empty
  }
