package ua.org.wikimedia.mediawiki4s.title

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.{DecodeError, Wiki}
import ua.org.wikimedia.mediawiki4s.modules
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.title.MarkupWords.Word

class MarkupWordsSpec extends AnyFlatSpec with Matchers:

  private def read(answer: String): MarkupWords =
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "query",
        "meta" -> "siteinfo",
        "siprop" -> "extensiontags|functionhooks|variables|protocols|magicwords|doubleunderscores"
      )(Reply.json(answer))
    )
    val words = Wiki(TestWiki.config, backend).call(modules.SiteInfo.markupWords())
    backend.assertExhausted()
    words

  private val answer =
    """{"batchcomplete":true,"query":{
      |"extensiontags":["<pre>","<Ref>"],
      |"functionhooks":["if","ns","example","bcp47","lc"],
      |"variables":["pagename"],
      |"protocols":["ftp://","https://"],
      |"doubleunderscores":["toc","disambiguation"],
      |"magicwords":[
      |{"name":"if","aliases":["якщо","if"],"case-sensitive":false},
      |{"name":"ns","aliases":["ПН:","NS:"],"case-sensitive":false},
      |{"name":"bcp47","aliases":["#bcp47"],"case-sensitive":true},
      |{"name":"lc","aliases":["LC："],"case-sensitive":false},
      |{"name":"subst","aliases":["ПІДСТ:","SUBST:"],"case-sensitive":false},
      |{"name":"pagename","aliases":["НАЗВА_СТОРІНКИ","PAGENAME"],"case-sensitive":true}
      |]}}""".stripMargin

  "SiteInfo.markupWords" should "read the wiki's extension tags, variables, protocols and switches" in {
    val words = read(answer)
    words.extensionTags shouldBe Set("pre", "ref")
    words.variables shouldBe
      Map("pagename" -> Set(Word("НАЗВА_СТОРІНКИ", true), Word("PAGENAME", true)))
    words.protocols shouldBe Vector("ftp://", "https://")
    words.switches shouldBe Set("toc", "disambiguation")
  }

  it should "write a function's word with the # that a call of it needs, and without a colon" in {
    read(answer).functions shouldBe Map(
      "if" -> Set(Word("#якщо", false), Word("#if", false)),
      "ns" -> Set(Word("ПН", false), Word("NS", false)),
      "example" -> Set(Word("#example", false), Word("example", false)),
      "bcp47" -> Set(Word("#bcp47", true)),
      "lc" -> Set(Word("LC", false))
    )
  }

  it should "give the other magic words as the wiki lists them, their colon too" in {
    read(answer).others shouldBe Map("subst" -> Set(Word("ПІДСТ:", false), Word("SUBST:", false)))
  }

  it should "know the function without # that Wikimedia's wikis have switched off" in {
    val words = read(
      """{"batchcomplete":true,"query":{"functionhooks":["pagesinnamespace"],"magicwords":[
        |{"name":"pagesinnamespace","aliases":["PAGESINNAMESPACE:","PAGESINNS:"],
        |"case-sensitive":true}]}}""".stripMargin
    )
    words.functions shouldBe
      Map("pagesinnamespace" -> Set(Word("PAGESINNAMESPACE", true), Word("PAGESINNS", true)))
  }

  it should "know that a banner is called without the #" in {
    read("""{"query":{"functionhooks":["PAGEBANNER"]}}""").functions shouldBe
      Map("PAGEBANNER" -> Set(Word("PAGEBANNER", false)))
  }

  it should "give a function that it does not know both ways of calling it" in {
    val words = read(
      """{"query":{"functionhooks":["examplehook","#other"],"magicwords":[
        |{"name":"examplehook","aliases":["приклад:","examplehook"],"case-sensitive":true}]}}""".stripMargin
    )
    words.functions shouldBe Map(
      "examplehook" -> Set("#приклад", "приклад", "#examplehook", "examplehook")
        .map(Word(_, true)),
      "#other" -> Set(Word("#other", false))
    )
  }

  it should "give nothing for a section the answer lacks" in {
    read("""{"batchcomplete":true,"query":{}}""") shouldBe
      MarkupWords(Set.empty, Map.empty, Map.empty, Map.empty, Vector.empty, Set.empty)
    read("""{"batchcomplete":true,"query":{"functionhooks":["if"]}}""") shouldBe
      MarkupWords(
        Set.empty,
        Map("if" -> Set(Word("#if", false))),
        Map.empty,
        Map.empty,
        Vector.empty,
        Set.empty
      )
  }

  it should "fail on a malformed magic word, naming it" in {
    val broken =
      """{"query":{"functionhooks":["if"],"magicwords":[{"name":"if","aliases":1}]}}"""
    val failure = intercept[DecodeError](read(broken))
    failure.getMessage should include("siteinfo magicwords entry 'if'")
  }

  "A magic word" should "match in any case unless its case matters" in {
    Word("PAGENAME", true).matches("PAGENAME") shouldBe true
    Word("PAGENAME", true).matches("pagename") shouldBe false
    Word("ЯКЩО", false).matches("якщо") shouldBe true
    Word("if", false).matches("IF") shouldBe true
    Word("if", false).matches("ifeq") shouldBe false
  }
