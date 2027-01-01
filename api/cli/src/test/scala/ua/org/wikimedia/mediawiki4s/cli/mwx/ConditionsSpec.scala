package ua.org.wikimedia.mediawiki4s.cli.mwx

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.apidocs.{AnswerKind, LinkCondition}

class ConditionsSpec extends AnyFlatSpec with Matchers:

  import Conditions.Outcome

  private val FileNs = Some(6)

  "Conditions" should "send a title of the File namespace to a file's title, else leave it out" in {
    Conditions(
      Some(LinkCondition.FileNamespace),
      AnswerKind.PageTitle,
      "File:A.jpg",
      FileNs
    ) shouldBe
      Outcome.Send("File:A.jpg")
    Conditions(Some(LinkCondition.FileNamespace), AnswerKind.PageTitle, "A", Some(0)) shouldBe
      Outcome.LeftOut
    Conditions(Some(LinkCondition.FileNamespace), AnswerKind.PageTitle, "A", None) shouldBe
      Outcome.LeftOut
  }

  it should "cut the prefix at the first colon, whatever the wiki calls the namespace" in {
    Conditions(
      Some(LinkCondition.FileNamespaceWithoutPrefix),
      AnswerKind.PageTitle,
      "Файл:A:B.jpg",
      FileNs
    ) shouldBe Outcome.Send("A:B.jpg")
    Conditions(
      Some(LinkCondition.WithoutPrefix),
      AnswerKind.CategoryTitle,
      "Category:X",
      None
    ) shouldBe
      Outcome.Send("X")
    Conditions(
      Some(LinkCondition.CategoryNamespaceWithoutPrefix),
      AnswerKind.PageTitle,
      "A",
      Some(0)
    ) shouldBe Outcome.LeftOut
  }

  it should "add the canonical prefix to a name" in {
    Conditions(Some(LinkCondition.WithPrefix), AnswerKind.FileName, "A.jpg", None) shouldBe
      Outcome.Send("File:A.jpg")
    Conditions(Some(LinkCondition.WithPrefix), AnswerKind.CategoryName, "X", None) shouldBe
      Outcome.Send("Category:X")
  }

  it should "send a value as it is without a condition" in {
    Conditions(None, AnswerKind.PageTitle, "A", None) shouldBe Outcome.Send("A")
  }
