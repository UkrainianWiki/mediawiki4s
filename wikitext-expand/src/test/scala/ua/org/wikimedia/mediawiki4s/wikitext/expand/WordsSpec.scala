package ua.org.wikimedia.mediawiki4s.wikitext.expand

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Expanding.expand
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind

class WordsSpec extends AnyFlatSpec with Matchers:

  "plural" should "take the form of the number" in {
    def of(n: String) = expand(s"{{plural:$n|об'єкт|об'єкти|об'єктів|об'єкта}}").text
    Vector("1", "21", "101").map(of).distinct shouldBe Vector("об'єкт")
    Vector("2", "34").map(of).distinct shouldBe Vector("об'єкти")
    Vector("0", "5", "11", "12", "111").map(of).distinct shouldBe Vector("об'єктів")
    Vector("1,5", "0.1").map(of).distinct shouldBe Vector("об'єкта")
  }

  it should "take a form that is given for the number, and the last for one that is missing" in {
    expand("{{plural:0|0=жодного|один|кілька}}").text shouldBe "жодного"
    expand("{{plural:7|один|кілька}}").text shouldBe "кілька"
    expand("{{plural:7}}").text shouldBe ""
  }

  "grammar" should "put the name of a project or a language in a case" in {
    expand("{{grammar:genitive|Вікіпедія}}").text shouldBe "Вікіпедії"
    expand("{{grammar:languageadverb|українська}}").text shouldBe "українською"
    expand("{{grammar:dative|Вікіпедія}}").text shouldBe "Вікіпедія"
  }

  "gender" should "be a problem for an account that may have told one" in {
    expand("{{gender:ExampleUser|a}}").text shouldBe "a"
    expand("{{gender:|a|b|c}}").text shouldBe "c"
    val page = expand("{{gender:ExampleUser|a|b|c}}")
    page.problems.map(_.kind) shouldBe Vector(Kind.NoFunction("gender"))
  }

  "A count without a number" should "not ask for the wiki's words" in {
    val bare = Expanding.site.copy(messages = Map.empty)
    val page = Expander(bare, Expanding.templates())
      .expand(Expanding.Page, "{{plural:x|a|b|c}}", Answers.saved.at)
    page.text shouldBe "c"
    page.problems shouldBe empty
  }
