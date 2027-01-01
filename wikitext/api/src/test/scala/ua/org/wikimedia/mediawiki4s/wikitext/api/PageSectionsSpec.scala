package ua.org.wikimedia.mediawiki4s.wikitext.api

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.TitleCodec
import ua.org.wikimedia.mediawiki4s.wikitext.WikiSyntax

class PageSectionsSpec extends AnyFlatSpec with Matchers:

  private val syntax = WikiSyntax.wikimedia(TitleCodec(Vector.empty))

  "A section" should "go on over a heading behind a comment, which begins none" in {
    val first = "== a ==\n<!--x-->== b ==\nc"
    val text = s"$first\n== d =="
    PageSections.of(text, "1", syntax) shouldBe Some(first)
    PageSections.of(text, "2", syntax) shouldBe Some("== d ==")
    PageSections.of("<!--x-->== b ==\nc\n== d ==", "0", syntax) shouldBe
      Some("<!--x-->== b ==\nc")
  }
