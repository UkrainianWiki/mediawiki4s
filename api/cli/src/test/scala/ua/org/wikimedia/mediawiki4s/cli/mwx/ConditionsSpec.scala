package ua.org.wikimedia.mediawiki4s.cli.mwx

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.apidocs.{AnswerKind, LinkCondition, UserType}

class ConditionsSpec extends AnyFlatSpec with Matchers:

  import Conditions.{Beside, Outcome}

  private val FileNs = Beside(ns = Some(6), temp = false)
  private val MainNs = Beside(ns = Some(0), temp = false)

  "Conditions" should "send a title of the File namespace to a file's title, else leave it out" in {
    Conditions(
      Some(LinkCondition.FileNamespace),
      AnswerKind.PageTitle,
      "File:A.jpg",
      FileNs
    ) shouldBe
      Outcome.Send("File:A.jpg")
    Conditions(Some(LinkCondition.FileNamespace), AnswerKind.PageTitle, "A", MainNs) shouldBe
      Outcome.LeftOut
    Conditions(
      Some(LinkCondition.FileNamespace),
      AnswerKind.PageTitle,
      "A",
      Beside.Nothing
    ) shouldBe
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
      Beside.Nothing
    ) shouldBe
      Outcome.Send("X")
    Conditions(
      Some(LinkCondition.CategoryNamespaceWithoutPrefix),
      AnswerKind.PageTitle,
      "A",
      MainNs
    ) shouldBe Outcome.LeftOut
  }

  it should "add the canonical prefix to a name" in {
    Conditions(
      Some(LinkCondition.WithPrefix),
      AnswerKind.FileName,
      "A.jpg",
      Beside.Nothing
    ) shouldBe
      Outcome.Send("File:A.jpg")
    Conditions(
      Some(LinkCondition.WithPrefix),
      AnswerKind.CategoryName,
      "X",
      Beside.Nothing
    ) shouldBe
      Outcome.Send("Category:X")
  }

  it should "send a value as it is without a condition" in {
    Conditions(None, AnswerKind.PageTitle, "A", Beside.Nothing) shouldBe Outcome.Send("A")
  }

  /** What is sent of an actor to a parameter that takes `takes`. */
  private def sent(takes: UserType*)(value: String, temp: Boolean = false): Outcome =
    val condition = Option.when(takes.nonEmpty)(LinkCondition.UserForms(takes.toSet))
    Conditions(condition, AnswerKind.Actor, value, Beside(None, temp))

  it should "send the forms of user that a parameter takes, and leave out the others" in {
    import UserType.{Ip, Name, Temp}
    def accounts(value: String, temp: Boolean = false) = sent(Name, Temp)(value, temp)
    accounts("ExampleUser") shouldBe Outcome.Send("ExampleUser")
    accounts("~2027-1", temp = true) shouldBe Outcome.Send("~2027-1")
    for value <- Vector("192.0.2.1", "2001:DB8::1", "192.0.2.xxx", "en>Example") do
      withClue(value)(accounts(value) shouldBe Outcome.LeftOut)
    sent(Name)("~2027-1", temp = true) shouldBe Outcome.LeftOut
    withClue("without temp it reads as a name")(
      sent(Name)("~2027-1") shouldBe Outcome.Send("~2027-1")
    )
    sent(Name, Temp, Ip)("192.0.2.1") shouldBe Outcome.Send("192.0.2.1")
  }

  it should "send every actor without a condition, but no range and no empty name" in {
    for value <- Vector("Example|User", "Example: User", "192.0.2.1", "en>Example") do
      withClue(value)(sent()(value) shouldBe Outcome.Send(value))
    for value <- Vector("192.0.2.0/24", "") do
      withClue(value)(sent()(value) shouldBe Outcome.LeftOut)
    Conditions(None, AnswerKind.UserName, "", Beside.Nothing) shouldBe Outcome.LeftOut
    Conditions(None, AnswerKind.UserName, "ExampleUser", Beside.Nothing) shouldBe
      Outcome.Send("ExampleUser")
  }
