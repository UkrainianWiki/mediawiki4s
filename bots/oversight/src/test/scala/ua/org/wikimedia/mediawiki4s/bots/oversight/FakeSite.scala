package ua.org.wikimedia.mediawiki4s.bots.oversight

// An in-memory wiki is mutable state by design, kept in mutable collections: its records' flags and
// its id counters are vars of that state, not a style the engine's code may copy.
// scalafix:off DisableSyntax.var

import ua.org.wikimedia.mediawiki4s.bots.oversight.site.{
  ArchivedRev,
  Central,
  Change,
  CleanEdit,
  CleanKind,
  CleanResult,
  Diff,
  GlobalAccount,
  Hidden,
  ItemOutcome,
  ItemRef,
  Kind,
  LocalAccount,
  Log,
  Outcome,
  PageRef,
  Part,
  Rev,
  SiteReader,
  SiteWriter,
  Suppression
}
import ua.org.wikimedia.mediawiki4s.bots.oversight.text.Matcher
import java.time.Instant
import scala.collection.mutable
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.session.UserInfo
import ua.org.wikimedia.mediawiki4s.id.{AbuseLogId, LogId, PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** A write the fake received, whatever its outcome. */
enum FakeWrite:
  case Blocked(name: String, hideName: Boolean, reblock: Boolean, reason: String)
  case Suppressed(suppression: Suppression[?], reason: String)
  case Cleaned(edit: CleanEdit, summary: String)

final case class FakeLock(name: String, hide: Boolean, reason: String)

/** An in-memory wiki with the MediaWiki rules the engine relies on: the current revision's text
  * cannot be hidden, a name cannot be hidden over [[FakeSite.HideLimit]] edits, a hidden part is
  * seen only by a reader who may (`suppressrevision`, and `deletedtext` unless suppressed).
  *
  * Builder methods take the time of the event (`at`), so a scenario is deterministic. `edit`,
  * `delete` and `log` also append to the recent changes. The operator is `ExampleAdmin`.
  */
final class FakeSite(val site: Site):
  import FakeSite.*

  private final class RevRec(
      val pageId: PageId,
      val ns: Namespace,
      val title: String,
      val revId: RevisionId,
      val parentId: Option[RevisionId],
      val timestamp: Instant,
      val user: String,
      val comment: Option[String],
      val text: String,
      var hidden: Hidden
  )
  private final class LogRec(
      val logId: LogId,
      val logType: String,
      val action: String,
      val ns: Namespace,
      val title: Option[String],
      val user: String,
      val comment: Option[String],
      val params: Vector[String],
      val timestamp: Instant,
      var hidden: Hidden,
      val page: Option[PageId] = None
  )
  private final class UserRec(
      val id: UserId,
      var editCount: Long,
      var blocked: Boolean,
      var stopped: Boolean,
      var bot: Boolean = false
  )

  private val pages = mutable.LinkedHashMap.empty[String, PageId]
  private val live = mutable.ArrayBuffer.empty[RevRec]
  private val archive = mutable.ArrayBuffer.empty[RevRec]
  private val logs = mutable.ArrayBuffer.empty[LogRec]
  private val changes = mutable.ArrayBuffer.empty[Change]
  private val users = mutable.LinkedHashMap.empty[String, UserRec]

  /** The account a name is, under either spelling of it (`_` or a space). */
  private def userRec(name: UserName): Option[UserRec] =
    users.collectFirst { case (key, u) if UserName(key) == name => u }
  private val abuse = mutable.Map.empty[String, Vector[AbuseLogId]]
  private val rights = mutable.Set.empty[String]
  private val readCounts = mutable.Map.empty[String, Int].withDefaultValue(0)
  private val written = mutable.ArrayBuffer.empty[FakeWrite]
  private var nextRev = 100L
  private var nextPage = 1L
  private var nextLog = 1L
  private var nextUser = 1L
  private var latest = Instant.EPOCH
  private var oversighterCount = 1
  private var writesFrom = Instant.EPOCH
  private var batch = Int.MaxValue

  // ---- builders ----

  /** Saves `text` as `user`; creates the page when it is new. Returns the revision id. */
  def edit(
      title: String,
      user: String,
      text: String,
      comment: String,
      at: Instant,
      ns: Namespace = Namespace.Main
  ): RevisionId =
    val created = !pages.contains(title)
    val pid = pages.getOrElseUpdate(title, { nextPage += 1; PageId(nextPage - 1) })
    val parent = live.findLast(_.pageId == pid).map(_.revId)
    val rec = addRev(pid, ns, title, parent, at, user, Some(comment), text)
    users.getOrElseUpdate(user, newUser(0)).editCount += 1
    changes += Change(
      if created then "new" else "edit",
      ns,
      PageTitle(title),
      Some(pid),
      Some(rec.revId),
      parent,
      None,
      UserTarget.Actor.parse(user),
      Some(comment),
      Vector.empty,
      at
    )
    rec.revId

  /** Deletes the page: its revisions move to the archive and a log entry is made. */
  def delete(title: String, by: String, reason: String, at: Instant): LogId =
    val pid = pages.getOrElse(title, throw IllegalArgumentException(s"no page $title"))
    val moving = live.filter(_.pageId == pid)
    live --= moving
    archive ++= moving
    pages -= title
    changes.filterInPlace(_.pageId.forall(_ != pid))
    log(
      "delete",
      "delete",
      by,
      Some(title),
      at,
      ns = moving.headOption.fold(Namespace.Main)(_.ns),
      Some(reason)
    )

  /** Moves the page to `to` as `by`: a null revision under the new title, which becomes current,
    * and a move log entry. Returns the null revision's id.
    */
  def move(from: String, to: String, by: String, at: Instant): RevisionId =
    val pid = pages.getOrElse(from, throw IllegalArgumentException(s"no page $from"))
    val cur = live.findLast(_.pageId == pid).get
    pages -= from
    pages(to) = pid
    val rec = addRev(pid, cur.ns, to, Some(cur.revId), at, by, Some("moved"), cur.text)
    log("move", "move", by, Some(from), at, ns = cur.ns)
    rec.revId

  /** A log entry, also a recent change. Returns the log id. */
  def log(
      logType: String,
      action: String,
      user: String,
      title: Option[String],
      at: Instant,
      ns: Namespace = Namespace.Main,
      comment: Option[String] = None,
      params: Vector[String] = Vector.empty,
      hidden: Hidden = Hidden.Visible
  ): LogId =
    val id = LogId(nextLog)
    nextLog += 1
    latest = if at.isAfter(latest) then at else latest
    // The page the entry was made for (`logpage`): it stays with the page through moves.
    val page = title.flatMap(pages.get)
    logs += LogRec(id, logType, action, ns, title, user, comment, params, at, hidden, page)
    changes += Change(
      "log",
      ns,
      title.fold(PageTitle(""))(PageTitle(_)),
      None,
      None,
      None,
      Some(id),
      UserTarget.Actor.parse(user),
      comment,
      params,
      at,
      logType,
      action
    )
    id

  /** Sets which parts of a revision (live or archived) are hidden. */
  def revdel(revId: RevisionId, hidden: Hidden): Unit =
    (live ++ archive).find(_.revId == revId).getOrElse(missingRev(revId)).hidden = hidden

  /** Sets which parts of a log entry are hidden. */
  def revdelLog(logId: LogId, hidden: Hidden): Unit =
    logs.find(_.logId == logId).getOrElse(throw IllegalArgumentException("no log")).hidden = hidden

  /** The operator's rights (what `reader()` and `writer` may do). */
  def grant(newRights: String*): Unit = rights ++= newRights

  /** Registers an account with `editCount` edits made before the scenario. */
  def register(name: String, editCount: Long): Unit =
    users.getOrElseUpdate(name, newUser(0)).editCount = editCount

  /** A block placed before the run: one that stops the account (infinite, sitewide) or not. */
  def blockedBefore(name: String, stops: Boolean): Unit =
    val u = users.getOrElseUpdate(name, newUser(0))
    u.blocked = true
    u.stopped = stops

  /** What a global hide that succeeded leaves here (CentralAuth's local suppression): a block with
    * the name hidden, unless a block is already in force, which makes it fail and leaves the name
    * visible. Returns whether the name was hidden.
    */
  def globalHide(name: String): Boolean =
    val u = users.getOrElseUpdate(name, newUser(0))
    if u.blocked then false
    else
      u.blocked = true
      u.stopped = true
      val hide = (h: Hidden) => h.copy(user = true, suppressed = true)
      (live ++ archive).filter(_.user == name).foreach(r => r.hidden = hide(r.hidden))
      logs.filter(_.user == name).foreach(l => l.hidden = hide(l.hidden))
      true

  /** Puts the account in the group `bot`. */
  def bot(name: String): Unit = users.getOrElseUpdate(name, newUser(0)).bot = true

  /** An upload of the file `title` (a `File:` title) by `user`: the file page is created when it is
    * new (a revision in namespace 6), and an `upload` log entry is made (`overwrite` when the file
    * existed). Returns the log id.
    */
  def upload(title: String, user: String, at: Instant): LogId =
    val exists = pages.contains(title)
    if !exists then edit(title, user, "", "upload", at, ns = Namespace.File)
    log(
      "upload",
      if exists then "overwrite" else "upload",
      user,
      Some(title),
      at,
      ns = Namespace.File
    )

  /** The writer's revisions and log entries are made after `at` (the time a search started), and
    * after every event so far.
    */
  def writesAfter(at: Instant): Unit = writesFrom = at

  /** The window comes `n` rows a batch (the default: all in one). */
  def windowBatch(n: Int): Unit = batch = n

  /** The number of members of the `suppress` group. */
  def oversighters(n: Int): Unit = oversighterCount = n

  /** The AbuseFilter log entries (ids) of an account. */
  def abuseEntries(name: String, ids: Long*): Unit = abuse(name) = ids.toVector.map(AbuseLogId(_))

  // ---- inspection ----

  def pageId(title: String): PageId = pages.getOrElse(title, throw IllegalArgumentException(title))

  /** The raw text of the current revision of a page. */
  def text(title: String): Option[String] =
    pages.get(title).flatMap(pid => live.findLast(_.pageId == pid)).map(_.text)

  /** Every revision made at or after `at`, oldest first: its id, its text and what is hidden. */
  def savedSince(at: Instant): Vector[(RevisionId, String, Hidden)] =
    live.filterNot(_.timestamp.isBefore(at)).map(r => (r.revId, r.text, r.hidden)).toVector

  /** Every write received, in order. */
  def writes: Vector[FakeWrite] = written.toVector

  /** Reads of one method: calls, or revision ids for `content` and `revisions`. */
  def reads(method: String): Int = readCounts(method)

  def reader(anonymous: Boolean = false): SiteReader = View(anonymous)

  val writer: SiteWriter = Writer()

  // ---- internals ----

  private def missingRev(id: RevisionId) =
    throw IllegalArgumentException(s"no revision ${id.value}")

  /** The time of the writer's next revision or log entry. */
  private def writeTime: Instant =
    (if writesFrom.isAfter(latest) then writesFrom else latest).plusSeconds(1)
  private def newUser(count: Long): UserRec =
    nextUser += 1
    UserRec(UserId(nextUser - 1), count, blocked = false, stopped = false)

  private def addRev(
      pid: PageId,
      ns: Namespace,
      title: String,
      parent: Option[RevisionId],
      at: Instant,
      user: String,
      comment: Option[String],
      text: String
  ): RevRec =
    val rec =
      RevRec(pid, ns, title, RevisionId(nextRev), parent, at, user, comment, text, Hidden.Visible)
    nextRev += 1
    latest = if at.isAfter(latest) then at else latest
    live += rec
    rec

  private def isCurrent(r: RevRec): Boolean = live.findLast(_.pageId == r.pageId).contains(r)

  private def canSee(anonymous: Boolean, h: Hidden): Boolean =
    !(h.text || h.comment || h.user) ||
      (!anonymous && rights("suppressrevision") && (h.suppressed || rights("deletedtext")))

  private final class View(anonymous: Boolean) extends SiteReader:
    def site: Site = FakeSite.this.site

    private def count(method: String, n: Int = 1): Unit = readCounts(method) += n
    private def sees(h: Hidden) = canSee(anonymous, h)
    private def userOf(h: Hidden, u: String): Option[UserTarget.Actor] =
      if h.user && !sees(h) then None else UserTarget.Actor.parse(u)
    private def commentOf(h: Hidden, c: Option[String]): Option[String] =
      if h.comment && !sees(h) then None else c
    private def rev(r: RevRec): Rev =
      Rev(
        r.pageId,
        r.ns,
        PageTitle(r.title),
        r.revId,
        r.parentId,
        r.timestamp,
        userOf(r.hidden, r.user),
        commentOf(r.hidden, r.comment),
        r.hidden,
        isCurrent(r)
      )
    private def archived(r: RevRec): ArchivedRev =
      ArchivedRev(
        r.ns,
        PageTitle(r.title),
        r.revId,
        r.timestamp,
        userOf(r.hidden, r.user),
        commentOf(r.hidden, r.comment),
        if r.hidden.text && !sees(r.hidden) then None else Some(r.text),
        r.hidden
      )
    private def logEntry(l: LogRec): Log =
      val textSeen = !l.hidden.text || sees(l.hidden)
      Log(
        l.logId,
        l.logType,
        if textSeen then l.action else "",
        l.ns,
        if textSeen then l.title.map(PageTitle(_)) else None,
        userOf(l.hidden, l.user),
        commentOf(l.hidden, l.comment),
        if textSeen then l.params else Vector.empty,
        l.timestamp,
        l.hidden,
        if textSeen then l.page else None
      )
    private def seenText(r: RevRec): Option[String] =
      if r.hidden.text && !sees(r.hidden) then None else Some(r.text)

    def operator: UserInfo =
      count("operator")
      UserInfo(
        Option.when(!anonymous)(UserId(1)),
        if anonymous then UserTarget.Ip("192.0.2.1") else UserTarget.Name(UserName(OperatorName)),
        if anonymous || !rights("suppressrevision") then Set.empty else Set("suppress"),
        if anonymous then Set.empty else rights.toSet,
        Map.empty
      )
    def oversighters: Int =
      count("oversighters")
      oversighterCount
    def account(name: UserName): Option[LocalAccount] =
      count("account")
      userRec(name).map(u => LocalAccount(u.id, u.editCount, u.blocked, u.stopped))
    def contributions(name: UserName): Vector[Rev] =
      count("contributions")
      live
        .filter(r =>
          UserName(r.user) == name && sees(Hidden(false, false, r.hidden.user, r.hidden.suppressed))
        )
        .sortBy(_.timestamp)
        .map(rev)
        .toVector
    def deletedContributions(name: UserName): Vector[ArchivedRev] =
      count("deletedContributions")
      if anonymous then Vector.empty
      else
        archive
          .filter(r => UserName(r.user) == name && userSeen(r.hidden))
          .sortBy(_.timestamp)
          .map(archived)
          .toVector
    def deletedOf(ns: Namespace, title: PageTitle): Vector[ArchivedRev] =
      count("deletedOf")
      if anonymous then Vector.empty
      else
        archive
          .filter(r => r.ns == ns && r.title == title.value)
          .sortBy(_.timestamp)
          .map(archived)
          .toVector
    def logsBy(name: UserName): Vector[Log] =
      count("logsBy")
      logs
        .filter(l => UserName(l.user) == name && userSeen(l.hidden))
        .sortBy(_.timestamp)
        .map(logEntry)
        .toVector
    def logsAbout(title: PageTitle): Vector[Log] =
      count("logsAbout")
      logs
        .filter(l => l.title.contains(title.value) && (!l.hidden.text || sees(l.hidden)))
        .sortBy(_.timestamp)
        .map(logEntry)
        .toVector
    def window[S](since: Instant, zero: S)(step: (S, Vector[Change]) => S): S =
      count("window")
      val rows =
        changes.toVector.filter(!_.timestamp.isBefore(since)).sortBy(_.timestamp).map { c =>
          c.logId.flatMap(id => logs.find(_.logId == id)) match
            case Some(l) =>
              val e = logEntry(l)
              c.copy(
                title = e.title.getOrElse(PageTitle("")),
                user = e.user,
                comment = e.comment,
                logParams = e.params,
                logType = if e.action.isEmpty then "" else c.logType,
                logAction = e.action
              )
            case None =>
              val h = c.revId
                .flatMap(id => (live ++ archive).find(_.revId == id))
                .fold(Hidden.Visible)(_.hidden)
              c.copy(
                user = c.user.filter(_ => sees(h) || !h.user),
                comment = commentOf(h, c.comment)
              )
        }
      rows.grouped(batch).foldLeft(zero)(step)
    def history(pageId: PageId, since: Instant): Vector[Rev] =
      count("history")
      val all = live.filter(_.pageId == pageId).sortBy(_.timestamp).toVector
      val (before, after) = all.partition(_.timestamp.isBefore(since))
      (before.lastOption.toVector ++ after).map(rev)
    def revisions(revIds: Seq[RevisionId]): Vector[Rev] =
      count("revisions", revIds.size)
      revIds.flatMap(id => live.find(_.revId == id)).map(rev).toVector
    def content(revIds: Seq[RevisionId]): Map[RevisionId, Option[String]] =
      count("content", revIds.size)
      revIds
        .flatMap(id => (live ++ archive).find(_.revId == id))
        .map(r => r.revId -> seenText(r))
        .toMap
    def diff(from: RevisionId, to: RevisionId): Option[Diff] =
      count("diff")
      for
        a <- live.find(_.revId == from).flatMap(seenText)
        b <- live.find(_.revId == to).flatMap(seenText)
      yield
        val old = lines(a)
        val hs = hunks(old, lines(b))
        // As the wiki's diff: up to two unchanged lines before and after each change.
        val shown = hs.flatMap { h =>
          val end = h.start + h.removed.size
          ((h.start - 2).max(0) until h.start) ++ (end until (end + 2).min(old.size))
        }
        val context = shown.distinct.sorted.filterNot { i =>
          hs.exists(h => i >= h.start && i < h.start + h.removed.size)
        }
        Diff(hs.flatMap(_.removed), hs.flatMap(_.added), context.map(old).toVector)
    def backlinks(title: PageTitle): Vector[PageRef] =
      count("backlinks")
      currentPages
        .filter(r =>
          r.text.contains(s"[[${title.value}]]") || r.text.contains(s"[[${title.value}|")
        )
        .map(ref)
        .toVector
    def subpages(ns: Namespace, prefix: PageTitle): Vector[PageRef] =
      count("subpages")
      currentPages
        .filter(r => r.ns == ns && r.title.startsWith(prefix.value + "/"))
        .map(ref)
        .toVector
    def search(query: String): Vector[PageRef] =
      count("search")
      currentPages.filter(_.text.toLowerCase.contains(query.toLowerCase)).map(ref).toVector
    def abuseLog(name: UserName): Vector[AbuseLogId] =
      count("abuseLog")
      abuse.getOrElse(name.value, Vector.empty)
    def bots(names: Seq[UserName]): Set[UserName] =
      count("bots")
      names.filter(n => userRec(n).exists(_.bot)).toSet
    def existing(pageIds: Seq[PageId]): Set[PageId] =
      count("existing")
      pageIds.filter(FakeSite.this.pages.values.toSet).toSet
    def pages(titles: Seq[PageTitle]): Vector[PageRef] =
      count("pages")
      titles.distinct
        .map(_.value)
        .flatMap(FakeSite.this.pages.get)
        .flatMap { pid =>
          live.findLast(_.pageId == pid).map(ref)
        }
        .toVector

    private def userSeen(h: Hidden): Boolean = !h.user || sees(h)
    private def currentPages: Vector[RevRec] =
      FakeSite.this.pages.values.toVector.flatMap(pid => live.findLast(_.pageId == pid))
    private def ref(r: RevRec): PageRef = PageRef(r.pageId, r.ns, PageTitle(r.title))

  private final class Writer extends SiteWriter:
    def site: Site = FakeSite.this.site

    def block(name: UserName, hideName: Boolean, reblock: Boolean, reason: String): Outcome =
      written += FakeWrite.Blocked(name.value, hideName, reblock, reason)
      userRec(name) match
        case None                                           => Outcome.Refused("nosuchuser")
        case Some(u) if u.blocked && !reblock               => Outcome.Refused("alreadyblocked")
        case Some(u) if hideName && u.editCount > HideLimit => Outcome.Refused("ipb_hide_invalid")
        case Some(u)                                        =>
          u.blocked = true
          u.stopped = true
          if hideName then
            val hide = (h: Hidden) => h.copy(user = true, suppressed = true)
            (live ++ archive)
              .filter(r => UserName(r.user) == name)
              .foreach(r => r.hidden = hide(r.hidden))
            logs.filter(l => UserName(l.user) == name).foreach(l => l.hidden = hide(l.hidden))
          val action = if reblock then "reblock" else "block"
          log(
            "block",
            action,
            OperatorName,
            Some(s"User:${name.value}"),
            writeTime,
            ns = Namespace.User,
            Some(reason)
          )
          Outcome.Done

    def blockEntry(name: UserName): Option[LogId] =
      logs
        .findLast(l =>
          l.logType == "block" && l.title.contains(s"User:${name.value}") && l.user == OperatorName
        )
        .map(_.logId)

    def suppress(s: Suppression[?], reason: String): Vector[ItemOutcome] =
      written += FakeWrite.Suppressed(s, reason)
      s.ids.map { id =>
        val (pid, outcome) = s.kind match
          case Kind.Logging =>
            (
              None,
              logs.find(_.logId == id).fold(Outcome.Refused("nosuchlogid"): Outcome) { l =>
                guarded(l.hidden = merged(l.hidden, s.hide, logEntry = true))
              }
            )
          case other =>
            val pool = if other == Kind.Revision then live else archive
            pool.find(_.revId == id) match
              case None    => (None, Outcome.Refused("nosuchrevid"))
              case Some(r) =>
                val res =
                  if !rights("suppressrevision") then Outcome.Refused("permissiondenied")
                  else if other == Kind.Revision && s.hide(Part.Text) && isCurrent(r) then
                    Outcome.Refused("revdelete-hide-current")
                  else
                    r.hidden = merged(r.hidden, s.hide, logEntry = false)
                    Outcome.Done
                (Some(r.pageId).filter(_ => other == Kind.Revision), res)
        ItemOutcome(ItemRef(site, s.kind, id, pid, s.target), outcome)
      }

    private def guarded(action: => Unit): Outcome =
      if !rights("suppressrevision") then Outcome.Refused("permissiondenied")
      else
        action
        Outcome.Done

    private def merged(h: Hidden, parts: Set[Part], logEntry: Boolean): Hidden =
      Hidden(
        h.text || parts(Part.Text) || (logEntry && parts(Part.Target)),
        h.comment || parts(Part.Summary),
        h.user || parts(Part.Author),
        suppressed = true
      )

    /** As [[WikiSiteWriter.clean]]: a restore or a redaction saves one revision; an undo saves one
      * revision per undo (newest first; one the wiki refuses with `nosuchrevid` or `undofailure` is
      * passed over), then the redaction of what still matches.
      */
    def clean(edit: CleanEdit, summary: String, matcher: Matcher): CleanResult =
      written += FakeWrite.Cleaned(edit, summary)
      val pageTitle = pages.collectFirst { case (t, id) if id == edit.pageId => t }
      def current = live.findLast(_.pageId == edit.pageId)
      pageTitle.flatMap(_ => current) match
        case None => CleanResult(Outcome.Refused("missingtitle"))
        // as WikiSiteWriter: a redaction (also after undos) reads the page and refuses a move
        case Some(_) if !restores(edit) && !pageTitle.contains(edit.title.value) =>
          CleanResult(Outcome.Refused("moved"))
        case Some(cur) =>
          val saved = mutable.ArrayBuffer.empty[RevisionId]
          def save(text: String): Unit =
            val c = current.get
            if text != c.text then saved += saveRev(c, text, summary)
          val outcome: Outcome = edit.kind match
            case CleanKind.Redact =>
              save(matcher.redact(cur.text))
              if saved.isEmpty then Outcome.Refused("nochange") else Outcome.Done
            case CleanKind.Restore(id) =>
              live.find(_.revId == id) match
                case None                          => Outcome.Refused("nosuchrevid")
                case Some(r) if r.text == cur.text => Outcome.Refused("nochange")
                case Some(r)                       =>
                  save(r.text)
                  Outcome.Done
            case CleanKind.Undo(ids) =>
              ids.distinct.sorted.reverse.foreach { id =>
                undo(current.get.text, Vector(id)).foreach(save)
              }
              save(matcher.redact(current.get.text))
              if saved.isEmpty then Outcome.Refused("nochange") else Outcome.Done
          val carrying = saved.toVector.dropRight(1).filter { id =>
            live.find(_.revId == id).forall(r => matcher.matches(r.text))
          }
          CleanResult(outcome, saved.toVector, carrying)

    /** A revision of the operator's over `cur`'s page, also a recent change. */
    private def saveRev(cur: RevRec, text: String, summary: String): RevisionId =
      val at = writeTime
      val r = addRev(
        cur.pageId,
        cur.ns,
        cur.title,
        Some(cur.revId),
        at,
        OperatorName,
        Some(summary),
        text
      )
      changes += Change(
        "edit",
        cur.ns,
        PageTitle(cur.title),
        Some(cur.pageId),
        Some(r.revId),
        Some(cur.revId),
        None,
        UserTarget.Actor.parse(OperatorName),
        Some(summary),
        Vector.empty,
        at
      )
      r.revId

    private def restores(edit: CleanEdit): Boolean = edit.kind match
      case CleanKind.Restore(_) => true
      case _                    => false

    private def undo(current: String, ids: Vector[RevisionId]): Either[String, String] =
      val revs = ids.map(id => live.find(_.revId == id))
      if revs.exists(_.isEmpty) then Left("nosuchrevid")
      else
        revs.flatten
          .sortBy(_.timestamp)
          .reverse
          .foldLeft[Either[String, Vector[String]]](
            Right(lines(current))
          ) { (acc, r) =>
            acc.flatMap { cur =>
              val parent = r.parentId
                .flatMap(p => live.find(_.revId == p))
                .fold(Vector.empty[String])(p => lines(p.text))
              revert(cur, parent, hunks(parent, lines(r.text)))
            }
          }
          .map(_.mkString("\n"))

    private def revert(
        cur: Vector[String],
        parent: Vector[String],
        hs: Vector[Hunk]
    ): Either[String, Vector[String]] =
      hs.reverse.foldLeft[Either[String, Vector[String]]](Right(cur)) { (acc, h) =>
        acc.flatMap { c =>
          if h.added.nonEmpty then
            val i = c.indexOfSlice(h.added)
            if i < 0 then Left("undofailure") else Right(c.patch(i, h.removed, h.added.size))
          else if h.start == 0 then Right(h.removed ++ c)
          else
            val i = c.indexOf(parent(h.start - 1))
            if i < 0 then Left("undofailure") else Right(c.patch(i + 1, h.removed, 0))
        }
      }

object FakeSite:
  /** MediaWiki's limit of edits above which a name cannot be hidden. */
  val HideLimit = 1000L
  val OperatorName = "ExampleAdmin"

  /** A change of a line diff: `removed` lines of the old text at `start` became `added`. */
  final case class Hunk(start: Int, removed: Vector[String], added: Vector[String])

  def lines(s: String): Vector[String] =
    if s.isEmpty then Vector.empty else s.split("\n", -1).toVector

  /** The hunks of an LCS line diff. */
  def hunks(a: Vector[String], b: Vector[String]): Vector[Hunk] =
    val n = a.size
    val m = b.size
    val l = Array.ofDim[Int](n + 1, m + 1)
    for i <- n - 1 to 0 by -1; j <- m - 1 to 0 by -1 do
      l(i)(j) = if a(i) == b(j) then l(i + 1)(j + 1) + 1 else math.max(l(i + 1)(j), l(i)(j + 1))
    val out = Vector.newBuilder[Hunk]
    var start = -1
    var rem = Vector.empty[String]
    var add = Vector.empty[String]
    def flush(): Unit =
      if start >= 0 then out += Hunk(start, rem, add)
      start = -1
      rem = Vector.empty
      add = Vector.empty
    var i = 0
    var j = 0
    while i < n || j < m do
      if i < n && j < m && a(i) == b(j) then
        flush()
        i += 1
        j += 1
      else
        if start < 0 then start = i
        if i < n && (j == m || l(i + 1)(j) >= l(i)(j + 1)) then
          rem :+= a(i)
          i += 1
        else
          add :+= b(j)
          j += 1
    flush()
    out.result()

/** An in-memory CentralAuth: global accounts, the operator's global rights and the locks asked. */
final class FakeCentral extends Central:
  private final class Rec(
      var locked: Boolean,
      var hidden: Boolean,
      val editCount: Long,
      val attached: Vector[Site],
      val unattached: Vector[Site],
      val unplaced: Vector[String]
  )
  private val accounts = mutable.LinkedHashMap.empty[String, Rec]
  private val granted = mutable.Set.empty[String]
  private val asked = mutable.ArrayBuffer.empty[FakeLock]
  private var refusal = Option.empty[String]

  def register(
      name: String,
      editCount: Long,
      attached: Vector[Site] = Vector.empty,
      unattached: Vector[Site] = Vector.empty,
      unplaced: Vector[String] = Vector.empty
  ): Unit = accounts(name) = Rec(false, false, editCount, attached, unattached, unplaced)

  def grant(newRights: String*): Unit = granted ++= newRights

  /** Every later lock is refused with `code` and changes nothing. */
  def refuseLocks(code: String): Unit = refusal = Some(code)

  /** The account is already locked and hidden, as by an earlier run. */
  def hidden(name: String): Unit =
    accounts(name).locked = true
    accounts(name).hidden = true

  /** Every lock asked, in order, whatever its outcome. */
  def locks: Vector[FakeLock] = asked.toVector

  def account(name: UserName): Option[GlobalAccount] =
    accounts
      .get(name.value)
      .map(r =>
        GlobalAccount(r.locked, r.editCount, r.attached, r.unattached, r.unplaced, r.hidden)
      )
  def rights: Set[String] = granted.toSet
  def lock(name: UserName, hide: Boolean, reason: String): Outcome =
    asked += FakeLock(name.value, hide, reason)
    accounts.get(name.value) match
      case _ if refusal.isDefined                              => Outcome.Refused(refusal.get)
      case None                                                => Outcome.Refused("nosuchuser")
      case Some(r) if hide && r.editCount > FakeSite.HideLimit =>
        Outcome.Refused("centralauth-admin-too-many-edits")
      case Some(r) =>
        r.locked = true
        r.hidden = r.hidden || hide
        Outcome.Done
