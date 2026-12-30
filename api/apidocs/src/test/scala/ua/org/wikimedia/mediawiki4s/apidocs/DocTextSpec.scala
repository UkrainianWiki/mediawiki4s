package ua.org.wikimedia.mediawiki4s.apidocs

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class DocTextSpec extends AnyFlatSpec with Matchers:

  private def paragraph(parts: Inline*) = DocBlock.Paragraph(parts.toVector)
  private def item(parts: Inline*) = DocBlock.Item(parts.toVector)
  private def text(blocks: DocBlock*) = DocText(blocks.toVector)

  "DocText" should "render plain and markdown" in {
    // The spaces are the text's own: pieces are joined as they are.
    val t = text(
      paragraph(
        Inline.Text("See "),
        Inline.Code("x"),
        Inline.Text(" "),
        Inline.Link("https://example.org", "here")
      )
    )
    t.plain shouldBe "See x here (https://example.org)"
    t.markdown shouldBe "See `x` [here](https://example.org)"
  }

  it should "separate paragraphs by a blank line and items by a line break" in {
    val t = text(
      paragraph(Inline.Text("Values:")),
      item(Inline.Text("one")),
      item(Inline.Text("two")),
      paragraph(Inline.Text("After."))
    )
    t.plain shouldBe "Values:\n\n- one\n- two\n\nAfter."
    t.markdown shouldBe "Values:\n\n- one\n- two\n\nAfter."
  }

  it should "render an empty text as empty" in {
    text().plain shouldBe ""
    text().markdown shouldBe ""
  }

  it should "render a module link by its label in plain text and by its path in Markdown" in {
    val t = text(
      paragraph(
        Inline.Text("A token from "),
        Inline.ModuleLink("query+tokens", "action=query&meta=tokens"),
        Inline.Text(".")
      )
    )
    t.plain shouldBe "A token from action=query&meta=tokens."
    t.markdown shouldBe "A token from `query+tokens`."
  }

  it should "render emphasis" in {
    val t = text(paragraph(Inline.Emphasis(Vector(Inline.Text("Note"), Inline.Code("x")))))
    t.plain shouldBe "Notex"
    t.markdown shouldBe "*Note`x`*"
  }

  it should "resolve a link to a page of mediawiki.org" in {
    val t = text(paragraph(Inline.Link("mw:Special:MyLanguage/API:Main page", "Documentation")))
    t.plain shouldBe
      "Documentation (https://www.mediawiki.org/wiki/Special:MyLanguage/API:Main_page)"
    t.markdown shouldBe
      "[Documentation](https://www.mediawiki.org/wiki/Special:MyLanguage/API:Main_page)"
  }

  it should "keep a link to another site's page as text" in {
    val t = text(paragraph(Inline.Link("wikipedia:Example", "an example")))
    t.plain shouldBe "an example (wikipedia:Example)"
    t.markdown shouldBe "an example (wikipedia:Example)"
  }

  it should "keep an address Markdown cannot hold as text" in {
    val t = text(paragraph(Inline.Link("https://example.org/a_(b)", "page")))
    t.markdown shouldBe "page (https://example.org/a\\_(b))"
  }

  it should "escape what Markdown would read as syntax in text" in {
    val t = text(paragraph(Inline.Text("a*b_c [d] <e> `f` \\g")))
    t.plain shouldBe "a*b_c [d] <e> `f` \\g"
    t.markdown shouldBe "a\\*b\\_c \\[d\\] \\<e\\> \\`f\\` \\\\g"
  }

  it should "escape a block start that Markdown would read as a heading, list or quote" in {
    text(paragraph(Inline.Text("# not a heading"))).markdown shouldBe "\\# not a heading"
    text(paragraph(Inline.Text("- not an item"))).markdown shouldBe "\\- not an item"
    text(paragraph(Inline.Text("+ not an item"))).markdown shouldBe "\\+ not an item"
    text(paragraph(Inline.Text("1. not an item"))).markdown shouldBe "1\\. not an item"
    text(paragraph(Inline.Text("2) not an item"))).markdown shouldBe "2\\) not an item"
    text(item(Inline.Text("# kept"))).markdown shouldBe "- \\# kept"
    text(paragraph(Inline.Text("a # b"))).markdown shouldBe "a # b"
  }

  it should "fence code that holds backticks with a longer run" in {
    text(paragraph(Inline.Code("a`b"))).markdown shouldBe "``a`b``"
    text(paragraph(Inline.Code("`a"))).markdown shouldBe "`` `a ``"
    text(paragraph(Inline.Code("a``b"))).markdown shouldBe "```a``b```"
  }

  it should "escape a link's label" in {
    val t = text(paragraph(Inline.Link("https://example.org", "a [b]")))
    t.markdown shouldBe "[a \\[b\\]](https://example.org)"
  }

  it should "give a link whose label is its address once in plain text" in {
    val t = text(paragraph(Inline.Link("https://example.org", "https://example.org")))
    t.plain shouldBe "https://example.org"
    t.markdown shouldBe "[https://example.org](https://example.org)"
  }

  it should "escape an ampersand in text, labels and addresses" in {
    // CommonMark reads `&copy;` as a character reference and `\&` as a literal `&`.
    text(paragraph(Inline.Text("&copy; a&b"))).markdown shouldBe "\\&copy; a\\&b"
    val t = text(paragraph(Inline.Link("https://example.org/?x=&copy;&y=1", "a &amp; b")))
    t.plain shouldBe "a &amp; b (https://example.org/?x=&copy;&y=1)"
    t.markdown shouldBe "[a \\&amp; b](https://example.org/?x=\\&copy;\\&y=1)"
  }

  it should "escape a block marker at every line start, after up to three spaces" in {
    text(paragraph(Inline.Text("line\n# not a heading"))).markdown shouldBe
      "line\n\\# not a heading"
    text(paragraph(Inline.Text("  # not a heading"))).markdown shouldBe "  \\# not a heading"
    text(paragraph(Inline.Text("a\r\n   - b\r2. c"))).markdown shouldBe
      "a\r\n   \\- b\r2\\. c"
    text(paragraph(Inline.Text("a\n===\n~~~"))).markdown shouldBe "a\n\\===\n\\~~~"
    text(paragraph(Inline.Text("a\n    # b"))).markdown shouldBe "a\n    # b"
    // A text after a code span starts no line, unless the text before ended one.
    text(paragraph(Inline.Code("x"), Inline.Text("# y"))).markdown shouldBe "`x`# y"
    text(paragraph(Inline.Text("a\n"), Inline.Text("# b"))).markdown shouldBe "a\n\\# b"
    text(paragraph(Inline.Link("https://example.org", "a\n# b"))).markdown shouldBe
      "[a\n\\# b](https://example.org)"
    text(paragraph(Inline.Emphasis(Vector(Inline.Text("a\n- b"))))).markdown shouldBe
      "*a\n\\- b*"
    text(paragraph(Inline.Text("a # b\nc - d"))).markdown shouldBe "a # b\nc - d"
  }

  it should "keep a code span's line breaks from starting a block" in {
    // CommonMark reads a line ending inside a code span as a space.
    text(paragraph(Inline.Code("a\n# b"))).markdown shouldBe "`a # b`"
  }

  it should "pad code that starts or ends with a space, so its spaces are kept" in {
    text(paragraph(Inline.Code(" x "))).markdown shouldBe "`  x  `"
    text(paragraph(Inline.Code(" x"))).markdown shouldBe "`  x `"
    text(paragraph(Inline.Code("x "))).markdown shouldBe "` x  `"
    text(paragraph(Inline.Code("  "))).markdown shouldBe "`  `"
    text(paragraph(Inline.Code("x"))).markdown shouldBe "`x`"
  }
