package ua.org.wikimedia.mediawiki4s.wikitext.html.suites

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.util.Using
import scala.util.matching.Regex

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem

/** Runs MediaWiki's own tests of its parser and of its extensions Cite, Kartographer, ImageMap,
  * Poem, SyntaxHighlight, LabeledSectionTransclusion and ProofreadPage, all that show a page of an
  * English wiki with the usual settings. Those that do not pass are in `suites/parser-tests.tsv`
  * with the reason.
  */
class ParserTestsSpec extends AnyFlatSpec with Matchers:
  import ParserTestsSpec.*

  "MediaWiki's own tests" should "pass" in {
    val failed =
      ParserTests.cases.filter(isOfViewedPage).filter(difference(_).isDefined).map(Key.of)
    val known = Known.keySet
    withClue("they fail: ")(failed.filterNot(known) shouldBe empty)
    withClue("no longer needed: ")(known.diff(failed.toSet) shouldBe empty)
  }

  they should "be there" in {
    ParserTests.cases.size shouldBe Cases
    ParserTests.cases.count(isOfViewedPage) shouldBe Viewed
  }

  "A call that needs the wiki" should "be told" in {
    val calls = ParserTests.cases.filter(one => Known.get(Key.of(one)).contains("calls"))
    calls.filter(ParserTestWiki.made(_).problems.isEmpty).map(Key.of) shouldBe empty
  }

  "A code without its colours" should "be told" in {
    val codes = ParserTests.cases.filter(one => Known.get(Key.of(one)).contains("colours"))
    val kinds = codes.map(ParserTestWiki.made(_).problems.map(_.kind))
    val told = kinds.map(_.collect { case kind: Problem.Kind.NoHighlighting => kind })
    told.size shouldBe 6
    told.filter(_.isEmpty) shouldBe empty
  }

  "A header of a work" should "be told" in {
    val asking = ParserTests.cases.filter(one => Known.get(Key.of(one)).contains("header"))
    val kinds = asking.map(ParserTestWiki.made(_).problems.map(_.kind))
    kinds should not be empty
    kinds.filterNot(_.exists(_.isInstanceOf[Problem.Kind.NoScansHeader])) shouldBe empty
  }

  "Every reason" should "be one of those that are told" in {
    Known.values.toSet.diff(Reasons) shouldBe empty
  }

object ParserTestsSpec:

  private val Cases = 2341
  private val Viewed = 1909

  /** `images`: a gallery is shown, or a file as `DECISIONS.md` tells. `tags`: a tag whose text only
    * its extension reads, or `<pre format="wikitext">`. `calls`: a call that needs the wiki.
    * `special pages`: which there are. `anchors`: only the older form of an anchor is written.
    * `magic links`: the name of a page holds one. `map errors`: the list of what is wrong with the
    * data of a map, which `MapErrors` tells instead. `colours`: those of a code, which
    * `NoHighlighting` tells instead. `header`: that of a work, which `NoScansHeader` tells.
    * `revisions`: the number of a style sheet's revision, which nobody tells here.
    */
  private val Reasons =
    Set(
      "images",
      "tags",
      "calls",
      "special pages",
      "anchors",
      "magic links",
      "map errors",
      "colours",
      "header",
      "revisions"
    )

  final case class Key(file: String, name: String)

  object Key:
    def of(one: ParserTestCase): Key = Key(one.file, one.name.replaceAll("\\s+", " "))

  /** Options that ask the parser for something else than a page. */
  private val OtherEntryPoints =
    Set("pst", "msg", "section", "replace", "comment", "preload", "nohtml", "preprocessor")

  /** Those that change what a page is, which no caller can say here. */
  private val OtherSettings = Set(
    "htmlVariantLanguage",
    "variant",
    "userLanguage",
    "wgRawHtml",
    "wgAllowExternalImages",
    "wgLinkHolderBatchSize",
    "wgMaxTocLevel",
    "wgNonincludableNamespaces",
    "wgEnableUploads",
    "externallinktarget",
    "maxincludesize",
    "maxtemplatedepth",
    "styletag",
    "disabled"
  )

  private val Anchors = "wgFragmentMode"
  private val OfMaps = "wgKartographer"

  /** Those that a caller can say here, those that are as usual, and those of MediaWiki's other
    * parser alone.
    */
  private def isKept(name: String, value: String): Boolean = name match
    case ParserTestWiki.Responsive | "wgCiteResponsiveReferencesThreshold" |
        "wgReturnExperimentalPFragmentTypes" =>
      true
    case "wgCiteSubReferencing" => value == "false"
    case Anchors                => value == "[\"html5\",\"legacy\"]"
    case name                   => name.startsWith(OfMaps)

  def isOfViewedPage(one: ParserTestCase): Boolean =
    val isEnglish = !one.options.exists(_.startsWith("language=")) || one.options("language=en")
    isEnglish && one.settings.forall(
      isKept
    ) && (one.options & (OtherEntryPoints ++ OtherSettings)).isEmpty

  /** Links for editing and the contents box, which the skin of a page adds. */
  private val EditLink = "<span class=\"mw-editsection\">.*?\\]</span></span>".r
  private val Contents = "(?s)<div id=\"toc\" class=\"toc\".*?\n</div>(\n|$)".r

  private def withoutSkin(html: String): String =
    Contents.replaceAllIn(EditLink.replaceAllIn(html, ""), "")

  /** The tests write only the older of a heading's two anchors, which is the second one here. */
  private val TwoAnchors = "id=\"[^\"]*[^\\w.:\"-][^\"]*\"([^>]*)><span id=(\"[^\"]*\")></span>".r

  private def withOldAnchors(html: String): String =
    TwoAnchors.replaceAllIn(
      html,
      one => Regex.quoteReplacement(s"id=${one.group(2)}${one.group(1)}>")
    )

  /** What MediaWiki has and what is had here, when they differ. */
  def difference(one: ParserTestCase): Option[(String, String)] =
    val page = ParserTestWiki.made(one)
    val html = if one.settings.contains(Anchors) then page.html else withOldAnchors(page.html)
    val indicators = one.indicators.map: _ =>
      page.indicators.map(shown => s"${shown.name}=${shown.html}").mkString("\n")
    val expected = whole(withoutSkin(one.html), one.indicators)
    val ours = whole(html, indicators)
    Option.when(ours != expected)(expected -> ours)

  private def whole(html: String, indicators: Option[String]): String =
    (indicators.map(_.stripTrailing).filter(_.nonEmpty) ++ Vector(html.stripTrailing))
      .mkString("\n")

  val Known: Map[Key, String] =
    Using.resource(getClass.getResourceAsStream("/suites/parser-tests.tsv")): in =>
      String(in.readAllBytes, UTF_8).linesIterator
        .drop(1)
        .map(_.split("\t"))
        .collect { case Array(file, name, reason) => Key(file, name) -> reason }
        .toMap

/** `{out}`: the tests that do not pass, as `ComparePages` writes pages. */
object CompareParserTests:
  import ParserTestsSpec.Key

  def main(args: Array[String]): Unit =
    val cases = ParserTests.cases.filter(ParserTestsSpec.isOfViewedPage)
    val told = cases.flatMap: one =>
      ParserTestsSpec
        .difference(one)
        .map: (expected, ours) =>
          s"${one.file}\t${Key.of(one).name}\n${one.text}\n--- MediaWiki\n$expected\n--- ours\n$ours"
    println(
      s"${ParserTests.cases.size} cases, ${cases.size} of pages, ${told.size} differ"
    ) // scalafix:ok DisableSyntax.println
    Files.writeString(Path.of(args(0)), told.mkString("\n\n=====\n")): Unit
