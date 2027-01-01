package ua.org.wikimedia.mediawiki4s.bots.topics.project

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.attribute.PosixFilePermissions
import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.util.zip.{GZIPInputStream, GZIPOutputStream}

import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.prepare.Kept
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.dumps.categories.ItemId
import ua.org.wikimedia.mediawiki4s.title.PageTitle

class TheirProjectSpec extends AnyFlatSpec with Matchers:

  private val project = TheirProject(
    ProjectName("yy.wikipedia", "Physics"),
    LocalDate.of(2026, 12, 24),
    "the wiki's API",
    Vector(
      TheirArticle(PageTitle("Atom"), Some(ItemId(101)), Some("B"), Some("Top")),
      TheirArticle(PageTitle("Lens"), None, None, None)
    )
  )

  private def text(file: Path): String =
    Using.resource(GZIPInputStream(Files.newInputStream(file)))(in =>
      String(in.readAllBytes(), UTF_8)
    )

  private def put(file: Path, text: String): Unit =
    Using.resource(GZIPOutputStream(Files.newOutputStream(file)))(_.write(text.getBytes(UTF_8)))

  "A project" should "be read back as it was kept" in temporary { folder =>
    val file = folder.resolve("sub").resolve("p.tsv.gz")
    TheirProject.save(project.copy(articles = project.articles.reverse), file)
    TheirProject.load(file) shouldBe Some(project)
    project.withoutItem shouldBe 1
    text(file) shouldBe
      "mediawiki4s-project\t1\tyy.wikipedia\tPhysics\t2026-12-24\tthe wiki's API\n" +
      "Atom\tQ101\tB\tTop\nLens\t\t\t\nend\t2\n"
  }

  it should "keep its file whole when a word holds a tab" in temporary { folder =>
    val file = folder.resolve("p.tsv.gz")
    val odd = project.articles.map(_.copy(quality = Some("B\tplus\n")))
    TheirProject.save(project.copy(articles = odd), file)
    TheirProject.load(file).get.articles.flatMap(_.quality) shouldBe
      Vector.fill(2)("B plus ")
  }

  it should "not be read from a file that is cut, damaged or another's" in temporary { folder =>
    val file = folder.resolve("p.tsv.gz")
    TheirProject.load(file) shouldBe None
    TheirProject.save(project, file)
    val whole = text(file)
    val lines = whole.linesIterator.toVector
    for broken <- Vector(
        "",
        lines.dropRight(1).mkString("\n"),
        lines.patch(1, Nil, 1).mkString("\n"),
        whole.replace("Q101", "P101"),
        whole.replace("2026-12-24", "today"),
        whole.replace("project\t1", "project\t2")
      )
    do
      put(file, broken)
      withClue(broken)(TheirProject.load(file) shouldBe None)
    Files.write(file, Array[Byte](1, 2, 3))
    TheirProject.load(file) shouldBe None
  }

  it should "not be read from a file that ends too soon or may not be opened" in temporary {
    folder =>
      val file = folder.resolve("p.tsv.gz")
      TheirProject.save(project, file)
      val bytes = Files.readAllBytes(file)
      Vector(1, 10, bytes.length / 2).foreach { less =>
        Files.write(file, bytes.dropRight(less))
        withClue(less)(TheirProject.load(file) shouldBe None)
      }
      Files.write(file, bytes)
      TheirProject.load(file) shouldBe Some(project)
      Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("---------"))
      TheirProject.load(file) shouldBe None
  }

  "The files of projects" should "have a name of their own for each project" in temporary {
    folder =>
      val kept = Kept(folder)
      val day = LocalDate.of(2026, 12, 24)
      val long = "Ї" * 200
      val names = Vector("A/B", "A B", "A&B", "A*B", "A", "..", "Фізика", long, long + "а")
        .map(ProjectName("yy.wikipedia", _))
      val files = names.map(kept.projectFile(_, day))
      files.distinct should have size names.size
      files.map(_.getParent).distinct shouldBe Vector(folder)
      every(files.map(_.getFileName.toString.length)) should be <= 255
      kept.projectFile(ProjectName("yy.wikipedia", "Chess"), day).getFileName.toString shouldBe
        "project-yy.wikipedia-Chess-20261224.tsv.gz"
      names.zip(files).foreach { (name, file) =>
        kept.projects(name) shouldBe empty
        TheirProject.save(project.copy(name = name), file)
        kept.projects(name) shouldBe Vector(day)
        TheirProject.load(file).map(_.name) shouldBe Some(name)
      }
  }
