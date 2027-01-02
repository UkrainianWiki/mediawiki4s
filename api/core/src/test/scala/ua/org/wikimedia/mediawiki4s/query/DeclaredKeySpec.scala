package ua.org.wikimedia.mediawiki4s.query

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.{BlockId, PageId, UserId}
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.modules.BindingSupport
import ua.org.wikimedia.mediawiki4s.title.{CategoryName, Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

class DeclaredKeySpec extends AnyFlatSpec with Matchers:

  private val pageId = DeclaredKey[PageId]("pageid")

  private def failure(read: => Any): String =
    (the[IllegalArgumentException] thrownBy read).getMessage

  "A declared key" should "read a required value" in {
    pageId.required(ujson.Obj("pageid" -> 7)) shouldBe PageId(7)
    DeclaredKey[PageTitle]("title").required(ujson.Obj("title" -> "A_b")) shouldBe PageTitle("A b")
  }

  it should "fail with its whole path for an absent, a null and a mistyped value" in {
    val nested = DeclaredKey[UserId]("merged[].id")
    for obj <- Vector(ujson.Obj(), ujson.Obj("id" -> ujson.Null), ujson.Obj("id" -> true)) do
      withClue(obj)(failure(nested.required(obj)) should include("merged[].id"))
    failure(nested.optional(ujson.Obj("id" -> true))) should include("merged[].id")
  }

  it should "read a title or a name from a text only" in {
    for value <- Vector(ujson.Num(7), ujson.True) do
      val obj = ujson.Obj("title" -> value)
      withClue(obj) {
        failure(DeclaredKey[PageTitle]("title").optional(obj)) should include("not a string")
        failure(DeclaredKey[CategoryName]("title").required(obj)) should include("not a string")
      }
    DeclaredKey[PageTitle]("title").required(ujson.Obj("title" -> "2026")) shouldBe
      PageTitle("2026")
    DeclaredKey[String]("title").required(ujson.Obj("title" -> 7)) shouldBe "7"
  }

  it should "read a user from a text only" in {
    val name = DeclaredKey[UserName]("name")
    val by = DeclaredKey[UserTarget.Actor]("by")(using BindingSupport.actorText)
    (name.kind, by.kind) shouldBe (Some("UserName"), Some("Actor"))
    for value <- Vector(ujson.Num(7), ujson.True) do
      withClue(value) {
        failure(name.optional(ujson.Obj("name" -> value))) should include("not a string")
        failure(by.required(ujson.Obj("by" -> value))) should include("not a string")
      }
    name.required(ujson.Obj("name" -> "Example_User")) shouldBe UserName("Example User")
    Vector("ExampleUser", "192.0.2.1", "en>Example").map(text =>
      by.required(ujson.Obj("by" -> text))
    ) shouldBe Vector(
      UserTarget.Name(UserName("ExampleUser")),
      UserTarget.Ip("192.0.2.1"),
      UserTarget.Interwiki("en>Example")
    )
  }

  it should "read an optional value, none for an absent or null one" in {
    pageId.optional(ujson.Obj()) shouldBe None
    pageId.optional(ujson.Obj("pageid" -> ujson.Null)) shouldBe None
    pageId.optional(ujson.Obj("pageid" -> 0)) shouldBe Some(PageId(0))
  }

  it should "read an optional id, none for 0 too" in {
    pageId.optionalId(ujson.Obj()) shouldBe None
    pageId.optionalId(ujson.Obj("pageid" -> ujson.Null)) shouldBe None
    pageId.optionalId(ujson.Obj("pageid" -> 0)) shouldBe None
    pageId.optionalId(ujson.Obj("pageid" -> 7)) shouldBe Some(PageId(7))
  }

  it should "take another reader and keep its kind" in {
    val id = DeclaredKey[BlockId]("id")(using BindingSupport.wholeNumber.map(BlockId(_)))
    id.required(ujson.Obj("id" -> 7)) shouldBe BlockId(7)
    id.required(ujson.Obj("id" -> "7")) shouldBe BlockId(7)
    id.kind shouldBe Some("BlockId")
  }

  it should "read the last part of its path from the object given" in {
    DeclaredKey[UserId]("merged[].id").required(ujson.Obj("id" -> 5)) shouldBe UserId(5)
  }

  it should "read an element of an array whose path ends in []" in {
    val key = DeclaredKey[Namespace]("general.exceptions[]")
    key.key shouldBe "exceptions"
    key.read(ujson.Num(4)) shouldBe Namespace(4)
    failure(key.read(ujson.True)) should include("general.exceptions[]")
  }

  it should "be the same key at its place in a larger answer" in {
    val placed = DeclaredKey[PageTitle]("title").at("links[]")
    (placed.path, placed.key, placed.kind) shouldBe ("links[].title", "title", Some("PageTitle"))
    placed.required(ujson.Obj("title" -> "A")) shouldBe PageTitle("A")
  }

  it should "record the kind of its type" in {
    pageId.kind shouldBe Some("PageId")
    DeclaredKey[String]("name").kind shouldBe None
  }
