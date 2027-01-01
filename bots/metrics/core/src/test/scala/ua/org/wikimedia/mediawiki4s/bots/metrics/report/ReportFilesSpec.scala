package ua.org.wikimedia.mediawiki4s.bots.metrics.report

import java.io.IOException
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{FileSystems, Files, Path}
import java.util.UUID

import scala.collection.immutable.ArraySeq
import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.InputFiles

class ReportFilesSpec extends AnyFlatSpec with Matchers with InputFiles:

  private def all(of: Path): Vector[String] =
    Using.resource(Files.walk(of))(
      _.iterator.asScala.filter(Files.isRegularFile(_)).map(of.relativize(_).toString).toVector
    )

  private val Table =
    SharedTable("local/b.tsv", "new b\n", None, "local/b-before", "local/b-new")

  private val Last = "z.json" -> "new z\n"

  /** Writes two files, and the table over one that held `seen`. */
  private def put(out: Path, seen: Option[String] = None): TableWritten =
    val held = seen.map(text => Some(ArraySeq.unsafeWrapArray(text.getBytes(UTF_8))))
    ReportFiles.write(out, Map("a.tsv" -> "new a\n"), Last, Table.copy(seen = held))

  /** A folder whose table holds `text`. */
  private def holding(text: String): Path =
    val out = folder()
    Files.createDirectory(out.resolve("local"))
    Files.writeString(out.resolve(Table.name), text)
    out

  "Report files" should "be written under the folder, which is made" in {
    val out = folder().resolve("report")
    put(out)
    all(out).sorted shouldBe Vector("a.tsv", "local/b.tsv", "z.json")
    Files.readString(out.resolve("local/b.tsv")) shouldBe "new b\n"
  }

  it should "leave an earlier folder's files as they were when one cannot be written" in {
    val out = folder()
    write(out.resolve("a.tsv"), Seq("old a"))
    write(out.resolve("local"), Seq("a file, not a folder"))
    an[IOException] should be thrownBy put(out)
    Files.readString(out.resolve("a.tsv")) shouldBe "old a\n"
    all(out).sorted shouldBe Vector("a.tsv", "local")
  }

  it should "leave alone a file that has the name of a part" in {
    val out = folder()
    write(out.resolve(".a.tsv.part"), Seq("a register"))
    put(out)
    all(out).sorted shouldBe Vector(".a.tsv.part", "a.tsv", "local/b.tsv", "z.json")
    Files.readString(out.resolve(".a.tsv.part")) shouldBe "a register\n"
  }

  it should "be written in the current folder when the folder's path is empty" in {
    val name = s"report-files-spec-${UUID.randomUUID.toString}.tsv"
    val last = s"$name.json"
    try
      ReportFiles.write(Path.of(""), Map.empty, last -> "", Table.copy(name = name)): Unit
      Files.readString(Path.of(name)) shouldBe "new b\n"
    finally for made <- Vector(name, last) do Files.deleteIfExists(Path.of(made)): Unit
  }

  it should "move nothing when a file's place is taken by a folder" in {
    val out = folder()
    write(out.resolve("a.tsv"), Seq("old a"))
    Files.createDirectories(out.resolve("local/b.tsv"))
    an[IOException] should be thrownBy put(out)
    Files.readString(out.resolve("a.tsv")) shouldBe "old a\n"
    all(out) shouldBe Vector("a.tsv")
  }

  it should "be readable by whom any new file is" in {
    val out = folder()
    put(out)
    val plain = write(out.resolve("plain"), Seq("x"))
    for name <- Vector("a.tsv", Table.name) do
      Files.getPosixFilePermissions(out.resolve(name)) shouldBe
        Files.getPosixFilePermissions(plain)
  }

  it should "have no later time of change than the last one, which tells a newer file" in {
    val out = folder()
    val names = (1 to 50).map(n => s"${n.toString}.tsv")
    ReportFiles.write(out, names.map(_ -> "new\n").toMap, Last, Table)
    def changedAt(name: String) = Files.getLastModifiedTime(out.resolve(name))
    for name <- names do
      withClue(name)(changedAt(name).compareTo(changedAt("z.json")) should be <= 0)
  }

  "The last file" should "stay the old one when the table cannot be put in its place" in {
    val out = holding("a person's")
    write(out.resolve("z.json"), Seq("old z"))
    val nowhere = Table.copy(aside = "missing/b-before", instead = "missing/b-new")
    an[IOException] should be thrownBy
      ReportFiles.write(out, Map("a.tsv" -> "new a\n"), Last, nowhere)
    Files.readString(out.resolve("a.tsv")) shouldBe "new a\n"
    Files.readString(out.resolve(Table.name)) shouldBe "a person's"
    all(out).sorted shouldBe Vector("a.tsv", Table.name, "z.json")
    Files.readString(out.resolve("z.json")) shouldBe "old z\n"
  }

  it should "not hide how the table was written when it cannot be moved itself" in {
    // The table's folder comes into its place while the files are written.
    val out = folder()
    val failure = the[LastNotMoved] thrownBy
      ReportFiles.write(out, Map.empty, "local" -> "new z\n", Table)
    failure.table shouldBe TableWritten(Table.name, None)
    all(out) shouldBe Vector(Table.name)
  }

  "The table" should "replace the file that was seen, leaving nothing beside" in {
    val out = holding("old b")
    put(out, Some("old b")) shouldBe TableWritten(Table.name, None)
    all(out).sorted shouldBe Vector("a.tsv", Table.name, "z.json")
    Files.readString(out.resolve(Table.name)) shouldBe "new b\n"
  }

  it should "keep beside a file that is not as it was seen, or was not there" in {
    for seen <- Vector(Some("old b"), None) do
      val out = holding("a person's")
      put(out, seen) shouldBe TableWritten(Table.name, Some("local/b-before.tsv"))
      Files.readString(out.resolve(Table.name)) shouldBe "new b\n"
      Files.readString(out.resolve("local/b-before.tsv")) shouldBe "a person's"
  }

  it should "keep each such file under a name of its own" in {
    val out = holding("first")
    put(out): Unit
    Files.writeString(out.resolve(Table.name), "second")
    put(out) shouldBe TableWritten(Table.name, Some("local/b-before-2.tsv"))
    Files.readString(out.resolve("local/b-before.tsv")) shouldBe "first"
    Files.readString(out.resolve("local/b-before-2.tsv")) shouldBe "second"
  }

  it should "take another name when a file has come into its place" in {
    val out = holding("a person's")
    val part = write(out.resolve("part"), Seq("new b"))
    ReportFiles.place(out, part, Table) shouldBe "local/b-new.tsv"
    Files.readString(out.resolve(Table.name)) shouldBe "a person's"
    Files.readString(out.resolve("local/b-new.tsv")) shouldBe "new b\n"
  }

  it should "leave the present file in its place when it cannot be put there" in {
    val out = holding("a person's")
    an[IOException] should be thrownBy ReportFiles.replace(out, out.resolve("no part"), Table)
    all(out) shouldBe Vector(Table.name)
    Files.readString(out.resolve(Table.name)) shouldBe "a person's"
  }

  it should "tell where the present file is when it cannot be put back" in {
    val out = holding("come meanwhile")
    val aside = "local/b-before.tsv"
    Files.writeString(out.resolve(aside), "a person's")
    val cause = IOException("not written")
    ReportFiles.putBack(out, aside, Table, cause) match
      case NotPutBack(kept, why) =>
        kept shouldBe aside
        why shouldBe cause
      case other => fail(s"put back: $other")
    Files.readString(out.resolve(aside)) shouldBe "a person's"
    Files.readString(out.resolve(Table.name)) shouldBe "come meanwhile"
  }

  it should "be written, and a changed file kept, where files have no links" in {
    // The file system of a zip file has none.
    val zip = folder().resolve("report.zip")
    Using.resource(FileSystems.newFileSystem(zip, Map("create" -> "true").asJava)) { files =>
      val out = files.getPath("/report")
      put(out) shouldBe TableWritten(Table.name, None)
      put(out, Some("other")) shouldBe TableWritten(Table.name, Some("local/b-before.tsv"))
      Files.readString(out.resolve(Table.name)) shouldBe "new b\n"
    }
  }
