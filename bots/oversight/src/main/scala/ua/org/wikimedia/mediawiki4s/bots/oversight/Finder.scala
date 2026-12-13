package ua.org.wikimedia.mediawiki4s.bots.oversight

import java.time.Instant
import sttp.monad.MonadError
import ua.org.wikimedia.mediawiki4s.bots.{Parallel, Site}

/** How far the finder reads. The window starts at the account's first action on the wiki; `since`
  * moves it earlier (never later), or starts it on a wiki where the account did not act (a
  * noticeboard elsewhere). `searchStrings` lets the strings reach the wiki's search (logged by the
  * wiki, see the spec's "Search").
  */
final case class FindOptions(
    since: Option[Instant],
    searchStrings: Boolean = false
)

/** A page whose current text carries a string and did not before the attack. Its text shows ids and
  * counts only.
  */
final case class PageState(
    page: PageRef,
    current: Rev,
    currentText: String,
    /** Revisions after the last revision that does not carry, oldest first. */
    sinceClean: Vector[Rev],
    lastClean: Option[Long],
    /** Ids of the revisions of `sinceClean` by a bot that only tagged the page
      * ([[FinderItems.onlyTags]]), which a restore of `lastClean` may discard.
      */
    taggedByBots: Set[Long] = Set.empty
):
  override def toString: String =
    s"PageState(page ${page.pageId}, current ${current.revId}, ${sinceClean.size} since clean, " +
      s"last clean ${lastClean.fold("none")(_.toString)})"

/** What one wiki holds of one attack. Titles, texts and comments are data for the planner; its text
  * shows the wiki's id and counts only.
  */
final case class SiteFindings(
    site: Site,
    account: Option[LocalAccount],
    findings: Vector[Finding],
    /** Pages whose current text carries a string (pre-attack pages left out). */
    dirtyPages: Vector[PageState],
    titleHits: Vector[PageRef],
    abuseLog: Vector[Long],
    unreadable: Vector[ItemRef],
    windowStart: Option[Instant],
    startedAt: Instant,
    /** The files the account uploaded, one per file. */
    uploads: Vector[FileUpload] = Vector.empty,
    /** The texts the search read that hold a near miss ([[Matcher.nearMisses]]): a string, or the
      * name where it is matched, glued to letters or digits. Never found on that basis, only
      * counted, so the operator reads them.
      */
    nearMisses: Int = 0
):
  override def toString: String =
    s"SiteFindings(${site.id}, ${findings.size} findings, ${dirtyPages.size} dirty pages, " +
      s"${titleHits.size} title hits, ${abuseLog.size} abuse log entries, " +
      s"${unreadable.size} unreadable, ${uploads.size} uploads, $nearMisses near misses)"

/** A file the account uploaded: the first of its upload log entries (`upload`, `overwrite` or
  * `revert`) for the file, and the id of the page the entry was made for (`logpage`, which follows
  * the file through moves), `None` when that page does not exist now (no page). Its versions are
  * not searched (no API reads an old file version's content), so the file is handed off. It carries
  * no title.
  */
final case class FileUpload(logId: Long, pageId: Option[Long])

/** Finds, on one wiki, every item that carries a sensitive string left by one attack.
  *
  * Seeds: the account's contributions, deleted contributions, its logs and the logs about
  * `User:{name}` and `User talk:{name}`. The seed logs (`newusers` included) always give their
  * findings, with or without a window. The window starts (`t0`) at the earlier of `since` and the
  * account's first action: the earliest of its contributions, deleted contributions and log entries
  * as performer, account creation (`newusers`) left out, so an account registered long before it
  * acted does not widen the window (`since` widens it, never narrows it). Without either, nothing
  * more is read: no window, no followed page and no deleted revisions. The logs about the user
  * pages do not move `t0`. The pages followed are:
  *   - the seeds' pages;
  *   - `User:{name}` and `User talk:{name}`, whose page ids are taken from the seeds, the window
  *     rows and the pages found below (a base page untouched since `t0` is not followed: it was
  *     created before the account's first action, and its history since then is its base revision
  *     alone);
  *   - their subpages and the pages linking to either;
  *   - the pages of window rows whose summary or title carries a string or the name;
  *   - the wiki's search for the name when it is not sensitive, and for each string only with
  *     `searchStrings`;
  *   - the diff sweep: window edits of pages not yet followed whose joined added lines or joined
  *     removed lines hold a whole string (a page creation: its whole text; a diff the reader cannot
  *     see: followed, so that its history decides). Every window edit is swept, in every namespace.
  *
  * Each followed page is read from `t0` on (`History.carriers`), with its deleted revisions since
  * `t0` (`deletedOf` of its title). Pre-attack is judged per page: its threshold is the account's
  * first revision on it (live or deleted), else `t0`; when the revision just before the threshold
  * (live or deleted) carries a string, every finding of the page is pre-attack, and the page is not
  * dirty. A page the account created, or one created after `t0` and never edited by the account
  * before, is not pre-attack unless such a revision carries. Deleted revisions are also read for
  * the titles of the deleted contributions and of the deletion logs (types `delete` and `suppress`,
  * actions `delete`, `delete_redir` and `delete_redir2`) whose comment or target carries a string,
  * also when that part is already suppressed. Log entries come from the seeds and from the window
  * rows that carry a string (their hidden state read with `logsAbout` of their title).
  *
  * The files the account uploaded (its `upload` log entries, any action) are listed in `uploads`,
  * with or without a window: their versions are not searched, so each is handed off.
  *
  * On a page whose current text carries a string, each later revision by another user than the
  * account is checked as a tagging bot's (`taggedByBots`): its user is in the group `bot` and its
  * change removes no line but empty ones and adds only template, category or empty lines
  * ([[FinderItems.onlyTags]]).
  */
object Finder:

  /** [[find]] with one reader, every read in turn. */
  def find[F[_]](
      reader: SiteReader[F],
      sensitive: Sensitive,
      options: FindOptions,
      now: Instant
  )(using m: MonadError[F]): F[SiteFindings] =
    find(Vector(reader), Parallel.sequential[F], sensitive, options, now)

  /** The findings of one wiki read through `readers`, one per worker of the wiki (each logged in as
    * the operator): the account-level reads on the first, each page's reads on the worker of its
    * page ([[Dealing]]), the workers' shares run through `parallel`. The findings are those one
    * reader gives. Every text read is also checked for near misses ([[NearMissReader]]), whose
    * count is `nearMisses`.
    */
  def find[F[_]](
      readers: Vector[SiteReader[F]],
      parallel: Parallel[F],
      sensitive: Sensitive,
      options: FindOptions,
      now: Instant
  )(using m: MonadError[F]): F[SiteFindings] =
    require(readers.nonEmpty, "at least one reader")
    val seen = NearMisses()
    val counted =
      readers.map(NearMissReader(_, sensitive.textMatcher, sensitive.metaMatcher, seen))
    m.map(findAll(counted, parallel, sensitive, options, now))(_.copy(nearMisses = seen.count))

  private def findAll[F[_]](
      readers: Vector[SiteReader[F]],
      parallel: Parallel[F],
      sensitive: Sensitive,
      options: FindOptions,
      now: Instant
  )(using m: MonadError[F]): F[SiteFindings] =
    val reader = readers.head
    val name = sensitive.name
    m.flatMap(reader.account(name)) { account =>
      m.flatMap(reader.abuseLog(name)) { abuse =>
        m.flatMap(seeds(reader, name)) { seeds =>
          m.flatMap(uploads(reader, seeds.by)) { uploaded =>
            val seedLogs = seeds.logs.flatMap(FinderItems(reader.site, sensitive).log)
            val nothing = SiteFindings(
              reader.site,
              account,
              FinderItems.merged(seedLogs),
              Vector.empty,
              Vector.empty,
              abuse,
              Vector.empty,
              windowStart = None,
              startedAt = now,
              uploads = uploaded
            )
            val start = (seeds.firstAction ++ options.since).minOption
            start match
              case None     => m.unit(nothing)
              case Some(t0) =>
                m.map(FinderRun(readers, parallel, sensitive, options, t0).run(seeds)) { found =>
                  nothing.copy(
                    findings = found.findings,
                    dirtyPages = found.dirtyPages,
                    titleHits = found.titleHits,
                    unreadable = found.unreadable,
                    windowStart = Some(t0)
                  )
                }
          }
        }
      }
    }

  /** The files of the account's upload log entries, oldest first, one per file: by the page the
    * entry was made for (`logpage`, which follows the file through moves), or for an entry without
    * one by its title, or else by the entry; each with its page id while that page exists (one read
    * of the ids).
    */
  private def uploads[F[_]](reader: SiteReader[F], by: Vector[Log])(using
      m: MonadError[F]
  ): F[Vector[FileUpload]] =
    val entries = by
      .filter(_.logType == "upload")
      .distinctBy(l =>
        l.pageId.map(Left(_)).getOrElse(Right(l.title.map((l.ns, _)).toLeft(l.logId)))
      )
    m.map(reader.existing(entries.flatMap(_.pageId))) { existing =>
      entries.map(l => FileUpload(l.logId, l.pageId.filter(existing)))
    }

  private def seeds[F[_]](reader: SiteReader[F], name: String)(using
      m: MonadError[F]
  ): F[Seeds] =
    m.flatMap(reader.contributions(name)) { contribs =>
      m.flatMap(reader.deletedContributions(name)) { deleted =>
        m.flatMap(reader.logsBy(name)) { by =>
          m.flatMap(reader.logsAbout("User:" + name)) { user =>
            m.map(reader.logsAbout("User talk:" + name)) { talk =>
              Seeds(contribs, deleted, by, (user ++ talk).distinctBy(_.logId))
            }
          }
        }
      }
    }

/** `by`: the account's log entries as performer; `about`: those about its user pages. */
private[oversight] final case class Seeds(
    contribs: Vector[Rev],
    deleted: Vector[ArchivedRev],
    by: Vector[Log],
    about: Vector[Log]
):
  def logs: Vector[Log] = (by ++ about).distinctBy(_.logId)

  /** The revision ids the account made, live and deleted. */
  def revIds: Set[Long] = (contribs.map(_.revId) ++ deleted.map(_.revId)).toSet

  /** The account's first action, account creation left out. */
  def firstAction: Option[Instant] =
    (contribs.map(_.timestamp) ++ deleted.map(_.timestamp) ++
      by.filter(_.logType != "newusers").map(_.timestamp)).minOption
