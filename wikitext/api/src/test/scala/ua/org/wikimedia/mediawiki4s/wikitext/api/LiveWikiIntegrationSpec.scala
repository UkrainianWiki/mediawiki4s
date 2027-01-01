package ua.org.wikimedia.mediawiki4s.wikitext.api

import java.time.Instant

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.tags.Slow
import sttp.client4.DefaultSyncBackend

import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Limits
import ua.org.wikimedia.mediawiki4s.{Integration, Wiki, WikiConfig}

@Slow
class LiveWikiIntegrationSpec extends AnyFlatSpec with Matchers:

  "A live wiki" should "give what a text needs to be answered as the wiki does" taggedAs
    Integration in {
      val wiki = Wiki("en.wikipedia.org")
      val items = Wiki(
        WikiConfig.forHost("www.wikidata.org").copy(maxLag = None),
        DefaultSyncBackend()
      )
      val live = LiveWiki(wiki, Wiki("commons.wikimedia.org"), items)
      val api = WikitextApi(live, live.scripting, Limits.Default, () => Instant.now())
      val asked = Vector(
        "action" -> "parse",
        "contentmodel" -> "wikitext",
        "prop" -> "text|templates|links",
        "disablelimitreport" -> "1",
        "text" -> ("{{convert|5|km|mi}} by [[Kilometre]] and [[No such page 7001]], " +
          "[[Mercury]], [[Mercury (disambiguation)]], " +
          "{{#property:P31|from=Q2}}")
      )
      val ours = api.answer(asked :+ "formatversion" -> "2")
      val sent = asked.drop(1).map((name, value) => name -> Single(value))
      val theirs = wiki.request(ApiRequest("parse", sent)).body("parse")
      ours.problems shouldBe empty
      ours.json("parse")("text") shouldBe theirs("text")
      theirs("text").str should include("mw-disambig")
      def titles(answer: ujson.Value) = answer.arr.map(_("title").str).toSet
      titles(ours.json("parse")("templates")) shouldBe titles(theirs("templates"))
      titles(ours.json("parse")("links")) shouldBe titles(theirs("links"))
    }

  it should "show a timeline as the wiki does, which has drawn it" taggedAs Integration in {
    val wiki = Wiki("en.wikipedia.org")
    val backend = DefaultSyncBackend()
    val live = LiveWiki(wiki, Wiki("commons.wikimedia.org"), Wiki("www.wikidata.org"), backend)
    val api = WikitextApi(live, live.scripting, Limits.Default, () => Instant.now())
    val text = """<timeline>
      |ImageSize = width:300 height:120
      |PlotArea = left:60 bottom:20 right:10 top:10
      |DateFormat = yyyy
      |Period = from:2000 till:2010
      |TimeAxis = orientation:horizontal
      |PlotData=
      |  bar:A from:2001 till:2005 text:"[[Kilometre|a & b]]"
      |</timeline>""".stripMargin
    val asked = Vector("contentmodel" -> "wikitext", "prop" -> "text", "text" -> text) :+
      "disablelimitreport" -> "1"
    val sent = asked.map((name, value) => name -> Single(value))
    // The wiki draws it when it is asked first.
    val theirs = wiki.request(ApiRequest("parse", sent)).body("parse")
    val ours = api.answer(("action" -> "parse") +: asked :+ "formatversion" -> "2")
    ours.problems shouldBe empty
    ours.json("parse")("text") shouldBe theirs("text")
    theirs("text").str should include("<area ")
  }
