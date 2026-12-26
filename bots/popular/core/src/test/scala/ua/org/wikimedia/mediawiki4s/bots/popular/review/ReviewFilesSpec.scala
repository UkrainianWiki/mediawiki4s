package ua.org.wikimedia.mediawiki4s.bots.popular.review

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import java.io.IOException
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class ReviewFilesSpec extends AnyFlatSpec with Matchers:

  "read" should "read a table's decisions" in {
    val file = Files.createTempFile("review", ".tsv")
    Files.writeString(file, "title\tleave_out\nExample Page\ttechnical\n", UTF_8)
    ReviewFiles.read(file) shouldBe
      Right(Vector(Decision(None, PageTitle("Example Page"), None, Verdict.Out(Some("technical")))))
  }

  it should "name a file it cannot read" in {
    val missing = Files.createTempDirectory("review").resolve("none.tsv")
    ReviewFiles.read(missing).left.toOption.get should include(missing.toString)
  }

  it should "name the file in a refusal of its contents" in {
    val file = Files.createTempFile("review", ".tsv")
    Files.writeString(file, "page_id\n12\n", UTF_8)
    ReviewFiles.read(file).left.toOption.get should include(file.toString)
  }

  "write" should "write the table" in {
    val file = Files.createTempDirectory("review").resolve("review.tsv")
    ReviewFiles.write(file, Iterator("title\tleave_out\n", "One\t\n"))
    Files.readString(file, UTF_8) shouldBe "title\tleave_out\nOne\t\n"
  }

  it should "leave the table as it was when the write fails" in {
    val folder = Files.createTempDirectory("review")
    val file = folder.resolve("review.tsv")
    Files.writeString(file, "title\tleave_out\nOne\ttechnical\n", UTF_8)
    val failing = Iterator("title\tleave_out\n") ++ Iterator.continually(
      throw new IOException("disk full")
    )
    an[IOException] should be thrownBy ReviewFiles.write(file, failing)
    Files.readString(file, UTF_8) shouldBe "title\tleave_out\nOne\ttechnical\n"
    Files.list(folder).count() shouldBe 1
  }
