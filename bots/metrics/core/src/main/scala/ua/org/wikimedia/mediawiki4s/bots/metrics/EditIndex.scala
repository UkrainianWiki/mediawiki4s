package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.time.Instant

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.bots.metrics.EditIndex.{Kept, KeptTag}
import ua.org.wikimedia.mediawiki4s.dumps.history.{HistoryPart, PartName, PartSpan, RevisionRow}
import ua.org.wikimedia.mediawiki4s.id.{PageId, UserId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, TitleText}
import ua.org.wikimedia.mediawiki4s.user.UserTarget

/** What one activity asks of one wiki's edits: those made in `period` on one of `pages`, and those
  * whose summary has one of `tags`.
  */
private[metrics] final case class Wanted(period: Period, pages: Set[PageId], tags: Set[Hashtag])

/** One edit, as the history files have it.
  *
  * @param user
  *   who made it, by the name at the files' version; `None` is to be read as a hidden one: of the
  *   466 such edits in the three files looked at all but one are, an anonymous edit of 2004 for
  *   which the file has no address
  * @param userId
  *   the account's id, `None` without an account and when the name is hidden
  * @param delta
  *   the change in the page's size in bytes, the whole size for a page's first edit; `None` when
  *   the files do not give it
  * @param reverted
  *   as in [[Edit]]
  * @param restores
  *   as in [[Edit]]
  */
private[metrics] final case class IndexedEdit(
    user: Option[UserTarget.Actor],
    userId: Option[UserId],
    at: Instant,
    delta: Option[Long],
    reverted: Boolean,
    restores: Boolean
)

/** When a page was begun, and its first edit when that is among the edits kept of the period asked
  * for.
  */
private[metrics] final case class IndexedBegun(at: Instant, first: Option[IndexedEdit])

/** An edit whose summary has a hashtag. The namespace and the title of its page are those of the
  * files' version, not of today, and `None` when the files do not give them: the page is told by
  * its id.
  */
private[metrics] final case class IndexedTag(
    page: PageId,
    ns: Option[Namespace],
    title: Option[TitleText],
    edit: IndexedEdit
)

/** The edits of one wiki that some activities want, read once from its edit history files and held
  * in memory. It answers only what was wanted: another question is an `IllegalArgumentException`,
  * since an answer to it could lack edits. That the files cover the periods is the caller's to see
  * to: nothing here tells a time without edits from one without its file.
  */
private[metrics] final class EditIndex private (
    wanted: Vector[Wanted],
    edits: collection.Map[PageId, List[Kept]],
    tags: Vector[KeptTag]
):

  /** How many edits are kept. */
  def size: Int = edits.valuesIterator.map(_.size).sum

  /** All edits of each of `pages` in `period`, oldest first; an empty entry for a page without any.
    * Each page has to be wanted for a period that holds this one.
    */
  def ofPages(pages: Set[PageId], period: Period): Map[PageId, Vector[IndexedEdit]] =
    refuseUnlisted(pages, period)
    pages.map(page => page -> keptOf(page, period).map(_.edit)).toMap

  /** When each of `pages` was begun, by the files. A page without a kept edit in `period`, and one
    * whose beginning the files do not give, is left out. Each page has to be wanted for a period
    * that holds this one, or to have a kept edit with a wanted tag in it. Of a page that only has
    * such an edit, `first` may be there only because another activity listed the page.
    */
  def begun(pages: Set[PageId], period: Period): Map[PageId, IndexedBegun] =
    val tagged = tags.filter(of => period.contains(of.tag.edit.at)).map(_.tag.page).toSet
    refuseUnlisted(pages -- tagged, period)
    val found = for
      page <- pages.toVector
      kept = keptOf(page, period)
      at <- kept.flatMap(_.begun).headOption
    yield page -> IndexedBegun(at, kept.find(_.first).map(_.edit))
    found.toMap

  /** The edits in `period` whose summary has `tag`, oldest first. The tag has to be wanted for a
    * period that holds this one.
    */
  def tagged(tag: Hashtag, period: Period): Vector[IndexedTag] =
    if !wantedIn(period).exists(_.tags(tag)) then
      throw EditIndex.unwanted(s"the tag ${tag.text}", period)
    tags.filter(of => of.tags(tag) && period.contains(of.tag.edit.at)).map(_.tag)

  private def keptOf(page: PageId, period: Period): Vector[Kept] =
    edits.getOrElse(page, Nil).reverseIterator.filter(of => period.contains(of.edit.at)).toVector

  private def wantedIn(period: Period): Vector[Wanted] = wanted.filter(_.period.holds(period))

  private def refuseUnlisted(pages: Set[PageId], period: Period): Unit =
    val holding = wantedIn(period)
    pages.find(page => !holding.exists(_.pages(page))).foreach { page =>
      throw EditIndex.unwanted(s"the page ${page.value.toString}", period)
    }

private[metrics] object EditIndex:

  /** An edit, the time its page was begun, and whether it is the page's first. */
  private final case class Kept(edit: IndexedEdit, begun: Option[Instant], first: Boolean)

  /** An edit with those tags of its summary that were wanted at its time. */
  private final case class KeptTag(tags: Set[Hashtag], tag: IndexedTag)

  /** Reads those of `parts`, the files of one wiki, that share any time with a period of `wanted`,
    * each once and in the order of time, and keeps the edits that are wanted, each once. A failure
    * of a file is that of [[HistoryPart.revisions]], and then there is no index.
    *
    * Parts of two wikis or two versions, and parts that share time, one given twice too, are an
    * `IllegalArgumentException` before any is opened: an edit could be there twice.
    */
  def read(parts: Vector[HistoryPart], wanted: Vector[Wanted]): EditIndex =
    read(parts, wanted)((_, read) => read())

  /** The same, each file read by `around`, which is given its name and has to call the read once:
    * it may tell of the read, or name the file of its failure.
    */
  def read(parts: Vector[HistoryPart], wanted: Vector[Wanted])(
      around: (PartName, () => Unit) => Unit
  ): EditIndex =
    refuseMixed(parts.map(_.name))
    val reading = Reading(wanted)
    val periods = wanted.map(_.period)
    for
      from <- periods.map(_.from).minOption
      until <- periods.map(_.until).maxOption
    do
      parts
        .filter(part => periods.exists(of => part.name.span.overlaps(of.from, of.until)))
        .sortBy(_.name.span.text)
        .foreach(part => around(part.name, () => part.revisions(from, until)(reading.add): Unit))
    reading.result

  private def refuseMixed(parts: Vector[PartName]): Unit =
    for
      (one, at) <- parts.zipWithIndex
      other <- parts.drop(at + 1)
    do
      def refuse(why: String) =
        throw IllegalArgumentException(s"${one.fileName} and ${other.fileName} $why")
      if one.database != other.database then refuse("are of two wikis")
      if one.version != other.version then refuse("are of two versions")
      if shareTime(one.span, other.span) then refuse("share time")

  private def shareTime(one: PartSpan, other: PartSpan): Boolean = (one, other) match
    case (PartSpan.AllTime, _) | (_, PartSpan.AllTime)    => true
    case (PartSpan.OfYear(year), PartSpan.OfMonth(month)) => month.getYear == year
    case (PartSpan.OfMonth(month), PartSpan.OfYear(year)) => month.getYear == year
    case _                                                => one == other

  private def unwanted(what: String, period: Period): IllegalArgumentException =
    IllegalArgumentException(
      s"$what was not wanted from ${period.from.toString} to ${period.until.toString}"
    )

  /** Keeps the wanted ones of the rows it is given, which come in the order of time. */
  private final class Reading(wanted: Vector[Wanted]):

    /** By page, the newest first. */
    private val edits = mutable.HashMap[PageId, List[Kept]]()
    private val tagged = Vector.newBuilder[KeptTag]

    /** Each user once, since few make most of the edits. */
    private val users = Once[Option[UserTarget.Actor]]()
    private val userIds = Once[Option[UserId]]()

    def add(row: RevisionRow): Unit =
      val asking = wanted.filter(_.period.contains(row.at))
      val tags = row.summary.fold(Set.empty[Hashtag]) { summary =>
        asking.flatMap(_.tags).toSet.filter(_.isIn(summary))
      }
      if tags.nonEmpty || asking.exists(_.pages(row.page)) then
        val edit = IndexedEdit(
          users(row.user),
          userIds(row.userId),
          row.at,
          row.delta,
          row.reverted,
          row.tags.exists(LiveReads.RestoringTags)
        )
        // An edit saved in the page's first second may be its second one, made on the first.
        val first = row.parent.isEmpty && row.pageBegun.contains(row.at)
        val kept = Kept(edit, row.pageBegun, first)
        edits.update(row.page, kept :: edits.getOrElse(row.page, Nil))
        if tags.nonEmpty then
          tagged += KeptTag(tags, IndexedTag(row.page, row.namespace, row.title, edit))

    def result: EditIndex = EditIndex(wanted, edits, tagged.result())

  /** Gives equal values as one. */
  private final class Once[A]:
    private val seen = mutable.HashMap[A, A]()
    def apply(value: A): A = seen.getOrElseUpdate(value, value)
