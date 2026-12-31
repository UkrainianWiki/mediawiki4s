package ua.org.wikimedia.mediawiki4s.wikitext.html.text

import scala.io.Source
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy.PlainTree
import ua.org.wikimedia.mediawiki4s.wikitext.html.HtmlCases

/** Compares the text of whole pages with that of MediaWiki's extension TextExtracts, whose answers
  * `scripts/wikitext-truth.sh html` saved.
  */
class SavedExtractsSpec extends AnyFlatSpec with Matchers:

  private val Trimmed = "^[ \t\n\r\u0000\u000b]+|[ \t\n\r\u0000\u000b]+$".r

  private def differences(of: SavedExtract, page: ArticleText, plain: ArticleText) =
    Vector(
      ("extract", of.extract, page.text),
      ("plain", of.plain, plain.text),
      // The extension leaves the breaks before the first heading.
      ("intro", Trimmed.replaceAllIn(of.intro, ""), page.introduction)
    ).collect:
      case (what, theirs, ours) if theirs != ours =>
        s"${of.id} $what: ${of.text}\n--- MediaWiki\n$theirs\n--- ours\n$ours"

  for (kind, pages) <- SavedExtract.all.groupBy(_.id.takeWhile(_ != '-')).toVector.sortBy(_(0)) do
    s"The pages $kind" should "have the text that MediaWiki gives them" in {
      val ours = HtmlCases.extracts.pages.map(one => one.page.id -> HtmlCases.extracts.ours(one))
      val rendered = ours.toMap
      val wrong = pages.flatMap: one =>
        val page = rendered(one.id)
        differences(
          one,
          page.plainText,
          page.plainText(TextRules.Extract.headings(HeadingForm.Plain))
        )
      withClue(wrong.mkString("\n", "\n=====\n", "\n"))(wrong.size shouldBe 0)
    }

    it should s"have it of MediaWiki's own HTML ($kind)" in {
      val wrong = pages.flatMap: one =>
        val tree = PlainTree.of(one.html)
        val plain = TextRules.Extract.headings(HeadingForm.Plain)
        differences(
          one,
          TextWriter.written(tree, TextRules.Extract),
          TextWriter.written(tree, plain)
        )
      withClue(wrong.mkString("\n", "\n=====\n", "\n"))(wrong.size shouldBe 0)
    }

  "The introduction and the sections" should "be the whole text" in {
    for one <- SavedExtract.all do
      val page = TextWriter.written(PlainTree.of(one.html), TextRules.Extract)
      val parts = page.introduction +:
        page.sections.map: section =>
          val bars = "=" * section.level
          s"$bars ${section.heading} $bars ${section.text}"
      withClue(one.id)(words(parts.mkString(" ")) shouldBe words(page.text))
  }

  private def words(text: String): Vector[String] = text.split("\\s+").filter(_.nonEmpty).toVector

/** A page with the text that TextExtracts gives it. */
final case class SavedExtract(
    id: String,
    text: String,
    html: String,
    extract: String,
    plain: String,
    intro: String
)

object SavedExtract:

  lazy val all: Vector[SavedExtract] =
    Using.resource(Source.fromResource("html/extracts.jsonl")(using "UTF-8")): in =>
      read(in.getLines().drop(1))

  def read(lines: Iterator[String]): Vector[SavedExtract] =
    lines
      .map: line =>
        val json = ujson.read(line)
        def of(name: String) = json(name).str
        SavedExtract(of("id"), of("text"), of("html"), of("extract"), of("plain"), of("intro"))
      .toVector
