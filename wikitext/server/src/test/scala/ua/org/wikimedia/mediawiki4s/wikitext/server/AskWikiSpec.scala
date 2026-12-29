package ua.org.wikimedia.mediawiki4s.wikitext.server

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.HttpError
import ua.org.wikimedia.mediawiki4s.wikitext.api.CasesWiki

import RecordedWiki.{answered, ofApi}

class AskWikiSpec extends AnyFlatSpec with Matchers:

  private val api = CasesWiki.api
  private val own = ofApi(api)

  private def expand(text: String) = Vector(
    "action" -> "expandtemplates",
    "format" -> "json",
    "formatversion" -> "2",
    "prop" -> "wikitext",
    "text" -> text
  )
  private val Whole = expand("a{{lc:B}}")
  private val WithProblem = expand("{{Special:Version}}")

  "A page that is whole" should "not be asked of the wiki" in:
    val wiki = RecordedWiki.of("{}")
    AskWiki(wiki, own).answered(Whole).json shouldBe own.answered(Whole).json
    wiki.requests shouldBe empty

  "A page with a problem" should "be the wiki's answer to the same request" in:
    own.answered(WithProblem).problems should not be empty
    val wiki = RecordedWiki.of("""{"expandtemplates":{"wikitext":"7"}}""")
    AskWiki(wiki, own).answered(WithProblem).json shouldBe
      ujson.read("""{"expandtemplates":{"wikitext":"7"}}""")
    wiki.requests shouldBe Vector(WithProblem)

  it should "be ours when the wiki does not answer" in:
    val wiki = RecordedWiki(_ => throw HttpError(503, None, ""))
    val answer = AskWiki(wiki, own).answered(WithProblem)
    answer.json shouldBe own.answered(WithProblem).json
    answer.json.obj.keySet should contain("warnings")
    val refusing = RecordedWiki.of("""{"error":{"code":"ratelimited"}}""", Some("ratelimited"))
    AskWiki(refusing, own).answered(WithProblem).json shouldBe own.answered(WithProblem).json

  "What is not supported here" should "be asked of the wiki too, but never what it may not do" in:
    val wiki = RecordedWiki.of("""{"parse":{}}""")
    val skin = Vector("action" -> "parse", "format" -> "json", "text" -> "a", "useskin" -> "vector")
    AskWiki(wiki, own).answered(skin).json shouldBe ujson.read("""{"parse":{}}""")
    val refused = Vector("action" -> "edit", "format" -> "json", "title" -> "A", "text" -> "b")
    AskWiki(wiki, own).answered(refused).json shouldBe own.answered(refused).json
    val secret = skin :+ ("logintoken" -> "ExampleSecret")
    AskWiki(wiki, own).answered(secret).json shouldBe own.answered(secret).json
    val odd = skin :+ (" action" -> "purge")
    AskWiki(wiki, own).answered(odd).json shouldBe own.answered(odd).json
    wiki.requests shouldBe Vector(skin)

  "A signature" should "not be asked of the wiki, which would sign with the server's address" in:
    val wiki = RecordedWiki.of("""{"parse":{}}""")
    val signed =
      Vector("action" -> "parse", "format" -> "json", "text" -> "a ~~~~", "onlypst" -> "1")
    AskWiki(wiki, own).answered(signed).json shouldBe own.answered(signed).json
    wiki.requests shouldBe empty
