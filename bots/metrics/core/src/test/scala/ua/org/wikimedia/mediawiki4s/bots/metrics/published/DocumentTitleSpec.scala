package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class DocumentTitleSpec extends AnyFlatSpec with Matchers:

  private def of(names: String): Option[String] = DocumentTitle.of(s"attachment; $names")

  "The title of a document" should "be the name of its export, the encoded one first" in {
    of(
      "filename=\"ExampleBudget.xlsx\"; " +
        "filename*=UTF-8''%5Bpublic%5D%20Example%202025%20budget.xlsx"
    ) shouldBe Some("[public] Example 2025 budget")
    of("FileName*=utf-8'en'%D0%9F%D0%BB%D0%B0%D0%BD+1.XLSX;filename=x") shouldBe Some("План+1")
    of("filename=\"Example \\\"big\\\" budget; 2025.xlsx\"") shouldBe
      Some("Example \"big\" budget; 2025")
    of("filename=Example.xlsx") shouldBe Some("Example")
  }

  it should "be the plain name where the encoded one does not read" in {
    for wrong <- Vector("UTF-8''%D0", "UTF-8''%zz", "ISO-8859-1''a%E9", "no", "UTF-8''%20") do
      withClue(wrong)(of(s"filename*=$wrong; filename=\"Example.xlsx\"") shouldBe Some("Example"))
    // What stands inside a name is no other name.
    of("filename=\"a; filename*=UTF-8''b.xlsx\"") shouldBe Some("a; filename*=UTF-8''b")
  }

  it should "be one short line without hidden characters" in {
    of("filename*=UTF-8''%E2%80%AEExa%00mple%0A%E2%80%8Bbudget.xlsx").map(
      _.replace(" ", "")
    ) shouldBe Some("Examplebudget")
    of(s"filename=${"a" * 5000}").map(_.length) shouldBe Some(201)
  }

  it should "be none without a name" in {
    for names <- Vector("", "filename=", "filename=\"\"", "filename=\".xlsx\"", "size=5") do
      withClue(names)(of(names) shouldBe None)
    of("filename=\"" + "\\a" * 100000) shouldBe None
  }
