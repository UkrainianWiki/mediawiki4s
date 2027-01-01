package ua.org.wikimedia.mediawiki4s.wikitext.html

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Expander, PageCase}
import ua.org.wikimedia.mediawiki4s.wikitext.{CharacterReferences, WikiSyntax, Wikitext}

/** The bold and italic texts that the parser reads, against those of MediaWiki's HTML: a page whose
  * marks are replaced by the tags of what was read shows each character as MediaWiki does.
  */
class EmphasisAsMediaWikiSpec extends AnyFlatSpec with Matchers:

  import EmphasisAsMediaWikiSpec.*

  private val cases = HtmlCases.emphasis
  private val syntax = cases.wiki.site.syntax

  /** The HTML of `page` with tags for its marks. */
  private def ofTags(page: PageCase): String =
    val text = Expander(cases.wiki.site, page.source(syntax))
      .expand(PageTitle(page.title), page.text, cases.wiki.at)
      .text
    cases.ours(page.copy(text = withTags(text, syntax)), hasMagicLinks = false).html

  /** Where ours is meant to be otherwise, and why. */
  private val otherwise = Map(
    "quote-42" -> "MediaWiki loses what stands behind five apostrophes without an end when it is 0",
    "quote-55" -> "the marks in what stands for a picture are not given, and MediaWiki drops them"
  )

  "Bold and italic" should "be what MediaWiki makes of each character" in {
    cases.pages.size should be >= 126
    val wrong = cases.pages
      .filterNot(one => otherwise.contains(one.page.id))
      .flatMap: one =>
        val (ours, theirs) = (shown(ofTags(one.page)), shown(one.html))
        Option.when(ours != theirs)(
          s"${one.page.id}: ${one.page.text}\n  ours      ${told(ours)}\n  MediaWiki ${told(theirs)}"
        )
    withClue(wrong.mkString("\n", "\n", "\n"))(wrong shouldBe empty)
  }

  it should "be what the renderer makes of random texts" in {
    val wrong = RandomMarkup
      .emphasis(20270101, 5000)
      .filterNot(hasGap)
      .take(3000)
      .flatMap: text =>
        val page = PageCase("random", "A", text, Map("Template:T" -> "t"))
        val ours = shown(ofTags(page))
        val theirs = shown(cases.ours(page, hasMagicLinks = false).html)
        Option.when(ours != theirs)(
          s"${text.replace("\n", "⏎")}\n  ours      ${told(ours)}\n  renderer  ${told(theirs)}"
        )
    withClue(s"${wrong.size} differ" + wrong.sortBy(_.length).take(12).mkString("\n", "\n", "\n"))(
      wrong shouldBe empty
    )
  }

private[html] object EmphasisAsMediaWikiSpec:

  /** Whether apostrophes may stand on both sides of a category, which MediaWiki takes out first, or
    * a label or a caption leaves two, which it reads again with the line around: known gaps.
    */
  private def hasGap(text: String): Boolean =
    text.contains("''") && text.contains("[[Category:") ||
      text.contains("[[") && Left.findFirstIn(text.replaceAll("<!--.*?-->", "")).isDefined

  /** As many apostrophes as may leave two beside a mark. */
  private val Left = "(?<!')(?:'{4}|'{7,})(?!')".r

  /** `tag` in the place of what stands from `start` until `end`. */
  private final case class Change(start: Int, end: Int, tag: String)

  /** `text` with tags for the marks that the parser reads. */
  def withTags(text: String, syntax: WikiSyntax): String =
    val changes = Wikitext
      .parse(text, syntax)
      .emphasis
      .flatMap: one =>
        val names = Option.when(one.isItalic)("i").toVector ++ Option.when(one.isBold)("b")
        // A label of nothing but marks shows its target, as one of blanks does.
        val isLabel = one.content.start == one.content.end &&
          text.substring(0, one.span.start).endsWith("|") &&
          text.substring(one.span.end).startsWith("]]")
        if isLabel then Vector(Change(one.span.start, one.span.end, " "))
        else
          Vector(
            Change(one.span.start, one.content.start, names.map(name => s"<$name>").mkString),
            Change(one.content.end, one.span.end, names.reverse.map(name => s"</$name>").mkString)
          )
      .sortBy(change => (change.start, change.end))
    val (out, end) = changes.foldLeft(("", 0)):
      case ((out, from), change) =>
        (out + asCodes(text.substring(from, change.start)) + change.tag, change.end)
    out + asCodes(text.substring(end))

  /** A character that a page shows. */
  final case class Shown(char: Char, isBold: Boolean, isItalic: Boolean)

  /** Apostrophes that were not read as marks, as codes, so that they are none again. */
  private def asCodes(text: String): String = text.replace("'", "&#39;")

  private val Tag = "<(/?)([a-z][a-z0-9]*)[^>]*>".r

  /** What `html` shows, without blanks. */
  def shown(html: String): Vector[Shown] =
    final case class State(at: Int, bold: Int, italic: Int, found: Vector[Shown])
    def text(state: State, until: Int): Vector[Shown] =
      CharacterReferences
        .decoded(html.substring(state.at, until))
        .filterNot(char => char.isWhitespace || char == '\u00a0')
        .map(Shown(_, state.bold > 0, state.italic > 0))
        .toVector
    val last = Tag
      .findAllMatchIn(html)
      .foldLeft(State(0, 0, 0, Vector.empty)): (state, tag) =>
        val step = if tag.group(1).isEmpty then 1 else -1
        State(
          tag.end,
          state.bold + (if tag.group(2) == "b" then step else 0),
          state.italic + (if tag.group(2) == "i" then step else 0),
          state.found ++ text(state, tag.start)
        )
    last.found ++ text(last, html.length)

  /** The characters with a mark for each that is bold, italic or both. */
  def told(shown: Vector[Shown]): String = shown
    .map: one =>
      val mark = (one.isBold, one.isItalic) match
        case (true, true)   => "±"
        case (true, false)  => "+"
        case (false, true)  => "/"
        case (false, false) => ""
      s"${one.char}$mark"
    .mkString
