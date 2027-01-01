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
    "more-lines-5" -> "only a wiki's own words tell a switch from text",
    "html-29" -> "a footnote that a function makes is in the expanded text only",
    "html-41" -> "the words have a blank for an end tag that MediaWiki takes out",
    "html-85" -> "a file has no words",
    "html-108" -> "the words have a blank for an end tag that MediaWiki takes out",
    "html-109" -> "the tag between two headings, which keeps the first one open, is not looked at",
    "html-110" -> "MediaWiki writes the end of the <h3> as </h2>, and its HTML is read otherwise",
    "html-117" -> "the tag between two headings, which keeps the first one open, is not looked at",
    "ends-5" -> "the words leave out a mark behind a category at the beginning of a line",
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

  private val syntax = Answers.saved.site.syntax
  private val tables = TableMarkup(FilterCase.Filter.attributes, identity)

  /** What the renderer makes of the lists and the tables in `text`. */
  private def rendered(text: String): String =
    val written = CommentLine.replaceAllIn(text, "").replace("<!--c-->", "")
    Tidy
      .repaired(
        Blocks.read(Quotes.inLines(tables.read(FilterCase.Filter.filtered(written, identity)))),
        identity
      )
      .html

  /** Those of `texts` whose lists are not as the renderer has them, or not where they belong. */
  private def differing(texts: Vector[String])(form: ListShape => String): Vector[String] =
    texts.flatMap: text =>
      // A list of a table outside of its cells comes before the table.
      val page = Wikitext.parse(text, syntax)
      val ours = ListShape.of(page).map(form).sorted
      val theirs = ListShape.ofWholeHtml(rendered(text)).map(form).sorted
      val faults = ListFaults(page).found
      Option.when(ours != theirs || faults.nonEmpty)(
        s"${text.replace("\n", "⏎")}\n  ours      $ours\n  renderer  $theirs\n  $faults"
      )

  private def told(wrong: Vector[String]): String =
    s"${wrong.size} differ" + wrong.sortBy(_.length).take(25).mkString("\n", "\n", "\n")

  "Lists of random marks" should "be made as the renderer makes them" in {
    // A tag that the repair drops parts words, so only the characters are compared.
    val wrong = differing(RandomMarkup.lists(20261231, 3000))(_.letters.toString)
    withClue(told(wrong))(wrong shouldBe empty)
  }

  "Lists of random marks and tags" should "be those of the repaired page" in {
    // What a table has outside of its cells is moved before it.
    val texts = RandomMarkup
      .htmlLists(20270101, 5000)
      .filter(Wikitext.parse(_, syntax).tables.forall(_.loose.isEmpty))
      .take(3000)
    texts should have size 3000
    val wrong = differing(texts)(_.filled.bare)
    withClue(told(wrong))(wrong shouldBe empty)
    // Text behind the last item of a list without an end is among the known gaps.
    val otherWords = differing(texts)(_.filled.letters.toString)
    withClue(told(otherWords))(otherWords.size should be < texts.size / 100)
  }
