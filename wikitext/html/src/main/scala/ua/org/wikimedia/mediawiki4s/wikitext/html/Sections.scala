package ua.org.wikimedia.mediawiki4s.wikitext.html

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Marks.HeadingMark
import ua.org.wikimedia.mediawiki4s.wikitext.expand.SectionStarts

/** A heading with its anchor, the same as it stands in an address, and the place where it is
  * written, if that begins a section of a page.
  */
final private[html] case class AnchoredHeading(
    heading: Heading,
    linkAnchor: String,
    mark: Option[HeadingMark]
)

private[html] object Sections:

  /** What `action=edit&section=…` names the section of `mark` by, seen from `page`. */
  def indexOf(mark: HeadingMark, page: PageTitle): String =
    if mark.page == page then mark.number.toString else s"T-${mark.number}"

  /** The sections of `page`, whose headings are `all`. */
  def of(
      all: Vector[AnchoredHeading],
      page: PageTitle,
      starts: SectionStarts
  ): Vector[Section] =
    val numbers = Numbers()
    val offsets = Offsets(starts)
    all.map: one =>
      val (depth, number) = numbers.next(one.heading.level)
      Section(
        depth,
        one.heading.level,
        one.heading.text,
        number,
        one.mark.fold("")(indexOf(_, page)),
        one.mark.map(_.page),
        one.mark.filter(_.page == page).map(mark => offsets.of(mark.number)),
        one.heading.anchor,
        one.linkAnchor
      )

  /** A depth of the contents box: the level of its last heading, and how many it has so far. */
  final private case class Depth(level: Int, count: Int)

  /** Numbers the headings of a page in their order (`TOCData::processHeading`). */
  final private class Numbers:

    /** The depths that are open, the outermost first. */
    private var open = Vector.empty[Depth] // scalafix:ok DisableSyntax.var

    /** The depth of the next heading, which is one of `level`, and its number. */
    def next(level: Int): (Int, String) =
      val around =
        if open.lastOption.forall(_.level < level) then open :+ Depth(level, 0)
        else
          // One between two levels takes the place of the deeper.
          val above = open.lastIndexWhere(_.level < level)
          open.take(open.indexWhere(_.level == level, above + 1).max(above + 1) + 1)
      open = around.init :+ Depth(level, around.last.count + 1)
      (open.size, open.map(_.count).mkString("."))

  /** Finds where sections begin as MediaWiki does: it goes over the page once, so one that it has
    * passed is not found, and it stays at the end then.
    */
  final private class Offsets(starts: SectionStarts):
    private var at = 0 // scalafix:ok DisableSyntax.var

    def of(number: Int): Int =
      at = starts.byNumber.get(number).filter(_ >= at).getOrElse(starts.length)
      at
