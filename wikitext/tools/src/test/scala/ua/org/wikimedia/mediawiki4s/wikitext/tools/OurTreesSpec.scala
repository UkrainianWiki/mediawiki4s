package ua.org.wikimedia.mediawiki4s.wikitext.tools

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Answers

class OurTreesSpec extends AnyFlatSpec with Matchers:

  private val trees = OurTrees(Answers.saved.site.syntax)

  private def answer(text: String): ujson.Obj = trees.of(ujson.Obj("id" -> "a-1", "text" -> text))

  /** The elements of `kind` in the page, each without its kind. */
  private def of(kind: String, text: String): Vector[Map[String, ujson.Value]] =
    answer(text)("tree").arr.toVector
      .filter(_("kind").str == kind)
      .map(_.obj.toMap - "kind")

  private def at(from: Int, until: Int): (String, ujson.Value) = "at" -> ujson.Arr(from, until)

  "Our trees" should "have calls with their arguments, inside others too" in {
    def argument(name: String, value: String, place: Boolean) =
      ujson.Obj("name" -> name, "value" -> value, "place" -> place)
    of("template", "{{A|b| c = {{D}}|e}}") shouldBe Vector(
      Map(
        at(0, 20),
        "name" -> ujson.Str("A"),
        "args" -> ujson.Arr(
          argument("1", "b", place = true),
          argument(" c ", " {{D}}", place = false),
          argument("2", "e", place = true)
        )
      ),
      Map(at(11, 16), "name" -> ujson.Str("D"), "args" -> ujson.Arr())
    )
  }

  it should "count characters and not their halves" in {
    of("comment", "\ud83d\ude00<!-- a -->") shouldBe Vector(Map(at(1, 11)))
  }

  it should "have the first default of a parameter, whole" in {
    of("parameter", "{{{1|a=b|c}}}{{{2}}}") shouldBe Vector(
      Map(at(0, 13), "name" -> ujson.Str("1"), "default" -> ujson.Str("a=b")),
      Map(at(13, 20), "name" -> ujson.Str("2"), "default" -> ujson.Null)
    )
  }

  it should "have the tags of extensions, one that closes itself without content" in {
    of("tag", "<ref>a</ref><ref />") shouldBe Vector(
      Map(at(0, 12), "name" -> ujson.Str("ref"), "content" -> ujson.Str("a")),
      Map(at(12, 19), "name" -> ujson.Str("ref"), "content" -> ujson.Null)
    )
  }

  it should "have a heading without its marks and the comment behind it" in {
    of("heading", "== A == <!-- b -->\nc") shouldBe
      Vector(Map(at(0, 18), "level" -> ujson.Num(2), "title" -> ujson.Str("A")))
  }

  it should "have a heading that is nothing but marks" in {
    of("heading", "===") shouldBe
      Vector(Map(at(0, 3), "level" -> ujson.Num(1), "title" -> ujson.Str("=")))
  }

  it should "have what only other pages get, and what they do not get" in {
    of("includeonly", "a<includeonly>b</includeonly>") shouldBe Vector(Map(at(1, 29)))
    of("noinclude", "a<noinclude>b</noinclude>") shouldBe Vector(Map(at(1, 25)))
    of("onlyinclude", "a<onlyinclude>b</onlyinclude>c") shouldBe Vector(Map(at(1, 29)))
  }

  it should "tell a category from a link" in {
    of("category", "[[Категорія:А|б]] [[:Категорія:А]]") shouldBe
      Vector(Map(at(0, 17), "target" -> ujson.Str("Категорія:А")))
    of("link", "[[А|б]] [[:Категорія:А]]").map(_("target").str) shouldBe
      Vector("А", ":Категорія:А")
  }

  it should "give the text back and say which kinds they lack" in {
    val found = answer("{{A| b }}<!-- c")
    found("id").str shouldBe "a-1"
    found("back").bool shouldBe true
    found("lacks") shouldBe ujson.Arr("file", "language")
  }
