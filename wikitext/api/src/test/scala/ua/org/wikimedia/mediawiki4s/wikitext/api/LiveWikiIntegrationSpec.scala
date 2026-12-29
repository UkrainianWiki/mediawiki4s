package ua.org.wikimedia.mediawiki4s.wikitext.api

import java.time.{Instant, ZoneId}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.tags.Slow

import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Limits
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules
import ua.org.wikimedia.mediawiki4s.{Integration, Wiki}

@Slow
class LiveWikiIntegrationSpec extends AnyFlatSpec with Matchers:

  "A live wiki" should "give what a text needs to be answered as the wiki does" taggedAs
    Integration in {
      val wiki = Wiki("en.wikipedia.org")
      val live = LiveWiki(wiki, Wiki("commons.wikimedia.org"), ZoneId.of("UTC"))
      val api = WikitextApi(live, LuaModules(), Limits.Default, () => Instant.now())
      val asked = Vector(
        "action" -> "parse",
        "contentmodel" -> "wikitext",
        "prop" -> "text|templates|links",
        "disablelimitreport" -> "1",
        "text" -> "{{convert|5|km|mi}} by [[Kilometre]] and [[No such page 7001]]"
      )
      val ours = api.answer(asked :+ "formatversion" -> "2")
      val sent = asked.drop(1).map((name, value) => name -> Single(value))
      val theirs = wiki.request(ApiRequest("parse", sent)).body("parse")
      ours.problems shouldBe empty
      ours.json("parse")("text") shouldBe theirs("text")
      def titles(answer: ujson.Value) = answer.arr.map(_("title").str).toSet
      titles(ours.json("parse")("templates")) shouldBe titles(theirs("templates"))
      titles(ours.json("parse")("links")) shouldBe titles(theirs("links"))
    }
