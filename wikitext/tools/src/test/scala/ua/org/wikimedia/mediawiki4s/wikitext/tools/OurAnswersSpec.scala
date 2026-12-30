package ua.org.wikimedia.mediawiki4s.wikitext.tools

import java.nio.file.{Files, Path}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.MarkupWords
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Answers

class OurAnswersSpec extends AnyFlatSpec with Matchers:

  private val ours = withSwitches(Set.empty)

  private def withSwitches(ids: Set[String]) = OurAnswers(
    Answers.saved,
    MarkupWords(
      Set.empty,
      Map("mentor" -> Set(MarkupWords.Word("#mentor", caseSensitive = false))),
      Map.empty,
      Map("disambiguation" -> Set(MarkupWords.Word("__DISAMBIG__", caseSensitive = false))),
      Vector.empty,
      ids
    )
  )

  private def line(
      name: String,
      text: String,
      given_ : ujson.Value,
      as: String = "text",
      kind: String = "call"
  ): ujson.Value = ujson.Obj(
    "id" -> "a-1",
    "kind" -> kind,
    "name" -> name,
    "as" -> as,
    "title" -> "Zz",
    "text" -> text,
    "pages" -> ujson.Obj("Шаблон:A" -> "b"),
    "judged" -> (given_ != ujson.Null),
    "given" -> given_
  )

  private def text(expanded: String, title: ujson.Value = ujson.Null) =
    ujson.Obj("text" -> expanded, "defaultSort" -> ujson.Null, "displayTitle" -> title)

  "OurAnswers" should "say of a case that agrees that it is the same" in {
    ours.of(line("uc", "{{uc:{{A}}}}", text("B"))) shouldBe
      ujson.Obj("id" -> "a-1", "same" -> true, "problems" -> ujson.Arr())
  }

  it should "give our answer where it is another" in {
    ours.of(line("uc", "{{uc:b}}", text("C"))) shouldBe ujson.Obj(
      "id" -> "a-1",
      "same" -> false,
      "given" -> text("B"),
      "problems" -> ujson.Arr()
    )
  }

  it should "compare what a page tells beside its text" in {
    ours.of(line("displaytitle", "{{DISPLAYTITLE:zz}}", text("", "zz")))("same") shouldBe
      ujson.True
    ours.of(line("displaytitle", "{{DISPLAYTITLE:zz}}", text("")))("same") shouldBe ujson.False
  }

  it should "tell the problems, those of a name without a judge too" in {
    val told = ours.of(line("pagesincategory", "{{PAGESINCATEGORY:A}}", text("x")))
    told("problems") shouldBe ujson.Arr("NoFunction:pagesincategory")
    ours.of(line("mentor", "{{#mentor:1|2}}", ujson.Null)) shouldBe
      ujson.Obj("id" -> "a-1", "problems" -> ujson.Arr("NoFunction:mentor"))
  }

  it should "give the HTML of a page, and that with all that a skin adds" in {
    val html = ujson.Obj("html" -> "<pre>a</pre>")
    ours.of(line("pre", "<pre>a</pre>", html, "html", "tag"))("same") shouldBe ujson.True
    val viewed = ours.of(line("notoc", "__NOTOC__", ujson.Obj(), "view", "switch"))
    viewed("given") shouldBe
      ujson.Obj("html" -> "", "title" -> "Zz", "switches" -> ujson.Arr("notoc"))
    val named = ours.of(line("notoc", "{{DISPLAYTITLE:zz}}", ujson.Obj(), "view", "switch"))
    named("given")("title") shouldBe ujson.Str("zz")
  }

  it should "tell that a switch without a judge stays in the text" in {
    ours.of(line("disambiguation", "__DISAMBIG__", ujson.Null, "view", "switch")) shouldBe
      ujson.Obj("id" -> "a-1", "stays" -> true, "problems" -> ujson.Arr())
  }

  it should "tell nothing of one that a wiki with the extension takes out" in {
    withSwitches(Set("disambiguation"))
      .of(line("disambiguation", "__DISAMBIG__", ujson.Null, "view", "switch")) shouldBe
      ujson.Obj("id" -> "a-1", "problems" -> ujson.Arr())
  }

  it should "tell a case that throws, and go on" in {
    val thrown = ours.of(line("uc", "{{uc:b}}", text("B"), as = "nothing"))
    thrown("id") shouldBe ujson.Str("a-1")
    thrown("failed").str should include("nothing")
  }

  private def probe(as: String, text: String, more: (String, ujson.Value)*): ujson.Value =
    ujson.Obj.from(
      Vector[(String, ujson.Value)](
        "id" -> "probe/a-1",
        "as" -> as,
        "title" -> "Zz",
        "text" -> text,
        "pages" -> ujson.Obj("Шаблон:A" -> "'''{{{1}}}'''")
      ) ++ more
    )

  "The answer to a probe" should "be the whole text or page with its problems" in {
    ours.ofProbe(probe("text", "{{A|b}}{{PAGESINCATEGORY:A}}")) shouldBe ujson.Obj(
      "id" -> "probe/a-1",
      "text" -> "'''b'''{{PAGESINCATEGORY:A}}",
      "problems" -> ujson.Arr("NoFunction:pagesincategory")
    )
    ours.ofProbe(probe("html", "{{A|b}}")) shouldBe ujson.Obj(
      "id" -> "probe/a-1",
      "html" -> "<p><b>b</b>\n</p>",
      "problems" -> ujson.Arr()
    )
  }

  it should "have the messages that the wiki changed or made" in {
    val pages = ujson.Obj(
      "MediaWiki:Sunday" -> "день сонця",
      "MediaWiki:Example greeting" -> "Вітаємо у місті $1!"
    )
    val text = "{{int:sunday}}; {{int:example_greeting|Київ}}; {{int:monday}}"
    ours.ofProbe(probe("text", text, "pages" -> pages))("text") shouldBe
      ujson.Str("день сонця; Вітаємо у місті Київ!; понеділок")
  }

  it should "be the calls of a page with their values" in {
    ours.ofProbe(probe("tree", "{{A|b|c= {{D}} }}"))("tree") shouldBe ujson.Arr(
      ujson.Obj("name" -> "A", "values" -> ujson.Obj("1" -> "b", "c" -> "{{D}}")),
      ujson.Obj("name" -> "D", "values" -> ujson.Obj())
    )
  }

  it should "be the text after a value was set, added or removed" in {
    def edited(change: (String, ujson.Value)) =
      ours.ofProbe(probe("edit", " {{A|b=1|c=2}} ", "call" -> "A", change))("text").str
    edited("set" -> ujson.Obj("b" -> "3")) shouldBe " {{A|b=3|c=2}} "
    edited("set" -> ujson.Obj("d" -> "4")) shouldBe " {{A|b=1|c=2|d=4}} "
    edited("remove" -> ujson.Arr("b")) shouldBe " {{A|c=2}} "
  }

  it should "be why it failed" in {
    ours.ofProbe(probe("edit", "a", "call" -> "A"))("failed").str should not be empty
    ours.ofProbe(probe("nothing", "a"))("failed").str should include("nothing")
  }

  private val folder = Path.of("parser-features")

  Main
    .written(folder)
    .foreach: (file, lines) =>
      s"The answers of $file" should "be those of today" in {
        withClue("write them again: parser-features/README.md\n"):
          Files.readString(folder.resolve(s"answers/$file")) == lines.mkString(
            "",
            "\n",
            "\n"
          ) shouldBe true
      }
