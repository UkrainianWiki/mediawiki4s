package ua.org.wikimedia.mediawiki4s.bots

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class MessagesSpec extends AnyFlatSpec with Matchers with EitherValues:

  private final case class Key(key: String, values: MessageValue*) extends MessageKey

  private val Example = Key("example-text", MessageValue.Text, MessageValue.Text)

  private def ukrainian(text: String) = Messages.of("uk", Map(Example.key -> text), Map.empty)
  private def english(text: String) = Messages.of("en", Map(Example.key -> text), Map.empty)

  "A text" should "have its values filled in, each wherever it stands" in {
    english("$2 is in $1, so $2")(Example, "A", 5) shouldBe "5 is in A, so 5"
  }

  it should "have a value put in as it is, once" in {
    val name = "$2 {{PLURAL:$1|a|b}} | }} \\ <b>"
    english("“$1” of $2")(Example, name, "W") shouldBe s"“$name” of W"
    english("{{PLURAL:$2|one $1|$2 $1}}")(Example, name, 3) shouldBe s"3 $name"
  }

  it should "keep a dollar sign and braces that are no markup" in {
    english("5 $ or {x} | $1")(Example, "A") shouldBe "5 $ or {x} | A"
  }

  it should "keep the mark of a value that was not given" in {
    english("$1 and $2")(Example, "A") shouldBe "A and $2"
  }

  "A plural" should "follow the rules of Ukrainian" in {
    val articles = ukrainian("$1 {{PLURAL:$1|стаття|статті|статей}}")
    Vector(0, 1, 2, 5, 11, 21, 22, 25, 111).map(articles(Example, _)) shouldBe Vector(
      "0 статей",
      "1 стаття",
      "2 статті",
      "5 статей",
      "11 статей",
      "21 стаття",
      "22 статті",
      "25 статей",
      "111 статей"
    )
  }

  it should "follow the rules of English, for a long number too" in {
    val articles = english("$1 {{PLURAL:$1|article|articles}}")
    Vector(0, 1, 2, 21).map(articles(Example, _)) shouldBe
      Vector("0 articles", "1 article", "2 articles", "21 articles")
    articles(Example, 5000000000L) shouldBe "5000000000 articles"
  }

  it should "use the last form for the categories it has none for" in {
    val articles = ukrainian("{{PLURAL:$1|a|b}}")
    Vector(1, 2, 5).map(articles(Example, _)) shouldBe Vector("a", "b", "b")
    ukrainian("{{PLURAL:$1|a}}")(Example, 5) shouldBe "a"
  }

  it should "take the form of a number of its own before the language's" in {
    val articles =
      ukrainian("{{PLURAL:$1|0=жодної|1=лише одна|$1 стаття|12=дюжина|$1 статті|$1 статей}}")
    Vector(0, 1, 21, 2, 12, 5).map(articles(Example, _)) shouldBe
      Vector("жодної", "лише одна", "21 стаття", "2 статті", "дюжина", "5 статей")
  }

  it should "have its forms trimmed, one of a single number too" in {
    val pages = english("{{PLURAL:$1| 0=none |\n one | $1 pages }}!")
    Vector(0, 1, 2).map(pages(Example, _)) shouldBe Vector("none!", "one!", "2 pages!")
  }

  it should "be written in any case, and choose by one value while it shows another" in {
    english("{{plural: $1 |one|$2 pages}}")(Example, 1000, "1,000") shouldBe "1,000 pages"
  }

  "A text the language lacks" should "be English, by the rules of English" in {
    val messages = Messages.of("uk", Map.empty, Map(Example.key -> "$1 {{PLURAL:$1|page|pages}}"))
    messages(Example, 21) shouldBe "21 pages"
    messages.languageOf(Example) shouldBe "en"
    ukrainian("a").languageOf(Example) shouldBe "uk"
  }

  it should "be shown by its key when English lacks it too" in {
    english("a")(Key("example-other")) shouldBe "⧼example-other⧽"
  }

  "load" should "read the files beside the class, English under the language" in {
    val messages = Messages.load(classOf[MessagesSpec], "uk")
    messages(Key("example-both", MessageValue.Number), 2) shouldBe "2 статті"
    messages(Key("example-english-only")) shouldBe "English only"
    messages.language shouldBe "uk"
    messages shouldBe Messages.load(classOf[MessagesSpec], "uk")
  }

  it should "leave out what is no text" in {
    Messages.read(classOf[MessagesSpec], "en").keySet shouldBe
      Set("example-both", "example-english-only")
  }

  it should "fail for a language without a file, naming the file" in {
    val missing = intercept[MessagesNotRead](Messages.load(classOf[MessagesSpec], "xx"))
    missing.getMessage shouldBe "the bot's file of texts is missing or broken: i18n/xx.json"
    SafeError.describe(missing) shouldBe "MessagesNotRead(xx.json)"
  }

  it should "fail for a file that is cut or holds what is no text, naming the file" in {
    for language <- Vector("broken", "number") do
      intercept[MessagesNotRead](Messages.load(classOf[MessagesSpec], language)).getMessage should
        endWith(s"i18n/$language.json")
  }

  private def refused(text: String): String = MessageText.parse(text, "en").left.value

  "parse" should "refuse a call other than a plural, also inside one" in {
    refused("{{GENDER:$1|a|b}}") should include("{{")
    refused("a {{GRAMMAR:genitive|$1}}") should include("{{")
    refused("{{PLURAL:$1|{{GENDER:$2|a|b}}|c}}") should include("{{")
    refused("{{PLURAL:5|a|b}}") should include("{{")
  }

  it should "refuse a list of forms left open, and one closed that was not opened" in {
    refused("{{PLURAL:$1|a|b") should include("{{")
    refused("{{PLURAL:$1|a|b}") should include("{{")
    refused("a}}") should include("}}")
  }

  it should "refuse a plural without a form for every number, or with more than the language has" in {
    refused("{{PLURAL:$1|0=none}}") should include("no form")
    refused("{{PLURAL:$1}}") should include("{{")
    refused("{{PLURAL:$1|a|b|c}}") should include("3 forms")
    MessageText.parse("{{PLURAL:$1|a|b|c}}", "uk").isRight shouldBe true
    MessageText.parse("{{PLURAL:$1|a|b|c|d}}", "uk").left.value should include("4 forms")
  }

  it should "refuse a link inside a form, whose bar would end the form" in {
    refused("{{PLURAL:$1|[[A|a]]|b}}") should include("[[")
  }

  it should "refuse a value's mark that is none of $1 to $9" in {
    refused("$0") should include("$0")
    refused("$10") should include("$10")
  }

  it should "tell the values a text uses, those of its plurals too" in {
    MessageText.parse("$2 {{PLURAL:$1|a|$3}}", "en").value.params shouldBe Set(1, 2, 3)
  }

  it should "tell the values its plurals go by" in {
    MessageText.parse("$2 {{PLURAL:$1|a|$3}}", "en").value.counted shouldBe Set(1)
  }
