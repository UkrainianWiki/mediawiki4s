package ua.org.wikimedia.mediawiki4s.wikitext.html

import scala.annotation.tailrec

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.{Attribute, TagFilter}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Expander, PageCase}
import ua.org.wikimedia.mediawiki4s.wikitext.{CharacterReferences, Document, HtmlTag, Wikitext}

/** The tags of HTML that the parser reads, against those of MediaWiki's HTML. */
class TagsAsMediaWikiSpec extends AnyFlatSpec with Matchers:

  import TagsAsMediaWikiSpec.*

  private val cases = HtmlCases.tags
  private val syntax = cases.wiki.site.syntax

  /** A page in which the templates that it calls are expanded. */
  private def read(page: PageCase): Document =
    val text = Expander(cases.wiki.site, page.source(syntax))
      .expand(PageTitle(page.title), page.text, cases.wiki.at)
      .text
    Wikitext.parse(text, syntax)

  /** Where ours is meant to be otherwise, and why. */
  private val otherwise =
    Vector("tag-40", "tag-41", "tag-56", "tag-95", "tag-96", "tag-98")
      .map(_ -> "MediaWiki drops a part of a table outside of one, and ours tells what is written")
      .toMap ++ Map(
      "tag-44" -> "MediaWiki replaces a style that it does not trust",
      "tag-124" -> "MediaWiki adds a class to an empty item"
    )

  "The tags of a page" should "be those that MediaWiki reads" in {
    cases.pages.size should be >= 120
    val differing = cases.pages.flatMap: one =>
      val ours = read(one.page).tags.filterNot(_.isEnd).map(tag => Shown(tag.name, tag.attributes))
      val theirs = ofHtml(one.html)
      val lacking = missing(ours, theirs)
      Option.when(lacking.nonEmpty)(
        one.page.id -> s"${one.page.text}\n  lacking   $lacking\n  MediaWiki $theirs"
      )
    val wrong = differing.filterNot((id, _) => otherwise.contains(id))
    withClue(wrong.map((id, told) => s"$id: $told").mkString("\n", "\n", "\n"))(
      wrong shouldBe empty
    )
    withClue("no longer needed: ")(
      otherwise.keySet.diff(differing.map((id, _) => id).toSet) shouldBe empty
    )
  }

  /** What the HTML has beyond the tags that a page writes, by the names of the elements: what
    * MediaWiki makes of wikitext, what it begins again where tags cross, and what ours does not
    * give (`</br>`, `<meta>` and `<link>`).
    */
  private val made = Map(
    "tag-10" -> "br",
    "tag-13" -> "i",
    "tag-16" -> "b",
    "tag-17" -> "b",
    "tag-19" -> "table tbody td td tr",
    "tag-20" -> "table tbody td td tr",
    "tag-21" -> "table tbody td tr",
    "tag-28" -> "a",
    "tag-31" -> "li ul",
    "tag-32" -> "a",
    "tag-33" -> "a a",
    "tag-36" -> "div h2",
    "tag-39" -> "b",
    "tag-42" -> "link meta",
    "tag-103" -> "li li ul",
    "tag-104" -> "dd dl dt",
    "tag-105" -> "caption table tbody td td tr",
    "tag-106" -> "div h2",
    "tag-107" -> "a",
    "tag-108" -> "a",
    "tag-123" -> "a a div li ol span span span span sup"
  )

  it should "be all that are in MediaWiki's HTML, but for what it makes itself" in {
    val beyond = cases.pages.flatMap: one =>
      val names = ofHtml(one.html).map(_.name).filterNot(_ == "p")
      val more = names.diff(read(one.page).tags.filterNot(_.isEnd).map(_.name))
      Option.when(more.nonEmpty)(one.page.id -> more.sorted.mkString(" "))
    beyond.toMap shouldBe made
  }

  "Tags in random texts" should "be those that the renderer lets through" in {
    val filter = TagFilter(syntax.protocols)
    def allowed(tag: HtmlTag): Map[String, String] =
      val written = tag.attributes.toVector.map(Attribute(_, _))
      filter.attributes.allowed(written, tag.name).map(one => one.name -> one.value).toMap
    val wrong = RandomMarkup
      .tags(20270101, 3000)
      .flatMap: text =>
        val page = Wikitext.parse(text, syntax)
        val ours = page.tags.flatMap: tag =>
          val isPair = TagFilter.isPair(tag.name) && page.text(tag.span).endsWith("/>")
          val end = s"/${tag.name}" -> Map.empty[String, String]
          if tag.isEnd then Vector(end)
          else (tag.name -> allowed(tag)) +: Option.when(isPair)(end).toVector
        val theirs = Tag
          .findAllMatchIn(filter.filtered(text))
          .map: tag =>
            val isEnd = tag.group(1).nonEmpty
            s"${tag.group(1)}${tag.group(2)}" ->
              (if isEnd then Map.empty else attributesIn(tag.group(3)))
          .filterNot((name, _) => name.startsWith("meta") || name.startsWith("link"))
          .toVector
        Option.when(ours != theirs)(
          s"${text.replace("\n", "⏎")}\n  ours      $ours\n  renderer  $theirs"
        )
    withClue(s"${wrong.size} differ" + wrong.sortBy(_.length).take(12).mkString("\n", "\n", "\n"))(
      wrong shouldBe empty
    )
  }

private[html] object TagsAsMediaWikiSpec:

  final case class Shown(name: String, attributes: Map[String, String])

  /** What a page writes and MediaWiki does not pass on. */
  private val NotPassedOn = Set("onclick", "foo", "hidden", "x:y", "b")

  private val Tag = """<(/?)([a-z][a-z0-9]*)((?:\s[^<>]*)?)/?>""".r
  private val InTag = """([^\s="/]+)="([^"]*)"""".r

  private def attributesIn(text: String): Map[String, String] =
    InTag
      .findAllMatchIn(text)
      .map(one => one.group(1) -> CharacterReferences.decoded(one.group(2)))
      .toMap

  /** The tags that begin something in `html`. */
  def ofHtml(html: String): Vector[Shown] =
    Tag
      .findAllMatchIn(html)
      .filter(_.group(1).isEmpty)
      .map(tag => Shown(tag.group(2), attributesIn(tag.group(3))))
      .toVector

  /** Those of `ours` that are not in `theirs`, which has some of its own, in the same order. */
  @tailrec def missing(
      ours: Vector[Shown],
      theirs: Vector[Shown],
      found: Vector[Shown] = Vector.empty
  ): Vector[Shown] = ours match
    case one +: others =>
      theirs.indexWhere(isOf(one, _)) match
        case none if none < 0 => missing(others, theirs, found :+ one)
        case at               => missing(others, theirs.drop(at + 1), found)
    case _ => found

  /** Whether `shown` is the element of `written`. */
  private def isOf(written: Shown, shown: Shown): Boolean =
    val passed = written.copy(attributes = written.attributes -- NotPassedOn)
    withoutOwn(passed) == withoutOwn(shown)

  /** Without the id and the class that MediaWiki gives to each heading. */
  def withoutOwn(shown: Shown): Shown =
    if Heading.matches(shown.name) then
      shown.copy(attributes = shown.attributes -- Set("id", "class"))
    else shown

  private val Heading = "h[1-6]".r
