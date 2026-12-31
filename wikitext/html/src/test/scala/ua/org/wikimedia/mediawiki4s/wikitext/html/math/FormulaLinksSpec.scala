package ua.org.wikimedia.mediawiki4s.wikitext.html.math

import scala.collection.mutable

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.item.{EntityAnswer, EntitySource}
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind
import ua.org.wikimedia.mediawiki4s.wikitext.html.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.text.TextRules
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules
import ua.org.wikimedia.mediawiki4s.wikitext.math.Formula
import ua.org.wikimedia.mediawiki4s.wikitext.wikidata.{Wikidata, WikidataSettings}

/** What [[HtmlCases.formulaLinks]] cannot tell of the links in formulas. */
class FormulaLinksSpec extends AnyFlatSpec with Matchers:
  import FormulaLinksSpec.*

  private val wiki = HtmlCases.formulas.wiki

  private def render(text: String, source: EntitySource, limits: Limits = Limits.Default) =
    HtmlRenderer(
      wiki.site,
      PageRules(wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default),
      PageSource.of(Map.empty, wiki.site.syntax),
      limits,
      LuaModules().having(Wikidata(source, WikidataSettings.wikimedia("ukwiki")))
    ).render(PageTitle("Приклад"), text, wiki.at)

  private def formula(tex: String): String = Formula.mathMl(tex).fold(_.toString, identity)

  "A formula with qid" should "ask only for the things whose signs it has, and once" in {
    val source = Items(item("Q1", "a" -> "Q2", "b" -> "Q3"), thing("Q2", "Перша"), thing("Q3"))
    val page = render("<math qid=\"Q1\">a+a</math><math qid=\"Q1\">a</math>", source)
    page.problems shouldBe empty
    "href=\"[^\"]*\"".r.findAllIn(page.html).toVector should have size 3
    source.asked.toVector shouldBe Vector("Q1", "Q2").flatMap(EntityId.parse)
    page.used.entities shouldBe empty
  }

  it should "stand there without links when nobody knows about its item" in {
    val page = render("a<math qid=\"Q9\">a</math>b", Items())
    page.html shouldBe s"<p>a${formula("a")}b\n</p>"
    page.problems.map(_.kind) shouldBe Vector(Kind.ItemNotKnown("Q9"))
  }

  it should "do so when nobody knows about a thing" in {
    val page = render("<math qid=\"Q1\">a</math>", Items(item("Q1", "a" -> "Q9")))
    page.html shouldBe s"<p>${formula("a")}\n</p>"
    page.problems.map(_.kind) shouldBe Vector(Kind.ItemNotKnown("Q9"))
  }

  it should "be shown when a thing is not there, where MediaWiki shows nothing" in {
    val source = Items(item("Q1", "a" -> "Q9", "b" -> "Q2"), thing("Q2", "Друга"))
    source.missing += "Q9"
    val page = render("<math qid=\"Q1\">a+b</math>", source)
    page.problems shouldBe empty
    page.html should include("<mi>a</mi><mo stretchy=\"false\">+</mo><mrow href=")
  }

  it should "have the words of its signs in names, titles and the text of the page" in {
    val source = Items(item("Q1", "a" -> "Q2"), thing("Q2", "Друга"))
    val tag = "<math qid=\"Q1\">a</math>"
    val page = render(s"== b $tag ==\n<span title=\"$tag\">c</span> $tag", source)
    page.headings.map(_.anchor) shouldBe Vector("b_a")
    page.html should include("<span title=\"a\">c</span>")
    page.plainText.text should endWith regex "c\\s+a"
    page.plainText(TextRules.Reading).text should endWith("c")
  }

  "A page" should "not ask for items without end" in {
    val many = (1 to 6_000).map(n => s"<math qid=\"Q$n\">a</math>").mkString
    val source = Items()
    source.missing ++= (1 to 6_000).map(n => s"Q$n")
    val page = render(many, source)
    source.asked should have size 5_000
    page.problems.map(_.kind).distinct shouldBe Vector(Kind.OverLimit("formula-items"))
  }

  it should "not ask again and again for what nobody knows" in {
    val source = Items(item("Q1", "a" -> "Q8"))
    val page = render("<math qid=\"Q1\">a</math><math qid=\"Q9\">a</math>" * 100, source)
    source.asked.toVector shouldBe Vector("Q1", "Q8", "Q9").flatMap(EntityId.parse)
    page.problems.map(_.kind).distinct shouldBe
      Vector("Q8", "Q9").map(Kind.ItemNotKnown(_))
  }

  it should "not ask without end for what nobody knows" in {
    val source = Items()
    render((1 to 6_000).map(n => s"<math qid=\"Q$n\">a</math>").mkString, source): Unit
    source.asked should have size 5_000
  }

  it should "not get longer by the names of things without end" in {
    val source = Items(item("Q1", "a" -> "Q2"), thing("Q2", "Ж" * 120))
    val text = s"<math qid=\"Q1\">${"a " * 20_000}</math>"
    val page = render(text, source, Limits.Default.copy(includeBytes = 200_000L))
    page.html.length should be < 100_000
    page.problems.map(_.kind) shouldBe Vector(Kind.OverLimit("includeBytes"))
  }

private object FormulaLinksSpec:

  /** The items that are known, those that are `missing`, and which were asked for. */
  final class Items(known: (String, String)*) extends EntitySource:
    val asked: mutable.ArrayBuffer[EntityId] = mutable.ArrayBuffer.empty
    val missing: mutable.Set[String] = mutable.Set.empty

    def itemsOf(titles: Vector[PageTitle]): Map[PageTitle, Option[EntityId]] = Map.empty
    def entities(ids: Vector[EntityId]): Map[EntityId, EntityAnswer] =
      asked ++= ids
      val all = known.toMap
      ids
        .flatMap: id =>
          all
            .get(id.value)
            .map(EntityAnswer.Found(_))
            .orElse(Option.when(missing(id.value))(EntityAnswer.Missing))
            .map(id -> _)
        .toMap

  /** An item with parts, each a sign and what it stands for. */
  def item(id: String, parts: (String, String)*): (String, String) =
    val claims = parts.map: (sign, thing) =>
      ujson.Obj(
        "mainsnak" -> snak("P527", ujson.Obj("entity-type" -> "item", "id" -> thing)),
        "rank" -> "normal",
        "qualifiers" -> ujson.Obj("P416" -> ujson.Arr(snak("P416", sign)))
      )
    id -> ujson.write(
      ujson.Obj("id" -> id, "type" -> "item", "claims" -> ujson.Obj("P527" -> claims))
    )

  private def snak(property: String, value: ujson.Value): ujson.Obj = ujson.Obj(
    "snaktype" -> "value",
    "property" -> property,
    "datavalue" -> ujson.Obj("value" -> value)
  )

  /** One with a page on the wiki. */
  def thing(id: String, page: String = "Сторінка"): (String, String) =
    id -> ujson.write(
      ujson.Obj(
        "id" -> id,
        "type" -> "item",
        "labels" -> ujson.Obj("uk" -> ujson.Obj("language" -> "uk", "value" -> page)),
        "sitelinks" -> ujson.Obj("ukwiki" -> ujson.Obj("site" -> "ukwiki", "title" -> page))
      )
    )
