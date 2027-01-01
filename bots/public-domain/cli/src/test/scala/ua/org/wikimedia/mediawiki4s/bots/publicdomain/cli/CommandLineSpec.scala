package ua.org.wikimedia.mediawiki4s.bots.publicdomain.cli

import java.nio.file.Path

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class CommandLineSpec extends AnyFlatSpec with Matchers with EitherValues:

  private def read(args: String*): Either[CommandLine.Stop, Invocation] =
    CommandLine.parse(args.toVector)

  private def refusal(args: String*): String =
    val stop = read(args*).left.value
    stop.helpWanted shouldBe false
    stop.text

  private val file = Some(Path.of("decisions.tsv"))

  "The command line" should "read prepare" in {
    read("prepare", "--year", "2027") shouldBe Right(Invocation.Prepare(2027, None, None))
    read("prepare", "--year", "2027", "--decisions", "decisions.tsv") shouldBe
      Right(Invocation.Prepare(2027, file, None))
    read("prepare", "--year", "2027", "--wikidata", "links") shouldBe
      Right(Invocation.Prepare(2027, None, Some(Path.of("links"))))
    refusal("list", "--year", "2027", "--wikidata", "links") should include("--wikidata")
    refusal("prepare") should include("--year")
    refusal("prepare", "--year", "2027", "--top", "3") should include("--top")
  }

  it should "read list" in {
    val args = Vector("list", "--year", "2027", "--decisions", "decisions.tsv", "--top", "3")
    read((args ++ Vector("--out", "made"))*) shouldBe
      Right(Invocation.ListOf(2027, file, 3, Path.of("made")))
  }

  it should "refuse a year before 1900" in {
    Vector("prepare", "list").foreach { command =>
      refusal(command, "--year", "1899") should include("--year is at least 1900")
    }
    read("prepare", "--year", "1900") shouldBe Right(Invocation.Prepare(1900, None, None))
  }

  it should "default top to 40" in {
    read("list", "--year", "2027") shouldBe
      Right(Invocation.ListOf(2027, None, 40, Path.of("public-domain-2027")))
    refusal("list", "--year", "2027", "--top", "0") should include("--top is at least 1")
  }

  it should "show its help when asked" in {
    val stop = read("--help").left.value
    stop.helpWanted shouldBe true
    stop.text should include("prepare")
  }
