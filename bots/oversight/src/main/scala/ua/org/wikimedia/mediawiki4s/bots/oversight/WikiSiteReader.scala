package ua.org.wikimedia.mediawiki4s.bots.oversight

import java.time.Instant
import sttp.monad.MonadError
import sttp.monad.syntax.*
import ua.org.wikimedia.mediawiki4s.ApiError
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.ApiResponse
import ua.org.wikimedia.mediawiki4s.api.Continuation
import ua.org.wikimedia.mediawiki4s.api.PagedCall
import ua.org.wikimedia.mediawiki4s.api.Pager
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.bots.Effects
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.model.UserLookup
import ua.org.wikimedia.mediawiki4s.modules.*
import ua.org.wikimedia.mediawiki4s.modules.generated.AllRevisionsParams
import ua.org.wikimedia.mediawiki4s.query.Fields
import ua.org.wikimedia.mediawiki4s.query.Gate
import ua.org.wikimedia.mediawiki4s.query.ListModule
import ua.org.wikimedia.mediawiki4s.query.PageResult
import ua.org.wikimedia.mediawiki4s.session.UserGroup
import ua.org.wikimedia.mediawiki4s.session.UserInfo
import ua.org.wikimedia.mediawiki4s.title.Namespace
import ua.org.wikimedia.mediawiki4s.title.Title
import ua.org.wikimedia.mediawiki4s.title.UserName
import ua.org.wikimedia.mediawiki4s.wikimedia.AbuseLog

/** The [[SiteReader]] of one wiki, each method one binding of the library, every list read to its
  * end. What the reader may not see reads as the library gives it: a hidden part is `None` and its
  * flag is set in [[Hidden]].
  */
final class WikiSiteReader[F[_]](val site: Site, wiki: Wiki[F]) extends SiteReader[F]:
  import WikiSiteReader.*

  private given m: MonadError[F] = wiki.monad

  def operator: F[UserInfo] = wiki.session.userInfo

  /** Members of the group `suppress`, counted from `list=allusers`. */
  def oversighters: F[Int] =
    wiki
      .pager(AllUsers(AllUsers.identity, AllUsersParams().group(AllUsersParams.Group.Suppress)))
      .all
      .map(_.size)

  /** `blocked`: a block is in force (`list=users` reports only those), partial, finite or infinite;
    * `stopped`: that block stops the account for good, infinite and sitewide.
    */
  def account(name: String): F[Option[LocalAccount]] =
    wiki
      .pager(Users.byNames(Seq(name), AccountFields))
      .all
      .map(_.collectFirst { case UserLookup.Found(u) =>
        val stops = u.block.exists(b => Infinite(b.expiry)) && !u.blockpartial
        LocalAccount(u.userid, u.editcount, u.block.isDefined, stops)
      })

  def contributions(name: String): F[Vector[Rev]] =
    val params = UserContribsParams().user(name).dir(UserContribsParams.Dir.Newer)
    wiki
      .pager(UserContribs(ContribFields, params))
      .all
      .map(_.map { r =>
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
      })

  def deletedContributions(name: String): F[Vector[ArchivedRev]] =
    deleted(AllDeletedRevisionsParams().user(name))

  /** `title` is prefixed; the namespace's name is cut off for `adrfrom` and `adrto`. */
  def deletedOf(ns: Int, title: String): F[Vector[ArchivedRev]] =
    val bare = unprefixed(ns, title)
    deleted(AllDeletedRevisionsParams().namespace(ns).from(bare).to(bare))

  def logsBy(name: String): F[Vector[Log]] = logs(LogEventsParams().user(name))

  def logsAbout(title: String): F[Vector[Log]] = logs(LogEventsParams().title(title))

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
  def window[S](since: Instant, zero: S)(step: (S, Vector[Change]) => F[S]): F[S] =
    val oldest = RecentChanges(
      RecentChanges.timestamp,
      RecentChangesParams().dir(RecentChangesParams.Dir.Newer).limit(1)
    )
    def reaches =
      wiki.pager(oldest).take(1).map(_.headOption.exists(!_.timestamp.isAfter(since)))
    reaches.flatMap { before =>
      if !before then fromHistory(since, zero)(step)
      else
        for
          folded <- recentChanges(since, zero)(step)
          // Rows expire from the oldest: when the oldest is still at or before `since` after the
          // read, none of the window expired during it.
          after <- reaches
          window <- if after then m.unit(folded) else fromHistory(since, zero)(step)
        yield window
    }

  /** `pager`'s answers folded into `zero` by `step`, one at a time, each read only once the step of
    * the one before has ended (stack-safe).
    */
  private def fold[A, S](pager: Pager[F, A], zero: S)(step: (S, Vector[A]) => F[S]): F[S] =
    wiki.runtime.loop[(Option[Continuation], S), S]((None, zero)) { (continuation, state) =>
      for
        batch <- pager.step(continuation)
        next <- step(state, batch.items)
      yield batch.next.fold(Right(next))(c => Left((Some(c), next)))
    }

  private def fromHistory[S](since: Instant, zero: S)(step: (S, Vector[Change]) => F[S]): F[S] =
    val meta = AllRevisionsParams.meta
    val params = AllRevisionsParams().start(since).dir(AllRevisionsParams.Dir.Newer)
    // Raw until core has an `AllRevisions` binding (list=allrevisions, rows per page).
    val revisions = ListModule( // scalafix:ok DisableSyntax.rawRequest
      meta.name,
      BindingSupport.propParameter(meta, AllRevFields, BindingSupport.sized(meta, params.toParams))
    ) { item =>
      val page = item.obj
      val pageId = page.get("pageid").map(_.num.toLong).filter(_ != 0L)
      val ns = page.get("ns").fold(Namespace.Main)(_.num.toInt)
      val title = page.get("title").fold("")(_.str)
      AllRevFields.decodeArray(item, "revisions").map { r =>
        val kind = if r.parentid.isEmpty then ChangeKinds.New else ChangeKinds.Edit
        Change(
          kind,
          ns,
          title,
          pageId,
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
    val edits = fold(wiki.pager(revisions), zero) { (state, pages) =>
      step(state, pages.flatten.sortBy(c => (c.timestamp, c.revId)))
    }
    edits.flatMap { folded =>
      fold(logs, folded) { (state, entries) =>
        step(
          state,
          entries.map { l =>
            Change(
              ChangeKinds.Log,
              l.ns.getOrElse(Namespace.Main),
              l.title.getOrElse(""),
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
    }

  private def recentChanges[S](since: Instant, zero: S)(
      step: (S, Vector[Change]) => F[S]
  ): F[S] =
    val params = RecentChangesParams().start(since).dir(RecentChangesParams.Dir.Newer)
    fold(wiki.pager(RecentChanges(ChangeFields, params)), zero) { (state, rows) =>
      step(
        state,
        rows.map { c =>
          Change(
            c.changetype,
            c.ns.getOrElse(Namespace.Main),
            c.title.getOrElse(""),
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
  def history(pageId: Long, since: Instant): F[Vector[Rev]] =
    val before =
      RevisionsParams().dir(RevisionsParams.Dir.Older).start(since).limit(1)
    val after = RevisionsParams().dir(RevisionsParams.Dir.Newer).start(since)
    for
      first <- wiki.pager(withPage(Revisions.historyById(pageId, RevFields, before))).take(1)
      rest <- wiki.pager(withPage(Revisions.historyById(pageId, RevFields, after))).all
    yield
      val all = (first.take(1) ++ rest).distinctBy(_.row.revid)
      all.zipWithIndex.map { (row, i) =>
        rev(pageId, row.ns, row.title, row.row, current = i == all.size - 1)
      }

  def revisions(revIds: Seq[Long]): F[Vector[Rev]] =
    if revIds.isEmpty then m.unit(Vector.empty)
    else
      wiki.query.revIds(revIds).prop(Revisions(RevFields)).prop(Info()).pages.all.map { pages =>
        pages.flatMap {
          case PageResult.Found(pageId, ns, title, props, _) =>
            props.revisions
              .map(r => rev(pageId, ns, title, r, props.info.lastrevid == Some(r.revid)))
          case _ => Vector.empty
        }
      }

  def content(revIds: Seq[Long]): F[Map[Long, Option[String]]] =
    if revIds.isEmpty then m.unit(Map.empty)
    else
      wiki.query.revIds(revIds).prop(Revisions(ContentFields)).pages.all.map { pages =>
        pages.flatMap {
          case PageResult.Found(_, _, _, props, _) => props.revisions.map(r => r.revid -> r.content)
          case _                                   => Vector.empty
        }.toMap
      }

  /** `None` when the server cannot show the diff to this reader: a side hidden from it
    * (`missingcontent`), a side it could not load (`CompareError.IncompleteDiff`), a side gone from
    * where the wiki looks (`nosuchrevid`: deleted while the search reads), or no right to read;
    * never an empty or partial diff in those cases.
    */
  def diff(from: Long, to: Long): F[Option[Diff]] =
    def read = wiki
      .call(Compare.revisions(from, to, Compare.diff))
      .map(row => Option(changedLines(row.body)))
    m.handleError(read) {
      case ApiError(code, _, _, _, _) if Unseen(code) => m.unit(None)
      case _: CompareError.IncompleteDiff             => m.unit(None)
    }

  def backlinks(title: String): F[Vector[PageRef]] =
    wiki.pager(Backlinks(title)).all.map(_.map(b => PageRef(b.pageId, b.ns, b.title)))

  /** The subpages of `prefix`, a prefixed title in namespace `ns`. */
  def subpages(ns: Int, prefix: String): F[Vector[PageRef]] =
    val params = AllPagesParams().namespace(ns).prefix(unprefixed(ns, prefix) + "/")
    wiki.pager(AllPages(params)).all.map(_.map(p => PageRef(p.pageId, p.ns, p.title)))

  /** The pages that hold `query` as a phrase (quoted, its own quotes escaped), in every namespace.
    * Sent as a POST (`ApiRequest.post`), so the query, which may be a sensitive string, is in no
    * URL and no server's access log, with `srprop` empty, so no snippet of the text comes back.
    * Fails with [[WikiSiteReader.IncompleteRead]] when the server truncated an answer or stopped
    * short of the total it counted (CirrusSearch stops at an offset of 10,000): never a shorter
    * list.
    */
  def search(query: String): F[Vector[PageRef]] =
    val params =
      SearchParams(phrase(query)).namespaceAll().info(SearchParams.Info.Totalhits)
    val list = Search(Search.page, params)
    // Raw until core's `Search` can be posted, sent without snippets and read `searchinfo`.
    val request = list.request
      .copy(post = true)
      .param("srprop", ParamValue.Single("")) // scalafix:ok DisableSyntax.rawRequest
    wiki.pager(request).all.flatMap { responses =>
      val rows = responses.flatMap(list.decodeBatch)
      val total = responses.headOption.flatMap(totalHits)
      if responses.exists(_.warnings.exists(_.code == Truncated)) then
        m.error(IncompleteRead("search: the server truncated an answer"))
      else if total.exists(_ > rows.size) then
        m.error(IncompleteRead(s"search: ${rows.size} of ${total.getOrElse(0L)} pages read"))
      else m.unit(rows.map(p => PageRef(p.pageid, p.ns, p.title)))
    }

  /** The ids of the account's AbuseFilter log entries (the Wikimedia pack's `AbuseLog`); a wiki
    * without AbuseFilter has none.
    */
  def abuseLog(name: String): F[Vector[Long]] =
    val read = wiki.pager(AbuseLog.byUser(name, AbuseLog.ids)).all.map(_.map(_.id))
    m.handleError(read) { case _: ModuleUnavailable => m.unit(Vector.empty) }

  /** `list=users` with `usprop=groups`, at most [[Users.MaxNames]] names a request; the names are
    * given back as asked.
    */
  def bots(names: Seq[String]): F[Set[String]] =
    val chunks = names.distinct.grouped(Users.MaxNames).toVector
    val found = Effects.each(chunks) { chunk =>
      wiki
        .pager(Users.byNames(chunk, Users.identity ++ Users.groups))
        .all
        .map(_.collect {
          case UserLookup.Found(u) if u.groups.contains(UserGroup.Bot.wire) => u.name
        })
    }
    found.map { inGroup =>
      val named = inGroup.flatten.toSet
      names.filter(n => named.exists(UserName.same(_, n))).toSet
    }

  /** The query engine's page set of `titles`, without a prop: the pages it finds. */
  def pages(titles: Seq[String]): F[Vector[PageRef]] =
    if titles.isEmpty then m.unit(Vector.empty)
    else
      wiki.query
        .titles(titles.distinct)
        .pages
        .all
        .map(_.collect { case PageResult.Found(id, ns, title, _, _) =>
          PageRef(id, ns, title)
        })

  /** The query engine's page set of `pageIds` (split by the multi-value limit), without a prop: the
    * ids it finds.
    */
  def existing(pageIds: Seq[Long]): F[Set[Long]] =
    if pageIds.isEmpty then m.unit(Set.empty)
    else
      wiki.query
        .pageIds(pageIds.distinct)
        .pages
        .all
        .map(_.collect { case PageResult.Found(id, _, _, _, _) =>
          id
        }.toSet)

  private def deleted(params: AllDeletedRevisionsParams): F[Vector[ArchivedRev]] =
    val list =
      AllDeletedRevisions(ArchiveFields, params.slots(AllDeletedRevisionsParams.Slots.Main))
    wiki.pager(list).all.map { pages =>
      pages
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
    }

  private def logRows(params: LogEventsParams) =
    wiki.pager(LogEvents(LogEvents.default, params.dir(LogEventsParams.Dir.Newer))).all

  private def logs(params: LogEventsParams): F[Vector[Log]] =
    logRows(params).map(
      _.map { l =>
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
    )

object WikiSiteReader:

  /** A read the server answered only in part; its message names the read and counts, never a
    * string.
    */
  final class IncompleteRead(what: String) extends Exception(what)

  /** The warning of an answer cut at the server's size limit (`ApiResult`). */
  private val Truncated = "truncatedresult"

  /** How the API writes an expiry that never comes (`ApiResult::formatExpiry`, `infinite`), with
    * the other spellings MediaWiki accepts.
    */
  private val Infinite: Set[String] = Set("infinite", "infinity", "indefinite", "never")

  /** `query` as a phrase: in double quotes, its own double quotes escaped. */
  private[oversight] def phrase(query: String): String =
    "\"" + query.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

  private def totalHits(response: ApiResponse): Option[Long] =
    response.body.objOpt
      .flatMap(_.get("query"))
      .flatMap(_.objOpt)
      .flatMap(_.get("searchinfo"))
      .flatMap(_.objOpt)
      .flatMap(_.get("totalhits"))
      .flatMap(_.numOpt)
      .map(_.toLong)

  /** The codes with which `compare` refuses to show a side to this reader. */
  private val Unseen: Set[String] =
    Set("missingcontent", "nosuchrevid", "permissiondenied", "readapidenied")

  /** `blockpartial` is sent with every block (`ApiBlockInfoTrait::getBlockDetails`, MediaWiki
    * 1.43); `Users.block` does not read it.
    */
  private val AccountFields = Users.identity ++ Users.editcount ++ Users.block ++
    Fields.flag("blockpartial", Gate.anyOf("blockinfo"))

  /** `ApiQueryUserContribs::extractRowInfo` (MediaWiki 1.43) sends `texthidden` and `userhidden`
    * whatever `ucprop` says, `commenthidden` with `comment`, and `suppressed` when one of those it
    * sent is set and the revision is restricted; `UserContribs` offers only `commenthidden`.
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

  private def rev(pageId: Long, ns: Int, title: String, r: RevFields.Row, current: Boolean): Rev =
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

  /** A history's row with the namespace and title of the page it belongs to. */
  private final case class OnPage[A](ns: Int, title: String, row: A)

  /** A history's rows with the namespace and title of the page they belong to. */
  private def withPage[A](history: PagedCall[A]): PagedCall[OnPage[A]] =
    // Raw until core's `Revisions.history` gives the page's namespace and title with its rows.
    PagedCall(history.request) { response => // scalafix:ok DisableSyntax.rawRequest
      val page =
        response.body.obj.get("query").flatMap(_.obj.get("pages")).flatMap(_.arr.headOption)
      val ns = page.flatMap(_.obj.get("ns")).fold(Namespace.Main)(_.num.toInt)
      val title = page.flatMap(_.obj.get("title")).fold("")(_.str)
      history.decodeBatch(response).map(OnPage(ns, title, _))
    }

  /** A prefixed title without its namespace's prefix. */
  private[oversight] def unprefixed(ns: Int, title: String): String =
    Title.fromPrefixed(ns, title).text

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
            scala.util
              .Try(Character.toString(Integer.parseInt(digits, radix)))
              .getOrElse(m.matched)
          case None => Named.getOrElse(e, m.matched)
        scala.util.matching.Regex.quoteReplacement(decoded)
    )
