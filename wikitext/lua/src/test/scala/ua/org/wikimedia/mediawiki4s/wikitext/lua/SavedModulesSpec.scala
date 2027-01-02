package ua.org.wikimedia.mediawiki4s.wikitext.lua

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Answer, Answers, Compared}

/** What `scripts/wikitext-truth.sh save-modules` saved, and the pages about titles, which have a
  * file of their own and the same wiki.
  */
object SavedModules:

  lazy val answers: Answers =
    val titles = Answers.savedIn("/modules/titles.jsonl")
    val others = Answers.savedIn("/modules/mediawiki-1.47.jsonl")
    others.copy(pages = others.pages ++ titles.pages)

  /** The pages about styles of templates, which other parsers are not asked. */
  lazy val styles: Answers = Answers.savedIn("/modules/template-styles.jsonl")

  /** Those about protections and the wiki's numbers, which other parsers are not told. */
  lazy val facts: Answers = Answers.savedIn("/modules/facts.jsonl")

  /** Those that ask how many pages categories have. */
  lazy val categories: Answers = Answers.savedIn("/modules/categories.jsonl")

  /** Those that call parser functions with blanks around the arguments. */
  lazy val calls: Answers = Answers.savedIn("/modules/calls.jsonl")

  /** Those that ask whether pages are of disambiguation, in a wiki with that extension. */
  lazy val disambiguation: Answers = Answers.savedIn("/modules/disambiguation.jsonl")

  /** Those that take parts of pages, in a wiki with that extension. */
  lazy val sections: Answers = Answers.savedIn("/modules/sections.jsonl")

  private val lua = LuaModules()

  /** What is not the same, `None` when all is. */
  def difference(answer: Answer): Option[String] = difference(answer, answers)

  /** The same for an answer of `others`. */
  def difference(answer: Answer, others: Answers): Option[String] =
    Compared.of(answer, others, lua).copy(alike = withoutId).difference

  /** MediaWiki makes the id of an error's notice from the calls that led to it. */
  private def withoutId(text: String): String =
    text.replaceAll("mw-scribunto-error-[0-9a-f]{8}", "mw-scribunto-error-")

/** Compares what modules give with MediaWiki's own answers. */
class SavedModulesSpec extends AnyFlatSpec with Matchers:

  private def ByNumber = "a page asked for by its number, which no source is asked for"
  private def Special = "the wiki does not list such a special page"
  private def Length = "the wiki's words for lengths of time are not here"

  private def NotKnown = "asks for a message of the wiki that is not there, which is a problem"

  private def Comments = "a table with comments, which Commons does not keep when it is saved"

  /** Answers that we do not give, with the reason. */
  private val Others = Map(
    "line-4" -> NotKnown,
    "line-8" -> NotKnown,
    "line-12" -> NotKnown,
    "line-16" -> NotKnown,
    "title page-46" -> Special,
    "title new-14" -> ByNumber,
    "title new-15" -> ByNumber,
    "title new-17" -> ByNumber,
    "title batch-3" -> Special,
    "language length-1" -> Length,
    "language length-2" -> Length,
    "language length-3" -> Length,
    "language length-4" -> Length,
    "message-15" -> NotKnown,
    "message-20" -> "asks for the wiki's text in another language",
    "message-23" -> NotKnown,
    "table-of-commons-88" -> Comments,
    "table-of-commons-89" -> Comments,
    "mark-4" -> "MediaWiki numbers the marks of a page with modules from 1, seen in a cut mark only"
  )

  private val byGroup =
    Vector(
      SavedModules.answers,
      SavedModules.styles,
      SavedModules.facts,
      SavedModules.categories,
      SavedModules.calls
    ).flatMap(_.pages)
      .groupBy(_.page.id.replaceFirst("(-\\d+)+$", ""))

  "The modules that give coordinates" should "be as MediaWiki has them" in {
    val wiki = Answers.savedCoordinates
    val pages = wiki.pages.filter(_.page.id.startsWith("module-"))
    pages should not be empty
    pages.flatMap(SavedModules.difference(_, wiki)) shouldBe empty
  }

  "The modules that ask for pages of disambiguation" should "be as MediaWiki has them" in {
    val wiki = SavedModules.disambiguation
    val wrong = wiki.pages.flatMap(SavedModules.difference(_, wiki))
    withClue(wrong.take(5).mkString("\n", "\n", "\n"))(wrong shouldBe empty)
    wiki.pages should not be empty
  }

  "The modules that take parts of pages" should "be as MediaWiki has them" in {
    val wiki = SavedModules.sections
    val wrong = wiki.pages.flatMap(SavedModules.difference(_, wiki))
    withClue(wrong.mkString("\n", "\n", "\n"))(wrong shouldBe empty)
    wiki.pages should not be empty
  }

  for group <- byGroup.keySet.toVector.sorted do
    s"The pages $group" should "be as MediaWiki has them" in {
      val wrong =
        byGroup(group).flatMap(answer => SavedModules.difference(answer).map(answer.page.id -> _))
      val (known, others) = wrong.partition((id, _) => Others.contains(id))
      withClue(others.map((_, text) => text).take(5).mkString("\n", "\n", "\n")):
        others.map((id, _) => id) shouldBe empty
      known.map((id, _) => id).toSet shouldBe Others.keySet.filter(_.startsWith(s"$group-"))
    }
