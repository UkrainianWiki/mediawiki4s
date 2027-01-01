package ua.org.wikimedia.caller

import scala.compiletime.testing.typeCheckErrors

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.TitleCodec
import ua.org.wikimedia.mediawiki4s.wikitext.{Edit, Span, WikiSyntax, Wikitext}

/** What code outside the library can do with an [[Edit]]. */
class EditHiddenSpec extends AnyFlatSpec with Matchers:

  private val page =
    Wikitext.parse("{{t|a=1}}", WikiSyntax.wikimedia(TitleCodec(Vector.empty)))

  private val edit = page.templates.head.set("a", "2")

  "An edit" should "be made by a call and put in by its document" in {
    page.edited(Vector(edit)) shouldBe "{{t|a=2}}"
    edit.changes shouldBe Vector(Edit.Change(Span(3, 7), "|a=2"))
  }

  it should "not be made or changed by a caller" in {
    typeCheckErrors("edit.changes") shouldBe empty
    typeCheckErrors("Edit(edit.changes)") should not be empty
    typeCheckErrors("new Edit(edit.changes)") should not be empty
    typeCheckErrors("edit.copy(changes = Vector.empty)") should not be empty
  }
