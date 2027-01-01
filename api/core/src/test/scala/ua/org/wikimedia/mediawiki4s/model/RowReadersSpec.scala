package ua.org.wikimedia.mediawiki4s.model

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.ApiResponse
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.modules.{CategoryMembers, EmbeddedIn, Purge, Users}
import ua.org.wikimedia.mediawiki4s.query.ListModule
import ua.org.wikimedia.mediawiki4s.title.{CategoryName, Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.UserName
import upickle.default.*

/** The rows of the models that are read through declared keys: what is no object, and the codecs
  * that a user derives.
  */
class RowReadersSpec extends AnyFlatSpec with Matchers:

  private val page = PageTitle("Example page")

  private def failure(list: ListModule[?], json: String): String =
    (the[IllegalArgumentException] thrownBy
      list.decodeBatch(ApiResponse(ujson.read(json), Nil, None, true))).getMessage

  /** The messages of a failure and of its causes. */
  private def messages(read: => Any): String =
    val failed = the[Exception] thrownBy read
    Iterator
      .iterate(Option[Throwable](failed))(_.flatMap(e => Option(e.getCause)))
      .takeWhile(_.isDefined)
      .flatten
      .map(_.toString)
      .mkString("\n")

  "A list" should "fail naming itself for a row that is not an object" in {
    failure(
      CategoryMembers(CategoryName("Example")),
      """{"query":{"categorymembers":[7]}}"""
    ) shouldBe "categorymembers: not an object: 7"
    failure(EmbeddedIn(page), """{"query":{"embeddedin":[[]]}}""") shouldBe
      "embeddedin: not an object: []"
  }

  it should "name itself, the key and the row, each once, for a row it cannot read" in {
    failure(
      CategoryMembers(CategoryName("Example")),
      """{"query":{"categorymembers":[{"pageid":7,"ns":0}]}}"""
    ) shouldBe """categorymembers: key title is absent in {"pageid":7,"ns":0}"""
    val mistyped =
      failure(EmbeddedIn(page), """{"query":{"embeddedin":[{"pageid":"x","ns":0,"title":"A"}]}}""")
    mistyped should startWith("embeddedin: key pageid: ")
    mistyped should endWith("""in {"pageid":"x","ns":0,"title":"A"}""")
  }

  it should "name itself for a key read by hand in a selection or in an action's rows" in {
    val blocked =
      """{"userid":7,"name":"ExampleUser","blockid":true,"blockexpiry":"infinite"}"""
    val block = failure(
      Users.byNames(Seq(UserName("ExampleUser")), Users.identity ++ Users.block),
      s"""{"query":{"users":[$blocked]}}"""
    )
    block should startWith("users: key blockid: ")
    block should endWith(s"in $blocked")
    (the[IllegalArgumentException] thrownBy Purge
      .titles(Seq(page))
      .decode(
        ApiResponse(ujson.read("""{"purge":[{"ns":0,"purged":true}]}"""), Nil, None, true)
      )).getMessage shouldBe """purge: key title is absent in {"ns":0,"purged":true}"""
  }

  "A row's reader" should "fail readably for what is not an object" in {
    for read <- Vector[String => Any](
        read[Backlink](_),
        read[BacklinkWithVia](_),
        read[CategoryMember](_),
        read[EmbeddedInPage](_),
        read[PageEntry](_),
        read[PageLink](_),
        read[ParsedCategory](_),
        read[ParsedLanguageLink](_),
        read[ParsedLink](_),
        read[ParsedWikiLink](_),
        read[Protection](_)
      )
    do
      val said = messages(read("[]"))
      said should include("not an object: []")
      said should not include "ClassCastException"
  }

  "A codec that a user derives" should "keep the names the wiki gives the keys" in {
    given Writer[Backlink] = macroW
    val entry = PageEntry(PageId(7L), Namespace.Main, page)
    writeJs(entry)(using macroW[PageEntry]).obj.keySet should contain("pageid")
    val linker = Backlink(PageId(8L), Namespace.Main, page)
    writeJs(linker).obj.keySet should contain("pageid")
    writeJs(BacklinkWithVia(PageId(9L), Namespace.Main, page, via = Vector(linker)))(using
      macroW[BacklinkWithVia]
    ).obj.keySet should contain allOf ("pageid", "redirlinks")
  }
