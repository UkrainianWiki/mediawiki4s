package ua.org.wikimedia.mediawiki4s.bots.oversight

import java.time.Instant
import sttp.monad.MonadError
import ua.org.wikimedia.mediawiki4s.{ApiError, Wiki}
import ua.org.wikimedia.mediawiki4s.api.{ApiResponse, PagedCall, ParamValue}
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.model.UserLookup
import ua.org.wikimedia.mediawiki4s.modules.*
import ua.org.wikimedia.mediawiki4s.modules.generated.AllRevisionsParams
import ua.org.wikimedia.mediawiki4s.query.{Fields, Gate, ListModule, PageResult}
import ua.org.wikimedia.mediawiki4s.session.UserInfo
import FinderItems.each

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
    m.map(
      wiki
        .pager(AllUsers(AllUsers.identity, AllUsersParams().group(AllUsersParams.Group.Suppress)))
        .all
    )(_.size)

  /** `blocked`: a block is in force (`list=users` reports only those), partial, finite or infinite;
    * `stopped`: that block stops the account for good, infinite and sitewide.
    */
  def account(name: String): F[Option[LocalAccount]] =
    m.map(wiki.pager(Users.byNames(Seq(name), AccountFields)).all)(_.collectFirst {
      case UserLookup.Found(u) =>
        val stops = u.block.exists(b => Infinite(b.expiry)) && !u.blockpartial
        LocalAccount(u.userid, u.editcount, u.block.isDefined, stops)
    })

  def contributions(name: String): F[Vector[Rev]] =
    val params = UserContribsParams().user(name).dir(UserContribsParams.Dir.Newer)
    m.map(wiki.pager(UserContribs(ContribFields, params)).all)(_.map { r =>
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

  /** Every change since `since`, oldest first; a log entry's action hidden from this reader reads
    * with no title, page, log id or parameters. Recent changes keep only the last `$wgRCMaxAge` (30
    * days on Wikimedia): when their oldest row is later than `since`, or there is none, the window
    * is read instead from every revision since then (`list=allrevisions`, `new` for a page
    * creation, else `edit`) and every log entry (`list=logevents`), merged in time order; deleted
    * revisions are in neither. The oldest row is read again after the recent changes: when it is
    * then later than `since` (rows expired during the read), the window is read the other way. A
    * read that fails fails the window: it is never shorter than asked.
    */
  def window(since: Instant): F[Vector[Change]] =
    val oldest = RecentChanges(
      RecentChanges.timestamp,
      RecentChangesParams().dir(RecentChangesParams.Dir.Newer).limit(1)
    )
    def reaches =
      m.map(wiki.pager(oldest).take(1))(_.headOption.exists(!_.timestamp.isAfter(since)))
    m.flatMap(reaches) { before =>
      if !before then fromHistory(since)
      else
        m.flatMap(recentChanges(since)) { rows =>
          // Rows expire from the oldest: when the oldest is still at or before `since` after the
          // read, none of the window expired during it.
          m.flatMap(reaches)(after => if after then m.unit(rows) else fromHistory(since))
        }
    }

  private def fromHistory(since: Instant): F[Vector[Change]] =
    val meta = AllRevisionsParams.meta
    val params = AllRevisionsParams().start(since).dir(AllRevisionsParams.Dir.Newer)
    val revisions = ListModule(
      meta.name,
      BindingSupport.propParameter(meta, AllRevFields, BindingSupport.sized(meta, params.toParams))
    ) { item =>
      val page = item.obj
      val pageId = page.get("pageid").map(_.num.toLong).filter(_ != 0L)
      val ns = page.get("ns").fold(0)(_.num.toInt)
      val title = page.get("title").fold("")(_.str)
      AllRevFields.decodeArray(item, "revisions").map { r =>
        val kind = if r.parentid.isEmpty then "new" else "edit"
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
    m.flatMap(wiki.pager(revisions).all) { edits =>
      m.map(logRows(LogEventsParams().start(since))) { logs =>
        val entries = logs.map { l =>
          Change(
            "log",
            l.ns.getOrElse(0),
            l.title.getOrElse(""),
            l.pageid,
            None,
            None,
            Some(l.logid),
            l.user,
            l.comment,
            l.params.fold(Vector.empty[String])(strings),
            l.timestamp
          )
        }
        (edits.flatten ++ entries).sortBy(_.timestamp)
      }
    }

  private def recentChanges(since: Instant): F[Vector[Change]] =
    val params = RecentChangesParams().start(since).dir(RecentChangesParams.Dir.Newer)
    m.map(wiki.pager(RecentChanges(ChangeFields, params)).all)(_.map { c =>
      Change(
        c.changetype,
        c.ns.getOrElse(0),
        c.title.getOrElse(""),
        c.pageid,
        c.revid,
        c.old_revid,
        c.logid,
        c.user,
        c.comment,
        c.logparams.fold(Vector.empty[String])(strings),
        c.timestamp
      )
    })

  /** The revision at or before `since` (one request, `rvdir=older`, `rvlimit=1`), then every later
    * one, oldest first; the last is the page's current revision.
    */
  def history(pageId: Long, since: Instant): F[Vector[Rev]] =
    val before =
      RevisionsParams().dir(RevisionsParams.Dir.Older).start(since).limit(1)
    val after = RevisionsParams().dir(RevisionsParams.Dir.Newer).start(since)
    m.flatMap(wiki.pager(withPage(Revisions.historyById(pageId, RevFields, before))).take(1)) {
      first =>
        m.map(wiki.pager(withPage(Revisions.historyById(pageId, RevFields, after))).all) { rest =>
          val all = (first.take(1) ++ rest).distinctBy(_._3.revid)
          all.zipWithIndex.map { case ((ns, title, r), i) =>
            rev(pageId, ns, title, r, current = i == all.size - 1)
          }
        }
    }

  def revisions(revIds: Seq[Long]): F[Vector[Rev]] =
    if revIds.isEmpty then m.unit(Vector.empty)
    else
      m.map(wiki.query.revIds(revIds).prop(Revisions(RevFields)).prop(Info()).pages.all) { pages =>
        pages.flatMap {
          case PageResult.Found(pageId, ns, title, props, _) =>
            props.revisions.map(r =>
              rev(pageId, ns, title, r, props.info.lastrevid == Some(r.revid))
            )
          case _ => Vector.empty
        }
      }

  def content(revIds: Seq[Long]): F[Map[Long, Option[String]]] =
    if revIds.isEmpty then m.unit(Map.empty)
    else
      m.map(wiki.query.revIds(revIds).prop(Revisions(ContentFields)).pages.all) { pages =>
        pages.flatMap {
          case PageResult.Found(_, _, _, props, _) => props.revisions.map(r => r.revid -> r.content)
          case _                                   => Vector.empty
        }.toMap
      }

  /** `None` when the server cannot show the diff to this reader: a side hidden from it
    * (`missingcontent`), a side it could not load (`CompareError.IncompleteDiff`), or no right to
    * read; never an empty or partial diff in those cases.
    */
  def diff(from: Long, to: Long): F[Option[Diff]] =
    def read = m.map(wiki.call(Compare.revisions(from, to, Compare.diff)))(row =>
      Option(changedLines(row.body))
    )
    m.handleError(read) {
      case ApiError(code, _, _, _, _) if Unseen(code) => m.unit(None)
      case _: CompareError.IncompleteDiff             => m.unit(None)
    }

  def backlinks(title: String): F[Vector[PageRef]] =
    m.map(wiki.pager(Backlinks(title)).all)(_.map(b => PageRef(b.pageId, b.ns, b.title)))

  /** The subpages of `prefix`, a prefixed title in namespace `ns`. */
  def subpages(ns: Int, prefix: String): F[Vector[PageRef]] =
    val params = AllPagesParams().namespace(ns).prefix(unprefixed(ns, prefix) + "/")
    m.map(wiki.pager(AllPages(params)).all)(_.map(p => PageRef(p.pageId, p.ns, p.title)))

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
    val request = list.request.copy(post = true).param("srprop", ParamValue.Single(""))
    m.flatMap(wiki.pager(request).all) { responses =>
      val rows = responses.flatMap(list.decodeBatch)
      val total = responses.headOption.flatMap(totalHits)
      if responses.exists(_.warnings.exists(_.code == Truncated)) then
        m.error(IncompleteRead("search: the server truncated an answer"))
      else if total.exists(_ > rows.size) then
        m.error(IncompleteRead(s"search: ${rows.size} of ${total.getOrElse(0L)} pages read"))
      else m.unit(rows.map(p => PageRef(p.pageid, p.ns, p.title)))
    }

  /** The bot's one raw request (no `AbuseLog` binding): `list=abuselog` with `aflprop=ids`. A wiki
    * without AbuseFilter warns about the unknown list and sends no `abuselog`, which reads as none.
    */
  def abuseLog(name: String): F[Vector[Long]] =
    val list = ListModule(
      "abuselog",
      Vector(
        "afluser" -> ParamValue.Single(name),
        "aflprop" -> ParamValue.Multi(Seq("ids")),
        "afllimit" -> ParamValue.Single("max")
      )
    )(item => item("id").num.toLong)
    wiki.pager(list).all

  /** `list=users` with `usprop=groups`, at most [[Users.MaxNames]] names a request; the names are
    * given back as asked.
    */
  def bots(names: Seq[String]): F[Set[String]] =
    m.map(each(names.distinct.grouped(Users.MaxNames).toVector) { chunk =>
      m.map(wiki.pager(Users.byNames(chunk, Users.identity ++ Users.groups)).all)(_.collect {
        case UserLookup.Found(u) if u.groups.contains("bot") => u.name
      })
    }) { found =>
      val named = found.flatten.toSet
      names.filter(n => named.exists(FinderItems.sameName(_, n))).toSet
    }

  /** The query engine's page set of `pageIds` (split by the multi-value limit), without a prop: the
    * ids it finds.
    */
  def existing(pageIds: Seq[Long]): F[Set[Long]] =
    if pageIds.isEmpty then m.unit(Set.empty)
    else
      m.map(wiki.query.pageIds(pageIds.distinct).pages.all)(_.collect {
        case PageResult.Found(id, _, _, _, _) => id
      }.toSet)

  private def deleted(params: AllDeletedRevisionsParams): F[Vector[ArchivedRev]] =
    val list =
      AllDeletedRevisions(ArchiveFields, params.slots(AllDeletedRevisionsParams.Slots.Main))
    m.map(wiki.pager(list).all) { pages =>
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
    m.map(logRows(params))(
      _.map { l =>
        Log(
          l.logid,
          l.logtype,
          l.action,
          l.ns.getOrElse(0),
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
  private val Unseen: Set[String] = Set("missingcontent", "permissiondenied", "readapidenied")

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

  /** A history's rows with the namespace and title of the page they belong to. */
  private def withPage[A](history: PagedCall[A]): PagedCall[(Int, String, A)] =
    PagedCall(history.request) { response =>
      val page =
        response.body.obj.get("query").flatMap(_.obj.get("pages")).flatMap(_.arr.headOption)
      val ns = page.flatMap(_.obj.get("ns")).fold(0)(_.num.toInt)
      val title = page.flatMap(_.obj.get("title")).fold("")(_.str)
      history.decodeBatch(response).map(row => (ns, title, row))
    }

  private[oversight] def unprefixed(ns: Int, title: String): String =
    if ns == 0 then title else title.substring(title.indexOf(':') + 1)

  /** Every string in a log entry's parameters, depth first. */
  private[oversight] def strings(value: ujson.Value): Vector[String] =
    value match
      case ujson.Str(s)   => Vector(s)
      case ujson.Arr(vs)  => vs.toVector.flatMap(strings)
      case ujson.Obj(kvs) => kvs.values.toVector.flatMap(strings)
      case _              => Vector.empty

  private val Cell = "(?s)<td\\b([^>]*)>(.*?)</td>".r
  private val ClassAttr = "\\bclass\\s*=\\s*\"([^\"]*)\"".r
  private val Tag = "(?s)<[^>]*>".r
  private val Entity = "&(#[0-9]+|#[xX][0-9a-fA-F]+|[A-Za-z]+);".r

  /** The changed lines of a diff's HTML table rows (`action=compare`, `prop=diff`): the text of
    * each `diff-deletedline` cell is a removed line and of each `diff-addedline` cell an added one,
    * tags removed and entities decoded (an empty cell is an empty line). Context, line numbers and
    * empty sides are left out.
    */
  private[oversight] def changedLines(html: String): Diff =
    val cells = Cell.findAllMatchIn(html).toVector.flatMap { cell =>
      val classes = ClassAttr
        .findFirstMatchIn(cell.group(1))
        .fold(Set.empty[String])(
          _.group(1).split("\\s+").toSet
        )
      val text = decode(Tag.replaceAllIn(cell.group(2), ""))
      if classes("diff-deletedline") then Some(true -> text)
      else if classes("diff-addedline") then Some(false -> text)
      else None
    }
    Diff(cells.collect { case (true, t) => t }, cells.collect { case (false, t) => t })

  private val Named: Map[String, String] =
    Map("amp" -> "&", "lt" -> "<", "gt" -> ">", "quot" -> "\"", "apos" -> "'", "nbsp" -> "\u00a0")

  private def decode(text: String): String =
    Entity.replaceAllIn(
      text,
      m =>
        val e = m.group(1)
        val number =
          if e.startsWith("#x") || e.startsWith("#X") then Some(e.drop(2) -> 16)
          else if e.startsWith("#") then Some(e.drop(1) -> 10)
          else None
        val decoded = number match
          case Some((digits, radix)) =>
            scala.util
              .Try(Character.toString(Integer.parseInt(digits, radix)))
              .getOrElse(m.matched)
          case None => Named.getOrElse(e, m.matched)
        scala.util.matching.Regex.quoteReplacement(decoded)
    )
