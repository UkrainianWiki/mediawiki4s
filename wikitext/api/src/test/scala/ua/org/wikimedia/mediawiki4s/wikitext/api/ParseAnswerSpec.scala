package ua.org.wikimedia.mediawiki4s.wikitext.api

class ParseAnswerSpec extends AnswerCases("parse"):

  "action=parse" should "answer as MediaWiki does" in allAnswerAsMediaWiki(150)

  it should "refuse pages that are no wikitext" in:
    val cases = ApiCase.saved.of("parse").filter(one => OfCode(one.id))
    cases.map(one => CasesWiki.api.answer(one.params).errorCode).distinct shouldBe
      Vector(Some("mediawiki4s-unsupported"))
    cases.map(_.id).toSet shouldBe OfCode

  it should "tell what is not known in a text that is saved" in:
    val answer =
      CasesWiki.api.answer(ApiCase.saved.of("parse").find(_.id == "parse-pst-problems").get.params)
    answer.problems should have size 1
    answer.json("warnings")("parse")("warnings").str should include("NoVariable")

  it should "be new each time, so that who gets it may change it" in:
    val asked = Vector("action" -> "parse", "text" -> "a", "contentmodel" -> "wikitext") ++
      Vector("prop" -> "jsconfigvars", "formatversion" -> "2")
    CasesWiki.api.answer(asked).json("parse")("jsconfigvars")("a") = 1
    CasesWiki.api.answer(asked).json("parse")("jsconfigvars") shouldBe ujson.Obj()

  "A title" should "be of a module when no message tells of documentation" in:
    val page = CasesWiki(ApiCase.saved).site.syntax.titles.parse("Модуль:X/doc").toOption.get
    ContentModels.of(page, "") shouldBe "Scribunto"
    ContentModels.of(page, "Module:$1/doc") shouldBe "wikitext"

  private val OfCode =
    Set("css", "user", "module", "module-page").map(name => s"parse-model-$name")
