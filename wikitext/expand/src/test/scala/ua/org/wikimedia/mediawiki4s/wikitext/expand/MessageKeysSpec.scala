package ua.org.wikimedia.mediawiki4s.wikitext.expand

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import Problem.Kind.MessageNotKnown

class MessageKeysSpec extends AnyFlatSpec with Matchers:

  /** The messages that the saved pages lack when the site has only `messages`. */
  private def lacking(answers: Answers, messages: Map[String, String]): Set[String] =
    val wiki = answers.copy(site = answers.site.copy(messages = messages))
    val problems = answers.pages
      .filterNot(asksForMessages)
      .flatMap(page => Compared.of(page, wiki).ours.problems)
    problems.map(_.kind).collect { case MessageNotKnown(key) => key }.toSet

  /** Whether a page names a message itself, by `{{int:…}}` or as a page of the interface. */
  private def asksForMessages(answer: Answer): Boolean =
    val text = answer.page.text + answer.page.pages.values.mkString
    "(?i)int:|mediawiki:".r.findFirstIn(text).isDefined

  /** Without those of maps, coordinates, indicators, image maps, formulas and scans, which these
    * answers lack: the pages with them show them.
    */
  private val keys =
    val lacking = MapMessages.Keys ++ CoordinateMessages.Keys ++ IndicatorMessages.Keys ++
      ImageMapMessages.Keys ++ MathMessages.Keys ++ ScanMessages.Keys
    ExpansionSite.MessageKeys.filterNot(lacking.contains)

  "The keys of messages" should "be all that an expansion asks for by itself" in {
    for answers <- Vector(Answers.saved, Answers.savedInEnglish) do
      val known = answers.site.messages.filter((key, _) => keys.contains(key))
      known.keySet shouldBe keys.toSet
      lacking(answers, known) shouldBe empty
  }

  they should "have every one that is told not to be known" in {
    val asked = lacking(Answers.saved, Map.empty)
    asked.size should be > 50
    (asked -- ExpansionSite.MessageKeys) shouldBe empty
  }
