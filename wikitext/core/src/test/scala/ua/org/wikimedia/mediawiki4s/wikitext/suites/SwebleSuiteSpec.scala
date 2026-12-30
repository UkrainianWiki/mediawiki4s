package ua.org.wikimedia.mediawiki4s.wikitext.suites

import java.nio.charset.StandardCharsets.UTF_8

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.*
import ua.org.wikimedia.mediawiki4s.wikitext.*

/** The parser against the tests of Sweble's. */
class SwebleSuiteSpec extends AnyFlatSpec with Matchers with WholeTexts:

  /** The wiki of the suite, that of its `SimpleParserConfig`. */
  private val syntax = WikiSyntax.of(
    TitleCodec(
      Vector(
        Namespace.File -> "File",
        Namespace.Template -> "Template",
        Namespace.Category -> "Category",
        Namespace.Media -> "Media"
      ).map((id, name) => NamespaceInfo(id, name, Some(name), NamespaceInfo.Case.FirstLetter)),
      Vector(SiteInfo.NamespaceAlias(Namespace.File, "Image")),
      Vector(
        SiteInfo.Interwiki("mediawiki", "https://example.org/$1", local = false, language = None)
      )
    ),
    MarkupWords(
      extensionTags = Set("ref", "pre", "nowiki", "gallery"),
      functions = Map.empty,
      variables = Map.empty,
      others = Map.empty,
      protocols = Vector("http://", "https://", "mail:"),
      switches = Set.empty
    )
  )

  private lazy val files = SuiteFiles.load(SuiteFiles.Sweble)
  private lazy val (cases, switchedOff) = SwebleSuite.cases(files)

  /** A tree with a call, a parameter, a heading, a tag and a link that Sweble cut in two. */
  private val printed =
    """WtParsedWikitextPage(
      |  [0] = WtSection( {P} level = 2, heading = WtHeading[ [0] = "a" ], body = WtBody[] ),
      |  [1] = WtTemplate(
      |    name = WtName[ [0] = "b" ],
      |    args = WtTemplateArguments[
      |      [0] = WtTemplateArgument(
      |        name = WtName[ [0] = "c" ],
      |        value = WtValue[ [0] = "d", [1] = WtXmlComment( {P} content = "e" ) ]
      |      ),
      |      [1] = WtTemplateArgument( name = -, value = WtValue[ [0] = "[[f]]" ] )
      |    ]
      |  ),
      |  [2] = WtTemplateParameter( name = WtName[ [0] = "g" ], default = - ),
      |  [3] = WtTagExtension( {P} name = "ref", body = WtTagExtensionBody("[[h]]") ),
      |  [4] = WtInternalLink(
      |    target = WtPageName( {P} rtd = RTD[ "i" ] [0] = "i" ), title = WtLinkTitle[]
      |  ),
      |  [5] = WtInternalLink(
      |    target = WtPageName( {P} rtd = RTD[  ] [0] = "i" ), title = WtLinkTitle[]
      |  )
      |)""".stripMargin

  private def differences(text: String): Map[String, Int] =
    differences(SwebleTree.read(printed), text)

  private def differences(tree: SwebleTree.Tree, text: String): Map[String, Int] =
    Differences.of(SwebleSuite.pieces(tree), SwebleSuite.pieces(Wikitext.parse(text, syntax)))

  behavior of "SwebleSuite"

  it should "find no difference where the parser reads what a tree has" in {
    differences("==a==\n{{b|c=d<!--e-->|[[f]]}}{{{g}}}<ref>[[h]]</ref>[[i|j]]") shouldBe empty
  }

  it should "tell each kind in which they differ" in {
    differences("===a===\n{{b|c=d|[[k]]}}{{{l}}}<pre>[[h]]</pre>[[m]]") shouldBe
      Map("templates" -> 2, "parameters" -> 2, "headings" -> 2, "links" -> 2, "tags" -> 2)
    differences("==a==\n{{b|n=d|[[f]]}}{{{g}}}<ref>[[h]]</ref>") shouldBe
      Map("templates" -> 2, "links" -> 1)
  }

  it should "read a text with \\r\\n as with \\n" in {
    val files = Map(
      "x/after-postprocessing.ast/a.ast" -> "WtX[]",
      "x/input.wikitext/a.wikitext" -> "b\r\nc"
    ).view.mapValues(_.getBytes(UTF_8)).toMap
    val (cases, _) = SwebleSuite.cases(files)
    cases.map(_.input) shouldBe Vector("b\nc")
  }

  it should "name a real page's case by a number, and tell the cases that are switched off" in {
    val files = Vector(
      "nopkg-complex/after-postprocessing.ast/B.ast",
      "nopkg-complex/after-postprocessing.ast/A.ast",
      "nopkg-complex/input.wikitext/A.wikitext",
      "nopkg-complex/input.wikitext/B.wikitext",
      "nopkg-tree/after-postprocessing.ast/c.ast",
      "nopkg-tree/input.wikitext/c.wikitext.disabled",
      "nopkg-tree/input.wikitext/NOTICE"
    ).map(path => path -> path.getBytes(UTF_8)).toMap
    val (cases, switchedOff) = SwebleSuite.cases(files)
    cases.map(test => test.name -> test.input) shouldBe Vector(
      "nopkg-complex/page-1" -> "nopkg-complex/input.wikitext/A.wikitext",
      "nopkg-complex/page-2" -> "nopkg-complex/input.wikitext/B.wikitext"
    )
    switchedOff shouldBe Vector("nopkg-tree/c")
    SwebleSuite.inputs(files) shouldBe Map(
      "nopkg-complex/input.wikitext/page-1" -> "nopkg-complex/input.wikitext/A.wikitext",
      "nopkg-complex/input.wikitext/page-2" -> "nopkg-complex/input.wikitext/B.wikitext",
      "nopkg-tree/input.wikitext/c.disabled" -> "nopkg-tree/input.wikitext/c.wikitext.disabled"
    )
  }

  behavior of "the tests of Sweble"

  it should "all be read" in {
    cases.size shouldBe 244
    switchedOff.size shouldBe 9
    cases.flatMap(test => SwebleSuite.unknown(test.tree)).distinct shouldBe empty
  }

  it should "pass, but for the lines of the table" in {
    val results = cases.map: test =>
      Verdicts.Result(
        test.name,
        differences(test.tree, test.input),
        SwebleSuite.stage(test.tree)
      )
    Verdicts.check(Verdicts.load("sweble.tsv"), results) shouldBe empty
  }

  it should "give each of its texts back whole" in {
    val inputs = SwebleSuite.inputs(files)
    inputs.size shouldBe 264
    inputs.filterNot((_, text) => isWhole(text, syntax)).keys shouldBe empty
  }
