package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.testkit.*

class DisplayNamesSpec extends AnyFlatSpec with Matchers:

  private def labels(steps: Step*)(titles: Vector[String]): Map[String, String] =
    val backend = ScriptedBackend.sync(steps*)
    val wiki = Wiki(TestWiki.config, backend)(using VirtualTime[Identity])
    val result = WikidataNames(wiki, "ukwiki", "uk").labels(titles)
    backend.assertExhausted()
    result

  "WikidataNames" should "give the label of each title's item in the wiki's language" in {
    labels(
      Step.api(
        "action" -> "wbgetentities",
        "sites" -> "ukwiki",
        "titles" -> "Довга Назва|Без мітки|Немає",
        "props" -> "labels|sitelinks",
        "languages" -> "uk",
        "sitefilter" -> "ukwiki"
      )(
        Reply.json(
          """{"success":1,"entities":{
            |"Q101":{"type":"item","id":"Q101",
            |"labels":{"uk":{"language":"uk","value":"Коротка назва"}},
            |"sitelinks":{"ukwiki":{"site":"ukwiki","title":"Довга Назва","badges":[]}}},
            |"Q102":{"type":"item","id":"Q102","labels":{},
            |"sitelinks":{"ukwiki":{"site":"ukwiki","title":"Без мітки","badges":[]}}},
            |"-1":{"site":"ukwiki","title":"Немає","missing":true}}}""".stripMargin
        )
      )
    )(Vector("Довга Назва", "Без мітки", "Немає")) shouldBe Map("Довга Назва" -> "Коротка назва")
  }

  it should "ask nothing for no title" in {
    labels()(Vector.empty) shouldBe Map.empty
  }

  "names" should "take the operator's name, else the label, else the title" in {
    val source = new NameSource:
      def labels(titles: Vector[String]): Map[String, String] =
        Map("A" -> "Label A", "B" -> "Label B")
    DisplayNames.names(Vector("A", "B", "C"), source, Map("B" -> "Mine")) shouldBe
      Vector("Label A", "Mine", "C")
  }

  "read" should "read a title, a tab and a name, skipping comments" in {
    DisplayNames.read(Vector("# a comment", "", "Довга_Назва\tКоротка", "Bad line")) shouldBe
      Map("Довга Назва" -> "Коротка")
  }

  "SiteId" should "name the wiki as Wikidata's sitelinks do" in {
    SiteId("uk.wikipedia") shouldBe "ukwiki"
    SiteId("be-tarask.wikipedia") shouldBe "be_taraskwiki"
    SiteId("uk.wikisource") shouldBe "ukwikisource"
  }
