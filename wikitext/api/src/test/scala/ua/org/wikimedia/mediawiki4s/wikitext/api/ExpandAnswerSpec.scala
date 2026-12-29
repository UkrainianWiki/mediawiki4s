package ua.org.wikimedia.mediawiki4s.wikitext.api

class ExpandAnswerSpec extends AnswerCases("expand"):

  "action=expandtemplates" should "answer as MediaWiki does" in allAnswerAsMediaWiki(32)

  it should "tell what is not expanded, without the text of the page" in:
    val answer = answered(
      "action" -> "expandtemplates",
      "text" -> "a {{NUMBEROFEDITS}} b {{NUMBEROFUSERS}}",
      "prop" -> "wikitext",
      "errorformat" -> "plaintext",
      "formatversion" -> "2"
    )
    answer.errorCode shouldBe None
    answer.problems should not be empty
    val told = answer.json("warnings").arr.map(_("text").str).toVector
    told should contain("Not as MediaWiki has it: NoVariable at 2-19, 22-39.")
    answer.json("warnings")(0)("code").str shouldBe "mediawiki4s-notrendered"
