package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import java.io.IOException
import java.nio.file.attribute.PosixFilePermissions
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

  "Changing files together" should "write, replace and remove them" in temporary { folder =>
    val marks = Files.writeString(folder.resolve("marks"), "old")
    val gone = Files.writeString(folder.resolve("gone"), "old")
    val log = folder.resolve("log")
    val changes =
      Vector(Change(marks, Some("new")), Change(gone, None), Change(log, Some("line")))
    Outputs.together(changes)(())
    (Files.readString(marks), Files.readString(log)) shouldBe (("new", "line"))
    names(folder) shouldBe Set("marks", "log")
  }

  it should "put the first back when the second cannot be put in place" in temporary { folder =>
    val marks = Files.writeString(folder.resolve("marks"), "old")
    val gone = Files.writeString(folder.resolve("gone"), "old")
    val made = folder.resolve("made")
    // A folder that holds something cannot be replaced by a file.
    val log = Files.createDirectory(folder.resolve("log"))
    Files.writeString(log.resolve("inside"), "")
    val changes = Vector(
      Change(marks, Some("new")),
      Change(gone, None),
      Change(made, Some("new")),
      Change(log, Some("line"))
    )
    val error = the[Undone] thrownBy Outputs.together(changes)(())
    error.getMessage should startWith(s"$log could not be written")
    error.getMessage should endWith("the files are as they were")
    (Files.readString(marks), Files.readString(gone)) shouldBe (("old", "old"))
    names(folder) shouldBe Set("marks", "gone", "log")
  }

  it should "put all back when what they make is refused" in temporary { folder =>
    val marks = Files.writeString(folder.resolve("marks"), "old")
    val log = folder.resolve("log")
    val changes = Vector(Change(marks, Some("new")), Change(log, Some("line")))
    an[IllegalStateException] should be thrownBy Outputs.together(changes) {
      Files.readString(marks) shouldBe "new"
      throw IllegalStateException("refused")
    }
    Files.readString(marks) shouldBe "old"
    names(folder) shouldBe Set("marks")
  }

  it should "keep and name the old text of a file that cannot be put back" in temporary { folder =>
    val marks = Files.writeString(folder.resolve("marks"), "old")
    try
      val error = the[Undone] thrownBy Outputs.together(Vector(Change(marks, Some("new")))) {
        Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("r-xr-xr-x"))
        assume(!Files.isWritable(folder), "this account writes anywhere")
        throw IllegalStateException("refused")
      }
      error.getMessage should startWith(s"$marks could not be put back")
      val kept = error.getMessage.split("its old text is in ").last
      Files.readString(Path.of(kept)) shouldBe "old"
    finally Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwx------"))
  }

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
