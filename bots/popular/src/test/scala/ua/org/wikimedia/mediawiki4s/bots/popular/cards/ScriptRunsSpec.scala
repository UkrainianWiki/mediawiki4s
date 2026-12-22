package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class ScriptRunsSpec extends AnyFlatSpec with Matchers:

  private def scriptsOf(text: String) = ScriptRuns.tags(text.codePoints.toArray.toVector)

  "tags" should "give each letter its script" in {
    scriptsOf("Аb") shouldBe Vector("cyrl", "latn")
  }

  it should "join a character of no script to the run before it" in {
    scriptsOf("А 1") shouldBe Vector("cyrl", "cyrl", "cyrl")
  }

  it should "join leading characters of no script to the first run" in {
    scriptsOf("«Аb»") shouldBe Vector("cyrl", "cyrl", "latn", "latn")
  }

  it should "give DFLT to a text of no script and to other scripts" in {
    scriptsOf("1 512") shouldBe Vector.fill(5)("DFLT")
    scriptsOf("漢") shouldBe Vector("DFLT")
  }

  it should "give a combining mark its letter's tag" in {
    scriptsOf("и\u0306") shouldBe Vector("cyrl", "cyrl")
  }
