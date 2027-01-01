package ua.org.wikimedia.mediawiki4s.wikitext.tools

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Answers

class OurRunsSpec extends AnyFlatSpec with Matchers:

  private val ours = OurRuns(Answers.saved)

  private def asked(row: String, text: String, more: (String, ujson.Value)*): ujson.Obj =
    ours.of(
      ujson.Obj.from(
        Vector[(String, ujson.Value)](
          "id" -> "run/a-1",
          "row" -> row,
          "title" -> "Zz",
          "text" -> text,
          "pages" -> ujson.Obj("Шаблон:A" -> "| {{{1}}}")
        ) ++ more
      )
    )

  private def element(kind: String, name: ujson.Value, inside: ujson.Value*) =
    ujson.Obj("kind" -> kind, "name" -> name, "children" -> ujson.Arr.from(inside))

  "The answer to a probe of a tree" should "be its elements, each in the one it stands in" in {
    asked("tree", "== [[B]] ==\n{{A|<!-- x -->{{{c|}}}}}<ref>[[D|e]]</ref>")("tree") shouldBe
      ujson.Arr(
        element("heading", "2", element("link", "B")),
        element("template", "A", element("comment", ujson.Null), element("parameter", "c")),
        element("tag", "ref", element("link", "D"))
      )
  }

  "That of a table" should "have the rows that a template makes, and a table in a cell" in {
    asked("tables", "{|\n| [[B|b]] || c\n|-\n{{A|d}}\n|}")("tables") shouldBe
      ujson.Arr(ujson.Arr(ujson.Arr("b", "c"), ujson.Arr("d")))
    asked("tables", "{|\n| b\n{|\n| c\n|}\n|}")("tables") shouldBe
      ujson.Arr(ujson.Arr(ujson.Arr("b")), ujson.Arr(ujson.Arr("c")))
  }

  "That of lists" should "have the items of all levels, those that a template makes too" in {
    asked(
      "lists",
      "* [[B|b]]\n*# c\n; d : e\n{{Li|f}}",
      "pages" -> ujson.Obj("Шаблон:Li" -> "* {{{1}}}")
    )(
      "lists"
    ) shouldBe ujson.Arr(
      ujson.Arr("ul", 1, "b"),
      ujson.Arr("ol", 2, "c"),
      ujson.Arr("dt", 1, "d"),
      ujson.Arr("dd", 1, "e"),
      ujson.Arr("ul", 1, "f")
    )
  }

  "Those of links to the web" should "have their addresses and labels, also in a template's page" in {
    asked(
      "weblinks",
      "[https://example.org/?a&amp;b ''c'' d] {{Li|https://example.org/e}}.",
      "pages" -> ujson.Obj("Шаблон:Li" -> "{{{1}}}")
    )("weblinks") shouldBe ujson.Arr(
      ujson.Arr("https://example.org/?a&b", "c d"),
      ujson.Arr("https://example.org/e", ujson.Null)
    )
  }

  "Those of tags" should "have each that opens or stands alone, with its attributes" in {
    asked("tags", "<span class='a' TITLE=b>c<br/></span><nowiki><b></nowiki>")("tags") shouldBe
      ujson.Arr(
        ujson.Arr("span", ujson.Obj("class" -> "a", "title" -> "b")),
        ujson.Arr("br", ujson.Obj())
      )
  }

  "Those of bold and italic text" should "have both kinds of one that is both" in {
    asked("emphasis", "'''a ''b'' c''' '''''d'''''")("emphasis") shouldBe ujson.Arr(
      ujson.Arr("bold", "a ''b'' c"),
      ujson.Arr("italic", "b"),
      ujson.Arr("bold", "d"),
      ujson.Arr("italic", "d")
    )
  }

  "A value" should "be read, or null where the call lacks it" in {
    def read(name: String) = asked("read", "{{A|b= 1 }}", "call" -> "A", "name" -> name)("value")
    read("b") shouldBe ujson.Str("1")
    read("c") shouldBe ujson.Null
  }

  it should "be set, added and removed" in {
    def edited(change: (String, ujson.Value)) =
      asked("change", " {{A|b=1|c=2}} ", "call" -> "A", change)("text").str
    edited("set" -> ujson.Obj("b" -> "3")) shouldBe " {{A|b=3|c=2}} "
    edited("set" -> ujson.Obj("d" -> "4")) shouldBe " {{A|b=1|c=2|d=4}} "
    edited("remove" -> ujson.Arr("b")) shouldBe " {{A|c=2}} "
  }

  "A row without a call of ours" should "be told, and so should a call that is not there" in {
    asked("pictures", "a")("cannot") shouldBe ujson.Str("pictures")
    asked("stays", "a", "call" -> "A")("failed").str should include("no call of A")
  }
