package ua.org.wikimedia.mediawiki4s.modules

import java.time.Instant

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Flag, Multi, Single}
import ua.org.wikimedia.mediawiki4s.modules.generated.*
import ua.org.wikimedia.mediawiki4s.title.{Category, FileName, Namespace, PageRef, PageTitle}

/** The names a generator has to get right, read from the real generated classes. */
class GeneratedNamesSpec extends AnyFlatSpec with Matchers:

  "generated names" should "compile and send the wire name for keywords and separators" in {
    CategoryMembersParams(PageRef.category(Category("X")))
      .`type`(CategoryMembersParams.Type.Page, CategoryMembersParams.Type.Subcat)
      .toParams shouldBe Vector(
      "cmtitle" -> Single("Category:X"),
      "cmtype" -> Multi(Seq("page", "subcat"))
    )
    QueryParams().`export`().toParams shouldBe Vector("export" -> Flag)
    CategoryMembersParams(PageRef.category(Category("X")))
      .end(Instant.parse("2026-01-02T03:04:05Z"))
      .toParams shouldBe Vector(
      "cmtitle" -> Single("Category:X"),
      "cmend" -> Single("2026-01-02T03:04:05Z")
    )
    ImportParams().toParams shouldBe empty
  }

  it should "map enum values that are not identifiers" in {
    RecentChangesParams.Show.NotMinor.wire shouldBe "!minor"
    QueryParams.Exportschema.V0_11.wire shouldBe "0.11"
    ParamInfoParams.Helpformat.None.wire shouldBe "none"
    AllPagesParams.Prlevel.Empty.wire shouldBe ""
    EditParams.Contentformat.TextXWiki.wire shouldBe "text/x-wiki"
  }

  it should "treat an open enum's known value and Other alike through of" in {
    EditParams.Contentmodel.of("wikitext") shouldBe EditParams.Contentmodel.Wikitext
    EditParams.Contentmodel.of("example-model") shouldBe EditParams.Contentmodel.Other(
      "example-model"
    )
    EditParams.Contentmodel.of("example-model").wire shouldBe "example-model"
    QueryParams.Prop.Other("extracts").wire shouldBe "extracts"
    EditParams(PageRef.page(PageTitle("A")))
      .tags("a", "b")
      .contentmodel("wikitext")
      .toParams shouldBe
      Vector(
        "title" -> Single("A"),
        "tags" -> Multi(Seq("a", "b")),
        "contentmodel" -> Single("wikitext")
      )
    QueryParams().prop("extracts", QueryParams.Prop.Revisions).toParams shouldBe
      Vector("prop" -> Multi(Seq("extracts", "revisions")))
  }

  it should "send limits, the all specifier and a templated name" in {
    CategoryMembersParams(PageRef.category(Category("X")))
      .limit(10)
      .limitMax()
      .namespace(Namespace.Main, Namespace.Category)
      .namespaceAll()
      .toParams shouldBe
      Vector(
        "cmtitle" -> Single("Category:X"),
        "cmlimit" -> Single("max"),
        "cmnamespace" -> Single("*")
      )
    RevisionsParams()
      .contentformatSlot("main", RevisionsParams.ContentformatSlot.TextXWiki)
      .toParams shouldBe Vector("rvcontentformat-main" -> Single("text/x-wiki"))
  }

  it should "drop a flag that is turned off and replace a value set twice" in {
    EditParams(PageRef.page(PageTitle("A")))
      .bot()
      .minor()
      .bot(false)
      .summary("a")
      .summary("b")
      .toParams shouldBe
      Vector("title" -> Single("A"), "minor" -> Flag, "summary" -> Single("b"))
  }

  it should "derive the request of an action module and the parameters of a generator" in {
    EditParams(PageRef.page(PageTitle("A"))).toRequest shouldBe
      ApiRequest(
        "edit",
        Vector("title" -> Single("A")),
        Vector.empty,
        post = true,
        write = true,
        token = Some("csrf")
      )
    ParseParams().source(ParseParams.Source.Text("x", None, None)).toRequest.post shouldBe false
    LoginParams().password("x").toRequest.post shouldBe true
    val u =
      UploadParams()
        .filename(FileName("Example.png"))
        .file("Example.png", "image/png", Array[Byte](1, 2))
    u.toFiles.map(f => (f.name, f.fileName, f.contentType)) shouldBe
      Vector(("file", "Example.png", "image/png"))
    u.toRequest.files should have size 1
    CategoryMembersParams(PageRef.category(Category("Example"))).toGeneratorParams shouldBe
      Vector("generator" -> Single("categorymembers"), "gcmtitle" -> Single("Category:Example"))
  }

  it should "send a parameter the snapshot does not have" in {
    EditParams(PageRef.page(PageTitle("A"))).param("captchaid", Single("1")).toParams shouldBe
      Vector("title" -> Single("A"), "captchaid" -> Single("1"))
  }

  it should "look a value up by wire name" in {
    val params = EditParams(PageRef.page(PageTitle("A")))
    params.get("title") shouldBe Some(Single("A"))
    params.get("summary") shouldBe None
    params.contains("title") shouldBe true
    params.contains("summary") shouldBe false
    params.bot().get("bot") shouldBe Some(Flag)
    params.bot().bot(false).contains("bot") shouldBe false
  }
