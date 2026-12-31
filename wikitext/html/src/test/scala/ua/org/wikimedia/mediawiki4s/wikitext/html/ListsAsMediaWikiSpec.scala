package ua.org.wikimedia.mediawiki4s.wikitext.html

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.FilterCase
import ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy.Tidy
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Answers, Expander}
import ua.org.wikimedia.mediawiki4s.wikitext.{Document, Quotes, Wikitext}

/** The lists that the parser reads, against those of MediaWiki's HTML. */
class ListsAsMediaWikiSpec extends AnyFlatSpec with Matchers:

  private val cases = Vector(HtmlCases.lists, HtmlCases.listsOfPoems)

  /** Each case with its page, in which the templates that it calls are expanded. */
  private lazy val read: Vector[(HtmlCase, Document)] =
    for
      wiki <- cases
      syntax = wiki.wiki.site.syntax
      one <- wiki.pages
    yield
      val page = one.page
      val text =
        if page.pages.isEmpty then page.text
        else
          Expander(wiki.wiki.site, page.source(syntax))
            .expand(PageTitle(page.title), page.text, wiki.wiki.at)
            .text
      one -> Wikitext.parse(text, syntax)

  /** Where ours is meant to be otherwise, and why. */
  private val otherwise = Map(
    "more-colons-19" -> "a file has no words",
    "more-links-8" -> "a file has no words",
    "more-links-6" -> "the words leave out a mark at the beginning of a line in a link",
    "more-colons-25" -> "a parameter stays as it is written, and its default is not looked for",
    "more-tags-2" -> "the lines in a <pre> are not looked at",
    "more-tags-21" -> "the lines in a <pre> are not looked at",
    "more-tags-7" -> "MediaWiki's HTML has the gallery's own list",
    "more-tags-14" -> "footnotes end a list, also where the page has none",
    "more-tags-17" -> "MediaWiki tells that the page of the styles is missing",
    "more-tags-18" -> "MediaWiki shows an indicator above the page",
    "more-tags-27" -> "a list written as HTML",
    "more-tags-28" -> "a list written as HTML",
    "more-lines-5" -> "only a wiki's own words tell a switch from text",
    "ends-5" -> "the words leave out a mark behind a category at the beginning of a line",
    "ends-17" -> "an address goes on over &lt;",
    "ends-21" -> "a file has no words",
    "ends-22" -> "a file has no words",
    "holes-7" -> "a file has no words",
    "poem-list-5" -> "the words have those of a poem",
    "poem-list-6" -> "the words have those of a poem",
    "poem-list-8" -> "the words have those of a poem",
    "poem-list-10" -> "the words have those of a poem",
    "poem-list-18" -> "the words have those of a poem"
  )

  "The lists of a page" should "have the items and words that MediaWiki gives them" in {
    val differing = read.flatMap: (one, page) =>
      val ours = ListShape.of(page)
      val theirs = ListShape.ofHtml(one.html)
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

  it should "have texts and places that agree with these" in {
    val wrong = read.flatMap((one, page) => ListFaults(page).found.map(one.page.id -> _))
    withClue(wrong.mkString("\n", "\n", "\n"))(wrong shouldBe empty)
  }

  /** Lines with nothing but comments, which are not there at all. */
  private val CommentLine = """(?<=\n)(?:[ \t]*<!--c-->)++[ \t]*\n""".r

  "Lists of random marks" should "be made as the renderer makes them" in {
    val pages = Answers.saved.site.syntax
    val tables = TableMarkup(FilterCase.Filter.attributes, identity)
    def html(text: String) =
      val written = CommentLine.replaceAllIn(text, "").replace("<!--c-->", "")
      Tidy
        .repaired(
          Blocks.read(
            Quotes.inLines(tables.read(FilterCase.Filter.filtered(written, identity)))
          ),
          identity
        )
        .html
    // There the repair of the tags ends the wrong item: in a term that holds a definition, and
    // at a </div> for a <div> before the list.
    val texts = RandomMarkup
      .lists(20261231, 4000)
      .filterNot(text => text.contains(";:") || text.matches("(?s).*<div>.*</div>.*"))
      .take(3000)
    texts should have size 3000
    val wrong = texts
      .flatMap: text =>
        // A tag that the repair drops parts words, so only the characters are compared, and a list
        // of a table outside of its cells comes before the table.
        val ours = ListShape.of(Wikitext.parse(text, pages)).map(_.letters).sortBy(_.toString)
        val theirs = ListShape.ofHtml(html(text)).map(_.letters).sortBy(_.toString)
        val faults = ListFaults(Wikitext.parse(text, pages)).found
        Option.when(ours != theirs || faults.nonEmpty)(
          s"${text.replace("\n", "⏎")}\n  ours      $ours\n  renderer  $theirs\n  $faults"
        )
    withClue(s"${wrong.size} differ" + wrong.sortBy(_.length).take(12).mkString("\n", "\n", "\n"))(
      wrong shouldBe empty
    )
  }
