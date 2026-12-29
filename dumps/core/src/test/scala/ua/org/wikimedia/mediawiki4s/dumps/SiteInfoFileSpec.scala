package ua.org.wikimedia.mediawiki4s.dumps

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.UTF_8

import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.title.{
  Category,
  File,
  Namespace,
  PageTitle,
  TitleCodec,
  TitleText
}

class SiteInfoFileSpec extends AnyFlatSpec with Matchers:

  private val Source = "xxwiki-20261201-siteinfo-namespaces.json.gz"

  private val Fixture: Array[Byte] =
    Using.resource(getClass.getResourceAsStream("/siteinfo/siteinfo-namespaces.json"))(
      _.readAllBytes()
    )

  private def read(bytes: Array[Byte]): TitleCodec =
    SiteInfoFile.read(ByteArrayInputStream(bytes), Source)

  private def read(text: String): TitleCodec = read(text.getBytes(UTF_8))

  "SiteInfoFile.read" should "give the codec of the wiki's namespaces, local names first" in {
    val codec = read(Fixture)
    codec.title(Namespace(100), TitleText("Приклад")) shouldBe Some(PageTitle("Портал:Приклад"))
    codec.title(Namespace.File, TitleText("Приклад.jpg")) shouldBe
      Some(PageTitle("Файл:Приклад.jpg"))
    codec.title(Namespace.Main, TitleText("Приклад")) shouldBe Some(PageTitle("Приклад"))
    codec.title(Namespace(2600), TitleText("Приклад")) shouldBe None
  }

  it should "know the canonical names and the aliases" in {
    val codec = read(Fixture)
    codec.asFile(PageTitle("Файл:Приклад.jpg")) shouldBe Some(File("Приклад.jpg"))
    codec.asFile(PageTitle("Зображення:Приклад.jpg")) shouldBe Some(File("Приклад.jpg"))
    codec.asCategory(PageTitle("Category:Приклади")) shouldBe Some(Category("Приклади"))
  }

  it should "read each namespace's case rule" in {
    val codec = read(Fixture)
    codec.read("Портал:приклад").map(_.text) shouldBe Right(TitleText("приклад"))
    codec.read("приклад").map(_.text) shouldBe Right(TitleText("Приклад"))
  }

  it should "raise a title's first letter as the wiki's language does" in {
    val turkish = String(Fixture, UTF_8).replace(""""lang": "uk"""", """"lang": "tr"""")
    read(turkish).read("ix").map(_.text) shouldBe Right(TitleText("İx"))
    read(Fixture).read("ix").map(_.text) shouldBe Right(TitleText("Ix"))
  }

  it should "tell a file of another shape as damaged, naming it and quoting nothing" in {
    val shapes = Vector(
      "not json",
      """{"query": {}}""",
      """{"query": {"namespaces": []}}""",
      """{"query": {"namespaces": {"6": {"id": "six", "*": "Файл"}}}}""",
      """{"query": {"namespaces": {"6": {"id": 6, "case": "first-letter"}}}}""",
      """{"query": {"namespaces": {"6": {"id": 6, "*": "Файл"}}}}""",
      """{"query": {"namespaces": {}, "namespacealiases": [{"*": "Файл"}]}}"""
    )
    shapes.foreach { text =>
      withClue(text) {
        val message = (the[DumpError.Damaged] thrownBy read(text)).getMessage
        message should include(Source)
        message should not include "Файл"
      }
    }
  }
