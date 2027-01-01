package ua.org.wikimedia.mediawiki4s.wikitext.expand

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Compares the expansions with MediaWiki's own, which `scripts/wikitext-truth.sh save-expansions`
  * saved.
  */
class SavedExpansionsSpec extends AnyFlatSpec with Matchers:

  /** What the module does not have, by design. */
  private val NotYet = "not-yet"

  /** Pages that call modules, which are not here: the specs of `wikitextLua` has them. */
  private val Modules = "module"

  /** Pages that ask for the gender of accounts, two of which have told theirs. */
  private val Accounts = "account"

  /** The forms that MediaWiki gives for those two. */
  private val Told = Set("m", "f")

  /** Those of names that no account may have: they need no answer of the wiki. */
  private val NoAccounts = Set("account-11", "account-14", "account-15", "account-16", "account-18")

  for
    (wiki, answers) <- Vector(
      "Ukrainian" -> Answers.saved,
      "English" -> Answers.savedInEnglish,
      "Ukrainian" -> Answers.savedTitles,
      "Ukrainian" -> Answers.savedCoordinates,
      "English" -> Answers.savedCoordinatesInEnglish,
      "Ukrainian" -> Answers.savedSilent,
      "Ukrainian" -> Answers.savedMessages,
      "Ukrainian" -> Answers.savedSizes,
      "English" -> Answers.savedSizesInEnglish,
      "Ukrainian" -> Answers.savedFileAddresses,
      "Ukrainian" -> Answers.savedDateForms,
      "Ukrainian" -> Answers.savedProtections,
      "Ukrainian" -> Answers.savedRevisions,
      "Ukrainian" -> Answers.savedNumbers,
      "Ukrainian" -> Answers.savedCategories,
      "English" -> Answers.savedDateFormsInEnglish,
      "Ukrainian" -> Answers.savedSections,
      "German" -> Answers.savedSectionsInGerman,
      "Hebrew" -> Answers.savedSectionsInHebrew,
      "English" -> Answers.savedSectionsInEnglish
    )
    byGroup = answers.pages.groupBy(_.page.id.replaceFirst("(-\\d+)+$", ""))
    group <- (byGroup.keySet - NotYet - Accounts - Modules).toVector.sorted
  do
    s"The $wiki pages $group" should "be as MediaWiki has them" in {
      // Those with `#lsth`, which the next step brings.
      val now = byGroup(group).filterNot: one =>
        (one.page.text +: one.page.pages.values.toVector)
          .exists(text => text.contains("#lsth") || text.contains("-h:"))
      val compared = now.map(Compared.of(_, answers))
      compared.filter(_.waits).map(_.answer.page.id) shouldBe empty
      val wrong = compared.flatMap(_.difference)
      withClue(wrong.take(5).mkString("\n", "\n", "\n"))(wrong.size shouldBe 0)
    }

  "What an account has told of itself" should "be a problem, and never another form" in {
    for answers <- Vector(Answers.saved, Answers.savedInEnglish) do
      val compared =
        answers.pages.filter(_.page.id.startsWith(Accounts)).map(Compared.of(_, answers))
      val (told, others) = compared.partition(one => Told(one.answer.expanded))
      told.size should be > 5
      told.filterNot(_.waits).map(_.answer.page.id) shouldBe empty
      others.filterNot(_.waits).map(_.answer.page.id).toSet shouldBe NoAccounts
      others.filterNot(_.waits).flatMap(_.difference) shouldBe empty
  }
