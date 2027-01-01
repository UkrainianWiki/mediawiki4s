package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.LoneElement.*
import ua.org.wikimedia.mediawiki4s.model.{PageKeys, PageLink}

class DeclaredKeyUsesSpec extends AnyFlatSpec with Matchers:

  private val model = "ua.org.wikimedia.mediawiki4s.model"
  private val modules = "ua.org.wikimedia.mediawiki4s.modules"
  private val pageKeys = s"$model.PageKeys" -> DeclaredKeyUses.holderOf(PageKeys, inModel = false)
  private val pageLink = s"$model.PageLink" -> DeclaredKeyUses.holderOf(PageLink, inModel = true)

  /** The problems of `source`, whose object `name` declares `declared`. */
  private def problems(source: String, name: String, isModel: Boolean, declared: String*) =
    val own = DeclaredKeyUses.Holder(Map.empty, declared.toSet, isModel && declared.nonEmpty)
    val checked = if isModel then Set.empty[String] else Set(name)
    val holders = Map(pageKeys, pageLink, name -> own)
    DeclaredKeyUses.problems(DeclaredKeyUses.parts(source), holders, checked)

  private val link =
    s"""package $model
       |
       |import PageKeys.{NsKey, TitleKey}
       |
       |final case class Example(ns: Namespace, title: PageTitle)
       |
       |object Example {
       |  // PageIdKey is not read
       |  private[mediawiki4s] val keys: Vector[DeclaredKey[?]] = Vector(TitleKey)
       |  given Reader[Example] = rowReader(r => Example(NsKey.required(r), TitleKey.required(r)))
       |}
       |""".stripMargin

  "A model" should "declare each shared key it reads, in braces as with a colon" in {
    for source <- Vector(link, link.replace("Example {", "Example:").replace("\n}", "")) do
      withClue(source) {
        problems(source, s"$model.Example", true, "ns", "title") shouldBe empty
        problems(source, s"$model.Example", true, "title") shouldBe
          Vector(s"$model.Example reads NsKey of PageKeys and does not declare ns")
      }
  }

  it should "have keys when it holds one" in {
    problems(link, s"$model.Example", true).last should include("no check reads it")
  }

  private val purge =
    s"""package $modules
       |
       |import $model.PageKeys.{
       |  NsKey,
       |  PageIdKey as IdKey,
       |  TitleKey
       |}
       |
       |object Example:
       |  private[mediawiki4s] val keys: Vector[DeclaredKey[?]] = Vector(TitleKey)
       |  def page(row: ujson.Obj) =
       |    (IdKey.required(row), NsKey.required(row), TitleKey.required(row))
       |""".stripMargin

  "A binding" should "declare each shared key it reads, imported or qualified" in {
    val qualified = purge
      .replaceAll("(?s)PageKeys.\\{.*?\\n\\}", "PageKeys")
      .replaceAll("\\b(Ns|Title)Key\\.", "PageKeys.$1Key.")
      .replace("(IdKey.", "(PageKeys.PageIdKey.")
    val wildcard = qualified.replace("PageKeys\n", "PageKeys.*\n").replace("PageKeys.P", "P")
    for source <- Vector(purge, qualified, wildcard) do
      withClue(source) {
        problems(source, s"$modules.Example", false, "pageid", "ns", "title") shouldBe empty
        problems(source, s"$modules.Example", false, "title") shouldBe Vector(
          s"$modules.Example reads NsKey of PageKeys and does not declare ns",
          s"$modules.Example reads PageIdKey of PageKeys and does not declare pageid"
        )
      }
  }

  it should "declare the keys of a model it reads, by themselves or at a place" in {
    val links =
      s"""package $modules
         |
         |import $model.PageLink
         |
         |object Example:
         |  def rows(page: ujson.Obj) = readRows[PageLink](page, "links")
         |""".stripMargin
    problems(links, s"$modules.Example", false, "links[].ns", "links[].title") shouldBe empty
    problems(links, s"$modules.Example", false, "ns", "title") shouldBe empty
    problems(links, s"$modules.Example", false, "links[].title") shouldBe
      Vector(s"$modules.Example reads the model PageLink and does not declare ns")
  }

  "Another object" should "hold no key" in {
    val helper =
      s"""package $modules
         |
         |private object Helper:
         |  val LogIdKey = DeclaredKey[LogId]("logid")
         |""".stripMargin
    problems(helper, s"$modules.Example", false).loneElement should include(s"$modules.Helper")
  }

  "A source" should "be read without its comments and texts" in {
    val parts = DeclaredKeyUses.parts(
      "package a\n\n/** DeclaredKey */\nobject B:\n  val c = \"DeclaredKey // \" + d // DeclaredKey\n"
    )
    parts.map(p => (p.fullName, p.code.contains("DeclaredKey"), p.code.contains("+ d"))) shouldBe
      Vector(("a.B", false, true))
  }
