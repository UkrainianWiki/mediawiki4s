package ua.org.wikimedia.mediawiki4s.wikitext.html

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Expander, PageCase}
import ua.org.wikimedia.mediawiki4s.wikitext.{CharacterReferences, Wikitext}

/** The links to the web that the parser reads, against those of MediaWiki's HTML. */
class WebLinksAsMediaWikiSpec extends AnyFlatSpec with Matchers:

  import WebLinksAsMediaWikiSpec.*

  private val cases = HtmlCases.webLinks

  /** Those of a page in which the templates that it calls are expanded. */
  private def read(page: PageCase): Vector[Shown] =
    val syntax = cases.wiki.site.syntax
    val text = Expander(cases.wiki.site, page.source(syntax))
      .expand(PageTitle(page.title), page.text, cases.wiki.at)
      .text
    Wikitext.parse(text, syntax).webLinks.map(link => Shown(link.target, link.words.map(plain)))

  /** Where ours is meant to be otherwise, and why. */
  private val otherwise = Map(
    "w13" -> InLabel,
    "m27" -> InLabel,
    "m28" -> InLabel,
    "w50" -> "the words have those of a footnote's mark, and the label ends before it there",
    "n6" -> "only the last text of a file is its caption, which the parser does not tell",
    "w48" -> "a caption of a gallery is not read as wikitext"
  )

  "The links to the web of a page" should "be those that MediaWiki makes" in {
    cases.pages.size should be >= 110
    val differing = cases.pages.flatMap: one =>
      val (ours, theirs) = (read(one.page), ofHtml(one.html))
      Option.when(ours != theirs)(
        one.page.id -> s"${one.page.text}\n  ours      $ours\n  MediaWiki $theirs"
      )
    val wrong = differing.filterNot((id, _) => otherwise.contains(id))
    withClue(wrong.map((id, told) => s"$id: $told").mkString("\n", "\n", "\n"))(
      wrong shouldBe empty
    )
    withClue("no longer needed: ")(
      otherwise.keySet.diff(differing.map((id, _) => id).toSet) shouldBe empty
    )
  }

  "Links to the web in random marks" should "be those that the renderer makes" in {
    val pages = cases.pages.head.page.pages
    val texts = RandomMarkup
      .webLinks(20270101, 4000)
      .filterNot(text => isUneven(text) || hasNoteInNote(text) || hasOpenHeading(text))
      .take(3000)
    texts should have size 3000
    val wrong = texts
      .flatMap: text =>
        val page = PageCase("random", "A", text, pages)
        val html = cases.ours(page, hasMagicLinks = false).html
        val (ours, theirs) = (comparable(text, read(page)), comparable(text, ofHtml(html)))
        Option.when(ours != theirs)(
          s"${text.replace("\n", "⏎")}\n  ours      $ours\n  renderer  $theirs"
        )
    withClue(s"${wrong.size} differ" + wrong.sortBy(_.length).take(12).mkString("\n", "\n", "\n"))(
      wrong shouldBe empty
    )
  }

private[html] object WebLinksAsMediaWikiSpec:

  /** Whether an apostrophe of a bold mark may be text, which the parser does not tell. */
  private def isUneven(text: String): Boolean =
    val lengths = "''++".r.findAllIn(text).map(_.length).toSet
    lengths.exists(Set(3, 4)) && lengths.exists(length => length == 2 || length > 4)

  /** Whether a footnote holds another, for which the page shows an error and none of its text. */
  private def hasNoteInNote(text: String): Boolean =
    "(?s)<ref>(?:(?!</ref>).)*<ref>".r.findFirstIn(text).isDefined

  /** Whether braces or brackets open in a heading and do not close there, a known gap. */
  private def hasOpenHeading(text: String): Boolean =
    "(?m)^=.*(?:\\{\\{(?!.*\\}\\})|\\[\\[(?!.*\\]\\])).*=$".r.findFirstIn(text).isDefined

  /** Where a link leads to, and its words unless it is bare or shown as a number. */
  final case class Shown(target: String, words: Option[String])

  /** One for those of the same target in a row: the repair of the tags parts a link in two at a
    * bold text that begins before it and ends in it.
    */
  private def targets(links: Vector[Shown]): Vector[String] =
    links
      .map(_.target)
      .foldLeft(Vector.empty[String]): (found, target) =>
        if found.lastOption.contains(target) then found else found :+ target

  /** The targets of `links`, sorted in a text with footnotes, which the page shows at its end. */
  private def comparable(text: String, links: Vector[Shown]): Vector[String] =
    if text.contains("<ref>") then links.map(_.target).distinct.sorted else targets(links)

  private val InLabel = "MediaWiki ends the label before a link to a page, and ours tells all of it"

  private val Link =
    """(?s)<a [^>]*class="external ([a-z]+)[^"]*" href="([^"]*)"[^>]*>(.*?)</a>""".r

  def ofHtml(html: String): Vector[Shown] =
    Link
      .findAllMatchIn(html)
      .map: link =>
        val words = Option.when(link.group(1) == "text")(
          plain(CharacterReferences.decoded(link.group(3).replaceAll("<[^>]*>", "")))
        )
        Shown(CharacterReferences.decoded(link.group(2)), words)
      .toVector

  /** Without the runs of blanks that a browser shows as one. */
  def plain(words: String): String = words.replaceAll("[\\s\\u00a0]+", " ").trim
