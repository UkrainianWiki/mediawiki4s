package ua.org.wikimedia.mediawiki4s.wikitext.api

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{Namespace, NamespaceInfo, SpecialPages, TitleCodec}
import ua.org.wikimedia.mediawiki4s.wikitext.html.MapRules

class MapsOfWikisSpec extends AnyFlatSpec with Matchers:

  private def of(
      server: String,
      special: String = "Спеціальна",
      names: Vector[String] = Vector("Map"),
      tags: Set[String] = Set("ref", "mapframe", "maplink")
  ): Option[MapRules] =
    val namespaces = Vector(
      NamespaceInfo(Namespace.Main, "", None, NamespaceInfo.Case.FirstLetter),
      NamespaceInfo(Namespace.Special, special, Some("Special"), NamespaceInfo.Case.FirstLetter)
    )
    val pages = SpecialPages(Vector(SpecialPages.Page("Map", names)), "uk")
    MapsOfWikis.of(server, TitleCodec(namespaces), pages, tags)

  "A wiki of Wikimedia" should "have maps under its own domain and by its name for their page" in:
    of("https://uk.wikipedia.org") shouldBe
      Some(MapRules.ofWikimedia("uk.wikipedia.org", "Спеціальна:Map"))
    of("//de.wikisource.org", "Spezial") shouldBe
      Some(MapRules.ofWikimedia("de.wikisource.org", "Spezial:Map"))

  it should "call that page as the wiki tells" in:
    of("https://sr.wikipedia.org", "Посебно", Vector("Мапа", "Map")).map(_.specialPage) shouldBe
      Some("Посебно:Мапа")

  it should "have none without the extension" in:
    of("https://www.wikifunctions.org", tags = Set("ref")) shouldBe None

  it should "have groups of maps where Wikimedia has them on" in:
    def groups(server: String) = of(server).map(rules => (rules.groups, rules.markerColours))
    for server <- Vector("https://uk.wikivoyage.org", "https://www.mediawiki.org") do
      groups(server) shouldBe Some((true, true))
    groups("https://uk.wikipedia.org") shouldBe Some((false, false))

  "Another wiki" should "have none, since it has a server of maps of its own" in:
    of("https://wiki.example.org") shouldBe None
    of("https://wikipedia.org.example.org") shouldBe None
    of("no address at all") shouldBe None
