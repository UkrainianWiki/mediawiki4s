package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class DeclaredKeyUsesSpec extends AnyFlatSpec with Matchers:

  private def undeclared(source: String, declared: String*): Vector[String] =
    DeclaredKeyUses.undeclared(source, Seq("PageLink"), declared.toSet)

  private val colon =
    """import PageKeys.{NsKey, TitleKey}
      |
      |/** PageIdKey and PageLink are not read. */
      |object Example:
      |  val keys: Vector[DeclaredKey[?]] = Vector(TitleKey)
      |  def read(row: ujson.Obj) = Example(NsKey.required(row), TitleKey.required(row))
      |""".stripMargin

  private val braces = colon.replace("Example:", "Example {") + "}\n"

  "A model or a binding" should "declare each key of PageKeys that it names" in {
    for source <- Vector(colon, braces) do
      withClue(source) {
        undeclared(source, "ns", "title") shouldBe empty
        undeclared(source, "title") shouldBe Vector("Example reads NsKey and does not declare it")
        undeclared(source.replace("Vector(TitleKey)", "PageKeys.keys")) shouldBe empty
      }
  }

  "A binding" should "declare the keys of a model that it names" in {
    val links =
      """object Example:
        |  def rows(page: ujson.Obj) = readRows[PageLink](page, "links")
        |""".stripMargin
    undeclared(links) shouldBe Vector("Example reads PageLink and does not declare it")
    undeclared(links + "  val keys = PageLink.keys.map(_.at(\"links[]\"))\n") shouldBe empty
  }
