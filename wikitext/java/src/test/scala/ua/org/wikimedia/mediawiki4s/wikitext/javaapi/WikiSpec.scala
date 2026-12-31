package ua.org.wikimedia.mediawiki4s.wikitext.javaapi

import java.util.{List as JavaList, Map as JavaMap}

import scala.jdk.OptionConverters.*

import org.scalatest.Assertion
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.modules
import ua.org.wikimedia.mediawiki4s.title.*
import ua.org.wikimedia.mediawiki4s.wikitext.{WikiSyntax, Wikitext}

import MadeUpSites.Site

class WikiSpec extends AnyFlatSpec with Matchers:

  private val titles = Vector(
    "example",
    " Example_page#part ",
    "template:example",
    "Шаблон:приклад",
    "ш:приклад",
    "Користувачка:exampleUser",
    "şablon:istanbul",
    "istanbul",
    "תבנית:example",
    "Bild:a.jpg",
    "image:a.jpg",
    "image talk:a.jpg",
    "Ex_ample:a",
    ":Category:a b",
    "special:Search",
    "a" * 256,
    "a[b",
    "a|b",
    "",
    "#x",
    "Template:"
  )

  private def queryOf(site: Site): ujson.Obj = ujson.Obj(site.modern("query").obj)

  private def sameTitles(wiki: Wiki, codec: TitleCodec): Assertion =
    titles.map(wiki.title(_).toScala) shouldBe titles.map(codec.normalize(_).toOption)

  private def refused(json: String): String =
    val message = intercept[IllegalArgumentException](Wiki.ofSiteInfo(json)).getMessage
    message.length should be < 300
    message

  private def changed(change: ujson.Obj => Unit): String =
    val answer = ujson.Obj.from(ujson.copy(MadeUpSites.all.head.modern).obj)
    change(answer)
    ujson.write(answer)

  "a wiki of its site information" should "name pages as TitleCodec does, in both formats" in {
    MadeUpSites.all.foreach: site =>
      val codec = TitleCodec(modules.SiteInfo.read(queryOf(site)))
      Vector(site.modern, site.old).foreach: answer =>
        withClue(s"$site: "):
          val wiki = Wiki.ofSiteInfo(ujson.write(answer))
          sameTitles(wiki, codec)
          wiki.syntax.titles.namespaces shouldBe codec.namespaces
  }

  it should "have the wiki's own words" in {
    MadeUpSites.all.foreach: site =>
      val words = modules.SiteInfo.readMarkupWords(queryOf(site))
      Vector(site.modern, site.old).foreach: answer =>
        withClue(s"$site: "):
          Wiki.ofSiteInfo(ujson.write(answer)).syntax.words shouldBe words
  }

  it should "find a redirect by its own word" in {
    val wiki = Wiki.ofSiteInfo(ujson.write(MadeUpSites.all(1).modern))
    wiki.redirect("#перенаправлення [[приклад]]").toScala shouldBe Some("Приклад")
    wiki.redirect("[[приклад]]").toScala shouldBe None
  }

  it should "know the other wikis when the answer names them" in {
    val json = changed(_("query")("interwikimap") = ujson.Arr(ujson.Obj("prefix" -> "w")))
    Wiki.ofSiteInfo(json).title("W:example").toScala shouldBe Some("w:example")
    Wiki.ofSiteInfo(changed(_ => ())).title("w:example").toScala shouldBe Some("W:example")
  }

  it should "take no notice of warnings and of sections that it does not know" in {
    val json = changed: answer =>
      answer("warnings") = ujson.Obj("query" -> ujson.Obj("warnings" -> "example"))
      answer("query")("statistics") = ujson.Obj("pages" -> 1)
    Wiki.ofSiteInfo(json).title("example").toScala shouldBe Some("Example")
  }

  it should "refuse an answer that is an error, with its code" in {
    refused("""{"error":{"code":"readapidenied","info":"x"}}""") should include("readapidenied")
    refused("""{"errors":[{"code":"readapidenied"}]}""") should include("readapidenied")
    refused("""{"error":"x"}""") should include("error")
  }

  it should "refuse an answer that lacks a section, and name it" in {
    val sections = "general namespaces namespacealiases magicwords functionhooks variables " +
      "extensiontags protocols"
    sections
      .split(' ')
      .foreach: section =>
        refused(changed(_("query").obj.remove(section): Unit)) should include(s"siprop=$section")
    refused("""{"batchcomplete":true}""") should include("query")
  }

  it should "refuse a section in another form, and tell where" in {
    refused(changed(_("query")("namespaces")("0") = 1)) should include("namespaces")
    refused(changed(_("query")("namespaces")("0").obj.remove("id"): Unit)) should include("id")
    refused(changed(_("query")("namespaces")("0")("id") = "0")) should include("id")
    refused(changed(_("query")("namespaces")("0")("id") = 0.5)) should include("id")
    refused(changed(_("query")("namespaces").obj.values.foreach(_.obj.remove("name")))) should
      include("name")
    refused(changed(_("query")("magicwords")(0)("aliases") = "x")) should include("aliases")
    refused(changed(_("query")("variables") = ujson.Obj())) should include("variables")
    refused(changed(_("query")("protocols") = ujson.Arr(1))) should include("protocols")
  }

  it should "refuse a text that is cut anywhere" in {
    val text = ujson.write(MadeUpSites.all.head.modern)
    text.indices.foreach(end => refused(text.take(end)))
    refused(text + "}") should include("JSON")
  }

  it should "refuse hostile JSON soon and without taking stack" in {
    refused("[" * 1_000_000) should include("JSON")
    refused("""{"a":""" * 500_000) should include("JSON")
    refused("9" * 1_000_000) should include("JSON")
    val digits = ujson
      .write(MadeUpSites.all.head.modern)
      .replace("\"id\":100", s"\"id\":${"9" * 1_000_000}")
    refused(digits) should include("id")
    refused(""""\ud800""") should include("JSON")
  }

  it should "keep half a surrogate as it is" in {
    val json = changed(_("query")("namespaces")("100")("name") = "a-b").replace("a-b", "a\\ud800b")
    Wiki.ofSiteInfo(json).title("a\ud800b:c").toScala shouldBe Some("a\ud800b:C")
  }

  "JSON" should "be read as ujson reads it" in {
    val texts = Vector(
      """{"a":[1,-2.5e+3,true,false,null,"\"\\\/\b\f\n\r\t\u0416"],"b":{},"c":[],"a ":""}""",
      " [ ] ",
      "\"Ж\"",
      "-0",
      """{"a":1,"a":2}"""
    )
    texts.foreach(text => asJson(Json.read(text)) shouldBe ujson.read(text))
    Vector(
      "",
      " ",
      "01",
      "1.",
      "-",
      "1e",
      "+1",
      "tru",
      "nul",
      "[1,]",
      "{,}",
      "{\"a\"}",
      "{a:1}",
      "[1 2]",
      "\"\\x\"",
      "\"\\u12G4\"",
      "\"\n\"",
      "[1]]",
      "'a'",
      ".5"
    ).foreach: text =>
      withClue(s"$text: "):
        intercept[IllegalArgumentException](Json.read(text)).getMessage should include("JSON")
  }

  private def asJson(value: Any): ujson.Value = value match
    case fields: JavaMap[?, ?] =>
      val read = ujson.Obj()
      fields.forEach((key, it) => read(key.toString) = asJson(it))
      read
    case values: JavaList[?] =>
      val read = ujson.Arr()
      values.forEach(it => read.arr += asJson(it): Unit)
      read
    case text: String        => ujson.Str(text)
    case flag: Boolean       => ujson.Bool(flag)
    case Json.Null.NULL      => ujson.Null
    case number: Json.Number => ujson.Num(number.text.toDouble)

  "the English wiki" should "name pages by MediaWiki's own namespaces" in {
    val codec = TitleCodec(
      NamespaceInfo(
        Namespace.Main,
        "",
        None,
        NamespaceInfo.Case.FirstLetter,
        content = true
      ) +:
        Namespace.CanonicalNames.toVector.map((id, name) =>
          NamespaceInfo(id, name, Some(name), NamespaceInfo.Case.FirstLetter, subpages = true)
        ),
      Vector(
        SiteInfo.NamespaceAlias(Namespace.File, "Image"),
        SiteInfo.NamespaceAlias(Namespace.FileTalk, "Image talk")
      )
    )
    Wiki.english.syntax.titles.namespaces shouldBe codec.namespaces
    sameTitles(Wiki.english, codec)
    Wiki.english.syntax.words shouldBe WikiSyntax.wikimedia(codec).words
  }

  "a wiki by hand" should "have its own names beside the English ones" in {
    val wiki = Wiki.builder
      .namespace(10, "Шаблон", "Ш")
      .namespace(100, "Портал_a")
      .language("uk")
      .build
    wiki.title("ш:приклад").toScala shouldBe Some("Шаблон:Приклад")
    wiki.title("template:приклад").toScala shouldBe Some("Шаблон:Приклад")
    wiki.title("портал a:приклад").toScala shouldBe Some("Портал a:Приклад")
    wiki.title("image:a.jpg").toScala shouldBe Some("File:A.jpg")
  }

  it should "follow the rule of its language for the first letter" in {
    Wiki.builder.language("tr").build.title("istanbul").toScala shouldBe Some("İstanbul")
    Wiki.builder.build.title("istanbul").toScala shouldBe Some("Istanbul")
  }

  it should "keep the first letter, but for the namespaces that MediaWiki always capitalises" in {
    val wiki = Wiki.builder.caseSensitive.build
    val kept = Vector("example", "Template:example", "File:a.jpg", "Category:a")
    kept.map(wiki.title(_).toScala) shouldBe kept.map(Some(_))
    Vector("Special", "User", "User talk", "MediaWiki", "MediaWiki talk").foreach: namespace =>
      wiki.title(s"$namespace:example").toScala shouldBe Some(s"$namespace:Example")
  }

  it should "refuse a namespace that no page can name" in {
    val builder = Wiki.builder
    Vector("", " _", "a:b").foreach: name =>
      intercept[IllegalArgumentException](builder.namespace(100, name))
      intercept[IllegalArgumentException](builder.namespace(100, "a", name))
    intercept[IllegalArgumentException](builder.namespace(0, "Main"))
  }

  it should "stay as it is when its builder goes on" in {
    val builder = Wiki.builder
    val wiki = builder.build
    builder.namespace(10, "Example"): Unit
    wiki.title("template:a").toScala shouldBe Some("Template:A")
  }

  "null" should "be refused by the name of the argument" in {
    def named(name: String)(call: => Any) =
      intercept[NullPointerException](call).getMessage shouldBe name
    val none: String = Option.empty[String].orNull
    named("json")(Wiki.ofSiteInfo(none))
    named("name")(Wiki.builder.namespace(10, none))
    named("aliases")(Wiki.builder.namespace(10, "a", none))
    named("language")(Wiki.builder.language(none))
    named("text")(Wiki.english.title(none))
    named("wikitext")(Wiki.english.redirect(none))
  }

  "a redirect" should "be found as Wikitext finds it" in {
    val texts = Vector("#REDIRECT [[a]]", "#redirect: [[Category:b|c]]", "x #REDIRECT [[a]]", "")
    texts.map(Wiki.english.redirect(_).toScala) shouldBe
      texts.map(Wikitext.redirect(_, Wiki.english.syntax))
  }
