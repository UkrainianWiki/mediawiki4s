package ua.org.wikimedia.mediawiki4s.wikitext.html.tags

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.title.{PageTitle, Title}
import ua.org.wikimedia.mediawiki4s.wikitext.WikiSyntax
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.PageTags.{Made, Part, Passage}
import ua.org.wikimedia.mediawiki4s.wikitext.html.cite.TagText
import ua.org.wikimedia.mediawiki4s.wikitext.html.math.Formulas

/** What an extension may ask of a page while it is expanded. Afterwards all but the cells and the
  * facts refuses: limits and problems would no longer be counted at the right call.
  *
  * @param held
  *   the HTML of each formula until the page is whole
  * @param take
  *   keeps what a tag has made, in the order in which it was made
  */
final private[html] class PageOfTags(
    page: TagPage,
    val facts: PageFacts,
    held: Formulas,
    take: Made => Unit
):
  import PageOfTags.*

  // One thread expands one page.
  // scalafix:off DisableSyntax.var
  private var isExpanded = false
  // scalafix:on DisableSyntax.var

  private val cells = mutable.ArrayBuffer.empty[Cell[?]]

  private def open: TagPage =
    if isExpanded then throw IllegalStateException("the page is expanded already") else page

  /** A cell with `first` in it. Only [[TagExtension.onPage]] may make one: a later one would have
    * nothing to go back to.
    */
  def cell[A](first: A): Cell[A] =
    val made = Cell(first)
    cells += made
    made

  /** `text` of `tag`, expanded as if it stood in no template. */
  def text(tag: Tag, text: String): Passage = keep(expandedAlone(tag, text))

  private def expandedAlone(tag: Tag, text: String): TagPage.Expanded =
    val whole = TagText.of(tag, text)
    open.expanded(whole.text, whole.tagAt)

  /** As [[TagPage.expandedOn]]. */
  def expandedOn(title: Title, text: String): TagPage.Apart = open.expandedOn(title, text)

  /** `text`, a message about `tag`, which MediaWiki parses apart from the page: its links are none
    * of the page's.
    */
  def apart(tag: Tag, text: String): Passage =
    // A passage would expand it only when it is written.
    val expanded = expandedAlone(tag, text)
    keep(Passage(expanded, isShown = true, isOfPage = false))

  /** `text` of `tag`, which may ask for the arguments of the template in which the tag stands. */
  def inPlace(tag: Tag, place: TagPlace, text: String): Passage =
    // Before anything is expanded.
    val page = open
    val expanded = place.expanded(text, _ => Some(tag))
    page.holdBeside(expanded.text.length.toLong)
    keep(expanded)

  /** As [[TagPage.tell]]. */
  def tell(kind: Problem.Kind): Unit = open.tell(kind)

  /** A text of the page that a tag has expanded itself, by its place. */
  def keep(expanded: TagPage.Expanded): Passage =
    keep(Passage(expanded, isShown = true, isOfPage = true))

  private def keep(one: Passage): Passage =
    take(one)
    one

  /** What stands for `made` in the page. */
  def keep(made: OwnMade): Part =
    take(made)
    Part.Of(made)

  /** As [[TagPage.holdBeside]]. */
  def holdBeside(length: Long): Unit = open.holdBeside(length)

  /** As [[TagPage.item]]. */
  def item(html: String): String = open.item(html)

  /** As [[TagPage.message]]. */
  def message(key: String, values: String*): String = open.message(key, values*)

  /** As [[TagPage.ofSite]]. */
  def ofSite(key: String): Option[String] = open.ofSite(key)

  /** As [[TagPage.source]]: `tag` as a page writes it. */
  def source(tag: Tag): String = open.source(tag)

  /** They hold the HTML of each formula until the page is whole. */
  def formulas: Formulas =
    open: Unit
    held

  /** As [[TagPage.aside]]. */
  def aside(html: String): String = open.aside(html)

  /** As [[TagPage.unmarked]]. */
  def unmarked(text: String)(put: Tag => Option[String]): String = open.unmarked(text)(put)

  /** As [[TagPage.mostBeside]]. */
  def mostBeside: Long = open.mostBeside

  /** As [[TagPage.mayAsk]]. */
  def mayAsk(): Boolean = open.mayAsk()

  /** As [[TagPage.source]]: what is known of the page `title`. */
  def source(title: Title): Option[PageAnswer] = open.source(title)

  /** As [[TagPage.scans]]. */
  def scans(index: Title): Option[ScansOf] = open.scans(index)

  /** As [[TagPage.syntax]]. */
  def syntax: WikiSyntax = open.syntax

  /** As [[TagPage.scanLevel]]. */
  def scanLevel(text: String): Option[Int] = open.scanLevel(text)

  /** As [[TagPage.scanLanguages]]. */
  def scanLanguages(titles: Vector[PageTitle]): Map[PageTitle, String] =
    open.scanLanguages(titles)

  /** As [[TagPage.expectPutIn]]. */
  def expectPutIn(all: Vector[PageTitle], beside: Vector[PageTitle]): Unit =
    open.expectPutIn(all, beside)

  /** As [[TagPage.number]]. */
  def number(text: String): String = open.number(text)

  /** As [[TagPage.signs]]. */
  def signs(item: EntityId, asked: Set[String]): Option[Map[String, SignLink]] =
    open.signs(item, asked)

  /** Gives what sets the cells back to what they have now. */
  def undo(): () => Unit =
    val back = cells.toVector.map(_.undo())
    () => back.foreach(_())

  /** The page is expanded to its end. */
  def ended(): Unit = isExpanded = true

private[html] object PageOfTags:

  /** Something that an extension remembers of a page. */
  final class Cell[A] private[PageOfTags] (first: A):

    private var now = first // scalafix:ok DisableSyntax.var

    def value: A = now

    def set(value: A): Unit = now = value

    private[PageOfTags] def undo(): () => Unit =
      val before = now
      () => now = before
