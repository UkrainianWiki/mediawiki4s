package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import java.io.IOException
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary

class OutputsSpec extends AnyFlatSpec with Matchers:

  private def text(file: Path, content: String) = Output(file, _.write(content))

  private def names(folder: Path): Set[String] =
    Using.resource(Files.list(folder))(_.iterator.asScala.map(_.getFileName.toString).toSet)

  "Writing" should "leave everything as it was when a text cannot be written" in temporary {
    folder =>
      val list = Files.writeString(folder.resolve("f"), "old")
      val about = Files.writeString(folder.resolve("about"), "old")
      an[IOException] should be thrownBy Outputs.write(
        text(about, "new"),
        text(list, "new"),
        Vector(Output(folder.resolve("u"), _ => throw IOException("full")))
      )
      Files.readString(list) shouldBe "old"
      Files.readString(about) shouldBe "old"
      names(folder) shouldBe Set("f", "about")
  }

  it should "leave no new list beside an old or missing file about it" in temporary { folder =>
    val list = Files.writeString(folder.resolve("f"), "old")
    // A folder that holds something cannot be replaced by a file.
    val about = Files.createDirectory(folder.resolve("about"))
    Files.writeString(about.resolve("inside"), "")
    an[IOException] should be thrownBy
      Outputs.write(text(about, "new"), text(list, "new"), Vector.empty)
    Files.readString(list) shouldBe "old"
    names(folder) shouldBe Set("f", "about")
  }

  it should "keep the file about a new list when the second list could not be put in place" in
    temporary { folder =>
      val list = Files.writeString(folder.resolve("f"), "old")
      val about = Files.writeString(folder.resolve("about"), "old")
      val second = Files.createDirectory(folder.resolve("u"))
      Files.writeString(second.resolve("inside"), "")
      an[IOException] should be thrownBy
        Outputs.write(text(about, "new"), text(list, "new"), Vector(text(second, "new")))
      Files.readString(list) shouldBe "new"
      Files.readString(about) shouldBe "new"
      names(folder) shouldBe Set("f", "about", "u")
    }

  it should "leave no file about a list that could not be put in place" in temporary { folder =>
    val list = Files.createDirectory(folder.resolve("f"))
    Files.writeString(list.resolve("inside"), "")
    val about = folder.resolve("about")
    an[IOException] should be thrownBy
      Outputs.write(text(about, "new"), text(list, "new"), Vector.empty)
    names(folder) shouldBe Set("f")
  }
