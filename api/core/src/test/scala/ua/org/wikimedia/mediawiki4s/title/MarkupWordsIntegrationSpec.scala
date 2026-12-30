package ua.org.wikimedia.mediawiki4s.title

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.modules.ExpandTemplates
import ua.org.wikimedia.mediawiki4s.{Integration, Wiki}

/** Asks two wikis whether the lists of the functions with a `#` and of those without still hold:
  * one that stands in neither has a word that calls it and fails.
  */
class MarkupWordsIntegrationSpec extends AnyFlatSpec with Matchers:

  private val Between = "@@"

  Vector("uk.wikipedia.org", "commons.wikimedia.org").foreach: host =>
    s"The functions of $host" should "be called in one way only" taggedAs Integration in {
      val wiki = Wiki(host)
      // Each word as it is not to be called.
      val calls = wiki.site.markupWords.functions.values.flatten.toVector.map: word =>
        if word.text.startsWith("#") then s"{{${word.text.drop(1)}:zz}}"
        else s"{{#${word.text}:zz}}"
      val expanded = wiki.call(ExpandTemplates(calls.mkString(Between))).wikitext.split(Between)
      expanded.length shouldBe calls.size
      // A template that is missing becomes a link to it, and an unknown function stays as it is.
      val called = calls
        .zip(expanded)
        .filterNot: (call, result) =>
          if call.startsWith("{{#") then result == call else result.startsWith("[[:")
      called shouldBe empty
    }
