package ua.org.wikimedia.mediawiki4s.bots.oversight.text

import ua.org.wikimedia.mediawiki4s.bots.oversight.RunScene
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class DisplaySpec extends AnyFlatSpec with Matchers:
  import RunScene.*

  private val strings = Matcher(Seq(Street))

  "Display.masked" should "show a fixed marker, never page text, for a preview without a span" in {
    Display.masked("plain page text", strings, NameLevel.Metadata, Vandal, 24) shouldBe
      Display.NothingToShow
  }

  it should "mask the name below NotSensitive before cutting" in {
    val text = s"$Street signed by: [[User:$Vandal]] and more text after it"
    val shown = Display.masked(text, strings, NameLevel.Metadata, Vandal, 24)
    shown should not include "Exam"
    Display.masked(text, strings, NameLevel.NotSensitive, Vandal, 24) should include("[[User:Exam")
  }
