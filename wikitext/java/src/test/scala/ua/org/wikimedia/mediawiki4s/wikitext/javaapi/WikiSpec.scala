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

/** A wiki has the names and words that core reads of the same answers and that the Scala classes
  * have. In Scala, since the cases ask those and look at `Wiki.syntax` and `Json`, which no program
  * sees; what one sees is in `WikiTest`, in Java.
  */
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

  "a redirect" should "be found as Wikitext finds it" in {
    val texts = Vector("#REDIRECT [[a]]", "#redirect: [[Category:b|c]]", "x #REDIRECT [[a]]", "")
    texts.map(Wiki.english.redirect(_).toScala) shouldBe
      texts.map(Wikitext.redirect(_, Wiki.english.syntax))
  }
