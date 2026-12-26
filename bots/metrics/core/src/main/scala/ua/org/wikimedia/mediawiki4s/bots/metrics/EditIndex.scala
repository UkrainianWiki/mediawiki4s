package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.time.Instant

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.bots.metrics.EditIndex.*
import ua.org.wikimedia.mediawiki4s.dumps.history.{
  DeletedRow,
  HistoryPart,
  PartName,
  PartSpan,
  RevisionRow
}
import ua.org.wikimedia.mediawiki4s.id.{PageId, UserId}
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.title.{Namespace, TitleText}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}
import upickle.default.{ReadWriter, read as parsed, readwriter, write}

import EditIndexCodecs.given
import InstantCodec.given

/** How what an index keeps writes the values that are not its own. */
private[metrics] object EditIndexCodecs:

  /** The form of a name is written beside it, since the name alone does not tell it: an old import
    * has a name in the place of an address, and a temporary account is named as any other.
    */
  private enum Written derives ReadWriter:
    case Name(name: UserName)
    case Temp(name: UserName)
    case Ip(address: String)
    case Interwiki(name: String)

  given ReadWriter[UserTarget.Actor] = readwriter[Written].bimap[UserTarget.Actor](
    {
      case UserTarget.Name(name)      => Written.Name(name)
      case UserTarget.Temp(name)      => Written.Temp(name)
      case UserTarget.Ip(address)     => Written.Ip(address)
      case UserTarget.Interwiki(name) => Written.Interwiki(name)
    },
    {
      case Written.Name(name)      => UserTarget.Name(name)
      case Written.Temp(name)      => UserTarget.Temp(name)
      case Written.Ip(address)     => UserTarget.Ip(address)
      case Written.Interwiki(name) => UserTarget.Interwiki(name)
    }
  )

  given ReadWriter[Hashtag] = readwriter[String].bimap[Hashtag](
    _.text,
    text => Hashtag.of(text).getOrElse(throw IllegalArgumentException("not a hashtag"))
  )

  given ReadWriter[Period] = readwriter[(Instant, Instant)].bimap[Period](
    period => (period.from, period.until),
    (from, until) => Period(from, until)
  )

/** The works whose scanned pages an activity asks about: those of `read`, or `all` of the wiki. */
private[metrics] final case class WantedWorks(read: WorksRead, all: Boolean):

  /** Whether these are the works that `other` has, or more. */
  def hold(other: WantedWorks): Boolean =
    read.pages == other.read.pages &&
      (all || (!other.all && other.read.titles.subsetOf(read.titles)))

  /** These works and those that `other`, of the same wiki, has. */
  def ++(other: WantedWorks): WantedWorks =
    WantedWorks(read.copy(titles = read.titles ++ other.read.titles), all || other.all)

  def isEmpty: Boolean = !all && read.titles.isEmpty

  /** Whether the page `title` of the namespace `ns` is a scanned page of one of them. */
  private[metrics] def has(ns: Namespace, work: String): Boolean =
    ns == read.pages && (all || read.titles(work))

private[metrics] object WantedWorks:

  /** The work of the scanned page `title`: a file of many pages has each under its own name and a
    * number, and one of a single page is the page's title. Another rule needs another
    * [[KeptEdits.Format]].
    */
  def workOf(title: TitleText): String =
    val text = title.value
    text.lastIndexOf('/') match
      case -1 => text
      case at => text.take(at)

/** What one activity asks of one wiki's edits: those made in `period` on one of `pages`, those
  * whose summary has one of `tags`, which pages each of `accounts` edited then, to what levels the
  * scanned pages of `works` were raised, and by whom, and with `editors` who made any edit at all.
  */
private[metrics] final case class Wanted(
    period: Period,
    pages: Set[PageId],
    tags: Set[Hashtag],
    accounts: Set[UserId],
    works: Option[WantedWorks] = None,
    editors: Boolean = false
)

private[metrics] object Wanted:

  /** Only who made an edit in `period`. */
  def editorsIn(period: Period): Wanted =
    Wanted(period, Set.empty, Set.empty, Set.empty, editors = true)

/** How far a scanned page is, as the marks of its edits say, from the lowest level on. */
private[metrics] enum Level derives ReadWriter:
  case WithoutText, NotProofread, Problematic, Proofread, Validated

private[metrics] object Level:

  /** The mark of an edit that gives a page the level of the number that follows. */
  private val Tag = "proofreadpage-quality"

  private val ByTag: Map[String, Level] =
    values.map(level => s"$Tag${level.ordinal.toString}" -> level).toMap

  /** The level that an edit with `tags` gives, the highest should it have several. Another rule
    * needs another [[KeptEdits.Format]].
    */
  def of(tags: Set[String]): Option[Level] = tags.flatMap(ByTag.get).maxByOption(_.ordinal)

  /** Whether an edit that finds a page at `from` and leaves it at `to` raised it to proofread, or
    * to validated. Another rule needs another [[KeptEdits.Format]].
    */
  def isRaise(from: Option[Level], to: Level): Boolean = to match
    case Proofread => from.forall(_.ordinal < to.ordinal)
    case Validated => !from.contains(Validated)
    case _         => false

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
) derives ReadWriter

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
) derives ReadWriter

/** The edits of one wiki that some activities want, read once from its edit history files and held
  * in memory. The deleted edits tell only who edited, and only [[EditIndex.pagesEditedBy]] and
  * [[EditIndex.editorsOf]] know of them. It answers only what was wanted: another question is an
  * `IllegalArgumentException`, since an answer to it could lack edits. That the files cover the
  * periods is the caller's to see to: nothing here tells a time without edits from one without its
  * file.
  */
private[metrics] final class EditIndex private (
    wanted: Vector[Wanted],
    edits: collection.Map[PageId, List[Kept]],
    tags: Vector[KeptTag],
    pagesBy: ByAccount[PageId],
    deletedPagesBy: ByAccount[Option[PageId]],
    worksBy: ByAccount[String],
    deletedWorksBy: ByAccount[String],
    raises: Vector[Raise],
    stays: Vector[Stay],
    editors: collection.Map[Period, collection.Set[UserId]]
):

  /** How many edits are kept. */
  def size: Int = edits.valuesIterator.map(_.size).sum

  /** All that is kept, in lines without a line's end, for [[EditIndex.ofLines]]; not what was
    * wanted.
    */
  private[metrics] def lines: Iterator[String] =
    val all = edits.iterator.map((page, kept) => Line.Edits(page, kept)) ++
      tags.iterator.map(Line.Tagged(_)) ++
      pagesBy.lines(Line.Pages(_, _, _)) ++
      deletedPagesBy.lines(Line.DeletedPages(_, _, _)) ++
      worksBy.lines(Line.Works(_, _, _)) ++
      deletedWorksBy.lines(Line.DeletedWorks(_, _, _)) ++
      raises.iterator.map(Line.Raised(_)) ++
      stays.iterator.map(Line.Stayed(_)) ++
      editors.iterator.map((period, accounts) => Line.Editors(period, accounts.toSet))
    all.map(write[Line](_))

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

  /** How many pages, in any namespace, each of `accounts` edited in `period`; an entry for each.
    * The pages deleted since that the files give no id are counted as one. Only the pages are kept
    * of these edits and not their times, so each account has to be wanted for this very period.
    */
  def pagesEditedBy(accounts: Set[UserId], period: Period): Map[UserId, EditedPages] =
    refuseUnnamed(accounts, period)
    def pages(account: UserId) =
      val standing = pagesBy(period, account)
      EditedPages(standing.size, deletedPagesBy(period, account).count(_.forall(!standing(_))))
    accounts.map(account => account -> pages(account)).toMap

  /** Whether [[editorsIn]] knows who edited in this very `period`. */
  def tellsEditors(period: Period): Boolean =
    wanted.exists(of => of.editors && of.period == period)

  /** Every account that made an edit in `period`, on a page of any namespace that stands. That has
    * to be wanted for this very period, since no time of an edit is kept.
    */
  def editorsIn(period: Period): collection.Set[UserId] =
    if !tellsEditors(period) then throw EditIndex.unwanted("who edited", period)
    editors.getOrElse(period, Set.empty)

  /** Those of `accounts` who edited a scanned page of `works` in `period`. A page deleted since is
    * of the work that its title tells, that of the edit's time where the files have no later one,
    * and of none without a title. The works and each account have to be wanted for this very
    * period.
    */
  def editorsOf(works: WantedWorks, accounts: Set[UserId], period: Period): WorksEditors =
    refuseUnnamed(accounts, period)
    refuseWorks(works, wanted.filter(_.period == period), period)
    def among(by: ByAccount[String]) =
      accounts.filter(account => by(period, account).exists(works.has(works.read.pages, _)))
    val standing = among(worksBy)
    WorksEditors(standing, among(deletedWorksBy) -- standing)

  /** The scanned pages of `works` that `accounts`, whoever they are, raised to a level in `period`,
    * and those that they brought to problematic and that are so at its end. The rule is for each
    * edit: whoever raised the page before or after does not matter, only its last level before the
    * edit. The works have to be wanted for a period that holds this one.
    */
  def proofread(works: WantedWorks, accounts: Set[UserId], period: Period): ProofreadRead =
    refuseWorks(works, wantedIn(period), period)
    val made = raises.filter(raise =>
      accounts(raise.account) && period.contains(raise.at) &&
        works.has(works.read.pages, raise.work)
    )
    def pages(to: Level)(is: Raise => Boolean): Set[PageId] =
      made.filter(raise => raise.to == to && is(raise)).map(_.page).toSet
    val validated = pages(Level.Validated)(_.from.nonEmpty)
    ProofreadRead(
      pages(Level.Proofread)(_ => true),
      validated,
      pages(Level.Proofread)(_.isUnknown).size,
      pages(Level.Validated)(_.from.isEmpty) -- validated,
      broughtToProblematic(works, accounts, period)
    )

  /** The pages of `works` that one of `accounts` brought to problematic in `period`, and that are
    * so at its end, whoever saved them last.
    */
  private def broughtToProblematic(
      works: WantedWorks,
      accounts: Set[UserId],
      period: Period
  ): Set[PageId] =
    val made =
      stays.filter(stay => period.contains(stay.at) && works.has(works.read.pages, stay.work))
    val atEnd = made.filter(_.until.forall(!_.isBefore(period.until))).map(_.page).toSet
    made.filter(_.account.exists(accounts)).map(_.page).toSet.intersect(atEnd)

  private def refuseUnnamed(accounts: Set[UserId], period: Period): Unit =
    val known = wanted.filter(_.period == period)
    accounts.find(account => !known.exists(_.accounts(account))).foreach { account =>
      throw EditIndex.unwanted(s"the account ${account.value.toString}", period)
    }

  private def refuseWorks(works: WantedWorks, among: Vector[Wanted], period: Period): Unit =
    if !among.flatMap(_.works).exists(_.hold(works)) then throw EditIndex.unwanted("a work", period)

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
      derives ReadWriter

  /** An edit with those tags of its summary that were wanted at its time. */
  private final case class KeptTag(tags: Set[Hashtag], tag: IndexedTag) derives ReadWriter

  /** An edit in a wanted period that raised a scanned page of a wanted work to proofread or to
    * validated, `from` the last level before it. Without one the level before `isUnknown` when the
    * page had earlier edits.
    */
  private final case class Raise(
      at: Instant,
      account: UserId,
      work: String,
      page: PageId,
      from: Option[Level],
      to: Level,
      isUnknown: Boolean
  ) derives ReadWriter

  /** That a scanned page of a wanted work was at problematic, from an edit in a wanted period that
    * brought it there from another level or from none, `until` the edit that gave it another one;
    * `None` when none did in the time read. Without an `account` the editor is not known.
    */
  private final case class Stay(
      at: Instant,
      account: Option[UserId],
      work: String,
      page: PageId,
      until: Option[Instant]
  ) derives ReadWriter

  /** One thing that an index keeps, as a file of its own has it; the edits of a page together, the
    * newest first.
    */
  private enum Line derives ReadWriter:
    case Edits(page: PageId, kept: List[Kept])
    case Tagged(tag: KeptTag)
    case Pages(period: Period, account: UserId, pages: Set[PageId])
    case DeletedPages(period: Period, account: UserId, pages: Set[Option[PageId]])
    case Works(period: Period, account: UserId, works: Set[String])
    case DeletedWorks(period: Period, account: UserId, works: Set[String])
    case Raised(raise: Raise)
    case Stayed(stay: Stay)
    case Editors(period: Period, accounts: Set[UserId])

  /** The index whose [[EditIndex.lines]] are `lines`, picked as `wanted`, and how many lines there
    * were. A line that is none fails.
    */
  private[metrics] def ofLines(wanted: Vector[Wanted], lines: Iterator[String]): (EditIndex, Int) =
    val edits = mutable.HashMap[PageId, List[Kept]]()
    val tags = Vector.newBuilder[KeptTag]
    val pagesBy = ByAccount[PageId]()
    val deletedPagesBy = ByAccount[Option[PageId]]()
    val worksBy = ByAccount[String]()
    val deletedWorksBy = ByAccount[String]()
    val raises = Vector.newBuilder[Raise]
    val stays = Vector.newBuilder[Stay]
    val editors = mutable.HashMap[Period, Set[UserId]]()
    // As the files are read: few users make most edits, and a tagged edit is its page's too.
    val users = Once[Option[UserTarget.Actor]]()
    val userIds = Once[Option[UserId]]()
    val same = Once[IndexedEdit]()
    def once(edit: IndexedEdit) =
      same(edit.copy(user = users(edit.user), userId = userIds(edit.userId)))
    val count = lines.foldLeft(0) { (count, line) =>
      parsed[Line](line) match
        case Line.Edits(page, kept) =>
          edits.update(page, kept.map(of => of.copy(edit = once(of.edit))))
        case Line.Tagged(KeptTag(of, tag)) =>
          tags += KeptTag(of, tag.copy(edit = once(tag.edit)))
        case Line.Pages(period, account, pages)        => pagesBy.put(period, account, pages)
        case Line.DeletedPages(period, account, pages) => deletedPagesBy.put(period, account, pages)
        case Line.Works(period, account, works)        => worksBy.put(period, account, works)
        case Line.DeletedWorks(period, account, works) => deletedWorksBy.put(period, account, works)
        case Line.Raised(raise)                        => raises += raise
        case Line.Stayed(stay)                         => stays += stay
        case Line.Editors(period, accounts)            => editors.update(period, accounts)
      count + 1
    }
    val index = EditIndex(
      wanted,
      edits,
      tags.result(),
      pagesBy,
      deletedPagesBy,
      worksBy,
      deletedWorksBy,
      raises.result(),
      stays.result(),
      editors
    )
    (index, count)

  /** Reads those of `parts`, the files of one wiki, that share any time with a period of `wanted`,
    * each once and in the order of time, and keeps the edits that are wanted, each once. Where a
    * work is wanted all `parts` are read, each from its first row, for the levels that the pages
    * had before the periods. The deleted edits are read only where an account is wanted. A failure
    * of a file is that of [[HistoryPart.edits]], and then there is no index.
    *
    * Parts of two wikis or two versions, and parts that share time, one given twice too, are an
    * `IllegalArgumentException` before any is opened: an edit could be there twice.
    */
  def read(parts: Vector[HistoryPart], wanted: Vector[Wanted]): EditIndex =
    read(parts, wanted)((_, read) => read(_ => ()))

  /** The same, each file read by `around`, which is given its name and has to call the read once:
    * it may tell of the read, or name the file of its failure. The read is given what to tell how
    * many bytes of the file are read so far.
    */
  def read(parts: Vector[HistoryPart], wanted: Vector[Wanted])(
      around: (PartName, (Long => Unit) => Unit) => Unit
  ): EditIndex =
    refuseMixed(parts.map(_.name))
    val reading = Reading(wanted)
    val periods = wanted.map(_.period)
    // Only of them is anything kept of a deleted edit, so no other run fails for one that is odd.
    val named = wanted.exists(_.accounts.nonEmpty)
    for
      first <- periods.map(_.from).minOption
      until <- periods.map(_.until).maxOption
      from = if needsLevels(wanted) then Instant.MIN else first
    do
      partsRead(parts, wanted)
        .sortBy(_.name.span.text)
        .foreach(part =>
          around(
            part.name,
            seen =>
              if named then part.edits(from, until, seen)(reading.add, reading.addDeleted): Unit
              else part.revisions(from, until, seen)(reading.add): Unit
          )
        )
    reading.result

  /** Those of `parts` that [[read]] opens for what is `wanted`, each up to the end of the last
    * period.
    */
  private[metrics] def partsRead(
      parts: Vector[HistoryPart],
      wanted: Vector[Wanted]
  ): Vector[HistoryPart] =
    val periods = wanted.map(_.period)
    periods.map(_.until).maxOption.fold(Vector.empty) { until =>
      parts.filter(part =>
        if needsLevels(wanted) then part.name.span.overlaps(Instant.MIN, until)
        else periods.exists(of => part.name.span.overlaps(of.from, of.until))
      )
    }

  private def needsLevels(wanted: Vector[Wanted]): Boolean = wanted.exists(_.works.nonEmpty)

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

  /** Keeps the wanted ones of the rows it is given, which come in the order of time. To pick others
    * of them, or something else of a row, needs another [[KeptEdits.Format]].
    */
  private final class Reading(wanted: Vector[Wanted]):

    /** By page, the newest first. */
    private val edits = mutable.HashMap[PageId, List[Kept]]()
    private val tagged = Vector.newBuilder[KeptTag]
    private val pagesBy = ByAccount[PageId]()
    private val deletedPagesBy = ByAccount[Option[PageId]]()
    private val worksBy = ByAccount[String]()
    private val deletedWorksBy = ByAccount[String]()
    private val editors = mutable.HashMap[Period, mutable.Set[UserId]]()
    private val works = wanted.flatMap(_.works).distinct
    private val raises = Vector.newBuilder[Raise]

    /** The last level of each scanned page of the wanted works, by the page's id: one number for
      * each, as all works of a wiki may have millions of pages.
      */
    private val levels = mutable.LongMap[Level]()

    /** The stays at problematic that ended, and by the page's id those that did not yet. */
    private val stays = Vector.newBuilder[Stay]
    private val staying = mutable.LongMap[Stay]()

    /** Each user once, since few make most of the edits. */
    private val users = Once[Option[UserTarget.Actor]]()
    private val userIds = Once[Option[UserId]]()

    def add(row: RevisionRow): Unit =
      val asking = wanted.filter(_.period.contains(row.at))
      pagesBy.add(row.userId, asking)(row.page)
      for
        id <- row.userId
        of <- asking
        if of.editors
      do editors.getOrElseUpdate(of.period, mutable.HashSet()) += id: Unit
      if works.nonEmpty then addLevel(row, asking)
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

    /** Keeps of an edit deleted since only whose it was, and on which page and work. */
    def addDeleted(row: DeletedRow): Unit =
      val asking = wanted.filter(_.period.contains(row.at))
      deletedPagesBy.add(row.userId, asking)(row.page)
      for (work, on) <- workOf(row.namespace, row.title, asking) do
        deletedWorksBy.add(row.userId, on)(work)

    /** The work of a scanned page of the wanted works, and those of `asking` that ask about it. */
    private def workOf(
        ns: Option[Namespace],
        title: Option[TitleText],
        asking: Vector[Wanted]
    ): Option[(String, Vector[Wanted])] =
      for
        ns <- ns
        if works.exists(_.read.pages == ns)
        work <- title.map(WantedWorks.workOf)
        if works.exists(_.has(ns, work))
      yield work -> asking.filter(_.works.exists(_.has(ns, work)))

    /** Keeps the level that the edit gives a scanned page, whoever made it and whenever, and in a
      * wanted period what it raised or brought to problematic and whose works an account edited.
      */
    private def addLevel(row: RevisionRow, asking: Vector[Wanted]): Unit =
      for (work, on) <- workOf(row.namespace, row.title, asking) do
        worksBy.add(row.userId, on)(work)
        Level.of(row.tags).foreach { to =>
          val from = levels.get(row.page.value)
          levels.update(row.page.value, to)
          for
            account <- row.userId
            if on.nonEmpty && Level.isRaise(from, to)
          do
            val unknown = from.isEmpty && row.parent.nonEmpty
            raises += Raise(row.at, account, work, row.page, from, to, unknown)
          if !from.contains(to) then
            staying.remove(row.page.value).foreach(stay => stays += stay.copy(until = Some(row.at)))
            if on.nonEmpty && to == Level.Problematic then
              staying.update(row.page.value, Stay(row.at, row.userId, work, row.page, until = None))
        }

    def result: EditIndex =
      EditIndex(
        wanted,
        edits,
        tagged.result(),
        pagesBy,
        deletedPagesBy,
        worksBy,
        deletedWorksBy,
        raises.result(),
        stays.result() ++ staying.values,
        editors
      )

  /** What the accounts wanted for a period edited in it, each page or work once. */
  private final class ByAccount[A]:
    private val kept = mutable.HashMap[(Period, UserId), mutable.Set[A]]()

    def apply(period: Period, account: UserId): collection.Set[A] =
      kept.getOrElse((period, account), Set.empty[A])

    /** A line for each account that has something. */
    def lines(line: (Period, UserId, Set[A]) => Line): Iterator[Line] =
      kept.iterator.map { case ((period, account), edited) => line(period, account, edited.toSet) }

    /** Keeps `edited` as all that `account` has in `period`. */
    def put(period: Period, account: UserId, edited: Set[A]): Unit =
      kept.update((period, account), mutable.HashSet.from(edited))

    /** Keeps `edited` for those of `asking` that want `account`. */
    def add(account: Option[UserId], asking: Vector[Wanted])(edited: A): Unit =
      for
        id <- account
        of <- asking
        if of.accounts(id)
      do kept.getOrElseUpdate((of.period, id), mutable.HashSet()) += edited: Unit

  /** Gives equal values as one. */
  private final class Once[A]:
    private val seen = mutable.HashMap[A, A]()
    def apply(value: A): A = seen.getOrElseUpdate(value, value)
