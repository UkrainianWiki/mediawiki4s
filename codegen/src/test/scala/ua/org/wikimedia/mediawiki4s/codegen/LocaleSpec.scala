package ua.org.wikimedia.mediawiki4s.codegen

import java.nio.file.Files
import java.util.Locale

import scala.jdk.CollectionConverters.*

import org.scalatest.BeforeAndAfterAll
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import TestModules.{golden, sample}

/** The generator gives the same result in every default locale. Turkish is the usual trap: there
  * `"I".toLowerCase` is a dotless `ı`. The default locale belongs to the whole JVM, so the build
  * runs the generator's specs in a JVM of their own, one suite after another (`build.sbt`).
  */
class LocaleSpec extends AnyFlatSpec with Matchers with BeforeAndAfterAll:

  private val tempDirs = scala.collection.mutable.ArrayBuffer.empty[java.nio.file.Path]

  override protected def afterAll(): Unit =
    def delete(path: java.nio.file.Path): Unit =
      if Files.isDirectory(path) then
        scala.util.Using.resource(Files.list(path))(_.iterator().asScala.toList).foreach(delete)
      Files.delete(path)
    tempDirs.foreach(delete)

  private val Turkish = Locale.forLanguageTag("tr-TR")

  private def inTurkish[A](body: => A): A =
    val saved = Locale.getDefault
    Locale.setDefault(Turkish)
    try body
    finally Locale.setDefault(saved)

  "the generator" should "read the committed name file in a Turkish locale" in inTurkish {
    ModuleNames.load().classNameOf("imagerotate", "imagerotate") shouldBe "ImageRotate"
  }

  it should "refuse I.scala beside i.scala in a Turkish locale" in inTurkish {
    val parent = Files.createTempDirectory("locale-spec")
    tempDirs += parent
    val dir = parent.resolve("d")
    val content = Output.Header + "x.\n"
    val e = the[GenerationError] thrownBy
      Output.plan(dir, Map("I.scala" -> content, "i.scala" -> content))
    e.getMessage should include("differ only in case")
  }

  it should "render the golden set byte for byte in a Turkish locale" in inTurkish {
    val g = Generator.generate(sample, ModuleNames.parse(""), OpenEnums.load())
    val all = g.main ++ g.test
    Vector(
      "SamplesParams",
      "SampleeditParams",
      "OldlistParams",
      "SampleRegistry",
      "SampleRegistryExamples"
    ).foreach(name => withClue(name)(all(s"$name.scala") shouldBe golden(name)))
  }
