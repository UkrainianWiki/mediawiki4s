package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.io.IOException

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.model.Uri
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.testkit.*

class LogosSpec extends AnyFlatSpec with Matchers:

  private val png = Array[Byte](1, 2, 3)

  private def load(fetch: Fetch) =
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "query",
        "titles" -> "File:Globe.svg|File:Gone.svg",
        "prop" -> "imageinfo",
        "iiprop" -> "url",
        "iiurlwidth" -> "440"
      )(
        Reply.json(
          """{"batchcomplete":true,"query":{"pages":[
            |{"pageid":1,"ns":6,"title":"File:Globe.svg","imageinfo":[{
            |"url":"https://example.org/Globe.svg","descriptionurl":"https://example.org/d",
            |"thumburl":"https://example.org/440px-Globe.svg.png",
            |"thumbwidth":440,"thumbheight":400}]},
            |{"ns":6,"title":"File:Gone.svg","missing":true}]}}""".stripMargin
        )
      )
    )
    val wiki = Wiki(TestWiki.config, backend)(using VirtualTime[Identity])
    val logos = Logos.load(wiki, Vector("Globe.svg", "Gone.svg"), 440, fetch)
    backend.assertExhausted()
    logos

  "load" should "fetch each file's thumbnail and leave out a missing file" in {
    val logos = load(_ => png)
    logos.keySet shouldBe Set("Globe.svg")
    logos("Globe.svg").png.toVector shouldBe png.toVector
    (logos("Globe.svg").width, logos("Globe.svg").height) shouldBe (440, 400)
  }

  it should "leave out a logo whose thumbnail cannot be fetched" in {
    load((uri: Uri) => throw IOException(s"no ${uri.toString}")) shouldBe empty
  }
