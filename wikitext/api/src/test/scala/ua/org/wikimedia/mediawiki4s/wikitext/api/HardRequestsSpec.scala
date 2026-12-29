package ua.org.wikimedia.mediawiki4s.wikitext.api

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Requests that nobody sends on purpose. */
class HardRequestsSpec extends AnyFlatSpec with Matchers:

  private def parsed(params: (String, String)*): ApiAnswer =
    val fixed = Vector("action" -> "parse", "contentmodel" -> "wikitext", "formatversion" -> "2")
    CasesWiki.api.answer(fixed ++ params)

  private val deep = Vector(
    "links" -> "[[" * 20000,
    "calls" -> "{{" * 20000,
    "comments of a summary" -> "/* " * 20000,
    "links without words" -> "~ [[|" * 9000,
    "links that do not end" -> "[[a|" * 15000,
    "words in a link" -> ("[[a|" + "b" * 60000 + "]]"),
    "brackets in links" -> "[[a (b" * 10000,
    "commas in a link" -> ("[[" + "a, " * 20000 + "|]]"),
    "brackets that do not close" -> ("[[" + "(" * 60000 + "|]]"),
    "empty brackets and commas" -> ("[[" + "(), " * 15000 + "|]]"),
    "brackets before a line's end" -> ("[[" + "(), " * 15000 + "\n|]]"),
    "brackets and commas" -> ("[[" + "(a), " * 15000 + "|]]"),
    "blanks in a comment" -> ("/* a" + " " * 60000 + "b */")
  )

  for (name, text) <- deep do
    s"A text of many $name" should "be answered" in:
      parsed("text" -> text, "pst" -> "1").errorCode shouldBe None

    it should "be answered as a summary" in:
      parsed("summary" -> text, "text" -> "", "prop" -> "").errorCode shouldBe None

  "An answer" should "show no tag of a summary" in:
    val evil = "<script>x</script> [[a|<img src=x onerror=y>]] /* <b onclick=z> */ [[%3Cscript%3E]]"
    val html =
      parsed("summary" -> evil, "text" -> "", "prop" -> "").json("parse")("parsedsummary").str
    "<(?!/?(?:a|span|bdi)\\b)".r.findFirstIn(html) shouldBe None

  it should "show no tag of a title, a wrapper or a redirect" in:
    val html = parsed(
      "text" -> "#REDIRECT [[A\" onclick=\"x]]",
      "title" -> "\" onclick=\"y",
      "wrapoutputclass" -> "\"><script>",
      "prop" -> "text|displaytitle|subtitle|categorieshtml"
    ).json("parse")
    for name <- Vector("text", "displaytitle", "subtitle", "categorieshtml") do
      html(name).str should not include "<script"
      "<[^>]*\" onclick".r.findFirstIn(html(name).str) shouldBe None

  it should "end when redirects lead to one another" in:
    val round = CasesWiki(
      ApiCases(
        ApiCase.saved.wiki,
        Vector(
          SavedCase("А", "#REDIRECT [[Б]]", 1, 1),
          SavedCase("Б", "#REDIRECT [[А]]", 2, 2)
        ),
        Vector.empty
      )
    )
    val api = CasesWiki.apiOf(round)
    val answer =
      api.answer(Vector("action" -> "parse", "page" -> "А", "redirects" -> "1", "prop" -> ""))
    answer.errorCode shouldBe None
    answer.json("parse")("redirects").arr.size shouldBe 2
