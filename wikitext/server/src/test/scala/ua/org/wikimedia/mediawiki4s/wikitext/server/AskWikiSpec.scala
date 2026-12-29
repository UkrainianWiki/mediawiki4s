package ua.org.wikimedia.mediawiki4s.wikitext.server

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.HttpError
import ua.org.wikimedia.mediawiki4s.wikitext.api.CasesWiki

class AskWikiSpec extends AnyFlatSpec with Matchers:

  private val api = CasesWiki.api
  private val own = new Answers:
    export api.{answer, refusal}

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
    AskWiki(wiki, own).answer(Whole).json shouldBe own.answer(Whole).json
    wiki.requests shouldBe empty

  "A page with a problem" should "be the wiki's answer to the same request" in:
    own.answer(WithProblem).problems should not be empty
    val wiki = RecordedWiki.of("""{"expandtemplates":{"wikitext":"7"}}""")
    AskWiki(wiki, own).answer(WithProblem).json shouldBe
      ujson.read("""{"expandtemplates":{"wikitext":"7"}}""")
    wiki.requests shouldBe Vector(WithProblem)

  it should "be ours when the wiki does not answer" in:
    val wiki = RecordedWiki(_ => throw HttpError(503, None, ""))
    val answer = AskWiki(wiki, own).answer(WithProblem)
    answer.json shouldBe own.answer(WithProblem).json
    answer.json.obj.keySet should contain("warnings")
    val refusing = RecordedWiki.of("""{"error":{"code":"ratelimited"}}""", Some("ratelimited"))
    AskWiki(refusing, own).answer(WithProblem).json shouldBe own.answer(WithProblem).json

  "What is not supported here" should "be asked of the wiki too, but never what it may not do" in:
    val wiki = RecordedWiki.of("""{"parse":{}}""")
    val skin = Vector("action" -> "parse", "format" -> "json", "text" -> "a", "useskin" -> "vector")
    AskWiki(wiki, own).answer(skin).json shouldBe ujson.read("""{"parse":{}}""")
    val refused = Vector("action" -> "edit", "format" -> "json", "title" -> "A", "text" -> "b")
    AskWiki(wiki, own).answer(refused).json shouldBe own.answer(refused).json
    val secret = skin :+ ("logintoken" -> "ExampleSecret")
    AskWiki(wiki, own).answer(secret).json shouldBe own.answer(secret).json
    wiki.requests shouldBe Vector(skin)
