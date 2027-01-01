package ua.org.wikimedia.mediawiki4s.wikitext.suites

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{Namespace, NamespaceInfo, TitleCodec}
import ua.org.wikimedia.mediawiki4s.wikitext.{WikiSyntax, Wikitext}

import Constructs.*

/** The parser against the tests of mwparserfromhell's tokenizer. */
class TokenSuiteSpec extends AnyFlatSpec with Matchers with WholeTexts:

  private val syntax = WikiSyntax.wikimedia(
    TitleCodec(
      Vector(Namespace.File -> "File", Namespace.Category -> "Category").map((id, name) =>
        NamespaceInfo(id, name, Some(name), NamespaceInfo.Case.FirstLetter)
      )
    )
  )

  private lazy val cases = TokenSuite.cases(SuiteFiles.load(SuiteFiles.MwParserFromHell))

  behavior of "TokenSuite"

  it should "read what the tokens of a case say" in {
    val text = "== a ==\\n{{b|c=d| e}}{{{f|g}}}[[h|i]]<!-- j --><ref>k</ref>"
    val tokens = """[HeadingStart(level=2), Text(text=" a "), HeadingEnd(), Text(text="\n"), """ +
      """TemplateOpen(), Text(text="b"), TemplateParamSeparator(), Text(text="c"), """ +
      """TemplateParamEquals(), Text(text="d"), TemplateParamSeparator(), Text(text=" e"), """ +
      """TemplateClose(), ArgumentOpen(), Text(text="f"), ArgumentSeparator(), Text(text="g"), """ +
      """ArgumentClose(), WikilinkOpen(), Text(text="h"), WikilinkSeparator(), Text(text="i"), """ +
      """WikilinkClose(), CommentStart(), Text(text=" j "), CommentEnd(), TagOpenOpen(), """ +
      """Text(text="ref"), TagCloseOpen(padding=""), Text(text="k"), TagOpenClose(), """ +
      """Text(text="ref"), TagCloseClose()]"""
    val both = TokenSuite.casesIn(
      "x",
      s"""name: y\ninput: "$text"\noutput: $tokens\n\n---\n\nname: y\ninput: [[a]]\noutput: []\n"""
    )
    val one = both.head
    both.map(_.name) shouldBe Vector("x/y", "x/y#2")
    one.expected.text shouldBe one.input
    one.stage(syntax) shouldBe None
    one.constructs(syntax) shouldBe Constructs(
      templates = Vector(Call("b", Vector(Value(Some("c"), "d"), Value(None, " e")))),
      parameters = Vector(Parameter("f", Some("g"))),
      comments = Vector(" j "),
      headings = Vector(Heading(2, " a ")),
      links = Vector(Link("h", Some("i"))),
      tags = Vector(Tag("ref", Some("k"))),
      tables = Vector.empty,
      webLinks = Vector.empty,
      elements = Vector.empty
    )
    Constructs.of(Wikitext.parse(one.input, syntax)) shouldBe one.constructs(syntax)
    both.last.input shouldBe "[[a]]"
  }

  behavior of "the tests of mwparserfromhell"

  it should "all be read, each token list as the text of its case" in {
    cases.size shouldBe 580
    cases.filter(test => test.expected.text != test.input).map(_.name) shouldBe empty
  }

  it should "pass, but for the lines of the table" in {
    val results = cases.map: test =>
      val ours = Constructs.of(Wikitext.parse(test.input, syntax))
      val differences = Differences.of(test.constructs(syntax).pieces, ours.pieces)
      Verdicts.Result(test.name, differences, test.stage(syntax))
    Verdicts.check(Verdicts.load("mwparserfromhell.tsv"), results) shouldBe empty
  }

  it should "give each of its texts back whole" in {
    cases.filterNot(test => isWhole(test.input, syntax)).map(_.name) shouldBe empty
  }
