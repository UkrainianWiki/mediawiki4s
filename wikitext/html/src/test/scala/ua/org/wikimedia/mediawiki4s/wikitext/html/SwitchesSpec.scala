package ua.org.wikimedia.mediawiki4s.wikitext.html

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.MarkupWords
import ua.org.wikimedia.mediawiki4s.title.MarkupWords.Word

class SwitchesSpec extends AnyFlatSpec with Matchers:

  private def of(words: (String, Word)*): Switches = listed(Set.empty)(words*)

  /** On a wiki that tells that it has the switches `ids`. */
  private def listed(ids: Set[String])(words: (String, Word)*): Switches =
    val others = words.groupMap((id, _) => id)((_, word) => word).view.mapValues(_.toSet).toMap
    Switches(MarkupWords(Set.empty, Map.empty, Map.empty, others, Vector.empty, ids))

  private val japanese = of(
    "notoc" -> Word("__NOTOC__", caseSensitive = false),
    "notoc" -> Word("＿＿目次非表示＿＿", caseSensitive = false),
    "index" -> Word("__INDEX__", caseSensitive = true)
  )

  "A switch" should "be found by each of its words, whatever character they begin with" in {
    japanese.read("a__notoc__b") shouldBe Switched("ab", Set("notoc"))
    japanese.read("a＿＿目次非表示＿＿b") shouldBe Switched("ab", Set("notoc"))
    japanese.read("___INDEX____index__") shouldBe Switched("___index__", Set("index"))
  }

  it should "be found in any case when its word begins with a letter" in {
    of("notoc" -> Word("Xnotoc__", caseSensitive = false)).read("axNOTOC__b") shouldBe
      Switched("ab", Set("notoc"))
  }

  it should "be found in any case when its word begins with a sign that has two" in {
    for (word, written) <- Vector("\u2160notoc__" -> "\u2170NOTOC__", "_\u24b6__" -> "_\u24d0__")
    do
      withClue(word):
        of("notoc" -> Word(word, caseSensitive = false)).read(s"a${written}b") shouldBe
          Switched("ab", Set("notoc"))
    val deseret = of("notoc" -> Word("\ud801\udc00__", caseSensitive = false))
    deseret.read("a\ud801\udc28__b") shouldBe Switched("ab", Set("notoc"))
  }

  it should "be found when its word begins with a character of a pattern" in {
    of("notoc" -> Word("^no", true), "index" -> Word("]in", true)).read("a^no]in-") shouldBe
      Switched("a-", Set("notoc", "index"))
  }

  private val disambiguation = "disambiguation" -> Word("__DISAMBIG__", caseSensitive = true)

  "A switch of an extension" should "be found when the wiki tells that it is one" in {
    listed(Set("disambiguation", "toc"))(disambiguation).read("a __DISAMBIG__ b") shouldBe
      Switched("a  b", Set("disambiguation"))
  }

  it should "stay in the text of a wiki that does not have it" in {
    listed(Set("toc", "notoc"))(disambiguation).read("a __DISAMBIG__ b") shouldBe
      Switched("a __DISAMBIG__ b", Set.empty)
    of(disambiguation).read("a __DISAMBIG__ b") shouldBe Switched("a __DISAMBIG__ b", Set.empty)
  }

  it should "be found whatever characters its name has" in {
    listed(Set("a-b_1", "a"))("a-b_1" -> Word("__AB__", true), "a" -> Word("__A__", true))
      .read("__A__x__AB__") shouldBe Switched("x", Set("a-b_1", "a"))
  }

  "The switches of MediaWiki itself" should "be known on a wiki that does not list them" in {
    of("notoc" -> Word("__NOTOC__", false)).read("a__NOTOC__") shouldBe
      Switched("a", Set("notoc"))
  }
