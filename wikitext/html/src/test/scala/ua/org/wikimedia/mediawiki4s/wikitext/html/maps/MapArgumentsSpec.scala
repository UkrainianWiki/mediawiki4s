package ua.org.wikimedia.mediawiki4s.wikitext.html.maps

import scala.io.Source
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Tag, TagPage, TagPlace}
import ua.org.wikimedia.mediawiki4s.wikitext.html.MapRules
import ua.org.wikimedia.mediawiki4s.wikitext.html.maps.MapError.*
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules

/** What MediaWiki does is saved in `maps.jsonl`; here is what each attribute gives. */
class MapArgumentsSpec extends AnyFlatSpec with Matchers:
  import MapArgumentsSpec.*

  private val rules = MapRules.ofWikimedia("uk.wikipedia.org", "Спеціальна:Map")

  private def read(name: String, attributes: String, language: String = "uk") =
    MapArguments.of(Tag(name, attributes, Vector.empty, None, ""), InPage, rules, language)

  private def frame(attributes: String) = read("mapframe", s"width=200 height=100 $attributes")
  private def link(attributes: String) = read("maplink", attributes)

  "A map" should "need a width and a height" in:
    read("mapframe", "") shouldBe
      Left(Vector(MissingAttribute("width"), MissingAttribute("height")))
    read("mapframe", "width=x zoom=y") shouldBe Left(
      Vector(MissingAttribute("height"), BadAttribute("width"), BadAttribute("zoom"))
    )

  it should "have a width in pixels, or the whole of the page" in:
    val widths = Vector("007", "65535", "full", "100%", "50%")
      .map(width => read("mapframe", s"width=$width height=10").map(_.frame.map(_.width)))
    widths shouldBe Vector("007", "65535", "full", "full", "300").map(width => Right(Some(width)))
    Vector("0", "65536", "-5", "5px", "101%", "0%", "FULL", "9" * 400)
      .map(width => read("mapframe", s"width=$width height=10"))
      .toSet shouldBe Set(Left(Vector(BadAttribute("width"))))

  it should "have a height in pixels" in:
    read("mapframe", "width=1 height=007").map(_.frame.map(_.height)) shouldBe Right(Some(7))
    Vector("0", "-1", "65536", "full", "5%", "9" * 400)
      .map(height => read("mapframe", s"width=1 height=$height"))
      .toSet shouldBe Set(Left(Vector(BadAttribute("height"))))

  it should "stand at a side" in:
    frame("").map(_.frame.map(_.align)) shouldBe Right(Some("right"))
    read("mapframe", "width=1 height=1", "he").map(_.frame.map(_.align)) shouldBe
      Right(Some("left"))
    frame("align=' center '").map(_.frame.map(_.align)) shouldBe Right(Some("center"))
    read("mapframe", "width=full height=1 align=x").map(_.frame.map(_.align)) shouldBe
      Right(Some("none"))
    frame("align=none") shouldBe Left(Vector(BadAttribute("align")))

  it should "have no frame only without a text" in:
    val frameless = Vector("frameless", "frameless text=' '", "frameless text=x", "text=''")
    frameless.map(frame(_).map(_.isFrameless)) shouldBe
      Vector(true, true, false, false).map(Right(_))

  "A place" should "be a pair of numbers" in:
    val places = Vector(
      "latitude=50.45 longitude=-.5" -> Some((50.45, -0.5)),
      "latitude=90 longitude=360" -> Some((90.0, 360.0)),
      "latitude=90.1 longitude=361" -> None,
      "" -> None
    )
    places.map((text, _) => link(text).map(_.place)) shouldBe
      places.map((_, place) => Right(place))

  it should "not be half of one" in:
    Vector("latitude=1", "latitude=91 longitude=1", "longitude=1")
      .map(link)
      .toSet shouldBe Set(Left(Vector(HalfPlace)))
    // What is wrong already is not told twice
    link("latitude=x") shouldBe Left(Vector(BadAttribute("latitude")))

  it should "have no other form" in:
    Vector("+1", "1.", "1e2", "1,5", "", "1" * 100_000 + "x").foreach: number =>
      link(s"latitude='$number' longitude=1") shouldBe Left(Vector(BadAttribute("latitude")))

  "A zoom" should "be a whole number" in:
    Vector("007", "-0", "-100", "100").map(zoom => link(s"zoom=$zoom").map(_.zoom)) shouldBe
      Vector(7, 0, -100, 100).map(zoom => Right(Some(zoom)))
    Vector("101", "1.5", "", "x", "9" * 40).map(zoom => link(s"zoom='$zoom'")).toSet shouldBe
      Set(Left(Vector(BadAttribute("zoom"))))

  it should "be 0 when it is too long for any number, as PHP reads it" in:
    link(s"zoom=${"9" * 400}").map(_.zoom) shouldBe Right(Some(0))

  "A style" should "be one of the wiki's" in:
    link("").map(_.style) shouldBe Right("osm-intl")
    link("mapstyle=osm").map(_.style) shouldBe Right("osm")
    link("mapstyle=OSM") shouldBe Left(Vector(BadAttribute("mapstyle")))

  "A language" should "be left out when nobody knows it" in:
    val codes = Vector("de", "local", "be-tarask", "UK", "qqq", "../a", "")
    codes.map(code => link(s"lang='$code'").map(_.language)) shouldBe
      codes.map(code => Right(Option(code).filter(Set("de", "local", "be-tarask"))))

  it should "be that of the page without one" in:
    link("").map(_.shownLanguage) shouldBe Right("uk")
    link("lang=de").map(_.shownLanguage) shouldBe Right("de")
    read("maplink", "", "xx-none").map(_.shownLanguage) shouldBe Right("local")

  "The known languages" should "be those of the table for modules" in:
    val table = "languages/languages.tsv"
    val known = Using.resource(
      Source.fromInputStream(LuaModules.getClass.getResourceAsStream(table))(using "UTF-8")
    ): in =>
      in.getLines()
        .map(_.split('\t'))
        .collect { case Array(code, is, _*) if is.split(',').contains("known") => code }
        .toSet
    MapLanguages.Known shouldBe known

  "A class" should "be one name" in:
    link("class=a-B_1").map(_.className) shouldBe Right("a-B_1")
    link("class=''").map(_.className) shouldBe Right("")
    link("class='a b'") shouldBe Left(Vector(BadAttribute("class")))
    frame("class='<'") shouldBe Left(Vector(BadAttribute("class")))

object MapArgumentsSpec:

  /** The place of a tag that a page writes itself. */
  private object InPage extends TagPlace:
    def attributes: Vector[(String, String)] = Vector.empty
    def expanded(text: String, tagAt: Int => Option[Tag]): TagPage.Expanded =
      TagPage.Expanded(text, Vector.empty)
