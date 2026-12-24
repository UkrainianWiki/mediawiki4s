package ua.org.wikimedia.mediawiki4s.bots.metrics

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class LabelsSpec extends AnyFlatSpec with Matchers with EitherValues:

  private def placeholders(text: String): Set[String] =
    """\{[^}]*\}""".r.findAllIn(text).toSet

  "Every language" should "have each text of the report, and no other" in {
    for language <- Labels.Languages do
      withClue(language)(Labels.read(language).keySet shouldBe Label.values.map(_.key).toSet)
  }

  it should "fill in the same values in each text" in {
    val english = Labels.read("en")
    for language <- Labels.Languages; (key, text) <- Labels.read(language) do
      withClue(s"$language, $key: ")(placeholders(text) shouldBe placeholders(english(key)))
  }

  "Labels" should "be refused for a language without a file, naming those there are" in {
    Labels.of("xx").left.value shouldBe "there are no labels in that language, only in: en, uk"
  }

  it should "be given for a language that has one" in {
    Labels.of("en").value shouldBe Labels.English
    Labels.of("uk").value(Label.NotKnown) shouldBe "невідомо"
  }

  "A text" should "have its values filled in as they are, once" in {
    Labels.English(Label.AtLeast, "n" -> "5") shouldBe "at least 5"
    Labels.English(Label.PartAdded, "part" -> "{whole} $1", "whole" -> "W") should
      startWith("{whole} $1 is a part of W,")
  }
