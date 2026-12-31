package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.nio.charset.StandardCharsets.UTF_8

import scala.util.Random

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ItemLinks.LeftOut
import MadeClaims.*
import MadeItems.item

class LineLinksSpec extends AnyFlatSpec with Matchers:

  private type Link = (Int, Int, Boolean)

  private def line(text: String): ItemLine =
    val bytes = s"$text,\nafter".getBytes(UTF_8)
    ItemLine.of(bytes, 0, bytes.length - "\nafter".length).get

  private def read(text: String): (Vector[Link], LeftOut) =
    val found = Vector.newBuilder[Link]
    val left =
      LineLinks.of(line(text))((property, value, isBest) => found += ((property, value, isBest)))
    (found.result(), left)

  private def linksOf(claims: (Int, Seq[String])*): Vector[Link] =
    read(withClaims(1, claims))(0)

  "The links of an item" should "be its values that are items, by property" in {
    linksOf(31 -> Seq(link(5)), 279 -> Seq(link(7), link(6)), 18 -> Seq(statement(text("x"))))
      .shouldBe(Vector((31, 5, true), (279, 7, true), (279, 6, true)))
    linksOf() shouldBe Vector.empty
    read(withClaims(1, Vector.empty).replace(""""claims":{}""", """"claims":[]"""))(0) shouldBe
      Vector.empty
  }

  they should "be the best where they are preferred, or where none is" in {
    val one = Seq(link(5), link(6, "preferred"), link(7), link(8, "preferred"))
    linksOf(31 -> one, 279 -> Seq(link(5))).toSet shouldBe
      Set((31, 6, true), (31, 8, true), (31, 5, false), (31, 7, false), (279, 5, true))
  }

  they should "be there once, as the best of their ranks" in {
    linksOf(31 -> Seq(link(5), link(5))) shouldBe Vector((31, 5, true))
    linksOf(31 -> Seq(link(5), link(5, "preferred"), link(6), link(6))).toSet shouldBe
      Set((31, 5, true), (31, 6, false))
  }

  they should "have no best one beside a preferred value that is unknown or none" in {
    for kind <- Vector("somevalue", "novalue") do
      linksOf(31 -> Seq(link(5), statement(without(kind), "preferred"))) shouldBe
        Vector((31, 5, false))
    linksOf(31 -> Seq(link(5), statement(text("x"), "preferred"))) shouldBe Vector((31, 5, false))
  }

  "What is no link" should "be counted by its reason" in {
    val claims = Vector(
      31 -> Seq(link(5, "deprecated"), link(6)),
      279 -> Seq(statement(without("somevalue")), statement(without("novalue"))),
      361 -> Seq(
        statement(without("somevalue"), "deprecated"),
        statement(entity(""""entity-type":"property","numeric-id":5,"id":"P5"""")),
        statement(entity(""""entity-type":"lexeme","id":"L5"""")),
        statement(entity(""""entity-type":"sense","id":"L5-S1"""")),
        statement(entity(""""entity-type":"entity-schema","id":"E5""""))
      ),
      18 -> Seq(statement(text("x")), statement(text("y"), "deprecated"))
    )
    val (links, left) = read(withClaims(1, claims))
    links shouldBe Vector((31, 6, true))
    left shouldBe LeftOut(deprecated = 2, unknown = 1, noValue = 1, otherEntities = 4)
  }

  "A value" should "be read by its id or by its number, whichever it has" in {
    val values = Vector(
      """"entity-type":"item","id":"Q5"""",
      """"entity-type":"item","numeric-id":5""",
      """"id":"Q5"""",
      """"numeric-id":5,"entity-type":"item"""",
      """"id":"Q5","other":{"a":[1,"}"]},"entity-type":"item""""
    )
    for value <- values do
      withClue(s"$value: ")(
        linksOf(31 -> Seq(statement(entity(value)))) shouldBe Vector((31, 5, true))
      )
    linksOf(31 -> Seq(link(Int.MaxValue))) shouldBe Vector((31, Int.MaxValue, true))
  }

  it should "be passed over when it is of a kind that is not known, whatever is in it" in {
    val values = Vector(
      """{"id":7,"numeric-id":"x","entity-type":[]}""",
      """{"id":"Q5","numeric-id":5,"entity-type":"item"}""",
      """["Q5"]"""
    )
    for value <- values do
      val snak = s"""{"snaktype":"value","datavalue":{"value":$value,"type":"new"}}"""
      withClue(s"$value: ")(
        linksOf(31 -> Seq(statement(snak), link(6))) shouldBe Vector((31, 6, true))
      )
    // The type may come first
    linksOf(
      31 -> Seq(
        statement(
          """{"snaktype":"value","datavalue":{"type":"wikibase-entityid",""" +
            """"value":{"id":"Q5"}}}"""
        )
      )
    ) shouldBe Vector((31, 5, true))
  }

  "A rank" should "not be one in a text, a qualifier or a reference" in {
    val preferred = """"rank":"preferred""""
    val qualifiers =
      s""","qualifiers":{"P1":[{$preferred,"snaktype":"value"}]},"qualifiers-order":["P1"]"""
    val references = s""","references":[{"hash":"a","snaks":{"P2":[{$preferred}]}}]"""
    val rank = Seq(link(5, "deprecated", qualifiers + references), link(6, more = qualifiers))
    linksOf(31 -> rank, 1 -> Seq(statement(text(s"\\$preferred}],{\"")), link(7))) shouldBe
      Vector((31, 6, true), (1, 7, true))
  }

  it should "be read before the value too" in {
    val turned = s"""{"rank":"deprecated","mainsnak":${without("somevalue")}}"""
    val other = """{"rank":"preferred","mainsnak":{"datavalue":{"value":{"id":"Q9"},""" +
      """"type":"wikibase-entityid"},"datatype":"wikibase-item","snaktype":"value"}}"""
    val (links, left) = read(withClaims(1, Vector(31 -> Seq(link(5), other, turned))))
    links.toSet shouldBe Set((31, 5, false), (31, 9, true))
    left shouldBe LeftOut(deprecated = 1)
  }

  "Texts that look like claims" should "mislead nobody" in {
    val text = """"claims":{"P31":[]},"sitelinks":{"xwiki":{}}"""
    val made = withClaims(1, Vector(31 -> Seq(link(5))), Vector("ukwiki"))
      .replace("Зразок 1", ujson.write(text).drop(1).dropRight(1))
    read(made)(0) shouldBe Vector((31, 5, true))
    sitesOf(made) shouldBe Vector("ukwiki")
  }

  /** Reads the whole JSON as a tree, and says what [[LineLinks]] should. */
  private def byTree(text: String): Set[Link] =
    val found =
      for
        (name, statements) <- ujson.read(text)("claims").obj.toVector
        ranks = statements.arr.map(_("rank").str)
        best = if ranks.contains("preferred") then "preferred" else "normal"
        one <- statements.arr
        if one("rank").str != "deprecated" && one("mainsnak")("snaktype").str == "value"
        value = one("mainsnak")("datavalue")
        if value("type").str == "wikibase-entityid" && value("value")("id").str.startsWith("Q")
      yield (name.drop(1).toInt, value("value")("id").str.drop(1).toInt, one("rank").str == best)
    found.toSet.filterNot((property, value, isBest) =>
      !isBest && found.contains((property, value, true))
    )

  "The links of 1,000 items" should "be those of a reader of the whole JSON" in {
    val random = Random(1)
    def one(): String =
      val rank = Vector("normal", "normal", "normal", "preferred", "deprecated")(random.nextInt(5))
      val more = if random.nextBoolean() then s""","references":[${link(3)}]""" else ""
      random.nextInt(8) match
        case 0 => statement(without("somevalue"), rank, more)
        case 1 => statement(text("""\"{[ "rank":"preferred" ]}\\"""), rank, more)
        case 2 => statement(entity(""""entity-type":"lexeme","id":"L5""""), rank, more)
        case _ => link(1 + random.nextInt(6), rank, more)
    for number <- 1 to 1000 do
      val claims = (1 to random.nextInt(5)).map(at => at -> Seq.fill(1 + random.nextInt(5))(one()))
      val made = withClaims(number, claims)
      val (links, _) = read(made)
      withClue(s"$made: "):
        links.toSet shouldBe byTree(made)
        links.distinct shouldBe links
  }

  "A line that is no JSON" should "be damaged, and no value of it be told" in {
    val whole = withClaims(1, Vector(31 -> Seq(link(5), link(6))), Vector("ukwiki"))
    val from = whole.indexOf(""""claims":""") + 9
    val until = whole.indexOf(""","sitelinks":""")
    val broken = Vector(
      whole.patch(from + 1, "x", 0),
      whole.replace("[{", "{["),
      whole.replace("P31", "Q31"),
      whole.replace("P31", "P0"),
      whole.replace("\"Q5\"", "\"Q0\""),
      whole.replace("\"Q5\"", "\"Q99999999999\""),
      whole.replace(""""rank":"normal"""", """"rank":7"""),
      whole.replace(""""rank":"normal"""", """"rank":"other""""),
      whole.replace(""""snaktype":"value",""", ""),
      whole.replace(""""id":"Q5"}""", """"id":"Q5""""),
      whole.replace("}]", "},]")
    ) ++ (from + 2 until until by 7).map(cut => whole.take(cut) + "}")
    for made <- broken do
      withClue(s"$made: "):
        the[DamagedLine].thrownBy(read(made)).what shouldBe ItemDump.NoJson
  }

  "A value without its data or its type" should "be damage, and no link that is missed unnoticed" in {
    val whole = withClaims(1, Vector(31 -> Seq(link(5))))
    val data =
      """"datavalue":{"value":{"entity-type":"item","numeric-id":5,"id":"Q5"},"type":"wikibase-entityid"},"""
    for lacking <- Vector(data -> "", ""","type":"wikibase-entityid"""" -> "") do
      val made = whole.replace(lacking(0), lacking(1))
      made should not be whole
      withClue(s"$made: "):
        the[DamagedLine].thrownBy(read(made)).what shouldBe ItemDump.NoJson
  }

  private def sitesOf(text: String): Vector[String] =
    val found = Vector.newBuilder[String]
    LineLinks.sites(line(text))(found += _)
    found.result()

  "An item without statements or pages" should "say so, else it is damaged" in {
    val whole = withClaims(1, Vector.empty)
    read(whole)(0) shouldBe Vector.empty
    a[DamagedLine] should be thrownBy read(whole.replace(""""claims":{},""", ""))
    a[DamagedLine] should be thrownBy sitesOf(whole.replace(""","sitelinks":{}""", ""))
  }

  "The wikis of an item" should "be those on which it has a page" in {
    sitesOf(withClaims(1, Vector.empty, Vector("ukwiki", "enwikiquote"))).toSet shouldBe
      Set("ukwiki", "enwikiquote")
    sitesOf(item("Q1")) shouldBe Vector.empty
    sitesOf(item("Q1").replace(""""sitelinks":{}""", """"sitelinks":[]""")) shouldBe Vector.empty
    a[DamagedLine] should be thrownBy
      sitesOf(withClaims(1, Vector.empty, Vector("ukwiki")).replace("[]}}}", "[]}"))
  }
