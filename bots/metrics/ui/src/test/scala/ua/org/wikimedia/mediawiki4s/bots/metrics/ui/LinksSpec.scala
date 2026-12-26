package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class LinksSpec extends AnyFlatSpec with Matchers:
  import LinksSpec.*

  private val Both =
    Links(Some("https://example.org/grant"), Map(2025 -> "https://example.org/report-2025"))

  private def put(links: Links, settings: String): ujson.Value =
    val json = ujson.read(settings)
    Links.put(links, json)
    json

  "An address" should "begin with https:// and name a site, with nothing else round it" in {
    for address <- Taken do withClue(address)(Links.isAddress(address) shouldBe true)
    for address <- Refused do withClue(address)(Links.isAddress(address) shouldBe false)
  }

  "Links" should "say which address cannot be one, and not repeat it" in {
    Both.problem shouldBe None
    Links.Empty.problem shouldBe None
    val why = "begins with https:// and names a site, as in https://example.org/page"
    Both.copy(grant = Some("http://example.org")).problem shouldBe
      Some(s"the address of the grant request is not one that $why")
    Both.copy(reports = Both.reports + (2024 -> "example.org")).problem shouldBe
      Some(s"the address of the report of 2024 is not one that $why")
  }

  they should "be none in settings of before there were any" in {
    Links.in(ujson.read("""{"zone": "UTC", "language": "en"}""")) shouldBe Links.Empty
  }

  they should "be read as they stand, but what is no text of a year" in {
    val text = """{"links": {"grant": "http://example.org", "more": 1, "reports":
      {"2025": "https://example.org/r", "2024": 5, "soon": "https://example.org/s"}}}"""
    Links.in(ujson.read(text)) shouldBe
      Links(Some("http://example.org"), Map(2025 -> "https://example.org/r"))
    for wrong <- Vector("""[]""", "\"a\"", "null", """{"grant": null, "reports": []}""") do
      withClue(wrong)(Links.in(ujson.read(s"""{"links": $wrong}""")) shouldBe Links.Empty)
  }

  they should "be put into settings that hold none, and taken out without a trace" in {
    val filled = put(Both, """{"zone": "UTC"}""")
    filled shouldBe ujson.read(
      """{"zone": "UTC", "links": {"grant": "https://example.org/grant",
        |"reports": {"2025": "https://example.org/report-2025"}}}""".stripMargin
    )
    Links.in(filled) shouldBe Both
    put(Links.Empty, ujson.write(filled)) shouldBe ujson.read("""{"zone": "UTC"}""")
  }

  they should "leave what else is there as it is" in {
    val held = """{"links": {"grant": "https://example.org/old", "more": [1],
      "reports": {"2024": 5, "soon": "x", "2023": "https://example.org/2023"}}}"""
    put(Both, held) shouldBe ujson.read(
      """{"links": {"grant": "https://example.org/grant", "more": [1], "reports":
        |{"2024": 5, "soon": "x", "2025": "https://example.org/report-2025"}}}""".stripMargin
    )
    for kept <- Vector(held, """{"links": 5}""", """{"links": {"grant": 5, "reports": []}}""") do
      withClue(kept)(put(Links.in(ujson.read(kept)), kept) shouldBe ujson.read(kept))
  }

  they should "be asked for whole" in {
    Links.asked(Links.json(Both)) shouldBe Both
    Links.asked(Links.json(Links.Empty)) shouldBe Links.Empty
    Links.json(Links.Empty) shouldBe ujson.Obj("grant" -> ujson.Null, "reports" -> ujson.Obj())
    val wrong = Vector(
      """{}""",
      """{"grant": null}""",
      """{"grant": 5, "reports": {}}""",
      """{"grant": null, "reports": []}""",
      """{"grant": null, "reports": {"2025": null}}""",
      """{"grant": null, "reports": {"soon": "https://example.org"}}"""
    )
    for json <- wrong do
      withClue(json)(an[Exception] should be thrownBy Links.asked(ujson.read(json)))
  }

object LinksSpec:

  /** Those that the page takes too, by the sample `addresses`. */
  val Taken: Vector[String] = Vector(
    "https://example.org",
    "https://example.org/",
    "https://example.org/wiki/Grants:Example_(2025)?action=view#Metrics",
    "https://example.org/wiki/Заявка",
    "https://example.org/a|b[c]'d",
    "https://приклад.example.org/звіт",
    "https://xn--80aikifvh.example.org/",
    "https://sub.example.org:8443/a",
    "https://example.org?year=2025"
  )

  val Refused: Vector[String] = Vector(
    "",
    "http://example.org/grant",
    "example.org/grant",
    "//example.org/grant",
    "ftp://example.org/grant",
    "javascript:alert(1)",
    "javascript://example.org/%0Aalert(1)",
    "https:example.org",
    "https://",
    "https:///grant",
    "https://example",
    "https://example..org",
    "https://-example.org",
    "https://example.org.",
    "https://example.org:port/",
    "https://example.org:99999/",
    "https://example.org/a b",
    " https://example.org",
    "https://example.org\n",
    "https://example.org/\u202Egro",
    "https://user@example.org/",
    "https://user:word@example.org/",
    "https://example.org\\@example.com/",
    "https://example.org/\"onclick=",
    "https://example.org/<b>"
  )
