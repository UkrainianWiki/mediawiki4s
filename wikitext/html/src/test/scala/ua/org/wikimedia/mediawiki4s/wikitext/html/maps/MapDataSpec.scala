package ua.org.wikimedia.mediawiki4s.wikitext.html.maps

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.expand.{PhpJson, Protocols}
import ua.org.wikimedia.mediawiki4s.wikitext.html.MapRules
import ua.org.wikimedia.mediawiki4s.wikitext.html.maps.MapError.*

class MapDataSpec extends AnyFlatSpec with Matchers:

  private val reader = MapReader(
    MapRules.ofWikimedia("uk.wikipedia.org", "Спеціальна:Map").copy(server = "https://m.example"),
    "/w",
    "uk",
    "uk",
    Protocols(Vector("https://"))
  )

  private def read(text: String) = reader.read(text).left.map(_.errors)

  private def right(text: String) =
    read(text).fold(errors => fail(errors.toString), identity)

  private def json(data: MapData) = PhpJson.write(PhpJson.Items(data.items))

  private def marked(symbol: String) =
    s"""{"type":"Feature","geometry":null,"properties":{"marker-symbol":"$symbol"}}"""

  private def collection(features: String*) =
    s"""{"type":"FeatureCollection","features":[${features.mkString(",")}]}"""

  "Nothing" should "be no data" in:
    Vector("", " \n", "0", "[]").map(text => read(text).map(_.items)).toSet shouldBe
      Set(Right(Vector.empty))

  "A text" should "be read without comments and last commas" in:
    json(right("""{"type":"Feature", // x
      |"geometry":null,
      |}""".stripMargin)) shouldBe """[{"type":"Feature","geometry":null}]"""

  it should "tell what is wrong, the first thing alone" in:
    val wrong = Vector(
      "{" -> BadJson("json-error-syntax"),
      """[{"type":"x"},5]""" -> NoObject,
      "null" -> NoObject,
      """[{"type":"0"},5]""" -> NoType,
      """{"type":5}""" -> NoType,
      """{"type":"x"}""" -> NotGeoJson
    )
    wrong.map((text, _) => read(text)) shouldBe wrong.map((_, error) => Left(Vector(error)))

  "Data of elsewhere" should "be an address" in:
    json(
      right(
        """[{"x":1,"service":"geomask","type":"ExternalData","ids":"Q1 , Q2","query":"a b*~é",
          |"properties":{"fill":"#fff"}},
          |{"type":"ExternalData","service":"geoline","ids":["Q1","Q2"]}]""".stripMargin
      )
    ) shouldBe
      """[{"type":"ExternalData","service":"geomask","url":"https://m.example/geoshape?getgeojson=1&ids=Q1%2CQ2&query=a+b%2A%7E%C3%A9","properties":{"fill":"#fff"}},""" +
      """{"type":"ExternalData","service":"geoline","url":"https://m.example/geoline?getgeojson=1&ids=Q1%2CQ2"}]"""

  it should "be a page" in:
    json(right("""{"type":"ExternalData","service":"page","title":"data:x_y.map"}""")) shouldBe
      """[{"type":"ExternalData","service":"page","url":"/w/api.php?format=json&formatversion=2&action=jsondata&title=Data%3Ax+y.map&uselang=uk"}]"""

  it should "tell of each title that is wrong" in:
    def page(title: String) = s"""{"type":"ExternalData","service":"page","title":"$title"}"""
    read(s"[${page("a.tab")},${page("b.map")},${page("c")}]") shouldBe
      Left(Vector(BadTitle("a.tab"), BadTitle("c")))

  it should "have its titles read though a page is wrong" in:
    reader
      .read(
        """[{"type":"Feature","geometry":null,"properties":{"title":"[1]"}},
          |{"type":"ExternalData","service":"page","title":"x"}]""".stripMargin
      )
      .left
      .map(_.titles) shouldBe Left(Vector("[1]"))

  "Titles" should "come from within, by languages too" in:
    val data = right(
      """{"type":"Feature","geometry":null,"_a":1,"more":{"_b":1,"properties":{"title":"[1]"}},
        |"properties":{"description":"[3]","title":"[2]"},
        |"crs":{"type":"name","properties":{"name":"x"}}}""".stripMargin
    )
    data.titles shouldBe Vector("[1]", "[2]", "[3]")
    json(data.withTitles(Vector("a", "b", "c"))) shouldBe
      """[{"type":"Feature","geometry":null,"more":{"properties":{"title":"a"}},""" +
      """"properties":{"description":"c","title":"b"},"crs":{"type":"name","properties":{"name":"x"}}}]"""

  it should "be read only when they have wikitext" in:
    val point = """"type":"Point","coordinates":[1,2]"""
    val data = right(
      s"""{$point,"properties":{"title":{"uk":"а","en":"","de":"''b''","fr":5},
         |"description":{"uk":""}}}""".stripMargin
    )
    data.titles shouldBe Vector("''b''")
    json(data.withTitles(Vector("<i>b</i>"))) shouldBe
      s"""[{$point,"properties":{"title":{"uk":"а","de":"<i>b</i>"}}}]"""

  it should "be read whatever they have when they are long" in:
    def titled(length: Int) =
      s"""{"type":"Feature","geometry":null,"properties":{"title":"${"я" * length}"}}"""
    right(titled(32_767)).titles shouldBe Vector.empty
    right(titled(32_768)).titles.size shouldBe 1

  "Markers" should "be counted by their names" in:
    val (first, counters, marker) =
      right(s"[${marked("-number")},${marked("-letter-x")},${marked("-number")},${marked("bar")}]")
        .numbered(Map("-number" -> 4))
    json(first) shouldBe
      s"[${marked("5")},${marked("a")},${marked("6")},${marked("bar")}]"
    counters shouldBe Map("-number" -> 6, "-letter-x" -> 1)
    marker.map(_.words) shouldBe Some("5")
    right(marked("-letter")).numbered(counters)(2).map(_.words) shouldBe Some("A")

  they should "have a colour when theirs is written as one" in:
    def colour(written: String) = right(
      s"""{"type":"Feature","geometry":null,"properties":{"marker-symbol":"-number","marker-color":"$written"}}"""
    ).numbered(Map.empty)(2).flatMap(_.colour)
    Vector("AbC", "#abc", "12ab9F", "#12ab9f").flatMap(colour) shouldBe
      Vector("#abc", "#abc", "#12ab9f", "#12ab9f")

  it should "stay at the last number and letter" in:
    val counters = Map("-number" -> 98, "-letter" -> 25)
    val (data, last, _) =
      right(
        (Vector.fill(2)(marked("-number")) ++ Vector.fill(2)(marked("-letter")))
          .mkString("[", ",", "]")
      )
        .numbered(counters)
    json(data) shouldBe s"[${marked("99")},${marked("99")},${marked("z")},${marked("z")}]"
    last shouldBe Map("-number" -> 99, "-letter" -> 26)

  it should "not be counted in a collection after the first one" in:
    val (data, _, marker) = right(
      s"[${collection(marked("-number"), marked("-number"))},${collection(marked("-number"))}]"
    ).numbered(Map.empty)
    json(data) shouldBe
      s"[${collection(marked("1"), marked("2"))},${collection(marked("-number"))}]"
    marker.map(_.words) shouldBe Some("1")

  "The id" should "be that of the data as PHP writes it" in:
    val text = """{"type":"ExternalData","service":"geoshape","ids":"Q1"}"""
    reader
      .copy(rules = reader.rules.copy(server = "https://maps.example.org"))
      .read(text)
      .map(_.id) shouldBe Right("_4aff33994b98cbf1a38c18555c17ade255b0c7d0")
    right("""{"type":"Point","coordinates":[1e400,1]}""").id shouldBe
      "_da39a3ee5e6b4b0d3255bfef95601890afd80709"

  "Data in data" should "be read as deep as PHP reads" in:
    def nested(depth: Int) =
      """{"type":"Feature","geometry":null,"a":""" + "[" * depth + "]" * depth + "}"
    right(nested(510)).id should have length 41
    read(nested(511)) shouldBe Left(Vector(BadJson("json-error-depth")))
