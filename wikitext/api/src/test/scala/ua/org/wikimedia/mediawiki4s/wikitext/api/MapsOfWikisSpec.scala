package ua.org.wikimedia.mediawiki4s.wikitext.api

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{Namespace, NamespaceInfo, TitleCodec}
import ua.org.wikimedia.mediawiki4s.wikitext.html.MapRules

class MapsOfWikisSpec extends AnyFlatSpec with Matchers:

  private def of(
      server: String,
      lang: String = "uk",
      special: String = "Спеціальна",
      tags: Set[String] = Set("ref", "mapframe", "maplink")
  ): Option[MapRules] =
    val names = Vector(
      NamespaceInfo(Namespace.Main, "", None, NamespaceInfo.Case.FirstLetter),
      NamespaceInfo(Namespace.Special, special, Some("Special"), NamespaceInfo.Case.FirstLetter)
    )
    MapsOfWikis.of(server, lang, TitleCodec(names).forLanguage(lang), tags)

  "A wiki of Wikimedia" should "have maps under its own domain and by its name for their page" in:
    of("https://uk.wikipedia.org") shouldBe
      Some(MapRules.ofWikimedia("uk.wikipedia.org", "Спеціальна:Map"))
    of("//de.wikisource.org", "de", "Spezial") shouldBe
      Some(MapRules.ofWikimedia("de.wikisource.org", "Spezial:Map"))

  it should "call that page as Kartographer does in its language" in:
    def page(lang: String) = of("https://a.wikipedia.org", lang, "S").map(_.specialPage)
    Vector("az", "sr", "sh", "ur", "en").flatMap(page) shouldBe
      Vector("S:Xəritə", "S:Мапа", "S:Mapa", "S:نقشہ", "S:Map")

  it should "have none without the extension" in:
    of("https://www.wikifunctions.org", tags = Set("ref")) shouldBe None

  it should "have none where maps have groups, which are not shown here" in:
    of("https://uk.wikivoyage.org") shouldBe None
    of("https://www.mediawiki.org") shouldBe None

  "Another wiki" should "have none, since it has a server of maps of its own" in:
    of("https://wiki.example.org") shouldBe None
    of("https://wikipedia.org.example.org") shouldBe None
    of("no address at all") shouldBe None
