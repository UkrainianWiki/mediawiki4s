package ua.org.wikimedia.mediawiki4s.wikitext.tools

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Answer, Answers, PageCase}

class SavedCasesSpec extends AnyFlatSpec with Matchers:

  private def page(text: String, expanded: String, pages: (String, String)*): Answer =
    Answer(PageCase("a-1", "Zz", text, pages.toMap), expanded, None, None)

  private def counted(answers: Answer*): Vector[SavedCount] =
    SavedCases.of("made up", Answers.saved.copy(pages = answers.toVector)).counts

  "SavedCases" should "count a page for the one name that it calls" in {
    counted(page("{{uc:b}}", "B"), page("a", "a"), page("{{uc:c}}", "D")) shouldBe
      Vector(
        SavedCount(
          "made up",
          "call",
          "uc",
          same = 1,
          told = 0,
          silent = Vector("a-1"),
          Vector.empty
        )
      )
  }

  it should "take no other word of the wiki for a switch" in {
    counted(page("{{uc:right праворуч}}", "RIGHT ПРАВОРУЧ")).map(_.name) shouldBe Vector("uc")
    counted(page("{{uc:__NOTOC__}}", "")) shouldBe empty
  }

  it should "count one with two names for neither" in {
    counted(page("{{uc:{{lc:b}}}}", "B")) shouldBe empty
  }

  it should "count one that puts in a part of a page for that, not for the tag that names it" in {
    val part = "<section begin=b/>c<section end=b/>"
    def names(text: String, expanded: String) =
      val pages = Vector(page(text, expanded, "A" -> part))
      SavedCases.of("made up", Answers.savedSections.copy(pages = pages)).counts.map(_.name)
    names("{{#lst:A|b}}", "c") shouldBe Vector("lst")
    names("{{#lst:A|b}}{{uc:c}}", "cC") shouldBe empty
  }

  it should "look into the templates that the page calls, and into no others" in {
    counted(page("{{uc:{{A}}}}", "B", "Шаблон:A" -> "{{lc:b}}")) shouldBe empty
    counted(page("{{uc:b}}", "B", "Шаблон:A" -> "{{lc:b}}")).map(_.name) shouldBe Vector("uc")
  }

  it should "tell a difference that we tell from a silent one" in {
    counted(page("{{CASCADINGSOURCES:A}}", "x")) shouldBe
      Vector(
        SavedCount(
          "made up",
          "call",
          "cascadingsources",
          0,
          told = 1,
          Vector.empty,
          Vector("NoFunction:cascadingsources")
        )
      )
  }

  it should "never count a page as right while we tell that we lack the name" in {
    val one = counted(page("{{CASCADINGSOURCES:A}}", "{{CASCADINGSOURCES:A}}")).head
    (one.same, one.told, one.silent) shouldBe (0, 1, Vector.empty)
  }

  it should "count the pages that tell of coordinates and of indicators" in {
    val names = Vector("coordinates", "coordinates in English", "indicators")
    val told = SavedCases.all.flatMap(_.counts).filter(one => names.contains(one.from))
    told.filter(_.name == "coordinates").map(one => one.silent.size -> one.told).distinct shouldBe
      Vector(0 -> 0)
    told.filter(_.name == "indicator").map(_.same).sum should be > 50
  }

  it should "never count a map as right without the list of what is wrong with its data" in {
    val names = Vector("mapframe", "maplink")
    val maps = SavedCases.all
      .flatMap(_.counts)
      .filter(one => one.from == "maps" && names.contains(one.name))
    maps.map(_.name) shouldBe names
    maps.foreach: one =>
      one.same should be > 50
      one.told should be > 0
      one.problems should contain("MapErrors")
  }

  it should "tell how many pages it leaves out, and which of them differ" in {
    val two = "{{uc:{{lc:b}}}}"
    val left = Answers.saved.copy(pages =
      Vector(
        page("{{uc:b}}", "C"),
        page(two, "B"),
        page(two, "C").copy(page = PageCase("a-2", "Zz", two, Map.empty)),
        page("{{CASCADINGSOURCES:{{lc:b}}}}", "x"),
        page("a", "a")
      )
    )
    SavedCases.of("made up", left).others shouldBe
      LeftOut("made up", pages = 5, same = 2, told = 1, silent = Vector("a-2"))
  }

  it should "count a page that calls a module for the library that it is about" in {
    val counts = SavedCases.items.counts
    counts.map(_.name) should contain allOf ("mw.wikibase", "property", "statements")
    counts.map(_.name) should not contain "invoke"
    val library = counts.filter(_.name == "mw.wikibase")
    library.map(one => (one.kind, one.same > 500, one.silent.size < 5)) shouldBe
      Vector(("library", true, true))
  }

  it should "count hundreds of the pages that the modules' tests have" in {
    SavedCases.all
      .flatMap(_.counts)
      .map(one => one.same + one.told + one.silent.size)
      .sum should be > 1000
  }

  it should "tell of each counted page what we give where MediaWiki's text is another" in {
    val saved = Answers.saved.copy(pages =
      Vector(
        page("{{uc:b}}", "B"),
        page("{{uc:c}}", "D").copy(page = PageCase("a-2", "Zz", "{{uc:c}}", Map.empty)),
        page("a", "a"),
        page("{{CASCADINGSOURCES:A}}", "x")
      )
    )
    SavedCases.of("made up", saved).pages shouldBe Vector(
      SavedPage("made up", "a-1", "call", "uc", None, isLacking = false),
      SavedPage("made up", "a-2", "call", "uc", Some("C"), isLacking = false),
      SavedPage(
        "made up",
        "a-1",
        "call",
        "cascadingsources",
        Some("{{CASCADINGSOURCES:A}}"),
        isLacking = true
      )
    )
  }

  it should "tell of the pages about Wikidata that they are about its library" in {
    val library = SavedCases.items.pages.filter(_.kind == "library")
    library.map(_.name).distinct shouldBe Vector("mw.wikibase")
    library.size should be > 500
  }
