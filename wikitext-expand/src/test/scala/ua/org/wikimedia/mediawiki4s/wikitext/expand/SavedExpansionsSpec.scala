package ua.org.wikimedia.mediawiki4s.wikitext.expand

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Compares the expansions with MediaWiki's own, which `scripts/wikitext-truth.sh save-expansions`
  * saved.
  */
class SavedExpansionsSpec extends AnyFlatSpec with Matchers:

  /** What the module does not have, by design. */
  private val NotYet = "not-yet"

  private val byGroup = Answers.saved.pages.groupBy(_.page.id.replaceFirst("(-\\d+)+$", ""))

  (byGroup.keySet - NotYet).toVector.sorted.foreach: group =>
    s"The pages $group" should "be as MediaWiki has them" in {
      val compared = byGroup(group).map(Compared.of(_, Answers.saved))
      val (whole, waiting) = compared.partition(!_.waits)
      info(s"${whole.size} compared, ${waiting.size} with a function that is not here")
      val wrong = whole.flatMap(_.difference)
      withClue(wrong.take(5).mkString("\n", "\n", "\n"))(wrong.size shouldBe 0)
    }
