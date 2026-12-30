package ua.org.wikimedia.mediawiki4s.title

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.{modules, DecodeError, Wiki}
import ua.org.wikimedia.mediawiki4s.testkit.*

class SiteInfoSpec extends AnyFlatSpec with Matchers:

  private def fx(): String = Fixtures.load("/siteinfo", "site")
  private def query(): ujson.Obj = ujson.read(fx())("query").obj
  private def site: SiteInfo = modules.SiteInfo.read(query())

  "SiteInfo.read" should "read the general section" in {
    (site.general.sitename, site.general.server, site.general.wikiid) shouldBe
      ("Example Wiki", "https://example.org", "examplewiki")
    (site.general.articlepath, site.general.scriptpath) shouldBe ("/wiki/$1", "/w")
    site.general.caseRule shouldBe NamespaceInfo.Case.CaseSensitive
    site.general.lang shouldBe "uk"
    site.general.mediaWikiVersion.get should be >= ((1, 43))
    site.general.maxuploadsize shouldBe Some(5368709120L)
    site.general.minuploadchunksize shouldBe 1024L
    site.general.miserMode shouldBe false
    site.general.timezone shouldBe "UTC"
    val q = query()
    q("general").obj("misermode") = true
    modules.SiteInfo.read(q).general.miserMode shouldBe true
    q("general")("timezone") = "Europe/Kyiv"
    modules.SiteInfo.read(q).general.timezone shouldBe "Europe/Kyiv"
  }

  it should "need the general keys every MediaWiki from 1.35 sends, and name the missing one" in {
    Vector("server", "articlepath", "scriptpath", "wikiid", "minuploadchunksize").foreach { key =>
      val q = query()
      q("general").obj.remove(key)
      (the[IllegalArgumentException] thrownBy modules.SiteInfo.read(q)).getMessage should
        include(key)
    }
  }

  it should "read what the interwiki map tells of a prefix" in {
    val q = query()
    q("interwikimap") = ujson.read("""[
      {"prefix": "plain", "url": "https://plain.example.org/$1"},
      {"prefix": "here", "url": "https://here.example.org/$1", "local": true, "protorel": true,
       "trans": true, "localinterwiki": true},
      {"prefix": "mul", "url": "https://mul.example.org/$1", "extralanglink": true,
       "linktext": "Many", "sitename": "A wiki of many"},
      {"prefix": "sco", "url": "https://sco.example.org/$1", "extralanglink": true}
    ]""")
    val read = modules.SiteInfo.read(q).interwikiMap
    read(0) shouldBe SiteInfo.Interwiki("plain", "https://plain.example.org/$1", false, None)
    val here = read(1)
    (here.protocolRelative, here.transcludable, here.currentWiki) shouldBe (true, true, true)
    here.extraLanguage shouldBe None
    read(2).extraLanguage shouldBe
      Some(SiteInfo.ExtraLanguage(Some("Many"), Some("A wiki of many")))
    read(3).extraLanguage shouldBe Some(SiteInfo.ExtraLanguage(None, None))
  }

  it should "read a null maxuploadsize as none" in {
    val q = query()
    q("general")("maxuploadsize") = ujson.Null
    modules.SiteInfo.read(q).general.maxuploadsize shouldBe None
  }

  it should "read namespaces, aliases, the interwiki map and extensions" in {
    val ns = site.namespaces.map(n => n.id -> n).toMap
    (
      ns(Namespace.Main).name,
      ns(Namespace.Talk).name,
      ns(Namespace.File).canonical,
      ns(Namespace.Special).canonical
    ) shouldBe ("", "Обговорення", Some("File"), Some("Special"))
    ns(Namespace.Main).canonical shouldBe None
    ns(Namespace.Main).content shouldBe true
    ns(Namespace.Talk).subpages shouldBe true
    ns(Namespace.Main).caseRule shouldBe NamespaceInfo.Case.CaseSensitive
    ns(Namespace.Special).caseRule shouldBe NamespaceInfo.Case.FirstLetter
    ns(Namespace.Media).canonical shouldBe Some("Media")
    ns.contains(Namespace(100)) shouldBe true
    site.namespaces.map(_.id) shouldBe sorted
    site.namespaces should have size 28
    site.namespaceAliases should contain(SiteInfo.NamespaceAlias(Namespace.File, "Image"))
    site.namespaceAliases should have size 27
    site.interwikiMap.map(_.prefix) should contain allOf ("w", "commons", "de")
    site.interwikiMap.forall(_.url.contains("$1")) shouldBe true
    site.interwikiMap.find(_.prefix == "de").map(_.language) shouldBe Some(Some("Deutsch"))
    site.extensions should have size 5
    site.extensions.head.name shouldBe Some("PagedTiffHandler")
    site.extensions.exists(_.version.isDefined) shouldBe true
  }

  it should "leave a section that was not requested empty, and need general" in {
    val g = ujson.Obj("general" -> query()("general"))
    val only = modules.SiteInfo.read(g)
    only.namespaces shouldBe empty
    only.namespaceAliases shouldBe empty
    only.interwikiMap shouldBe empty
    only.extensions shouldBe empty
    a[NoSuchElementException] should be thrownBy modules.SiteInfo.read(ujson.Obj())
  }

  it should "read an unknown case value as first-letter and a missing local flag as false" in {
    val q = query()
    q("namespaces")("0")("case") = "something-new"
    q("interwikimap").arr.foreach(_.obj.remove("local"))
    modules.SiteInfo.read(q).namespaces.find(_.id == Namespace.Main).map(_.caseRule) shouldBe
      Some(NamespaceInfo.Case.FirstLetter)
    modules.SiteInfo.read(q).interwikiMap.exists(_.local) shouldBe false
  }

  it should "name the section and the entry that failed" in {
    val q = query()
    q("namespaces")("6").obj.remove("name")
    val e1 = the[IllegalArgumentException] thrownBy modules.SiteInfo.read(q)
    e1.getMessage should (include("namespaces") and include("6"))

    val q2 = query()
    q2("interwikimap").arr(1).obj.remove("url")
    val e2 = the[IllegalArgumentException] thrownBy modules.SiteInfo.read(q2)
    e2.getMessage should (include("interwikimap") and include("commons"))

    val q3 = query()
    q3("namespacealiases").arr(0).obj.remove("alias")
    (the[IllegalArgumentException] thrownBy modules.SiteInfo.read(q3)).getMessage should
      include("namespacealiases")
  }

  it should "read an extension without a name" in {
    val q = query()
    q("extensions").arr(0).obj.remove("name")
    modules.SiteInfo.read(q).extensions should have size 5
  }

  it should "read every extension's type as a plain string" in {
    site.extensions.map(_.`type`) shouldBe Vector("media", "media", "media", "media", "skin")
  }

  it should "name the extension whose type is not a string" in {
    val q = query()
    q("extensions").arr(0)("type") = 7
    (the[IllegalArgumentException] thrownBy modules.SiteInfo.read(q)).getMessage should
      (include("extensions") and include("PagedTiffHandler") and include("type"))
  }

  it should "name the extension whose type is missing" in {
    val q = query()
    q("extensions").arr(0).obj.remove("type")
    (the[IllegalArgumentException] thrownBy modules.SiteInfo.read(q)).getMessage should
      (include("extensions") and include("PagedTiffHandler") and include("type"))
  }

  it should "read an alias of a wiki's own namespace, which the codec then parses" in {
    site.namespaceAliases should contain(SiteInfo.NamespaceAlias(Namespace(100), "Дод"))
    TitleCodec(site).parse("Дод:Example").map(_.ns) shouldBe Right(Namespace(100))
  }

  "mediaWikiVersion" should "parse the generator text" in {
    def version(g: String) = site.general.copy(generator = g).mediaWikiVersion
    version("MediaWiki 1.43.0") shouldBe Some((1, 43))
    version("MediaWiki 1.46.0-wmf.5") shouldBe Some((1, 46))
    version("Other") shouldBe None
    version("Not MediaWiki 1.43.0") shouldBe None
  }

  "modules.SiteInfo" should "ask for the five sections and decode them" in {
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "query",
        "meta" -> "siteinfo",
        "siprop" -> "general|namespaces|namespacealiases|interwikimap|extensions"
      )(Reply.fixture("/siteinfo", "site"))
    )
    Wiki(TestWiki.config, backend).call(modules.SiteInfo()).general.sitename shouldBe
      "Example Wiki"
    backend.assertExhausted()
  }

  it should "fail with DecodeError when an extension lacks its type" in {
    val q = ujson.read(fx())
    q("query")("extensions").arr(0).obj.remove("type")
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "query",
        "meta" -> "siteinfo",
        "siprop" -> "general|namespaces|namespacealiases|interwikimap|extensions"
      )(Reply.json(ujson.write(q)))
    )
    intercept[DecodeError](
      Wiki(TestWiki.config, backend).call(modules.SiteInfo())
    ).getMessage should
      include("PagedTiffHandler")
    backend.assertExhausted()
  }

  it should "send only the requested sections" in {
    modules.SiteInfoParams().prop(modules.SiteInfoParams.Prop.General).toParams shouldBe
      Vector("siprop" -> ParamValue.Multi(Seq("general")))
  }
