package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.nio.file.attribute.FileTime
import java.nio.file.{Files, Path}
import java.time.Instant

import org.scalatest.{EitherValues, OptionValues}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.tables.ReadError

class WlxCacheSpec
    extends AnyFlatSpec
    with Matchers
    with EitherValues
    with OptionValues
    with InputFiles:

  private val Name = "wlm-XX"
  private val Header = "title,author,upload_date,monument_id,page_id"

  private def photo(ids: String): String =
    s"File:A.jpg,ExampleUser,2025-09-02T10:00:00Z,$ids,1"

  private val Written = Instant.parse("2025-10-20T10:00:00Z")

  private def fileOf(dir: Path, year: Int): Path =
    dir.resolve(s"$Name-${year.toString}-images.csv")

  private def photos(dir: Path, year: Int, ids: String*): Path =
    Files.setLastModifiedTime(
      write(fileOf(dir, year), Header +: ids.map(photo)),
      FileTime.from(Written)
    )

  private def read(dir: Path): Either[ReadError, Objects] =
    WlxCache().objects(Campaign(dir, Name, 2025)).map(_.value)

  private def objects(ids: String*)(first: String*)(missing: Int*): Objects =
    Objects(ids.toSet, Written, Right(first.toSet), missing.toVector)

  "The cache" should "give the ids of the year's photos, those of no earlier year as first" in {
    val dir = folder()
    photos(dir, 2023, "01-001-0001"): Unit
    photos(dir, 2024, "01-001-0002", ""): Unit
    photos(dir, 2025, "01-001-0001;01-001-0003", "", " 01-001-0002 ; ;01-001-0004", "01-001-0003")
    read(dir).value shouldBe
      objects("01-001-0001", "01-001-0002", "01-001-0003", "01-001-0004")(
        "01-001-0003",
        "01-001-0004"
      )()
  }

  it should "not read later years, all years' file or another campaign" in {
    val dir = folder()
    photos(dir, 2024, "1"): Unit
    photos(dir, 2025, "2"): Unit
    photos(dir, 2026, "2"): Unit
    for other <- Vector(
        "wlm-XX-all",
        "wlm-XX-20244",
        "wlm-XX-extra-2023",
        "wle-XX-2023",
        "wlmaXX-2023"
      )
    do write(dir.resolve(s"$other-images.csv"), Seq("not a cache"))
    write(dir.resolve("wlm-XX-2023-images.csv.bak"), Seq("not a cache")): Unit
    read(dir).value shouldBe objects("2")("2")()
  }

  it should "take the campaign's name as it stands, not as a pattern" in {
    val dir = folder()
    photos(dir, 2024, "1"): Unit
    write(dir.resolve("wlm.XX-2025-images.csv"), Seq(Header, photo("1"))): Unit
    WlxCache().objects(Campaign(dir, "wlm.XX", 2025)).value.value.first.isLeft shouldBe true
  }

  it should "find the column by its name, wherever it is" in {
    val dir = folder()
    write(dir.resolve("wlm-XX-2025-images.csv"), Seq("monument_id,title", "7,\"A, b\nc\"")): Unit
    read(dir).value.pictured shouldBe Set("7")
  }

  it should "tell the years without a file since the oldest one" in {
    val dir = folder()
    photos(dir, 2020, "1"): Unit
    photos(dir, 2023, "2"): Unit
    photos(dir, 2025, "1", "3"): Unit
    read(dir).value shouldBe objects("1", "3")("3")(2021, 2022, 2024)
  }

  it should "take an earlier file without any id for a year without a file" in {
    val dir = folder()
    photos(dir, 2021): Unit
    photos(dir, 2022, "1"): Unit
    photos(dir, 2023, "", " ; "): Unit
    photos(dir, 2024, "2"): Unit
    photos(dir, 2025, "1", "3"): Unit
    read(dir).value shouldBe objects("1", "3")("3")(2021, 2023)
  }

  it should "not know what is first when no earlier file has an id" in {
    val dir = folder()
    photos(dir, 2023): Unit
    photos(dir, 2024, ""): Unit
    photos(dir, 2025, "1"): Unit
    val found = read(dir).value
    found.pictured shouldBe Set("1")
    found.first.left.value.message shouldBe s"no file with objects of $Name for a year before 2025"
    found.missing shouldBe empty
  }

  it should "count what was pictured where no earlier year tells what is first" in {
    val dir = folder()
    photos(dir, 2025, "1", "2"): Unit
    photos(dir, 2026, "1"): Unit
    val found = read(dir).value
    found.pictured shouldBe Set("1", "2")
    found.first.left.value.text shouldBe
      s"${dir.toString}: no file with objects of $Name for a year before 2025"
  }

  it should "count what was pictured where an earlier file cannot be read" in {
    val dir = folder()
    val broken = write(dir.resolve("wlm-XX-2023-images.csv"), Seq("title,author", "A,ExampleUser"))
    photos(dir, 2024, "1"): Unit
    photos(dir, 2025, "1", "2"): Unit
    val found = read(dir).value
    found.pictured shouldBe Set("1", "2")
    found.first.left.value.file shouldBe broken.toString
    found.first.left.value.column shouldBe Some("monument_id")
    // So what the other files lack tells nothing.
    photos(dir, 2020, "1"): Unit
    read(dir).value.missing shouldBe empty
  }

  it should "refuse a missing file of the year only of a contest that is over" in {
    val dir = folder()
    photos(dir, 2024, "1"): Unit
    for of <- Vector(dir, dir.resolve("none")) do
      val cache = WlxCache()
      val campaign = Campaign(of, Name, 2025)
      cache.refusal(campaign, isOver = false) shouldBe None
      cache.objects(campaign).value shouldBe None
      val missing = cache.refusal(campaign, isOver = true).value
      missing.file shouldBe fileOf(of, 2025).toString
      missing.message should include("cannot be read")
  }

  it should "refuse a file of the year that cannot be read, over or not" in {
    val dir = folder()
    write(fileOf(dir, 2025), Seq("title,author", "A,ExampleUser")): Unit
    for isOver <- Vector(true, false) do
      WlxCache().refusal(Campaign(dir, Name, 2025), isOver).value.column shouldBe
        Some("monument_id")
  }

  it should "find no object in a file of the header alone, with a byte-order mark or not" in {
    for header <- Vector("monument_id", "\uFEFFmonument_id\n") do
      val dir = folder()
      Files.writeString(fileOf(dir, 2025), header)
      withClue(header)(read(dir).value.pictured shouldBe empty)
  }

  it should "say what is wrong with a file and quote nothing of it" in {
    val cases = Vector(
      "" -> "the header has no monument_id column",
      "\uFEFF" -> "the header has no monument_id column",
      "\uFEFF\n" -> "the header has no monument_id column",
      "\n\n" -> "the header has no monument_id column",
      " \r\n" -> "the header has no monument_id column",
      "title,author\nA,ExampleUser\n" -> "the header has no monument_id column",
      "ExampleUser,ExampleUser\nA,B\n" -> "the header has two columns of one name",
      "monument_id,monument_id\n1,2\n" -> "the header has two monument_id columns",
      "monument_id,author\n1,\"ExampleUser\n" -> "not a CSV file"
    )
    for (content, message) <- cases do
      val dir = folder()
      Files.writeString(dir.resolve("wlm-XX-2025-images.csv"), content)
      val error = read(dir).left.value
      withClue(content) {
        error.message shouldBe message
        error.text should not include "ExampleUser"
      }
    val dir = folder()
    Files.write(dir.resolve("wlm-XX-2025-images.csv"), Array(0x61.toByte, 0xff.toByte, 0xfe.toByte))
    read(dir).left.value.message should include("cannot be read")
  }

  it should "read each file once, whatever becomes of it later" in {
    val dir = folder()
    photos(dir, 2024, "1"): Unit
    photos(dir, 2025, "1", "2"): Unit
    val cache = WlxCache()
    val campaign = Campaign(dir, Name, 2025)
    cache.refusal(campaign, isOver = true) shouldBe None
    photos(dir, 2025, "3"): Unit
    val found = cache.objects(campaign).value.value
    found.first.value shouldBe Set("2")
    photos(dir, 2024, "2"): Unit
    cache.objects(campaign.copy(folder = dir.resolve("."))).value.value shouldBe found
  }
