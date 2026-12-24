package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.io.IOException
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class ReportFilesSpec extends AnyFlatSpec with Matchers with InputFiles:

  private def all(of: Path): Vector[String] =
    Using.resource(Files.walk(of))(
      _.iterator.asScala.filter(Files.isRegularFile(_)).map(of.relativize(_).toString).toVector
    )

  private val Texts = Map("a.tsv" -> "new a\n", "local/b.tsv" -> "new b\n")

  "Report files" should "be written under the folder, which is made" in {
    val out = folder().resolve("report")
    ReportFiles.write(out, Texts)
    all(out).sorted shouldBe Vector("a.tsv", "local/b.tsv")
    Files.readString(out.resolve("local/b.tsv")) shouldBe "new b\n"
  }

  it should "leave an earlier folder's files as they were when one cannot be written" in {
    val out = folder()
    write(out.resolve("a.tsv"), Seq("old a"))
    write(out.resolve("local"), Seq("a file, not a folder"))
    an[IOException] should be thrownBy ReportFiles.write(out, Texts)
    Files.readString(out.resolve("a.tsv")) shouldBe "old a\n"
    all(out).sorted shouldBe Vector("a.tsv", "local")
  }

  it should "move nothing when a file's place is taken by a folder" in {
    val out = folder()
    write(out.resolve("a.tsv"), Seq("old a"))
    Files.createDirectories(out.resolve("local/b.tsv"))
    an[IOException] should be thrownBy ReportFiles.write(out, Texts)
    Files.readString(out.resolve("a.tsv")) shouldBe "old a\n"
    all(out) shouldBe Vector("a.tsv")
  }
