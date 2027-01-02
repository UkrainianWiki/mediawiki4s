package ua.org.wikimedia.mediawiki4s.codegen

import java.nio.file.{Files, Path, Paths}

import scala.jdk.CollectionConverters.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** The generator takes a file whose head says `# checked: no, {reason}`, so each such module is
  * written down here too: a review sees that its groups were never asked for alone.
  */
class UncheckedModulesSpec extends AnyFlatSpec with Matchers:

  /** The module, `{set}/{path}`, and the reason that its file gives. */
  private val Unchecked: Map[String, String] = Map.empty

  private def listed(folder: Path): Vector[Path] =
    val stream = Files.list(folder)
    try stream.iterator().asScala.toVector
    finally stream.close()

  "the metadata files" should "be checked, but for the modules named here with the reason" in {
    val folder = Paths.get(getClass.getResource("/bindings/shared.tsv").toURI).getParent
    val files = listed(folder).filter(Files.isDirectory(_)).flatMap { set =>
      listed(set).map { file =>
        val path = file.getFileName.toString.stripSuffix(".tsv")
        s"${set.getFileName}/$path" -> BindingFile.parse(path, Files.readString(file))
      }
    }
    files.collect { case (name, file) if file.checked.isEmpty => name } shouldBe empty
    files
      .flatMap((name, file) =>
        file.checked.collect { case Checked.Unchecked(reason) => name -> reason }
      )
      .toMap shouldBe Unchecked
  }
