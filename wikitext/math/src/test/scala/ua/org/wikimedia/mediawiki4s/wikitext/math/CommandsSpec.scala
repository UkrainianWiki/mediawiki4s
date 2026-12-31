package ua.org.wikimedia.mediawiki4s.wikitext.math

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class CommandsSpec extends AnyFlatSpec with Matchers:

  "The table of the extension" should "be read whole" in:
    Commands.shipped.commands.size shouldBe 973
    Commands.shipped.unknown shouldBe empty

  it should "have a function for each command that names one" in:
    val written = Commands.shipped.commands.flatMap(_.writing)
    written.size shouldBe 265
    written.map(_.productPrefix).distinct.size shouldBe 51

  "A key that we do not know" should "be told" in:
    Commands.read("""{"\\a": {"nullary_macro": true, "new_key": true}}""").unknown shouldBe
      Vector("\\a: new_key")

  "A function that we do not know, or with other arguments," should "be told" in:
    Commands.read("""{"\\a": {"callback": ["newOne", 1]}}""").unknown shouldBe
      Vector("\\a: callback")
    Commands.read("""{"\\a": {"callback": ["spacer", "wide"]}}""").unknown shouldBe
      Vector("\\a: callback")

  "A value of another kind" should "be told" in:
    Commands.read("""{"\\a": {"style": "huge", "matrix": {"left": "("}}}""").unknown shouldBe
      Vector("\\a: style", "\\a: matrix")

  "A command" should "tell the groups of the grammar and its texts" in:
    val sine = Commands.of("\\sin")
    sine.map(_.is(Command.Group.LatexFunction)) shouldBe Some(true)
    sine.flatMap(_.texts.get(Command.Field.Limits)) shouldBe Some("nolimits")
    Commands.of("\\sinus") shouldBe None
