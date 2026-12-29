package ua.org.wikimedia.mediawiki4s.wikitext.server

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.api.CasesWiki

class PassOnSpec extends AnyFlatSpec with Matchers:

  private val api = CasesWiki.api
  private val own = new Answers:
    export api.{answer, refusal}

  private def params(text: String) = HttpQuestion.form(text).get
  private def json(text: String) = ujson.read(text)

  "A read" should "be passed on to the wiki" in:
    val wiki = RecordedWiki.of("""{"batchcomplete":true,"query":{"pages":[]}}""")
    val sent = params("action=query&format=json&formatversion=2&titles=A|B&prop=info")
    PassOn(wiki, own).answer(sent).json shouldBe
      json("""{"batchcomplete":true,"query":{"pages":[]}}""")
    wiki.requests shouldBe Vector(sent)

  "A question about the wiki's API" should "be passed on, as Pywikibot asks it first" in:
    val wiki = RecordedWiki.of("""{"paraminfo":{"modules":[]}}""")
    val sent = params("action=paraminfo&format=json&modules=main|query")
    PassOn(wiki, own).answer(sent).json shouldBe json("""{"paraminfo":{"modules":[]}}""")
    wiki.requests shouldBe Vector(sent)

  "A read" should "be answered here about the user and the tokens, joined with the wiki's answer" in:
    val wiki = RecordedWiki.of("""{"batchcomplete":"","query":{"general":{"lang":"uk"}}}""")
    val sent = "action=query&format=json&meta=siteinfo|userinfo|tokens&uiprop=groups&type=csrf" +
      "&siprop=general"
    PassOn(wiki, own).answer(params(sent)).json shouldBe json(
      """{"batchcomplete":"","query":{"general":{"lang":"uk"},
        |"userinfo":{"id":0,"name":"127.0.0.1","anon":"","groups":["*"]},
        |"tokens":{"csrftoken":"+\\"}}}""".stripMargin
    )
    wiki.requests shouldBe
      Vector(params("action=query&format=json&meta=siteinfo&siprop=general"))

  it should "be answered here alone when it asks for nothing else" in:
    val wiki = RecordedWiki.of("{}")
    val sent = "action=query&format=json&formatversion=2&meta=tokens|userinfo&type=csrf|watch"
    PassOn(wiki, own).answer(params(sent)).json shouldBe json(
      """{"batchcomplete":true,"query":{"userinfo":{"id":0,"name":"127.0.0.1","anon":true},
        |"tokens":{"csrftoken":"+\\","watchtoken":"+\\"}}}""".stripMargin
    )
    wiki.requests shouldBe empty

  it should "read values that are separated in MediaWiki's other way" in:
    val wiki = RecordedWiki.of("{}")
    val sent = Vector("action" -> "query", "format" -> "json", "meta" -> "\u001fuserinfo")
    PassOn(wiki, own).answer(sent).json("query")("userinfo")("id").num shouldBe 0

  it should "give the wiki's own error through" in:
    val wiki = RecordedWiki.of("""{"error":{"code":"badvalue","info":"x"}}""", Some("badvalue"))
    val answer = PassOn(wiki, own).answer(params("action=query&format=json&meta=siteinfo|userinfo"))
    answer.errorCode shouldBe Some("badvalue")
    answer.json shouldBe json("""{"error":{"code":"badvalue","info":"x"}}""")

  it should "be refused when it has a secret, which is not repeated" in:
    val wiki = RecordedWiki.of("{}")
    val sent = "action=query&format=json&lgpassword=ExampleSecret&meta=siteinfo"
    val answer = PassOn(wiki, own).answer(params(sent))
    answer.errorCode shouldBe Some("mediawiki4s-unsupported")
    answer.json.render() should not include "ExampleSecret"
    wiki.requests shouldBe empty

  "Everything else" should "be answered or refused here" in:
    val wiki = RecordedWiki.of("{}")
    val answers = PassOn(wiki, own)
    for sent <- Vector(
        "action=edit&format=json&title=A&text=B",
        "action=login&format=json",
        "action=query&format=xml&meta=siteinfo",
        "action=query&format=json&callback=x&meta=siteinfo",
        "action=expandtemplates&format=json&prop=wikitext&text=a"
      )
    do answers.answer(params(sent)).json shouldBe own.answer(params(sent)).json
    wiki.requests shouldBe empty
