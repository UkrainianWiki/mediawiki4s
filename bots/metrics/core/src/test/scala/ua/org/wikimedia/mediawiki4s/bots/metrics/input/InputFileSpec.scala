package ua.org.wikimedia.mediawiki4s.bots.metrics.input

import java.nio.charset.StandardCharsets.UTF_16LE
import java.nio.file.{Files, Path}

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.InputFiles
import ua.org.wikimedia.mediawiki4s.tables.ReadError

class InputFileSpec extends AnyFlatSpec with Matchers with EitherValues with InputFiles:

  private val Account = "ExampleUser"

  /** Each reader of a table, with the columns its file must have and one that it may have, if any.
    */
  private val Readers: Vector[(Path => Checked[Any], Vector[String], Option[String])] = Vector(
    (
      Register.read(_),
      Vector("activity", "name", "programme", "start", "end", "source", "value"),
      Some("wiki")
    ),
    (RuleBook.read(_, Set.empty, Set.empty, Map.empty), Vector("rule", "value"), Some("compare")),
    (Decisions.read(_), Vector("activity", "rule", "account", "decision"), Some("reason")),
    (
      ofAffiliate((file, other) => Affiliate.read(file, other, None)),
      Vector("programme", "name", "direction", "overlap"),
      None
    ),
    (
      ofAffiliate((file, other) => Affiliate.read(other, file, None)),
      Vector("direction", "name", "people", "organisers", "partnerships", "partnerships_to"),
      None
    ),
    (
      ofAffiliate((file, other) => Affiliate.read(other, other, Some(file))),
      Vector("year", "metric", "programme", "target", "basis"),
      None
    )
  )

  /** A reader of one of the affiliate's files, given a file that is missing for the others: only
    * the problems of its own are kept.
    */
  private def ofAffiliate(read: (Path, Path) => Checked[Affiliate])(file: Path): Checked[Any] =
    read(file, Path.of("missing.tsv")).left.map(_.filter(_.file == file.toString))

  private def headed(columns: Vector[String]): Path =
    write(folder().resolve("input.tsv"), Seq(columns.mkString("\t")))

  "An input file" should "name a column it knows that the header has twice" in {
    for (read, required, optional) <- Readers; name <- required.last +: optional.toVector do
      val errors = read(headed((required ++ optional) :+ name)).left.value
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

  it should "drop one byte-order mark, not two" in {
    for (read, required, _) <- Readers do
      val file = write(folder().resolve("input.tsv"), Seq("\uFEFF\uFEFF" + required.mkString("\t")))
      read(file).left.value.map(_.column) should contain(required.headOption)
  }

  /** A file whose text is saved in the encoding that spreadsheets call Unicode. */
  private def utf16(name: String): Path =
    Files.write(folder().resolve(name), "\uFEFFactivity\tname\n".getBytes(UTF_16LE))

  it should "say that it is not UTF-8 text, and how to mend that" in {
    for (read, _, _) <- Readers do
      val file = utf16("input.tsv")
      read(file).left.value shouldBe Vector(
        ReadError(
          file.toString,
          None,
          None,
          "the file is not UTF-8 text: save it as UTF-8, for example in a text editor"
        )
      )
  }

  it should "say so of a list of accounts at the row that names it" in {
    val list = utf16("signed-up.txt")
    val register = write(
      list.resolveSibling("activities.tsv"),
      Seq(
        "activity\tname\tprogramme\tstart\tend\tsource\tvalue",
        "a\tA\tp\t2025-01-01\t2025-01-02\taccounts\tsigned-up.txt"
      )
    )
    Register.read(register).left.value shouldBe Vector(
      ReadError(
        register.toString,
        Some(2L),
        Some("value"),
        "the accounts file is not UTF-8 text: save it as UTF-8, for example in a text editor"
      )
    )
  }
