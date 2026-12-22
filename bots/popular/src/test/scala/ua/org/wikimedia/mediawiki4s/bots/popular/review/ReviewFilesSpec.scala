package ua.org.wikimedia.mediawiki4s.bots.popular.review

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class ReviewFilesSpec extends AnyFlatSpec with Matchers:

  "read" should "read a table's decisions" in {
    val file = Files.createTempFile("review", ".tsv")
    Files.writeString(file, "title\tleave_out\nExample Page\ttechnical\n", UTF_8)
    ReviewFiles.read(file) shouldBe
      Right(Vector(Decision(None, "Example Page", None, Some("technical"))))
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
