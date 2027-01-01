package ua.org.wikimedia.mediawiki4s.bots.oversight.site

import java.time.Instant

import scala.annotation.tailrec
import scala.util.Try
import scala.util.matching.Regex

import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.{Continuation, Pager}
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.id.{AbuseLogId, PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.model.{PageRevisions, UserLookup}
import ua.org.wikimedia.mediawiki4s.modules.*
import ua.org.wikimedia.mediawiki4s.query.{Fields, Gate, PageResult}
import ua.org.wikimedia.mediawiki4s.session.{UserGroup, UserInfo}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, Title, TitleText}
import ua.org.wikimedia.mediawiki4s.user.UserName
import ua.org.wikimedia.mediawiki4s.wikimedia.AbuseLog
import ua.org.wikimedia.mediawiki4s.{ApiError, Wiki}

/** The [[SiteReader]] of one wiki, each method one binding of the library, every list read to its
  * end. What the reader may not see reads as the library gives it: a hidden part is `None` and its
  * flag is set in [[Hidden]].
  */
final class WikiSiteReader(val site: Site, wiki: Wiki[Identity]) extends SiteReader:
  import WikiSiteReader.*

  def operator: UserInfo = wiki.session.userInfo

  /** The members of the group `suppress`, as `list=allusers` selects them. */
  private val Suppressors = AllUsersParams.Groups.In(Seq(AllUsersParams.Group.Suppress))

  /** Members of the group `suppress`, counted from `list=allusers`. */
  def oversighters: Int =
    wiki
      .pager(AllUsers(AllUsers.identity, AllUsersParams().groups(Suppressors)))
      .all
      .size

  /** `blocked`: a block is in force (`list=users` reports only those), partial, finite or infinite;
    * `stopped`: that block stops the account for good, infinite and sitewide.
    */
  def account(name: UserName): Option[LocalAccount] =
    wiki
      .pager(Users.byNames(Seq(name), AccountFields))
      .all
      .collectFirst { case UserLookup.Found(u) =>
        val stops = u.block.exists(b => Infinite(b.expiry)) && !u.blockpartial
        LocalAccount(u.userid, u.editcount, u.block.isDefined, stops)
      }

  def contributions(name: UserName): Vector[Rev] =
    val params =
      UserContribsParams(UserContribsParams.By.Users(Seq(name))).dir(UserContribsParams.Dir.Newer)
    wiki
      .pager(UserContribs(ContribFields, params))
      .all
      .map { r =>
        Rev(
          r.pageid,
          r.ns,
          r.title,
          r.revid,
          r.parentid,
          r.timestamp,
          Some(r.user), // a row whose user this reader may not see is not sent at all
          r.comment,
          Hidden(r.texthidden, r.commenthidden, r.userhidden, r.suppressed),
          r.top
        )
      }

  def deletedContributions(name: UserName): Vector[ArchivedRev] =
    deleted(AllDeletedRevisionsParams().user(name))

  /** `title` is prefixed; the namespace's name is cut off for `adrfrom` and `adrto`. */
  def deletedOf(ns: Namespace, title: PageTitle): Vector[ArchivedRev] =
    val bare = unprefixed(ns, title)
    deleted(AllDeletedRevisionsParams().namespace(ns).from(bare).to(bare))

  def logsBy(name: UserName): Vector[Log] = logs(LogEventsParams().user(name))

  def logsAbout(title: PageTitle): Vector[Log] =
    logs(LogEventsParams().page(LogEventsParams.Page.Title(title)))

  /** Every change since `since`, folded one answer at a time; a log entry's action hidden from this
    * reader reads with no title, page, log id, type, action or parameters. Recent changes keep only
    * the last `$wgRCMaxAge` (30 days on Wikimedia): when their oldest row is later than `since`, or
    * there is none, the window is read instead from every revision since then (`list=allrevisions`,
    * `new` for a page creation, else `edit`, each answer's rows in time order), then every log
    * entry (`list=logevents`); deleted revisions are in neither. The oldest row is read again after
    * the recent changes: when it is then later than `since` (rows expired during the read), the
    * window is folded again from `zero` the other way. A read that fails fails the window: it is
    * never shorter than asked. Nothing of the window is held beyond one answer and the state.
    */
  def window[S](since: Instant, zero: S)(step: (S, Vector[Change]) => S): S =
    val oldest = RecentChanges(
      RecentChanges.timestamp,
      RecentChangesParams().dir(RecentChangesParams.Dir.Newer).limit(1)
    )
    def reaches =
      wiki.pager(oldest).take(1).headOption.exists(!_.timestamp.isAfter(since))
    if !reaches then fromHistory(since, zero)(step)
    else
      val folded = recentChanges(since, zero)(step)
      // Rows expire from the oldest: when the oldest is still at or before `since` after the read,
      // none of the window expired during it.
      if reaches then folded else fromHistory(since, zero)(step)

  /** `pager`'s answers folded into `zero` by `step`, one at a time, each read only once the step of
    * the one before has ended.
    */
  private def fold[A, S](pager: Pager[Identity, A], zero: S)(step: (S, Vector[A]) => S): S =
    @tailrec
    def from(continuation: Option[Continuation], state: S): S =
      val batch = pager.step(continuation)
      val next = step(state, batch.items)
      batch.next match
        case Some(c) => from(Some(c), next)
        case None    => next
    from(None, zero)

  private def fromHistory[S](since: Instant, zero: S)(step: (S, Vector[Change]) => S): S =
    val params = AllRevisionsParams().start(since).dir(AllRevisionsParams.Dir.Newer)
    val revisions = wiki.pager(AllRevisions(AllRevFields, params)).map { page =>
      page.revisions.map { r =>
        val kind = if r.parentid.isEmpty then ChangeKinds.New else ChangeKinds.Edit
        Change(
          kind,
          page.ns,
          page.title,
          Some(page.pageId),
          Some(r.revid),
          r.parentid,
          None,
          r.user,
          r.comment,
          Vector.empty,
          r.timestamp
        )
      }
    }
    val logs = wiki.pager(
      LogEvents(LogEvents.default, LogEventsParams().start(since).dir(LogEventsParams.Dir.Newer))
    )
    val edits = fold(revisions, zero) { (state, pages) =>
      step(state, pages.flatten.sortBy(c => (c.timestamp, c.revId)))
    }
    fold(logs, edits) { (state, entries) =>
      step(
        state,
        entries.map { l =>
          Change(
            ChangeKinds.Log,
            l.ns.getOrElse(Namespace.Main),
            l.title.getOrElse(HiddenTitle),
            l.pageid,
            None,
            None,
            Some(l.logid),
            l.user,
            l.comment,
            l.params.fold(Vector.empty[String])(strings),
            l.timestamp,
            l.logtype,
            l.action
          )
        }
      )
    }

  private def recentChanges[S](since: Instant, zero: S)(
      step: (S, Vector[Change]) => S
  ): S =
    val params = RecentChangesParams().start(since).dir(RecentChangesParams.Dir.Newer)
    fold(wiki.pager(RecentChanges(ChangeFields, params)), zero) { (state, rows) =>
      step(
        state,
        rows.map { c =>
          Change(
            c.changetype.wire,
            c.ns.getOrElse(Namespace.Main),
            c.title.getOrElse(HiddenTitle),
            c.pageid,
            c.revid,
            c.old_revid,
            c.logid,
            c.user,
            c.comment,
            c.logparams.fold(Vector.empty[String])(strings),
            c.timestamp,
            c.logtype.getOrElse(""),
            c.logaction.getOrElse("")
          )
        }
      )
    }

  /** The revision at or before `since` (one request, `rvdir=older`, `rvlimit=1`), then every later
    * one, oldest first; the last is the page's current revision.
    */
  def history(pageId: PageId, since: Instant): Vector[Rev] =
    val before =
      RevisionsParams()
        .dir(RevisionsParams.Dir.Older)
        .start(RevisionsParams.Start.At(since))
        .limit(1)
    val after =
      RevisionsParams().dir(RevisionsParams.Dir.Newer).start(RevisionsParams.Start.At(since))
    val first = wiki.pager(Revisions.historyWithPageById(pageId, RevFields, before)).take(1)
    val rest = wiki.pager(Revisions.historyWithPageById(pageId, RevFields, after)).all
    val all = (first ++ rest).flatMap(onPage).distinctBy(_.row.revid).toVector
    all.zipWithIndex.map { (row, i) =>
      rev(pageId, row.ns, row.title, row.row, current = i == all.size - 1)
    }

  def revisions(revIds: Seq[RevisionId]): Vector[Rev] =
    if revIds.isEmpty then Vector.empty
    else
      wiki.query.revIds(revIds).prop(Revisions(RevFields)).prop(Info()).pages.all.flatMap {
        case PageResult.Found(pageId, ns, title, props, _) =>
          props.revisions
            .map(r => rev(pageId, ns, title, r, props.info.lastrevid == r.revid))
        case _ => Vector.empty
      }

  def content(revIds: Seq[RevisionId]): Map[RevisionId, Option[String]] =
    if revIds.isEmpty then Map.empty
    else
      wiki.query
        .revIds(revIds)
        .prop(Revisions(ContentFields))
        .pages
        .all
        .flatMap {
          case PageResult.Found(_, _, _, props, _) => props.revisions.map(r => r.revid -> r.content)
          case _                                   => Vector.empty
        }
        .toMap

  /** `None` when the server cannot show the diff to this reader: a side hidden from it
    * (`missingcontent`), a side it could not load (`CompareError.IncompleteDiff`), a side gone from
    * where the wiki looks (`nosuchrevid`: deleted while the search reads), or no right to read;
    * never an empty or partial diff in those cases.
    */
  def diff(from: RevisionId, to: RevisionId): Option[Diff] =
    try Option(changedLines(wiki.call(Compare.revisions(from, to, Compare.diff)).body))
    catch
      case ApiError(code, _, _, _, _) if Unseen(code) => None
      case _: CompareError.IncompleteDiff             => None

  def backlinks(title: PageTitle): Vector[PageRef] =
    wiki.pager(Backlinks(title)).all.map(b => PageRef(b.pageId, b.ns, b.title))

  /** The subpages of `prefix`, a prefixed title in namespace `ns`. */
  def subpages(ns: Namespace, prefix: PageTitle): Vector[PageRef] =
    val params = AllPagesParams().namespace(ns).prefix(unprefixed(ns, prefix).value + "/")
    wiki.pager(AllPages(params)).all.map(p => PageRef(p.pageId, p.ns, p.title))

  /** The pages that hold `query` as a phrase (quoted, its own quotes escaped), in every namespace.
    * Sent as a POST (`ApiRequest.post`), so the query, which may be a sensitive string, is in no
    * URL and no server's access log, with `srprop` empty, so no snippet of the text comes back.
    * Fails with [[WikiSiteReader.IncompleteRead]] when the server truncated an answer or stopped
    * short of the total it counted (CirrusSearch stops at an offset of 10,000): never a shorter
    * list.
    */
  def search(query: String): Vector[PageRef] =
    val params =
      SearchParams(phrase(query)).namespaceAll().info(SearchParams.Info.Totalhits)
    val answers = wiki.pager(Search.answers(Search.page, params).posted).all
    val rows = answers.flatMap(_.hits)
    val total = answers.headOption.flatMap(_.totalHits)
    if answers.exists(_.truncated) then
      throw IncompleteRead("search: the server truncated an answer")
    else if total.exists(_ > rows.size) then
      throw IncompleteRead(s"search: ${rows.size} of ${total.getOrElse(0L)} pages read")
    else rows.map(p => PageRef(p.pageid, p.ns, p.title))

  /** The ids of the account's AbuseFilter log entries (the Wikimedia pack's `AbuseLog`); a wiki
    * without AbuseFilter has none.
    */
  def abuseLog(name: UserName): Vector[AbuseLogId] =
    try wiki.pager(AbuseLog.byUser(name, AbuseLog.ids)).all.map(_.id)
    catch case _: ModuleUnavailable => Vector.empty

  /** `list=users` with `usprop=groups`, as many names a request as the session may send; the names
    * are given back as asked.
    */
  def bots(names: Seq[UserName]): Set[UserName] =
    val chunks = names.distinct.grouped(wiki.multiValueLimit).toVector
    val named = chunks.flatMap { chunk =>
      wiki
        .pager(Users.byNames(chunk, Users.identity ++ Users.groups))
        .all
        .collect {
          case UserLookup.Found(u) if u.groups.contains(UserGroup.Bot.wire) => u.name
        }
    }.toSet
    names.filter(named).toSet

  /** The query engine's page set of `titles`, without a prop: the pages it finds. */
  def pages(titles: Seq[PageTitle]): Vector[PageRef] =
    if titles.isEmpty then Vector.empty
    else
      wiki.query
        .titles(titles.distinct)
        .pages
        .all
        .collect { case PageResult.Found(id, ns, title, _, _) =>
          PageRef(id, ns, title)
        }

  /** The query engine's page set of `pageIds` (split by the multi-value limit), without a prop: the
    * ids it finds.
    */
  def existing(pageIds: Seq[PageId]): Set[PageId] =
    if pageIds.isEmpty then Set.empty
    else
      wiki.query
        .pageIds(pageIds.distinct)
        .pages
        .all
        .collect { case PageResult.Found(id, _, _, _, _) =>
          id
        }
        .toSet

  private def deleted(params: AllDeletedRevisionsParams): Vector[ArchivedRev] =
    val list = AllDeletedRevisions(ArchiveFields, params)
    wiki
      .pager(list)
      .all
      .flatMap { page =>
        page.revisions.map { r =>
          ArchivedRev(
            page.ns,
            page.title,
            r.revid,
            r.timestamp,
            r.user,
            r.comment,
            r.content,
            Hidden(r.texthidden, r.commenthidden, r.userhidden, r.suppressed)
          )
        }
      }
      .sortBy(r => (r.timestamp, r.revId))

  private def logRows(params: LogEventsParams) =
    wiki.pager(LogEvents(LogEvents.default, params.dir(LogEventsParams.Dir.Newer))).all

  private def logs(params: LogEventsParams): Vector[Log] =
    logRows(params).map { l =>
      Log(
        l.logid,
        l.logtype,
        l.action,
        l.ns.getOrElse(Namespace.Main),
        l.title,
        l.user,
        l.comment,
        l.params.fold(Vector.empty[String])(strings),
        l.timestamp,
        Hidden(l.actionhidden, l.commenthidden, l.userhidden, l.suppressed),
        l.logpage
      )
    }

object WikiSiteReader:

  /** A read the server answered only in part; its message names the read and counts, never a
    * string.
    */
  final class IncompleteRead(what: String) extends Exception(what)

  /** The warning of an answer cut at the server's size limit (`ApiResult`). */
  /** How the API writes an expiry that never comes (`ApiResult::formatExpiry`, `infinite`), with
    * the other spellings MediaWiki accepts.
    */
  private val Infinite: Set[String] = Set("infinite", "infinity", "indefinite", "never")

  /** `query` as a phrase: in double quotes, its own double quotes escaped. */
  private[oversight] def phrase(query: String): String =
    "\"" + query.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

  /** The codes with which `compare` refuses to show a side to this reader. */
  private val Unseen: Set[String] =
    Set("missingcontent", "nosuchrevid", "permissiondenied", "readapidenied")

  /** `blockpartial` is sent with every block (`ApiBlockInfoTrait::getBlockDetails`, MediaWiki 1.43
    * to 1.47, where it calls `ApiBlockInfoHelper::getBlockDetails`); `Users.block` does not read
    * it.
    */
  private val AccountFields = Users.identity ++ Users.editcount ++ Users.block ++
    Fields.flag("blockpartial", Gate.anyOf("blockinfo"))

  /** `ApiQueryUserContribs::extractRowInfo` (MediaWiki 1.43 to 1.47) sends `texthidden` and
    * `userhidden` whatever `ucprop` says, `commenthidden` with `comment`, and `suppressed` when one
    * of those it sent is set and the revision is restricted; `UserContribs` offers only
    * `commenthidden`.
    */
  private val ContribHidden =
    Fields.flag("texthidden", Gate.Always) ++ Fields.flag("userhidden", Gate.Always) ++
      Fields.flag("suppressed", Gate.anyOf("comment"))

  private val ContribFields = UserContribs.user ++ UserContribs.ids ++ UserContribs.title ++
    UserContribs.timestamp ++ UserContribs.flags ++ UserContribs.comment ++ ContribHidden

  /** A revision's parts and their flags; `sha1hidden` tells a hidden text without the content, and
    * `suppressed` covers every part, since `user`, `comment` and `sha1` are all asked for.
    */
  private val RevFields = Revisions.ids ++ Revisions.timestamp ++ Revisions.user ++
    Revisions.userhidden ++ Revisions.comment ++ Revisions.commenthidden ++ Revisions.sha1hidden ++
    Revisions.suppressed

  private val AllRevFields = Revisions.ids ++ Revisions.timestamp ++ Revisions.user ++
    Revisions.comment

  private val ContentFields =
    Revisions.ids ++ Revisions.content ++ Revisions.texthidden ++ Revisions.suppressed

  private val ArchiveFields = Revisions.ids ++ Revisions.timestamp ++ Revisions.user ++
    Revisions.userhidden ++ Revisions.comment ++ Revisions.commenthidden ++ Revisions.content ++
    Revisions.texthidden ++ Revisions.suppressed

  private val ChangeFields = RecentChanges.changetype ++ RecentChanges.title ++ RecentChanges.ids ++
    RecentChanges.user ++ RecentChanges.comment ++ RecentChanges.loginfo ++
    RecentChanges.timestamp ++ RecentChanges.visibility

  private def rev(
      pageId: PageId,
      ns: Namespace,
      title: PageTitle,
      r: RevFields.Row,
      current: Boolean
  ): Rev =
    Rev(
      pageId,
      ns,
      title,
      r.revid,
      r.parentid,
      r.timestamp,
      r.user,
      r.comment,
      Hidden(r.sha1hidden, r.commenthidden, r.userhidden, r.suppressed),
      current
    )

  /** The title of a row whose target is hidden from the reader. */
  private val HiddenTitle = PageTitle("")

  /** A history's row with the namespace and title of the page it belongs to. */
  private final case class OnPage[A](ns: Namespace, title: PageTitle, row: A)

  /** A history's rows with the namespace and title of the page they belong to. */
  private def onPage[A](page: PageRevisions[A]): Vector[OnPage[A]] =
    page.revisions.map(OnPage(page.ns, page.title, _))

  /** A prefixed title without its namespace's prefix. */
  private[oversight] def unprefixed(ns: Namespace, title: PageTitle): TitleText =
    Title.fromPrefixed(ns, title.value).text

  /** Every string in a log entry's parameters, depth first. */
  private[oversight] def strings(value: ujson.Value): Vector[String] =
    value match
      case ujson.Str(s)   => Vector(s)
      case ujson.Arr(vs)  => vs.toVector.flatMap(strings)
      case ujson.Obj(kvs) => kvs.values.toVector.flatMap(strings)
      case _              => Vector.empty

  private val Cell = "(?s)<td\\b(?<attributes>[^>]*)>(?<text>.*?)</td>".r
  private val ClassAttr = "\\bclass\\s*=\\s*\"(?<classes>[^\"]*)\"".r
  private val Tag = "(?s)<[^>]*>".r

  /** A diff table cell: its attributes and its HTML. */
  private final case class CellText(attributes: String, text: String)
  private val Entity = "&(?<name>#[0-9]+|#[xX][0-9a-fA-F]+|[A-Za-z]+);".r
  private val HexPrefixes = Vector("#x", "#X")
  private val DecimalPrefix = "#"

  /** The changed lines of a diff's HTML table rows (`action=compare`, `prop=diff`): the text of
    * each `diff-deletedline` cell is a removed line, of each `diff-addedline` cell an added one and
    * of each `diff-context` cell of the old side (`diff-side-added` left out, so a line is taken
    * once) a context line, tags removed and entities decoded (an empty cell is an empty line). Line
    * numbers and empty sides are left out.
    */
  private[oversight] def changedLines(html: String): Diff =
    // A name is read from a match only while the matcher stands on it, so each cell is read
    // before the iterator moves on.
    val read = Cell.findAllMatchIn(html).map(m => CellText(m.group("attributes"), m.group("text")))
    val cells = read.toVector.flatMap { cell =>
      val classes = ClassAttr
        .findFirstMatchIn(cell.attributes)
        .fold(Set.empty[String])(
          _.group("classes").split("\\s+").toSet
        )
      val text = decode(Tag.replaceAllIn(cell.text, ""))
      if classes("diff-deletedline") then Some(DiffLine.Removed(text))
      else if classes("diff-addedline") then Some(DiffLine.Added(text))
      else if classes("diff-context") && !classes("diff-side-added") then
        Some(DiffLine.Context(text))
      else None
    }
    Diff(
      cells.collect { case DiffLine.Removed(t) => t },
      cells.collect { case DiffLine.Added(t) => t },
      cells.collect { case DiffLine.Context(t) => t }
    )

  /** One line of a diff's table. */
  private enum DiffLine:
    case Removed(text: String)
    case Added(text: String)
    case Context(text: String)

  private val Hexadecimal = 16
  private val Decimal = 10

  private val Named: Map[String, String] =
    Map("amp" -> "&", "lt" -> "<", "gt" -> ">", "quot" -> "\"", "apos" -> "'", "nbsp" -> "\u00a0")

  private def decode(text: String): String =
    Entity.replaceAllIn(
      text,
      m =>
        val e = m.group("name")
        val number = HexPrefixes.find(e.startsWith) match
          case Some(prefix)                        => Some(e.drop(prefix.length) -> Hexadecimal)
          case None if e.startsWith(DecimalPrefix) => Some(e.drop(DecimalPrefix.length) -> Decimal)
          case None                                => None
        val decoded = number match
          case Some((digits, radix)) =>
            Try(Character.toString(Integer.parseInt(digits, radix)))
              .getOrElse(m.matched)
          case None => Named.getOrElse(e, m.matched)
        Regex.quoteReplacement(decoded)
    )
