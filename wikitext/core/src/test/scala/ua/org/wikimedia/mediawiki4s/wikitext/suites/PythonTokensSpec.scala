package ua.org.wikimedia.mediawiki4s.wikitext.suites

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import PythonTokens.Token

class PythonTokensSpec extends AnyFlatSpec with Matchers:

  behavior of "PythonTokens"

  it should "read tokens with texts, numbers and flags" in {
    PythonTokens.read(
      """[TemplateOpen(), Text(text="a"), HeadingStart(level=2), """ +
        """TagCloseSelfclose(padding='', implicit=True)]"""
    ) shouldBe Vector(
      Token("TemplateOpen", Map.empty),
      Token("Text", Map("text" -> "a")),
      Token("HeadingStart", Map("level" -> "2")),
      Token("TagCloseSelfclose", Map("padding" -> "", "implicit" -> "True"))
    )
    PythonTokens.read("[]") shouldBe empty
  }

  it should "read what looks like a token inside a text as text" in {
    PythonTokens.read("""[Text(text="b(c=\"d\"), 'e'"), Text(text='"')]""") shouldBe
      Vector(Token("Text", Map("text" -> "b(c=\"d\"), 'e'")), Token("Text", Map("text" -> "\"")))
  }

  it should "read Python's escapes" in {
    PythonTokens.unescaped("""a\nb\tc\\n\"\'\x01\u0456$1""") shouldBe "a\nb\tc\\n\"'\u0001і$1"
    a[RuntimeException] should be thrownBy PythonTokens.unescaped("""\q""")
  }

  it should "refuse a list that holds anything else" in {
    an[IllegalArgumentException] should be thrownBy PythonTokens.read("""[Text(text="a"), b]""")
    an[IllegalArgumentException] should be thrownBy PythonTokens.read("""[Text(text=u"a")]""")
  }
