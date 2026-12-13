package ua.org.wikimedia.mediawiki4s.bots.oversight

import java.time.Instant
import sttp.monad.MonadError
import ua.org.wikimedia.mediawiki4s.bots.Parallel
import FinderItems.each

/** What a run with a window found (the rest of [[SiteFindings]] is known before it starts). */
private[oversight] final case class Found(
    findings: Vector[Finding],
    dirtyPages: Vector[PageState],
    titleHits: Vector[PageRef],
    unreadable: Vector[ItemRef]
)

/** One page read from `t0` on. */
private final case class PageResult(
    findings: Vector[Finding],
    unreadable: Vector[ItemRef],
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
    deletions: Vector[(Int, String)],
    swept: Vector[(Int, PageRef)],
    hit: Set[Long]
)

private object Scan:
  val Empty: Scan =
    Scan(0, Vector.empty, Vector.empty, Vector.empty, Vector.empty, Vector.empty, Set.empty)

/** The reads of [[Finder.find]] on one wiki once the window start `t0` is known. The account-level
  * reads (the window, the account's pages, subpages, links and search, the window's logs) go to the
  * first reader; the per-page reads (a followed page's history, diffs, texts and deleted revisions,
  * the diff sweep's diffs, a deleted title's revisions) are dealt over `readers` by page
  * ([[Dealing]]) and run through `parallel`. The results are merged in the order a single reader
  * gives, so the findings do not depend on the number of readers. The window is folded as it is
  * read ([[Scan]]), the diff sweep of each answer's edits run before the next answer is read.
  */
private[oversight] final class FinderRun[F[_]](
    readers: Vector[SiteReader[F]],
    parallel: Parallel[F],
    sensitive: Sensitive,
    options: FindOptions,
    t0: Instant
)(using m: MonadError[F]):
  private val shared = readers.head
  private val items = FinderItems(shared.site, sensitive)
  private val name = sensitive.name

  private def dealt[A, B](work: Vector[A])(pageOf: A => Option[Long])(
      act: (SiteReader[F], A) => F[B]
  ): F[Vector[B]] = Dealing.deal(readers, parallel, work)(pageOf)(act)

  private val accountTitles = Vector(2 -> s"User:$name", 3 -> s"User talk:$name")

  def run(seeds: Seeds): F[Found] =
    m.flatMap(outside) { (pages, named) =>
      val fromSeeds = seeds.contribs.map(r => PageRef(r.pageId, r.ns, r.title))
      val before = (fromSeeds ++ pages).map(_.pageId).toSet
      val seedLogs = seeds.logs.map(_.logId).toSet
      m.flatMap(shared.window(t0, Scan.Empty)(scan(before, seedLogs))) { found =>
        val bases = (fromSeeds ++ found.accountRows ++ pages)
          .filter(p => items.isAccountPage(p.ns, p.title))
        val known = (fromSeeds ++ bases ++ found.fromRows ++ pages).distinctBy(_.pageId)
        val knownIds = known.map(_.pageId).toSet
        val swept = found.swept.sortBy(_._1).map(_._2).filterNot(p => knownIds(p.pageId))
        val followed = (known ++ swept).distinctBy(_.pageId)
        m.flatMap(dealt(followed)(p => Some(p.pageId))(page(seeds))) { read =>
          m.flatMap(tagging(read.flatMap(_.dirty))) { tagged =>
            m.flatMap(windowLogs(found.logRows)) { fromWindow =>
              val logs = (seeds.logs ++ fromWindow).distinctBy(_.logId)
              val onPages = followed.map(p => (p.ns, p.title)).toSet
              val deletedTitles = (seeds.deleted.map(r => (r.ns, r.title)) ++
                logs
                  .filter(l => isDeletion(l) && items.logCarries(l))
                  .flatMap(l => l.title.map(l.ns -> _)) ++
                found.deletions).distinct.filterNot(onPages)
              m.map(dealt(deletedTitles)(_ => None)(archive(seeds))) { archives =>
                val all = read ++ archives
                val titled = (followed ++ named).distinctBy(_.pageId)
                Found(
                  FinderItems.merged(all.flatMap(_.findings) ++ logs.flatMap(items.log)),
                  read
                    .flatMap(_.dirty)
                    .map(s => s.copy(taggedByBots = tagged.getOrElse(s.page.pageId, Set.empty))),
                  titled.filter(p => items.meta.matches(p.title)),
                  all.flatMap(_.unreadable).distinct
                )
              }
            }
          }
        }
      }
    }

  /** The pages found outside the window: the account's pages' subpages, the pages linking to
    * either, the search's; and `User:{name}` and `User talk:{name}` themselves where they exist
    * (one query), whose titles carry the name even when they predate the window.
    */
  private def outside: F[(Vector[PageRef], Vector[PageRef])] =
    val queries =
      Vector(name).filter(_ => sensitive.level == NameLevel.NotSensitive) ++
        sensitive.strings.filter(_ => options.searchStrings)
    m.flatMap(each(accountTitles)((ns, title) => shared.subpages(ns, title))) { subs =>
      m.flatMap(each(accountTitles)((_, title) => shared.backlinks(title))) { links =>
        m.flatMap(each(queries)(shared.search)) { found =>
          m.map(shared.pages(accountTitles.map(_._2))) { named =>
            (subs.flatten ++ links.flatten ++ found.flatten, named)
          }
        }
      }
    }

  /** One answer of the window folded into `acc`: its matching rows kept, its deletions noted, and
    * the diff sweep of its edits on pages not followed (`before`: the pages followed whatever the
    * window holds) nor already hit.
    */
  private def scan(before: Set[Long], seedLogs: Set[Long])(
      acc: Scan,
      batch: Vector[Change]
  ): F[Scan] =
    val indexed = batch.zipWithIndex.map((r, i) => (r, acc.rows + i))
    val fromRows = batch
      .filter(r => r.comment.exists(items.meta.matches) || items.meta.matches(r.title))
      .flatMap(pageOf)
    val accountRows = batch.flatMap(pageOf).filter(p => items.isAccountPage(p.ns, p.title))
    val logRows = batch.filter(r =>
      r.logId.exists(!seedLogs(_)) &&
        (r.comment.exists(items.meta.matches) || items.meta.matches(r.title) ||
          r.logParams.exists(items.meta.matches))
    )
    val deletions = batch.collect {
      case r if r.logId.isDefined && isDeletion(r.logType, r.logAction) && r.title.nonEmpty =>
        (r.ns, r.title)
    }
    val skip = before ++ acc.hit ++ (acc.fromRows ++ fromRows ++ acc.accountRows ++ accountRows)
      .map(_.pageId)
    m.map(sweep(indexed, skip)) { hits =>
      Scan(
        acc.rows + batch.size,
        acc.fromRows ++ fromRows,
        acc.accountRows ++ accountRows,
        acc.logRows ++ logRows,
        (acc.deletions ++ deletions).distinct,
        acc.swept ++ hits,
        acc.hit ++ hits.map(_._2.pageId)
      )
    }

  /** The diff sweep of one answer's edits on pages not in `skip`: each page's edits one after the
    * other until one hits, the pages dealt over the readers; the pages hit, each with the index of
    * its hitting edit.
    */
  private def sweep(rows: Vector[(Change, Int)], skip: Set[Long]): F[Vector[(Int, PageRef)]] =
    val edits = rows.filter((r, _) =>
      r.logId.isEmpty && r.revId.isDefined && pageOf(r).exists(p => !skip(p.pageId))
    )
    val byPage = edits
      .groupBy((r, _) => pageOf(r).fold(0L)(_.pageId))
      .toVector
      .sortBy((_, pageEdits) => pageEdits.head._2)
    val hits = dealt(byPage)((page, _) => Some(page)) { (r, group) =>
      group._2.foldLeft(m.unit(Option.empty[(Int, PageRef)])) { case (acc, (row, i)) =>
        m.flatMap(acc) {
          case None => m.map(changeCarries(r, row))(hit => Option.when(hit)(i).zip(pageOf(row)))
          case hit  => m.unit(hit)
        }
      }
    }
    m.map(hits)(_.flatten)

  /** Whether the edit's joined added lines or joined removed lines hold a whole string (ruling R7:
    * not `fragmentHit`, which would follow nearly every page). A page creation is tested on its
    * whole text; a side the reader cannot see counts as a hit, so the page's history decides.
    */
  private def changeCarries(reader: SiteReader[F], row: Change): F[Boolean] =
    val rev = row.revId.getOrElse(0L)
    row.oldRevId.filter(_ > 0) match
      case Some(old) =>
        m.map(reader.diff(old, rev))(_.forall { d =>
          items.text.matches(d.added.mkString("\n")) || items.text.matches(d.removed.mkString("\n"))
        })
      case None =>
        m.map(reader.content(Vector(rev)))(_.get(rev).flatten.forall(items.text.matches))

  /** A followed page: its revisions from `t0` on and its deleted revisions since `t0`. */
  private def page(seeds: Seeds)(reader: SiteReader[F], p: PageRef): F[PageResult] =
    m.flatMap(reader.history(p.pageId, t0)) { revs =>
      m.flatMap(deleted(reader, seeds, p.ns, p.title)) { archived =>
        m.flatMap(History.carriers(revs, items.text, reader)) { carries =>
          def carry(r: Rev): Carry = carries.getOrElse(r.revId, Carry.Unknown)
          val preAttack = items.preAttack(revs, carry, archived, seeds.revIds, t0)
          val (archivedFindings, archivedUnreadable) = items.archive(sinceT0(archived), preAttack)
          val findings = revs.flatMap(r => items.revision(r, carry(r), preAttack)) ++
            archivedFindings
          val unreadable = revs
            .filter(r => carry(r) == Carry.Unknown && !FinderItems.done(Part.Text, r.hidden))
            .map(items.revRef) ++ archivedUnreadable
          revs.lastOption.filter(c => !preAttack && c.current && carry(c) == Carry.Yes) match
            case None      => m.unit(PageResult(findings, unreadable, None))
            case Some(cur) =>
              m.flatMap(reader.content(Vector(cur.revId))) { texts =>
                texts.get(cur.revId).flatten match
                  case Some(text) if items.text.matches(text) =>
                    val lastNo = revs.lastIndexWhere(r => carry(r) == Carry.No)
                    val lastClean = Option.when(lastNo >= 0)(revs(lastNo).revId)
                    val state = PageState(p, cur, text, revs.drop(lastNo + 1), lastClean)
                    m.unit(PageResult(findings, unreadable, Some(state)))
                  case Some(_) =>
                    // The diffs said it carries, its text says it does not: the text decides.
                    val corrected = findings.flatMap { f =>
                      if f.item.itemType != ItemType.Revision || f.item.id != cur.revId then Some(f)
                      else
                        Option.when(f.parts != Set(Part.Text))(f.copy(parts = f.parts - Part.Text))
                    }
                    m.unit(PageResult(corrected, unreadable, None))
                  case None =>
                    m.unit(PageResult(findings, (unreadable :+ items.revRef(cur)).distinct, None))
              }
        }
      }
    }

  /** By page, the revisions since the last clean one by a bot that only tagged the page: those
    * whose user is in the group `bot` and whose change against its parent only adds tags
    * ([[FinderItems.onlyTags]]; a change the reader cannot see does not count). Asked only on a
    * dirty page whose run starts with the account's revision, since only there can a restore be
    * planned: the groups of every such page's later editors in one read (the first reader), the
    * bots' diffs on the worker of their page.
    */
  private def tagging(dirty: Vector[PageState]): F[Map[Long, Set[Long]]] =
    def mine(r: Rev) = r.user.exists(FinderItems.sameName(_, name))
    val candidates = dirty.flatMap { s =>
      if !s.sinceClean.headOption.exists(mine) then Vector.empty
      else s.sinceClean.filter(r => !mine(r) && r.user.isDefined && r.parentId.exists(_ > 0))
    }
    if candidates.isEmpty then m.unit(Map.empty)
    else
      m.flatMap(shared.bots(candidates.flatMap(_.user).distinct)) { bots =>
        val byBots = candidates.filter(_.user.exists(bots))
        val diffs = dealt(byBots)(r => Some(r.pageId)) { (reader, r) =>
          reader.diff(r.parentId.getOrElse(0L), r.revId)
        }
        m.map(diffs) { ds =>
          byBots
            .zip(ds)
            .collect { case (r, Some(d)) if FinderItems.onlyTags(d) => r }
            .groupMap(_.pageId)(_.revId)
            .map((page, ids) => page -> ids.toSet)
        }
      }

  /** A deleted title that is not a followed page: its deleted revisions since `t0`. */
  private def archive(
      seeds: Seeds
  )(reader: SiteReader[F], deletedTitle: (Int, String)): F[PageResult] =
    val (ns, title) = deletedTitle
    m.map(deleted(reader, seeds, ns, title)) { archived =>
      val preAttack = items.preAttack(Vector.empty, _ => Carry.No, archived, seeds.revIds, t0)
      val (findings, unreadable) = items.archive(sinceT0(archived), preAttack)
      PageResult(findings, unreadable, None)
    }

  /** The deleted revisions of a title, the account's own included, oldest first. */
  private def deleted(
      reader: SiteReader[F],
      seeds: Seeds,
      ns: Int,
      title: String
  ): F[Vector[ArchivedRev]] =
    m.map(reader.deletedOf(ns, title)) { revs =>
      val mine = seeds.deleted.filter(r => r.ns == ns && r.title == title)
      (revs ++ mine).distinctBy(_.revId).sortBy(r => (r.timestamp, r.revId))
    }

  private def sinceT0(archived: Vector[ArchivedRev]): Vector[ArchivedRev] =
    archived.filterNot(_.timestamp.isBefore(t0))

  /** A page deletion (`delete`, `delete_redir`, `delete_redir2`), also one made with suppression
    * (logged as type `suppress`).
    */
  private def isDeletion(l: Log): Boolean = isDeletion(l.logType, l.action)

  private def isDeletion(logType: String, action: String): Boolean =
    FinderRun.DeleteActions(action) && (logType == "delete" || logType == "suppress")

  /** The window's log rows that carry a string and are not seeds (`matched`), with their hidden
    * state read through `logsAbout` of their title (a row whose entry that does not return counts
    * as visible).
    */
  private def windowLogs(matched: Vector[Change]): F[Vector[Log]] =
    m.map(each(matched.map(_.title).filter(_.nonEmpty).distinct)(shared.logsAbout)) { about =>
      val byId = about.flatten.map(l => l.logId -> l).toMap
      matched.flatMap(r => r.logId.map(id => byId.getOrElse(id, logOf(id, r))))
    }

  private def pageOf(c: Change): Option[PageRef] =
    c.pageId.filter(_ > 0).map(PageRef(_, c.ns, c.title))

  private def logOf(id: Long, r: Change): Log =
    Log(
      id,
      r.logType,
      r.logAction,
      r.ns,
      Option(r.title).filter(_.nonEmpty),
      r.user,
      r.comment,
      r.logParams,
      r.timestamp,
      Hidden.Visible
    )

private object FinderRun:
  val DeleteActions: Set[String] = Set("delete", "delete_redir", "delete_redir2")
