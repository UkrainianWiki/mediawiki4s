package ua.org.wikimedia.mediawiki4s.dumps.pages

import java.io.ByteArrayInputStream

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class CheckTextsSpec extends AnyFlatSpec with Matchers:

  private val fitting = MadeExport.page(1, "Example 1", "Приклад")

  /** The text's own length and SHA-1 stay, so that the page differs from them. */
  private val altered =
    MadeExport.page(2, "Example 2", "example text").replace(">example text<", ">EXAMPLE text<")

  private val otherLength = MadeExport
    .page(3, "Example 3", "example")
    .replace("<model>wikitext<", "<model>proofread-page<")
    .replace("<ns>0<", "<ns>104<")
    .replace("bytes=\"7\"", "bytes=\"5\"")

  private val missing = MadeExport.page(4, "Example 4", "lost").replace(">lost<", "><")

  private val emptyPage = MadeExport
    .page(5, "Example 5", "")
    .replaceAll("<text [^>]*></text>", "<text bytes=\"0\" />")

  private val hidden = MadeExport
    .page(6, "Example 6", "")
    .replaceAll("<text [^>]*></text>", "<text bytes=\"9\" deleted=\"deleted\" />")

  private val file =
    val made = MadeExport(Vector(fitting, altered, otherLength, missing, emptyPage, hidden)).bzip2
    FilePages(Vector(OpenedFile("made.xml.bz2", () => ByteArrayInputStream(made))), _ => true)

  "CheckTexts" should "tell a text with another SHA-1 from every other kind" in {
    val lines = CheckTexts.report(file, 2)
    lines.take(10) shouldBe Vector(
      "pages: 6",
      "by model: proofread-page 1, wikitext 5",
      "by namespace: 0 5, 104 1",
      "other slots: none",
      "texts whose SHA-1 fits: 2",
      "texts with another SHA-1: 1 (pages 2)",
      "texts without a SHA-1: 1, of which empty: 1",
      "hidden texts: 1",
      "texts the wiki could not give: 1 (pages 4)",
      "another length, by model: proofread-page 1"
    )
    lines.drop(10).map(_.takeWhile(_ != ':')) shouldBe
      Vector("seconds", "CPU seconds", "largest heap, garbage included")
    lines.mkString should not include "Example"
  }

  it should "find the same on any number of threads" in {
    for threads <- Vector(1, 8) do
      CheckTexts.report(file, threads).take(10) shouldBe CheckTexts.report(file, 2).take(10)
  }
