package ua.org.wikimedia.mediawiki4s.modules

import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.compiletime.testing.typeCheckErrors
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.model.PageLink
import ua.org.wikimedia.mediawiki4s.query.{PageResult, PropModule}
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.title.{Category, File, Namespace, PageTitle}

class LinkModulesSpec extends AnyFlatSpec with Matchers:

  private def pages(fixture: String): Vector[ujson.Obj] =
    ujson
      .read(Fixtures.load("/links", fixture))("query")("pages")
      .arr
      .map(_.obj)
      .toVector
      .map(ujson.Obj.from(_))

  private def page(fixture: String): ujson.Obj = pages(fixture).find(_.value.contains("pageid")).get

  private def missing(fixture: String): ujson.Obj =
    pages(fixture).find(_.value.contains("missing")).get

  private val everyCategory =
    Categories.title ++ Categories.sortkey ++ Categories.timestamp ++ Categories.hidden

  private val everyLangLink =
    LangLinks.link ++ LangLinks.url ++ LangLinks.langname ++ LangLinks.autonym

  "Links" should "name its module and yield prefixed parameters" in {
    Links().name shouldBe "links"
    Links().params shouldBe Vector("pllimit" -> Single("max"))
    Links(LinksParams().limit(2).namespace(Namespace.Main)).params shouldBe
      Vector("pllimit" -> Single("2"), "plnamespace" -> Multi(Seq("0")))
  }

  it should "decode links, and none for a page without the key" in {
    Links().decode(page("full")) shouldBe
      Vector(
        PageLink(Namespace.Main, PageTitle("Example one")),
        PageLink(Namespace.Help, PageTitle("Help:Example two"))
      )
    Links().decode(missing("full")) shouldBe empty
  }

  it should "read a slice as it reads a found page" in {
    Links().decodeSlice(page("full")) shouldBe Links().decode(page("full"))
    Links().decodeSlice(missing("full")) shouldBe empty
  }

  it should "be usable as a generator" in {
    Links.generator(LinksParams().limit(5)).generatorParams shouldBe
      Vector("generator" -> Single("links"), "gpllimit" -> Single("5"))
  }

  "Links, Templates and Images" should "send the limit max when the params set no limit" in {
    Links(LinksParams().namespace(Namespace.Main)).params should contain("pllimit" -> Single("max"))
    Links(LinksParams().namespace(Namespace.Main).limit(2)).params should
      (contain("pllimit" -> Single("2")) and not contain ("pllimit" -> Single("max")))
    Links.generator(LinksParams().namespace(Namespace.Main)).generatorParams should
      contain("gpllimit" -> Single("max"))
    Links.generator(LinksParams().namespace(Namespace.Main).limit(2)).generatorParams should
      (contain("gpllimit" -> Single("2")) and not contain ("gpllimit" -> Single("max")))

    Templates(TemplatesParams().namespace(Namespace.Template)).params should contain(
      "tllimit" -> Single("max")
    )
    Templates(TemplatesParams().namespace(Namespace.Template).limit(2)).params should
      (contain("tllimit" -> Single("2")) and not contain ("tllimit" -> Single("max")))
    Templates.generator(TemplatesParams().namespace(Namespace.Template)).generatorParams should
      contain("gtllimit" -> Single("max"))
    Templates
      .generator(TemplatesParams().namespace(Namespace.Template).limit(2))
      .generatorParams should
      (contain("gtllimit" -> Single("2")) and not contain ("gtllimit" -> Single("max")))

    Images(ImagesParams().dir(ImagesParams.Dir.Descending)).params should
      contain("imlimit" -> Single("max"))
    Images(ImagesParams().limit(2)).params should
      (contain("imlimit" -> Single("2")) and not contain ("imlimit" -> Single("max")))
    Images.generator(ImagesParams().dir(ImagesParams.Dir.Descending)).generatorParams should
      contain("gimlimit" -> Single("max"))
    Images.generator(ImagesParams().limit(2)).generatorParams should
      (contain("gimlimit" -> Single("2")) and not contain ("gimlimit" -> Single("max")))
  }

  "Templates and Images" should "decode their own key" in {
    Templates().name shouldBe "templates"
    Templates().decode(page("full")).map(_.title) shouldBe
      Vector("Template:Example one", "Template:Example two")
    Templates().decode(missing("full")) shouldBe empty
    Images().name shouldBe "images"
    Images().decode(page("full")) shouldBe
      Vector(File("Example one.png"), File("Example two.png"))
    Images().decode(
      ujson.Obj("images" -> ujson.Arr(ujson.Obj("ns" -> 6, "title" -> "Файл:Приклад.jpg")))
    ) shouldBe Vector(File("Приклад.jpg"))
    Templates.generator().generatorParams.head shouldBe "generator" -> Single("templates")
    Images.generator().generatorParams.head shouldBe "generator" -> Single("images")
    Templates().params shouldBe Vector("tllimit" -> Single("max"))
    Images().params shouldBe Vector("imlimit" -> Single("max"))
    Images().decodeSlice(page("full")) shouldBe Images().decode(page("full"))
  }

  "Categories" should "read exactly the selected fields" in {
    Categories(everyCategory)
      .decode(page("full"))
      .map(r => (r.ns, r.title, r.sortkey, r.sortkeyprefix, r.timestamp, r.hidden)) shouldBe
      Vector(
        (
          Namespace.Category,
          Category("Example one"),
          "4558414d504c45",
          "",
          Instant.parse("2026-01-02T03:04:05Z"),
          false
        ),
        (
          Namespace.Category,
          Category("Example two"),
          "4558414d504c45",
          "",
          Instant.parse("2026-01-02T03:04:05Z"),
          true
        )
      )
    Categories().decode(page("plain")).map(r => (r.ns, r.title)) shouldBe
      Vector(
        (Namespace.Category, Category("Example one")),
        (Namespace.Category, Category("Example two"))
      )
    Categories().decode(missing("full")) shouldBe empty
  }

  it should "read a localised category's title into the canonical prefix, the same map key" in {
    val localised = ujson.Obj(
      "pageid" -> 101,
      "ns" -> 0,
      "title" -> "Приклад",
      "categories" -> ujson.Arr(ujson.Obj("ns" -> 14, "title" -> "Категорія:Приклад_один"))
    )
    val rows = Categories().decode(localised)
    rows.map(_.title) shouldBe Vector(Category("Приклад один"))
    Map(rows.head.title -> 1).get(Category("Приклад один")) shouldBe Some(1)
  }

  it should "ask for the props its selection needs and no other" in {
    Categories().name shouldBe "categories"
    Categories().params shouldBe Vector("cllimit" -> Single("max"))
    Categories(Categories.title ++ Categories.hidden ++ Categories.sortkey).params should contain(
      "clprop" -> Multi(Seq("hidden", "sortkey"))
    )
    val ignored = CategoriesParams().prop(CategoriesParams.Prop.Timestamp)
    Categories(Categories.title ++ Categories.hidden, ignored).params.toMap.apply("clprop") shouldBe
      Multi(Seq("hidden"))
    Categories(Categories.title, ignored).params.map((name, _) => name) should not contain "clprop"
    Categories(Categories.title, CategoriesParams().limit(3)).params shouldBe
      Vector("cllimit" -> Single("3"))
  }

  it should "not compile a read of a field that was not selected" in {
    typeCheckErrors("Categories().decode(page(\"plain\")).head.sortkey").head.message should
      include("value sortkey is not a member of")
    typeCheckErrors(
      "Categories(Categories.title ++ Categories.hidden).decode(page(\"full\")).head.timestamp"
    ).head.message should include("value timestamp is not a member of")
    typeCheckErrors("Categories.title ++ Categories.title") should not be empty
  }

  it should "fail loudly when a selected field is missing from a row" in {
    val thrown =
      the[NoSuchElementException] thrownBy Categories(everyCategory).decode(page("plain"))
    thrown.getMessage should include("sortkey")
  }

  it should "read a slice as it reads a found page and work as a generator" in {
    Categories().decodeSlice(page("plain")) shouldBe Categories().decode(page("plain"))
    Categories.generator(CategoriesParams().limit(5)).generatorParams shouldBe
      Vector("generator" -> Single("categories"), "gcllimit" -> Single("5"))
    Categories.generator().generatorParams shouldBe
      Vector("generator" -> Single("categories"), "gcllimit" -> Single("max"))
  }

  "LangLinks" should "read exactly the selected fields" in {
    LangLinks(everyLangLink)
      .decode(page("full"))
      .map(r => (r.lang, r.title, r.url, r.langname, r.autonym))
      .head shouldBe
      (
        "de",
        PageTitle("Hilfe:Beispiel"),
        Some("https://de.example.org/wiki/Hilfe:Beispiel"),
        Some("German"),
        Some("Deutsch")
      )
    LangLinks().decode(page("plain")).map(r => (r.lang, r.title)) shouldBe
      Vector(("de", PageTitle("Hilfe:Beispiel")), ("fr", PageTitle("Aide:Exemple")))
    LangLinks().decode(missing("full")) shouldBe empty
  }

  it should "ask for the props its selection needs and no other" in {
    LangLinks().name shouldBe "langlinks"
    LangLinks().params shouldBe Vector("lllimit" -> Single("max"))
    LangLinks(LangLinks.link ++ LangLinks.url ++ LangLinks.autonym).params should contain(
      "llprop" -> Multi(Seq("autonym", "url"))
    )
    LangLinks(LangLinks.link, LangLinksParams().prop(LangLinksParams.Prop.Url)).params
      .map((name, _) => name) should not contain "llprop"
  }

  it should "not compile a read of a field that was not selected" in {
    typeCheckErrors("LangLinks().decode(page(\"plain\")).head.url").head.message should
      include("value url is not a member of")
    typeCheckErrors(
      "LangLinks(LangLinks.link ++ LangLinks.url).decode(page(\"full\")).head.autonym"
    ).head.message should include("value autonym is not a member of")
    typeCheckErrors("LangLinks.link ++ LangLinks.link") should not be empty
  }

  it should "fail loudly when a selected field is missing from a row" in {
    val holder = ujson.read("""{"langlinks":[{"lang":"xx"}]}""").obj
    val thrown = the[NoSuchElementException] thrownBy LangLinks(everyLangLink).decode(holder)
    thrown.getMessage should include("title")
  }

  it should "read a language name the wiki does not have, sent as the empty string, as None" in {
    val holder = ujson
      .read(
        """{"langlinks":[{"lang":"xx","title":"Example","langname":"","autonym":""},
          |{"lang":"de","title":"Beispiel","langname":"German","autonym":"Deutsch"},
          |{"lang":"yy","title":"Example"}]}""".stripMargin
      )
      .obj
    LangLinks(everyLangLink).decode(holder).map(r => (r.lang, r.langname, r.autonym)) shouldBe
      Vector(("xx", None, None), ("de", Some("German"), Some("Deutsch")), ("yy", None, None))
  }

  it should "read no url when the server leaves it out of a selected row" in {
    val holder = ujson.read("""{"langlinks":[{"lang":"xx","title":"Example"}]}""").obj
    LangLinks(LangLinks.link ++ LangLinks.url).decode(holder).map(r => (r.lang, r.url)) shouldBe
      Vector(("xx", None))
  }

  it should "keep the limit of the caller" in {
    LangLinks(LangLinks.link, LangLinksParams().limit(2)).params shouldBe
      Vector("lllimit" -> Single("2"))
  }

  it should "read a slice as it reads a found page" in {
    LangLinks().decodeSlice(page("plain")) shouldBe LangLinks().decode(page("plain"))
  }

  "Links, Templates and Images" should "read no rows for a null key and fail naming the key for a non-array" in {
    val nulled = ujson.read("""{"links":null,"templates":null,"images":null}""").obj
    val scalar = ujson.read("""{"links":5,"templates":"x","images":{}}""").obj
    Links().decode(nulled) shouldBe empty
    Templates().decode(nulled) shouldBe empty
    Images().decode(nulled) shouldBe empty
    (the[IllegalArgumentException] thrownBy Links().decode(scalar)).getMessage should
      include("links")
    (the[IllegalArgumentException] thrownBy Templates().decode(scalar)).getMessage should
      include("templates")
    (the[IllegalArgumentException] thrownBy Images().decode(scalar)).getMessage should
      include("images")
  }

  "wiki.query" should "run Links as a prop of a page" in {
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "query",
        "prop" -> "links",
        "titles" -> "Help:Example|Missing page",
        "pllimit" -> "max"
      )(
        Reply.json(
          """{"batchcomplete":true,"query":{"pages":[{"pageid":101,"ns":12,"title":"Help:Example","links":[{"ns":0,"title":"Example one"}]},{"ns":0,"title":"Missing page","missing":true}]}}"""
        )
      )
    )
    val wiki = Wiki(TestWiki.config, backend)
    val r = wiki.query
      .titles(Seq(PageTitle("Help:Example"), PageTitle("Missing page")))
      .prop(Links())
      .pages
      .all
    r.collect { case PageResult.Found(id, _, title, p, _) => (id, title, p.links) } shouldBe
      Vector((101L, "Help:Example", Vector(PageLink(Namespace.Main, PageTitle("Example one")))))
    r should contain(PageResult.Missing(Some(PageTitle("Missing page")), None))
    backend.assertExhausted()
  }

  it should "take Links as a generator" in {
    val wiki = Wiki(TestWiki.config, ScriptedBackend.sync())
    wiki.query
      .generator(Links.generator(LinksParams().limit(5)))
      .requests(50)
      .map(_.params) shouldBe
      Vector(Vector("generator" -> Single("links"), "gpllimit" -> Single("5")))
  }

  "The link-style props" should "refuse a caller's continue in the prop form inside F, sending nothing" in {
    val backend = ScriptedBackend.sync()
    val wiki = Wiki(TestWiki.config, backend)
    def failure[R, P](module: PropModule[?, R, P]): String =
      (the[IllegalArgumentException] thrownBy
        wiki.query.titles(Seq(PageTitle("A"))).prop(module).pages.all).getMessage
    failure(Links(LinksParams().continue("1|0|A"))) should
      startWith("plcontinue is set: the query engine continues prop=links itself")
    failure(Templates(TemplatesParams().continue("1|10|A"))) should
      startWith("tlcontinue is set: the query engine continues prop=templates itself")
    failure(Images(ImagesParams().continue("1|A.png"))) should
      startWith("imcontinue is set: the query engine continues prop=images itself")
    failure(Categories(Categories.title, CategoriesParams().continue("1|A"))) should
      startWith("clcontinue is set: the query engine continues prop=categories itself")
    failure(LangLinks(LangLinks.link, LangLinksParams().continue("1|de"))) should
      startWith("llcontinue is set: the query engine continues prop=langlinks itself")
    backend.sent shouldBe empty
    backend.assertExhausted()
  }

  it should "leave a continue in the generator form as it is" in {
    Links.generator(LinksParams().continue("1|0|A")).generatorParams shouldBe
      Vector(
        "generator" -> Single("links"),
        "gplcontinue" -> Single("1|0|A"),
        "gpllimit" -> Single("max")
      )
  }

  "A namespace in a row" should "read a wiki's own and the negative ones as typed namespaces" in {
    Categories.title.decode(ujson.Obj("ns" -> 100, "title" -> "Lexeme:X")).ns shouldBe
      Namespace(100)
    Search.page
      .decode(ujson.Obj("ns" -> -1, "title" -> "Special:X", "pageid" -> 7))
      .ns shouldBe Namespace.Special
    Redirects.title.decode(ujson.Obj("ns" -> -2, "title" -> "Media:X")).ns shouldBe
      Namespace.Media
  }
