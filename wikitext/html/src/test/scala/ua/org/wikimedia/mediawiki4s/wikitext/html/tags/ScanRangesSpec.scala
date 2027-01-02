package ua.org.wikimedia.mediawiki4s.wikitext.html.tags

import scala.collection.mutable

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Scan, ScanMessages, ScansOf}

/** Each answer but those about our own limit is MediaWiki's in a saved case of `html/scans.jsonl`
  * of the same attributes, whose book has 9 pages too.
  */
class ScanRangesSpec extends AnyFlatSpec with Matchers:
  import ScanRangesSpec.*

  "Scans of a file" should "be those from one to another" in:
    chosen("from" -> "7", "to" -> "9") shouldBe Right(Vector(7, 8, 9))
    chosen("from" -> "3") shouldBe Right((3 to 9).toVector)
    chosen("to" -> "3") shouldBe Right(Vector(1, 2, 3))
    chosen("from" -> "0", "to" -> "3") shouldBe Right(Vector(1, 2, 3))
    chosen("from" -> "3", "to" -> "0") shouldBe Right((3 to 9).toVector)

  it should "be those of a list, without those of another" in:
    chosen("include" -> "1-3,5") shouldBe Right(Vector(1, 2, 3, 5))
    chosen("include" -> "5,1,3") shouldBe Right(Vector(1, 3, 5))
    chosen("include" -> "1", "from" -> "3", "to" -> "4") shouldBe Right(Vector(1, 3, 4))
    chosen("from" -> "1", "to" -> "5", "exclude" -> "2-4") shouldBe Right(Vector(1, 5))
    chosen("include" -> "1-3", "exclude" -> "1-3") shouldBe Right(Vector.empty)
    chosen("include" -> "1-2000", "exclude" -> "10-2000") shouldBe Right((1 to 9).toVector)

  it should "be there for each way in which a list writes them" in:
    chosen("include" -> "3,3-4") shouldBe Right(Vector(3, 4))
    chosen("include" -> "5,05") shouldBe Right(Vector(5, 5))
    chosen("include" -> "05", "exclude" -> "5") shouldBe Right(Vector(5))

  it should "be each so many of them" in:
    chosen("from" -> "2", "to" -> "9", "step" -> "3") shouldBe Right(Vector(2, 5, 8))
    chosen("include" -> "1,4,5,8", "step" -> "3") shouldBe Right(Vector(1, 4))
    chosen("from" -> "1", "step" -> "0") shouldBe Right((1 to 9).toVector)
    chosen("from" -> "1", "step" -> "x") shouldBe Left(ScanMessages.NoNumber)

  it should "be named by whole numbers that the file has" in:
    for wrong <- Vector("iv", "٥", "-1", "+1", "1,0", "1e0") do
      withClue(wrong)(chosen("from" -> wrong) shouldBe Left(ScanMessages.NoNumber))
    for wrong <- Vector("from" -> "10", "to" -> "10", "include" -> "42", "include" -> "2-1") do
      withClue(wrong)(chosen(wrong) shouldBe Left(ScanMessages.InvalidInterval))
    chosen("include" -> "99999999999999999999") shouldBe Left(ScanMessages.InvalidInterval)
    chosen("include" -> "1-2000") shouldBe Left(ScanMessages.TooLarge)

  "A list" should "be counted before it is made" in:
    val held = mutable.ArrayBuffer.empty[Long]
    ranges(held += _).chosen(Map("include" -> "1-100000").get, Book) shouldBe
      Left(ScanMessages.TooLarge)
    held.toVector shouldBe Vector(2_000_000L)
    ranges(held += _).chosen(Map("include" -> "1-100001").get, Book) shouldBe
      Left(ScanMessages.TooLarge)
    held should have size 1

  "Scans that an index links to" should "be named by their titles" in:
    named(Linked, "from" -> "B", "to" -> "C") shouldBe Right(Vector(2, 3))
    named(Linked, "from" -> "C") shouldBe Right(Vector(3, 4))
    named(Linked, "to" -> "B") shouldBe Right(Vector(1, 2))
    named(Linked, "from" -> "Z") shouldBe Right(Vector.empty)

private object ScanRangesSpec:

  private val Book = ScansOf.of(
    PageTitle("Index:Book.djvu"),
    Vector.tabulate(9)(n => Scan(PageTitle(s"Page:Book.djvu/${n + 1}"), (n + 1).toString))
  )

  private val Linked = ScansOf.of(
    PageTitle("Index:Album"),
    Vector("A", "B", "C", "D").map(name => Scan(PageTitle(s"Page:$name"), name))
  )

  private def ranges(hold: Long => Unit): ScanRanges =
    ScanRanges(identity, name => Some(PageTitle(s"Page:$name")), hold)

  /** The places of the scans that the attributes name, from 1. */
  private def named(work: ScansOf, asked: (String, String)*): Either[String, Vector[Int]] =
    ranges(_ => ())
      .chosen(Map.from(asked).get, work)
      .map(_.map(scan => work.scans.indexOf(scan) + 1))

  private def chosen(asked: (String, String)*): Either[String, Vector[Int]] = named(Book, asked*)
