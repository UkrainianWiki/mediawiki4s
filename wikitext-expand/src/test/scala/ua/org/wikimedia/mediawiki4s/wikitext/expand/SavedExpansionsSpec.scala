package ua.org.wikimedia.mediawiki4s.wikitext.expand

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Compares the expansions with MediaWiki's own, which `scripts/wikitext-truth.sh save-expansions`
  * saved.
  */
class SavedExpansionsSpec extends AnyFlatSpec with Matchers:

  /** What the module does not have, by design. */
  private val NotYet = "not-yet"

  for
    (wiki, answers) <- Vector("Ukrainian" -> Answers.saved, "English" -> Answers.savedInEnglish)
    byGroup = answers.pages.groupBy(_.page.id.replaceFirst("(-\\d+)+$", ""))
    group <- (byGroup.keySet - NotYet).toVector.sorted
  do
    s"The $wiki pages $group" should "be as MediaWiki has them" in {
      val compared = byGroup(group).map(Compared.of(_, answers))
      compared.filter(_.waits).map(_.answer.page.id) shouldBe empty
      val wrong = compared.flatMap(_.difference)
      withClue(wrong.take(5).mkString("\n", "\n", "\n"))(wrong.size shouldBe 0)
    }
