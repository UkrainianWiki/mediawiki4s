package ua.org.wikimedia.mediawiki4s.bots.oversight.find

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.bots.oversight.site.*
import ua.org.wikimedia.mediawiki4s.bots.oversight.text.{NameLevel, Sensitive}
import ua.org.wikimedia.mediawiki4s.id.{LogId, PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}

/** What a run with a window found (the rest of [[SiteFindings]] is known before it starts). */
private[oversight] final case class Found(
    findings: Vector[Finding],
    dirtyPages: Vector[PageState],
    titleHits: Vector[PageRef],
    unreadable: Vector[ItemRef[?]]
)

/** One page read from `t0` on. */
private final case class PageResult(
    findings: Vector[Finding],
    unreadable: Vector[ItemRef[?]],
    dirty: Option[PageState]
)

/** What the finder keeps of the window as it reads it, one answer at a time: the pages of the rows
  * whose summary or title carries a string or the name (`fromRows`), the account's pages among the
  * rows' (`accountRows`), the log rows that carry a string and are not seeds (`logRows`), the
  * titles of the page deletions (`deletions`), and the pages the diff sweep hit (`swept`, each with
  * the index of its hitting row, and their ids in `hit`). Nothing else of a row is kept, so memory
  * grows with what matches, not with the window.
  */
private final case class Scan(
    rows: Int,
    fromRows: Vector[PageRef],
    accountRows: Vector[PageRef],
    logRows: Vector[Change],
    deletions: Vector[TitleRef],
    swept: Vector[SweepHit],
    hit: Set[PageId]
)

/** A page the diff sweep hit, with the index in the window of the row that hit it. */
private final case class SweepHit(row: Int, page: PageRef)

/** A window row with its index in the window. */
private final case class IndexedChange(change: Change, index: Int)

private object Scan:
  val Empty: Scan =
    Scan(0, Vector.empty, Vector.empty, Vector.empty, Vector.empty, Vector.empty, Set.empty)

/** The reads of [[Finder.find]] on one wiki once the window start `t0` is known. The account-level
  * reads (the window, the account's pages, subpages, links and search, the window's logs) go to the
  * first reader; the per-page reads (a followed page's history, diffs, texts and deleted revisions,
  * the diff sweep's diffs, a deleted title's revisions) are dealt over `readers` by page
  * ([[Dealing]]) and run all at once. The results are merged in the order a single reader gives, so
  * the findings do not depend on the number of readers. The window is folded as it is read
  * ([[Scan]]), the diff sweep of each answer's edits run before the next answer is read.
  */
private[oversight] final class FinderRun(
    readers: Vector[SiteReader],
    sensitive: Sensitive,
    options: FindOptions,
    t0: Instant
):
  private val shared = readers.head
  private val items = FinderItems(shared.site, sensitive)
  private val name = sensitive.name

  private def dealt[A, B](work: Vector[A])(pageOf: A => Option[PageId])(
      act: (SiteReader, A) => B
  ): Vector[B] =
    Dealing.deal(readers, work)(pageOf)(act)

  private val accountTitles = AccountPages(name).titles

  def run(seeds: Seeds): Found =
    val fromSeeds = seeds.contribs.map(r => PageRef(r.pageId, r.ns, r.title))
    val seedLogs = seeds.logs.map(_.logId).toSet
    val out = outside
    val before = (fromSeeds ++ out.related).map(_.pageId).toSet
    val found = shared.window(t0, Scan.Empty)(scan(before, seedLogs))
    val bases = (fromSeeds ++ found.accountRows ++ out.related)
      .filter(p => items.isAccountPage(p.ns, p.title))
    val known = (fromSeeds ++ bases ++ found.fromRows ++ out.related).distinctBy(_.pageId)
    val knownIds = known.map(_.pageId).toSet
    val swept = found.swept.sortBy(_.row).map(_.page).filterNot(p => knownIds(p.pageId))
    val followed = (known ++ swept).distinctBy(_.pageId)
    val read = dealt(followed)(p => Some(p.pageId))(page(seeds))
    val taggedByBots = botTagEdits(read.flatMap(_.dirty))
    val fromWindow = windowLogs(found.logRows)
    val logs = (seeds.logs ++ fromWindow).distinctBy(_.logId)
    val deletedTitles = deletedTitlesOf(seeds, logs, found, followed)
    val archives = dealt(deletedTitles)(_ => None)(archive(seeds))
    val all = read ++ archives
    val titled = (followed ++ out.accountPages).distinctBy(_.pageId)
    Found(
      FinderItems.merged(all.flatMap(_.findings) ++ logs.flatMap(items.log)),
      read
        .flatMap(_.dirty)
        .map(s => s.copy(taggedByBots = taggedByBots.getOrElse(s.page.pageId, Set.empty))),
      titled.filter(p => items.meta.matches(p.title.value)),
      all.flatMap(_.unreadable).distinct
    )

  /** The titles whose deleted revisions are read beyond the followed pages': those of the account's
    * deleted contributions, of the deletion logs whose comment or target carries a string, and of
    * the window's page deletions.
    */
  private def deletedTitlesOf(
      seeds: Seeds,
      logs: Vector[Log],
      found: Scan,
      followed: Vector[PageRef]
  ): Vector[TitleRef] =
    val onPages = followed.map(p => TitleRef(p.ns, p.title)).toSet
    val fromLogs = logs
      .filter(l => isDeletion(l) && items.logCarries(l))
      .flatMap(l => l.title.map(TitleRef(l.ns, _)))
    (seeds.deleted.map(r => TitleRef(r.ns, r.title)) ++ fromLogs ++ found.deletions).distinct
      .filterNot(onPages)

  /** The pages found outside the window (`related`): the account's pages' subpages, the pages
    * linking to either, the search's; and `User:{name}` and `User talk:{name}` themselves where
    * they exist (`accountPages`, one query), whose titles carry the name even when they predate the
    * window.
    */
  private def outside: Outside =
    val queries =
      Vector(name.value).filter(_ => sensitive.level == NameLevel.NotSensitive) ++
        sensitive.strings.filter(_ => options.searchStrings)
    val subs = accountTitles.flatMap(page => shared.subpages(page.ns, page.title))
    val links = accountTitles.flatMap(page => shared.backlinks(page.title))
    val found = queries.flatMap(shared.search)
    val named = shared.pages(accountTitles.map(_.title))
    Outside(subs ++ links ++ found, named)

  /** One answer of the window folded into `acc`: its matching rows kept, its deletions noted, and
    * the diff sweep of its edits on pages not followed (`before`: the pages followed whatever the
    * window holds) nor already hit.
    */
  private def scan(before: Set[PageId], seedLogs: Set[LogId])(
      acc: Scan,
      batch: Vector[Change]
  ): Scan =
    val indexed = batch.zipWithIndex.map((r, i) => IndexedChange(r, acc.rows + i))
    val fromRows = batch
      .filter(r => r.comment.exists(items.meta.matches) || items.meta.matches(r.title.value))
      .flatMap(pageOf)
    val accountRows = batch.flatMap(pageOf).filter(p => items.isAccountPage(p.ns, p.title))
    val logRows = batch.filter(r =>
      r.logId.exists(!seedLogs(_)) &&
        (r.comment.exists(items.meta.matches) || items.meta.matches(r.title.value) ||
          r.logParams.exists(items.meta.matches))
    )
    val deletions = batch.collect {
      case r if r.logId.isDefined && isDeletion(r.logType, r.logAction) && r.title.value.nonEmpty =>
        TitleRef(r.ns, r.title)
    }
    val skip = before ++ acc.hit ++ (acc.fromRows ++ fromRows ++ acc.accountRows ++ accountRows)
      .map(_.pageId)
    val hits = sweep(indexed, skip)
    Scan(
      acc.rows + batch.size,
      acc.fromRows ++ fromRows,
      acc.accountRows ++ accountRows,
      acc.logRows ++ logRows,
      (acc.deletions ++ deletions).distinct,
      acc.swept ++ hits,
      acc.hit ++ hits.map(_.page.pageId)
    )

  /** The diff sweep of one answer's edits on pages not in `skip`: each page's edits one after the
    * other until one hits, the pages dealt over the readers; the pages hit, each with the index of
    * its hitting edit.
    */
  private def sweep(rows: Vector[IndexedChange], skip: Set[PageId]): Vector[SweepHit] =
    val edits = rows.filter { row =>
      val r = row.change
      r.logId.isEmpty && r.revId.isDefined && pageOf(r).exists(p => !skip(p.pageId))
    }
    val byPage = edits
      .groupBy(row => pageOf(row.change).map(_.pageId))
      .toVector
      .sortBy((_, pageEdits) => pageEdits.head.index)
    // Each page's edits in turn, stopping at the first that carries a string.
    val hits = dealt(byPage)((page, _) => page) { case (reader, (_, pageEdits)) =>
      pageEdits.iterator
        .flatMap { row =>
          val carries = changeCarries(reader, row.change)
          pageOf(row.change).filter(_ => carries).map(SweepHit(row.index, _))
        }
        .nextOption()
    }
    hits.flatten

  /** Whether the edit's joined added lines or joined removed lines hold a whole string (ruling R7:
    * not `fragmentHit`, which would follow nearly every page). A page creation is tested on its
    * whole text; a side the reader cannot see counts as a hit, so the page's history decides.
    */
  private def changeCarries(reader: SiteReader, row: Change): Boolean =
    // A row without a revision has no side to read, which counts as a hit.
    row.revId.forall { rev =>
      row.oldRevId.filter(_.value > 0) match
        case Some(old) =>
          reader
            .diff(old, rev)
            .forall { d =>
              items.text.matches(d.added.mkString("\n")) || items.text
                .matches(d.removed.mkString("\n"))
            }
        case None =>
          reader.content(Vector(rev)).get(rev).flatten.forall(items.text.matches)
    }

  /** A followed page: its revisions from `t0` on and its deleted revisions since `t0`. */
  private def page(seeds: Seeds)(reader: SiteReader, p: PageRef): PageResult =
    val revs = reader.history(p.pageId, t0)
    val archived = deleted(reader, seeds, p.ns, p.title)
    val carries = History.carriers(revs, items.text, reader)
    pageResult(reader, seeds, p, revs, archived, carries)

  /** [[page]] once its revisions and which of them carry are known: the findings, the unreadable
    * revisions and, when its current text carries a string, the page's state (its current text read
    * to make sure).
    */
  private def pageResult(
      reader: SiteReader,
      seeds: Seeds,
      p: PageRef,
      revs: Vector[Rev],
      archived: Vector[ArchivedRev],
      carries: Map[RevisionId, Carry]
  ): PageResult =
    def carry(r: Rev): Carry = carries.getOrElse(r.revId, Carry.Unknown)
    val preAttack = items.preAttack(revs, carry, archived, seeds.revIds, t0)
    val (archivedFindings, archivedUnreadable) = items.archive(sinceT0(archived), preAttack)
    val findings = revs.flatMap(r => items.revision(r, carry(r), preAttack)) ++ archivedFindings
    val unreadable = revs
      .filter(r => carry(r) == Carry.Unknown && !FinderItems.done(Part.Text, r.hidden))
      .map(items.revRef) ++ archivedUnreadable
    revs.lastOption.filter(c => !preAttack && c.current && carry(c) == Carry.Yes) match
      case None      => PageResult(findings, unreadable, None)
      case Some(cur) =>
        reader.content(Vector(cur.revId)).get(cur.revId).flatten match
          case Some(text) if items.text.matches(text) =>
            val lastNo = revs.lastIndexWhere(r => carry(r) == Carry.No)
            val lastClean = Option.when(lastNo >= 0)(revs(lastNo).revId)
            val state = PageState(p, cur, text, revs.drop(lastNo + 1), lastClean)
            PageResult(findings, unreadable, Some(state))
          case Some(_) =>
            // The diffs said it carries, its text says it does not: the text decides.
            val corrected = findings.flatMap { f =>
              if !Kind.refine(Kind.Revision, f.item).exists(_.id == cur.revId) then Some(f)
              else Option.when(f.parts != Set(Part.Text))(f.copy(parts = f.parts - Part.Text))
            }
            PageResult(corrected, unreadable, None)
          case None =>
            PageResult(findings, (unreadable :+ items.revRef(cur)).distinct, None)

  /** By page, the revisions since the last clean one that a bot made only to tag the page.
    *
    * Tagging is what maintenance bots do after an edit: add a cleanup template (`{{…}}` alone on a
    * line) or a category link, and nothing else ([[FinderItems.onlyAddsTags]]). A restore of the
    * page's last clean revision would discard such an edit, which is harmless, so it does not stop
    * the restore the way another person's edit does ([[PageState.taggedByBots]]).
    *
    * A revision counts when its user is in the group `bot` and its change against its parent only
    * adds tags (a change the reader cannot see does not count). Asked only on a dirty page whose
    * run starts with the account's revision, since only there can a restore be planned: the groups
    * of every such page's later editors in one read (the first reader), the bots' diffs on the
    * worker of their page.
    */
  private def botTagEdits(dirty: Vector[PageState]): Map[PageId, Set[RevisionId]] =
    def mine(r: Rev) = r.user.flatMap(_.account).contains(name)
    val candidates = dirty.flatMap { s =>
      if !s.sinceClean.headOption.exists(mine) then Vector.empty
      else s.sinceClean.filter(r => !mine(r) && r.user.isDefined && r.parentId.exists(_.value > 0))
    }
    if candidates.isEmpty then Map.empty
    else
      val bots = shared.bots(candidates.flatMap(_.user.flatMap(_.account)).distinct)
      val byBots = candidates.filter(_.user.flatMap(_.account).exists(bots))
      val diffs = dealt(byBots)(r => Some(r.pageId)) { (reader, r) =>
        r.parentId.flatMap(parent => reader.diff(parent, r.revId))
      }
      byBots
        .zip(diffs)
        .collect { case (r, Some(d)) if FinderItems.onlyAddsTags(d) => r }
        .groupMap(_.pageId)(_.revId)
        .map((page, ids) => page -> ids.toSet)

  /** A deleted title that is not a followed page: its deleted revisions since `t0`. */
  private def archive(
      seeds: Seeds
  )(reader: SiteReader, deletedTitle: TitleRef): PageResult =
    val archived = deleted(reader, seeds, deletedTitle.ns, deletedTitle.title)
    val preAttack = items.preAttack(Vector.empty, _ => Carry.No, archived, seeds.revIds, t0)
    val (findings, unreadable) = items.archive(sinceT0(archived), preAttack)
    PageResult(findings, unreadable, None)

  /** The deleted revisions of a title, the account's own included, oldest first. */
  private def deleted(
      reader: SiteReader,
      seeds: Seeds,
      ns: Namespace,
      title: PageTitle
  ): Vector[ArchivedRev] =
    val revs = reader.deletedOf(ns, title)
    val mine = seeds.deleted.filter(r => r.ns == ns && r.title == title)
    (revs ++ mine).distinctBy(_.revId).sortBy(r => (r.timestamp, r.revId))

  private def sinceT0(archived: Vector[ArchivedRev]): Vector[ArchivedRev] =
    archived.filterNot(_.timestamp.isBefore(t0))

  /** A page deletion (`delete`, `delete_redir`, `delete_redir2`), also one made with suppression
    * (logged as type `suppress`).
    */
  private def isDeletion(l: Log): Boolean = isDeletion(l.logType, l.action)

  private def isDeletion(logType: String, action: String): Boolean =
    LogTypes.isPageDeletion(logType, action)

  /** The window's log rows that carry a string and are not seeds (`matched`), with their hidden
    * state read through `logsAbout` of their title (a row whose entry that does not return counts
    * as visible).
    */
  private def windowLogs(matched: Vector[Change]): Vector[Log] =
    val about = matched.map(_.title).filter(_.value.nonEmpty).distinct.flatMap(shared.logsAbout)
    val byId = about.map(l => l.logId -> l).toMap
    matched.flatMap(r => r.logId.map(id => byId.getOrElse(id, logOf(id, r))))

  private def pageOf(c: Change): Option[PageRef] =
    c.pageId.filter(_.value > 0).map(PageRef(_, c.ns, c.title))

  private def logOf(id: LogId, r: Change): Log =
    Log(
      id,
      r.logType,
      r.logAction,
      r.ns,
      Option(r.title).filter(_.value.nonEmpty),
      r.user,
      r.comment,
      r.logParams,
      r.timestamp,
      Hidden.Visible
    )

/** What [[FinderRun]] finds outside the window: the pages related to the account (`related`) and
  * its own user pages that exist (`accountPages`).
  */
private final case class Outside(related: Vector[PageRef], accountPages: Vector[PageRef])
