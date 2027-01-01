package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import java.io.IOException
import java.nio.charset.StandardCharsets.ISO_8859_1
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
      Vector(
        Change(marks, Some("old"), Some("new")),
        Change(gone, Some("old"), None),
        Change(log, None, Some("line"))
      )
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
      Change(marks, Some("old"), Some("new")),
      Change(gone, Some("old"), None),
      Change(made, None, Some("new")),
      Change(log, None, Some("line"))
    )
    val error = the[Undone] thrownBy Outputs.together(changes)(())
    error.getMessage should startWith(s"nothing is written: $log could not be written")
    error.getMessage should endWith("the files are as they were")
    (Files.readString(marks), Files.readString(gone)) shouldBe (("old", "old"))
    names(folder) shouldBe Set("marks", "gone", "log")
  }

  it should "put all back when what they make is refused" in temporary { folder =>
    val marks = Files.writeString(folder.resolve("marks"), "old")
    val log = folder.resolve("log")
    val changes = Vector(Change(marks, Some("old"), Some("new")), Change(log, None, Some("line")))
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
      val error =
        the[Undone] thrownBy Outputs.together(Vector(Change(marks, Some("old"), Some("new")))) {
          Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("r-xr-xr-x"))
          assume(!Files.isWritable(folder), "this account writes anywhere")
          throw IllegalStateException("refused")
        }
      error.getMessage should startWith(
        "not all could be put back after this: IllegalStateException; "
      )
      error.getMessage should include(
        s"$marks could not be put back: it still has the change, and its old text is in "
      )
      val kept = error.getMessage.split("its old text is in ").last
      Files.readString(Path.of(kept)) shouldBe "old"
    finally Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwx------"))
  }

  it should "leave what somebody changed after it, and keep and name the old text" in temporary {
    folder =>
      val marks = Files.writeString(folder.resolve("marks"), "old")
      val gone = Files.writeString(folder.resolve("gone"), "rule")
      val made = folder.resolve("made")
      val changes =
        Vector(
          Change(marks, Some("old"), Some("new")),
          Change(gone, Some("rule"), None),
          Change(made, None, Some("new"))
        )
      val error = the[Undone] thrownBy Outputs.together(changes) {
        Vector(marks, gone, made).foreach(Files.writeString(_, "by somebody"))
        throw IllegalStateException("refused")
      }
      Vector(marks, gone, made).map(Files.readString) shouldBe Vector.fill(3)("by somebody")
      val told = error.getMessage.split("; ").toVector
      told.head shouldBe "not all could be put back after this: IllegalStateException"
      told(1) shouldBe s"$made was changed meanwhile and is left so, and was not there before"
      val kept = Vector(gone, marks).zip(told.drop(2)).map { (file, line) =>
        val start = s"$file was changed meanwhile and is left so, and its old text is in "
        line should startWith(start)
        Files.readString(Path.of(line.stripPrefix(start)))
      }
      kept shouldBe Vector("rule", "old")
  }

  it should "leave a text of somebody that is not UTF-8 too" in temporary { folder =>
    val marks = Files.writeString(folder.resolve("marks"), "old")
    val latin = "caf\u00e9".getBytes(ISO_8859_1)
    val error =
      the[Undone] thrownBy Outputs.together(Vector(Change(marks, Some("old"), Some("new")))) {
        Files.write(marks, latin)
        throw IllegalStateException("refused")
      }
    error.getMessage should include(s"; $marks was changed meanwhile and is left so, and its old")
    Files.readAllBytes(marks) shouldBe latin
  }

  it should "tell what failed first and what stays changed, whatever the cleaning up does" in
    temporary { folder =>
      val marks = Files.writeString(folder.resolve("marks"), "old")
      val log = folder.resolve("log")
      assume(ProcessBuilder("mkfifo", log.toString).start().waitFor() == 0, "no pipes here")
      // The log is read to keep its text, and again when its turn comes, the marks being changed:
      // then the folder is closed.
      def sayLine(before: => Unit): Unit =
        Using.resource(Files.newBufferedWriter(log)) { line =>
          before
          line.write("line")
        }
      val closing = Thread { () =>
        sayLine(())
        while Files.readString(marks) != "new" do Thread.onSpinWait()
        sayLine {
          Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("r-xr-xr-x"))
        }
      }
      closing.setDaemon(true)
      closing.start()
      try
        val changes = Vector(
          Change(marks, Some("old"), Some("new")),
          Change(log, Some("line"), Some("line, line"))
        )
        val error = the[Exception] thrownBy Outputs.together(changes)(())
        closing.join()
        assume(!Files.isWritable(folder), "this account writes anywhere")
        error.getMessage should startWith(
          s"not all could be put back after this: $log could not be written (AccessDenied"
        )
        error.getMessage should include(s"; $marks could not be put back: it still has the change")
        Files.readString(marks) shouldBe "new"
        val kept = error.getMessage.split("its old text is in ").last
        Files.readString(Path.of(kept)) shouldBe "old"
      finally Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwx------"))
    }

  it should "end well when all is written and only the cleaning up fails" in temporary { folder =>
    val marks = Files.writeString(folder.resolve("marks"), "old")
    val gone = Files.writeString(folder.resolve("gone"), "old")
    try
      noException should be thrownBy Outputs.together(
        Vector(Change(marks, Some("old"), Some("new")), Change(gone, Some("old"), None))
      ) {
        Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("r-xr-xr-x"))
        assume(!Files.isWritable(folder), "this account writes anywhere")
      }
      Files.readString(marks) shouldBe "new"
    finally Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwx------"))
  }

  it should "not write over what somebody changed since it was read" in temporary { folder =>
    val marks = Files.writeString(folder.resolve("marks"), "old")
    val log = Files.writeString(folder.resolve("log"), "a line of somebody")
    val made = Files.writeString(folder.resolve("made"), "made by somebody")
    def refused(second: Change): String =
      val changes = Vector(Change(marks, Some("old"), Some("new")), second)
      (the[NotWritten] thrownBy Outputs.together(changes)(())).getMessage
    refused(Change(log, Some(""), Some("line"))) shouldBe
      s"nothing is written: $log was changed meanwhile; try again"
    refused(Change(made, None, Some("line"))) should startWith(s"nothing is written: $made was")
    refused(Change(folder.resolve("gone"), Some("old"), None)) should endWith("try again")
    Files.readString(marks) shouldBe "old"
    names(folder) shouldBe Set("marks", "log", "made")
  }

  it should "leave no folder behind that it made for nothing" in temporary { folder =>
    val inner = folder.resolve("rejected").resolve("rule")
    an[IllegalStateException] should be thrownBy
      Outputs.together(Vector(Change(inner, None, Some("text")))) {
        throw IllegalStateException("refused")
      }
    names(folder) shouldBe empty
  }

  it should "refuse a read-only file, and keep the permissions of others" in temporary { folder =>
    val marks = Files.writeString(folder.resolve("marks"), "old")
    val gone = Files.writeString(folder.resolve("gone"), "old")
    val shared = PosixFilePermissions.fromString("rw-rw----")
    Files.setPosixFilePermissions(marks, shared)
    Files.setPosixFilePermissions(gone, PosixFilePermissions.fromString("r--r--r--"))
    assume(!Files.isWritable(gone), "this account writes anywhere")
    val changes = Vector(Change(marks, Some("old"), Some("new")), Change(gone, Some("old"), None))
    (the[Undone] thrownBy Outputs.together(changes)(())).getMessage should
      include(s"$gone is read-only")
    (Files.readString(marks), Files.readString(gone)) shouldBe (("old", "old"))
    Files.getPosixFilePermissions(marks) shouldBe shared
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
