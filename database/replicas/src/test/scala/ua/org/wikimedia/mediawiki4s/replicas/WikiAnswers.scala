package ua.org.wikimedia.mediawiki4s.replicas

import java.time.Instant

import scala.concurrent.duration.DurationInt

import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.model.UserLookup
import ua.org.wikimedia.mediawiki4s.modules.*
import ua.org.wikimedia.mediawiki4s.query.PageResult
import ua.org.wikimedia.mediawiki4s.record.*
import ua.org.wikimedia.mediawiki4s.session.UserGroup
import ua.org.wikimedia.mediawiki4s.title.*
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}
import ua.org.wikimedia.mediawiki4s.wikimedia.assessments.ProjectPages

/** A page's latest revision: when it was made and by whom. */
final case class LatestEdit(revision: RevisionId, at: Instant, user: Option[UserTarget.Actor])

/** What the API of `wiki` answers to the questions of the replicas' lookups, in the same types and
  * by the number of each item's id. It asks for one thing at a time.
  */
final class WikiAnswers(wiki: Wiki[Identity]):

  /** The pages of `category` in `namespace` by the time they came into it, `count` at most: the
    * first of them, or with `Desc` the last. The API leaves the kind of a member (`cmtype`) out of
    * account when it sorts by time.
    */
  def membersByTime(
      category: CategoryName,
      namespace: Namespace,
      dir: CategoryMembersParams.Dir,
      count: Int
  ): Vector[PageRecord] =
    val params = CategoryMembersParams(PageRef.category(category))
      .namespace(namespace)
      .sort(CategoryMembersParams.Sort.Timestamp)
      .dir(dir)
    wiki
      .pager(CategoryMembers(params))
      .take(count)
      .map(member => record(member.pageid, member.ns, member.title))

  /** The pages of `ids`, each with the time it was last touched. */
  def pages(ids: Vector[PageId]): Map[Long, PageRecord] =
    if ids.isEmpty then Map.empty
    else byId(found(wiki.query.pageIds(ids).prop(Info()).pages.all))

  /** The pages that have `titles` now. */
  def pagesByTitle(titles: Vector[PageTitle]): Map[Title, PageRecord] =
    found(wiki.query.titles(titles).prop(Info()).pages.all)
      .map(page => page.title -> page)
      .toMap

  /** The latest revision of each page of `ids`, by the page. */
  def latestEdits(ids: Vector[PageId]): Map[Long, LatestEdit] =
    val fields = Revisions.ids ++ Revisions.timestamp ++ Revisions.user
    wiki.query
      .pageIds(ids)
      .prop(Revisions(fields))
      .pages
      .all
      .collect { case PageResult.Found(id, _, _, props, _) =>
        props.revisions.headOption.map(row =>
          id.value -> LatestEdit(row.revid, row.timestamp, row.user)
        )
      }
      .flatten
      .toMap

  /** The first revision of each page of `ids`, by the page. */
  def firstRevisions(ids: Vector[PageId]): Map[Long, RevisionRecord] =
    val first = RevisionsParams().dir(RevisionsParams.Dir.Newer).limit(1)
    ids
      .flatMap(id =>
        paced(wiki.pager(Revisions.historyWithPageById(id, Revisions.recordFields, first)).take(1))
      )
      .flatMap(page =>
        page.revisions.headOption
          .map(row => page.pageId.value -> Revisions.toRecord(row, Some(page.pageId)))
      )
      .toMap

  /** The revisions of the pages of `ids` made at `from` or later and before `until`. */
  def revisionsOf(ids: Vector[PageId], from: Instant, until: Instant): Map[Long, RevisionRecord] =
    val period = RevisionsParams()
      .dir(RevisionsParams.Dir.Newer)
      .start(RevisionsParams.Start.At(from))
      .end(RevisionsParams.End.At(until.minusSeconds(1)))
    ids
      .flatMap(id =>
        paced(wiki.pager(Revisions.historyWithPageById(id, Revisions.recordFields, period)).all)
      )
      .flatMap(page => page.revisions.map(Revisions.toRecord(_, Some(page.pageId))))
      .map(revision => revision.revId.value -> revision)
      .toMap

  /** The tags of `revisions` without those that the replicas keep private; a revision without a tag
    * is left out.
    */
  def tagsOf(revisions: Vector[RevisionId]): Map[Long, Set[String]] =
    if revisions.isEmpty then Map.empty
    else
      wiki.query
        .revIds(revisions)
        .prop(Revisions(Revisions.ids ++ Revisions.tags))
        .pages
        .all
        .collect { case PageResult.Found(_, _, _, props, _) => props.revisions }
        .flatten
        .map(row => row.revid.value -> row.tags.filterNot(_.startsWith(WikiAnswers.Private)).toSet)
        .filter((_, tags) => tags.nonEmpty)
        .toMap

  /** Those of `revisions` whose text is hidden; one that is deleted is not among them. */
  def hiddenTexts(revisions: Vector[RevisionId]): Set[RevisionId] =
    if revisions.isEmpty then Set.empty
    else
      wiki.query
        .revIds(revisions)
        .prop(Revisions(Revisions.ids ++ Revisions.sha1 ++ Revisions.sha1hidden))
        .pages
        .all
        .collect { case PageResult.Found(_, _, _, props, _) => props.revisions }
        .flatten
        .filter(_.sha1hidden)
        .map(_.revid)
        .toSet

  /** The names of the first `count` accounts that have edits. */
  def someAccounts(count: Int): Vector[UserName] =
    wiki
      .pager(AllUsers(AllUsers.identity, AllUsersParams().witheditsonly().limitMax()))
      .take(count)
      .map(_.name)

  /** The accounts of `names`, with the groups that somebody gave them. */
  def accounts(names: Vector[UserName]): Map[Long, Account] =
    val fields =
      Users.recordFields ++ Users.groups ++ Users.implicitgroups ++ Users.tempexpired
    names
      .grouped(wiki.multiValueLimit)
      .flatMap(some => wiki.pager(Users.byNames(some, fields)).all)
      .collect { case UserLookup.Found(row) =>
        row.userid.value -> Account(
          id = row.userid,
          name = row.name,
          registered = row.registration,
          editCount = Some(row.editcount),
          // Only a temporary account has this told.
          temporary = row.tempexpired.isDefined,
          groups = (row.groups.toSet -- row.implicitgroups).map(UserGroup.of)
        )
      }
      .toMap

  /** The edits of `users` made at `from` or later and before `until`. */
  def revisionsBy(
      users: Vector[UserTarget.Actor],
      from: Instant,
      until: Instant
  ): Map[Long, UserEdit] =
    if users.isEmpty then Map.empty
    else
      val fields = UserContribs.user ++ UserContribs.ids ++ UserContribs.timestamp ++
        UserContribs.comment ++ UserContribs.size ++ UserContribs.sizediff ++ UserContribs.flags
      val params = UserContribsParams(UserContribsParams.By.Users(users))
        .dir(UserContribsParams.Dir.Newer)
        .start(from)
        .end(until.minusSeconds(1))
      wiki
        .pager(UserContribs(fields, params))
        .all
        .map { row =>
          val record = RevisionRecord(
            revId = row.revid,
            pageId = Some(row.pageid),
            parentId = row.parentid,
            timestamp = row.timestamp,
            contributor = Contributor
              .from(Some(row.user), row.userid, unregistered = row.userid.isEmpty, hidden = false),
            comment = row.comment,
            minor = Some(row.minor),
            bytes = row.bytes,
            sha1 = None,
            content = None,
            contentModel = None,
            visibility = Visibility(commentHidden = row.commenthidden)
          )
          row.revid.value -> UserEdit(record, row.sizediff, None, parentHidden = false)
        }
        .toMap

  /** The members of `category`, or only those of `kind`. */
  def members(
      category: CategoryName,
      kind: Option[CategoryMembersParams.Type]
  ): Map[Long, PageRecord] =
    val all = CategoryMembersParams(PageRef.category(category))
    byId(
      wiki
        .pager(CategoryMembers(kind.fold(all)(all.`type`(_))))
        .all
        .map(member => record(member.pageid, member.ns, member.title))
    )

  /** The pages with `template`. */
  def embeddedIn(template: PageTitle): Map[Long, PageRecord] =
    byId(
      wiki
        .pager(EmbeddedIn(template))
        .all
        .map(page => record(page.pageid, page.ns, page.title).copy(redirect = Some(page.redirect)))
    )

  /** The pages that `project` has rated, with their items, which only a second pass tells. */
  def ofProject(project: String): Map[Long, AssessedRecord] =
    val items = wiki.query
      .generator(ProjectPages(project))
      .prop(PageProps(PagePropsParams().prop(WikiAnswers.ItemProperty)))
      .pages
      .all
      .collect { case PageResult.Found(id, _, _, props, _) =>
        props.pageprops.get(WikiAnswers.ItemProperty).map(id -> _)
      }
      .flatten
      .toMap
    wiki
      .pager(ProjectPages(project))
      .all
      .map { page =>
        page.id.value -> AssessedRecord(
          record(page.id, page.ns, page.title),
          page.assessment.map(_.quality),
          page.assessment.map(_.importance),
          items.get(page.id)
        )
      }
      .toMap

  /** What all the versions of each of `files` tell of it, by the file's page. */
  def uploads(files: Vector[PageRecord]): Map[Long, FileSummary] =
    files.flatMap { file =>
      val name = FileName(file.title.text.value)
      val versions =
        paced(wiki.pager(ImageInfo.history(name, ImageInfo.recordFields)).all)
          .map(ImageInfo.toRecord(file.title, _))
      FileSummary
        .fromVersions(file.title, versions, Some(file.pageId))
        .map(file.pageId.value -> _)
    }.toMap

  private def record(id: PageId, ns: Namespace, title: PageTitle): PageRecord =
    PageRecord(id, Title.fromPrefixed(ns, title.value))

  private def found[P](
      pages: Vector[PageResult[(info: Info.default.Row), P]]
  ): Vector[PageRecord] =
    pages.collect { case PageResult.Found(id, ns, title, props, _) =>
      Info.toRecord(id, ns, title, props.info)
    }

  private def byId(pages: Vector[PageRecord]): Map[Long, PageRecord] =
    pages.map(page => page.pageId.value -> page).toMap

  /** `answer`, one of many asked for in turn, and then a rest: without an account Wikimedia answers
    * [[https://www.mediawiki.org/wiki/Wikimedia_APIs/Rate_limits 200 requests a minute]].
    */
  private def paced[A](answer: => A): A =
    val came = answer
    Thread.sleep(WikiAnswers.Rest.toMillis)
    came

object WikiAnswers:

  /** How the names of the tags start that the replicas do not show. */
  private val Private = "mw-private-"

  private val ItemProperty = "wikibase_item"

  private val Rest = 300.millis
