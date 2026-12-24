package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.nio.file.Path

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class InputFileSpec extends AnyFlatSpec with Matchers with EitherValues with InputFiles:

  private val Account = "ExampleUser"

  /** Each reader of a table, with the columns its file must have and one that it may have. */
  private val Readers: Vector[(Path => Checked[Any], Vector[String], String)] = Vector(
    (
      Register.read(_),
      Vector("activity", "name", "programme", "start", "end", "source", "value"),
      "wiki"
    ),
    (RuleBook.read(_, Set.empty, Set.empty), Vector("rule", "value"), "compare"),
    (Decisions.read(_), Vector("activity", "rule", "account", "decision"), "reason")
  )

  private def headed(columns: Vector[String]): Path =
    write(folder().resolve("input.tsv"), Seq(columns.mkString("\t")))

  "An input file" should "name a column it knows that the header has twice" in {
    for (read, required, optional) <- Readers; name <- Vector(required.last, optional) do
      val errors = read(headed(required ++ Vector(optional, name))).left.value
      errors.map(error => error.message -> error.column) shouldBe
        Vector(s"the header has two $name columns" -> Some(name))
  }

  it should "quote no other text of the header" in {
    for (read, required, _) <- Readers do
      val errors = read(headed(required ++ Vector(Account, Account))).left.value
      errors.map(error => error.message -> error.column) shouldBe
        Vector("the header has two columns of one name" -> None)
      val missing = read(headed(required.tail :+ Account)).left.value
      missing.map(_.text).mkString should not include Account
  }
