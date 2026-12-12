package ua.org.wikimedia.mediawiki4s.bots.oversight

import java.time.Instant
import sttp.monad.MonadError
import FinderItems.each

/** What a run with a window found (the rest of [[SiteFindings]] is known before it starts). */
private[oversight] final case class Found(
    findings: Vector[Finding],
    dirtyPages: Vector[PageState],
    titleHits: Vector[PageRef],
    unreadable: Vector[ItemRef],
    sweepTruncated: Boolean
)

/** One page read from `t0` on. */
private final case class PageResult(
    findings: Vector[Finding],
    unreadable: Vector[ItemRef],
    dirty: Option[PageState]
)

/** The reads of [[Finder.find]] on one wiki once the window start `t0` is known. */
private[oversight] final class FinderRun[F[_]](
    reader: SiteReader[F],
    sensitive: Sensitive,
    options: FindOptions,
    t0: Instant
)(using m: MonadError[F]):
  private val items = FinderItems(reader.site, sensitive)
  private val name = sensitive.name

  def run(seeds: Seeds): F[Found] =
    m.flatMap(reader.window(t0)) { rows =>
      m.flatMap(listed(seeds, rows)) { known =>
        m.flatMap(sweep(rows, known.map(_.pageId).toSet)) { (swept, truncated) =>
          val followed = (known ++ swept).distinctBy(_.pageId)
          m.flatMap(each(followed)(page(seeds))) { pages =>
            m.flatMap(windowLogs(rows, seeds.logs)) { fromWindow =>
              val logs = (seeds.logs ++ fromWindow).distinctBy(_.logId)
              val onPages = followed.map(p => (p.ns, p.title)).toSet
              val deletedTitles = (seeds.deleted.map(r => (r.ns, r.title)) ++
                logs
                  .filter(l => isDeletion(l) && items.logCarries(l))
                  .flatMap(l => l.title.map(l.ns -> _))).distinct.filterNot(onPages)
              m.map(each(deletedTitles)(archive(seeds))) { archives =>
                val read = pages ++ archives
                Found(
                  FinderItems.merged(read.flatMap(_.findings) ++ logs.flatMap(items.log)),
                  pages.flatMap(_.dirty),
                  followed.filter(p => items.meta.matches(p.title)),
                  read.flatMap(_.unreadable).distinct,
                  truncated
                )
              }
            }
          }
        }
      }
    }

  /** Every followed page but those of the diff sweep. */
  private def listed(seeds: Seeds, rows: Vector[Change]): F[Vector[PageRef]] =
    val fromSeeds = seeds.contribs.map(r => PageRef(r.pageId, r.ns, r.title))
    val fromRows = rows
      .filter(r => r.comment.exists(items.meta.matches) || items.meta.matches(r.title))
      .flatMap(pageOf)
    val queries =
      Vector(name).filter(_ => sensitive.level == NameLevel.NotSensitive) ++
        sensitive.strings.filter(_ => options.searchStrings)
    val accountPages = Vector(2 -> s"User:$name", 3 -> s"User talk:$name")
    m.flatMap(each(accountPages)((ns, title) => reader.subpages(ns, title))) { subs =>
      m.flatMap(each(accountPages)((_, title) => reader.backlinks(title))) { links =>
        m.map(each(queries)(reader.search)) { found =>
          val pages = subs.flatten ++ links.flatten ++ found.flatten
          val bases = (fromSeeds ++ rows.flatMap(pageOf) ++ pages)
            .filter(p => items.isAccountPage(p.ns, p.title))
          (fromSeeds ++ bases ++ fromRows ++ pages).distinctBy(_.pageId)
        }
      }
    }

  /** The diff sweep of the window's edits on pages not yet followed. */
  private def sweep(rows: Vector[Change], followed: Set[Long]): F[(Vector[PageRef], Boolean)] =
    val edits = rows.filter(r =>
      r.logId.isEmpty && r.revId.isDefined && pageOf(r).exists(p => !followed(p.pageId))
    )
    val over = edits.size > options.budget
    val chosen =
      if over then edits.filter(r => Finder.ReportNamespaces(r.ns)).reverse.take(options.budget)
      else edits
    val hits = chosen.foldLeft(m.unit(Vector.empty[PageRef])) { (acc, row) =>
      m.flatMap(acc) { found =>
        val ref = pageOf(row).toVector
        if found.exists(p => ref.exists(_.pageId == p.pageId)) then m.unit(found)
        else m.map(changeCarries(row))(hit => if hit then found ++ ref else found)
      }
    }
    m.map(hits)(found => (found, over))

  /** Whether the edit's joined added lines or joined removed lines hold a whole string (ruling R7:
    * not `fragmentHit`, which would follow nearly every page). A page creation is tested on its
    * whole text; a side the reader cannot see counts as a hit, so the page's history decides.
    */
  private def changeCarries(row: Change): F[Boolean] =
    val rev = row.revId.getOrElse(0L)
    row.oldRevId.filter(_ > 0) match
      case Some(old) =>
        m.map(reader.diff(old, rev))(_.forall { d =>
          items.text.matches(d.added.mkString("\n")) || items.text.matches(d.removed.mkString("\n"))
        })
      case None =>
        m.map(reader.content(Vector(rev)))(_.get(rev).flatten.forall(items.text.matches))

  /** A followed page: its revisions from `t0` on and its deleted revisions since `t0`. */
  private def page(seeds: Seeds)(p: PageRef): F[PageResult] =
    m.flatMap(reader.history(p.pageId, t0)) { revs =>
      m.flatMap(deleted(seeds, p.ns, p.title)) { archived =>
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
              m.map(reader.content(Vector(cur.revId))) { texts =>
                texts.get(cur.revId).flatten match
                  case Some(text) =>
                    val lastNo = revs.lastIndexWhere(r => carry(r) == Carry.No)
                    val lastClean = Option.when(lastNo >= 0)(revs(lastNo).revId)
                    val state = PageState(p, cur, text, revs.drop(lastNo + 1), lastClean)
                    PageResult(findings, unreadable, Some(state))
                  case None =>
                    PageResult(findings, (unreadable :+ items.revRef(cur)).distinct, None)
              }
        }
      }
    }

  /** A deleted title that is not a followed page: its deleted revisions since `t0`. */
  private def archive(seeds: Seeds)(ns: Int, title: String): F[PageResult] =
    m.map(deleted(seeds, ns, title)) { archived =>
      val preAttack = items.preAttack(Vector.empty, _ => Carry.No, archived, seeds.revIds, t0)
      val (findings, unreadable) = items.archive(sinceT0(archived), preAttack)
      PageResult(findings, unreadable, None)
    }

  /** The deleted revisions of a title, the account's own included, oldest first. */
  private def deleted(seeds: Seeds, ns: Int, title: String): F[Vector[ArchivedRev]] =
    m.map(reader.deletedOf(ns, title)) { revs =>
      val mine = seeds.deleted.filter(r => r.ns == ns && r.title == title)
      (revs ++ mine).distinctBy(_.revId).sortBy(r => (r.timestamp, r.revId))
    }

  private def sinceT0(archived: Vector[ArchivedRev]): Vector[ArchivedRev] =
    archived.filterNot(_.timestamp.isBefore(t0))

  /** A page deletion (`delete`, `delete_redir`, `delete_redir2`), also one made with suppression
    * (logged as type `suppress`).
    */
  private def isDeletion(l: Log): Boolean =
    FinderRun.DeleteActions(l.action) && (l.logType == "delete" || l.logType == "suppress")

  /** The window's log rows that carry a string and are not seeds, with their hidden state read
    * through `logsAbout` of their title (a row whose entry that does not return counts as visible).
    */
  private def windowLogs(rows: Vector[Change], seeds: Vector[Log]): F[Vector[Log]] =
    val known = seeds.map(_.logId).toSet
    val matched = rows.filter(r =>
      r.logId.exists(!known(_)) &&
        (r.comment.exists(items.meta.matches) || items.meta.matches(r.title) ||
          r.logParams.exists(items.meta.matches))
    )
    m.map(each(matched.map(_.title).filter(_.nonEmpty).distinct)(reader.logsAbout)) { about =>
      val byId = about.flatten.map(l => l.logId -> l).toMap
      matched.flatMap(r => r.logId.map(id => byId.getOrElse(id, logOf(id, r))))
    }

  private def pageOf(c: Change): Option[PageRef] =
    c.pageId.filter(_ > 0).map(PageRef(_, c.ns, c.title))

  private def logOf(id: Long, r: Change): Log =
    Log(
      id,
      "",
      "",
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
