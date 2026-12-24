package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.time.temporal.ChronoUnit.SECONDS
import java.time.{Duration, Instant}
import java.util.concurrent.{ConcurrentHashMap, ConcurrentLinkedQueue}

import sttp.model.Uri
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.bots.{ReadingSite, Site}
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.model.UserLookup
import ua.org.wikimedia.mediawiki4s.modules.{Edit as _, *}
import ua.org.wikimedia.mediawiki4s.query.PageResult
import ua.org.wikimedia.mediawiki4s.title.{
  Category,
  CategoryTitle,
  FileTitle,
  Namespace,
  PageTitle,
  Title
}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}
import ua.org.wikimedia.mediawiki4s.wikimedia.GlobalUserInfo

/** The Wikimedia wikis, read through the library's bindings, and the hashtag tool. A wiki's id is
  * `{language}.{project}` or a project's own (`Site.wikimediaWiki`).
  *
  * Each wiki is opened with `open` on its first read, once, also when several threads ask at the
  * same time; a wiki that fails to open is tried again by the next read. [[close]] closes those
  * that were opened, once no read is running.
  */
final class LiveReads(open: Site => ReadingSite, tool: HashtagTool) extends Wikis, AutoCloseable:
  import LiveReads.*

  private val wikis = ConcurrentHashMap[Uri, OnFirstRead]()
  private val opened = ConcurrentLinkedQueue[ReadingSite]()

  /** A lazy value of its own for each wiki, so that opening one keeps no other waiting. */
  private final class OnFirstRead(site: Site):
    lazy val wiki: Wiki[Identity] =
      val reading = open(site)
      opened.add(reading): Unit
      reading.wiki

  /** The wiki by its address, so that it is one wiki whatever id it is asked by. */
  private def wikiOf(site: Site): Wiki[Identity] =
    wikis.computeIfAbsent(site.endpoint, _ => OnFirstRead(site)).wiki

  def apply(wiki: String): WikiReads = LiveWiki(() => wikiOf(Site.wikimediaWiki(wiki)))

  def registeredGlobally(name: String): Option[Instant] =
    val started = Instant.now()
    wikiOf(Central)
      .call(GlobalUserInfo.byName(UserName(name)))
      .map(_.registration)
      .filter(_.isBefore(started.minus(StandInMargin)))

  def editedAnywhereBefore(name: String, at: Instant): Option[Boolean] =
    for unified <- wikiOf(Central).call(
        GlobalUserInfo.byName(UserName(name), GlobalUserInfo.merged)
      )
    yield
      // The wiki with the most edits is the likeliest to have an early one.
      unified.merged.filter(_.editCount > 0).sortBy(-_.editCount).exists { account =>
        hasEdit(
          wikiOf(Site.wikimedia(account.wiki, account.url)),
          UserContribsParams().user(UserName(name)).start(lastSecondBefore(at))
        )
      }

  def hashtagTool(wiki: String, tag: Hashtag, period: Period): ToolRead =
    tool.read(wiki, tag, period)

  def close(): Unit =
    Iterator.continually(Option(opened.poll())).takeWhile(_.nonEmpty).flatten.foreach(_.close())

private object LiveReads:

  /** Any wiki of the unified accounts answers about them; Commons is one. */
  private val Central = Site.wikimediaWiki("commons.wikimedia")

  /** CentralAuth writes the time of the request for an account without a date. The server's clock
    * may be behind this one, so a date this close before the read is not taken for a real one.
    */
  private val StandInMargin = Duration.ofMinutes(5)

  /** The longest period whose creations are read from the log, in whole days: a month, also one
    * with the hour more of a clock change.
    */
  private val LoggedDays = 31

  private val RevertedTag = "mw-reverted"

  private val UndoTag = "mw-undo"
  private val RollbackTag = "mw-rollback"
  private val ManualRevertTag = "mw-manual-revert"

  /** The tags of an edit that brings back an earlier text. */
  private val RestoringTags = Set(UndoTag, RollbackTag, ManualRevertTag)

  private val BotGroup = "bot"

  /** Enough versions to tell that the latest is not the first. */
  private val TwoVersions = 2

  private val RevisionActor = Revisions.user ++ Revisions.userhidden
  private val FirstRevision = Revisions.timestamp ++ RevisionActor
  private val EditFields =
    Revisions.ids ++ Revisions.timestamp ++ RevisionActor ++ Revisions.size ++ Revisions.tags
  private val CreationFields = LogEvents.ids ++ LogEvents.timestamp ++ LogEvents.user ++
    LogEvents.userhidden
  private val VersionFields = ImageInfo.timestamp ++ ImageInfo.user ++ ImageInfo.userhidden
  private val SummaryFields =
    UserContribs.title ++ UserContribs.timestamp ++ UserContribs.comment ++ UserContribs.tags
  private val AccountFields = Users.identity ++ Users.registration ++ Users.groups

  /** Who made a page, and when. */
  private final case class Creation(by: Actor, at: Instant)

  /** A file as its category lists it: its versions, the latest first, two at most. */
  private final case class ListedFile(
      title: FileTitle,
      versions: Vector[VersionFields.Row],
      author: Option[String]
  )

  /** The API takes a bound as part of the span it asks for, and a wiki's times are whole seconds.
    */
  private def lastSecondBefore(at: Instant): Instant = at.minusNanos(1).truncatedTo(SECONDS)

  /** The contributions of `name` in `period`, oldest first. */
  private def contributions(name: String, period: Period): UserContribsParams =
    UserContribsParams()
      .user(UserName(name))
      .start(period.from)
      .end(lastSecondBefore(period.until))
      .dir(UserContribsParams.Dir.Newer)

  /** Whether the contributions `params` ask for have at least one edit. */
  private def hasEdit(wiki: Wiki[Identity], params: UserContribsParams): Boolean =
    wiki.pager(UserContribs(UserContribs.timestamp, params.limit(1))).take(1).nonEmpty

  /** Who the wiki says made an edit or an upload. A hidden name is hidden also when this reader may
    * see it. An imported name without an account here is an account's all the same: also one
    * without the other wiki's prefix, which the library gives as an address.
    */
  private def actor(user: Option[UserTarget.Actor], hidden: Boolean): Actor =
    user.filterNot(_ => hidden) match
      case None                                                           => Actor.Hidden
      case Some(UserTarget.Temp(_))                                       => Actor.Temporary
      case Some(UserTarget.Ip(address)) if AccountName.isAddress(address) => Actor.Ip
      case Some(other) => Actor.Account(other.wire)

  /** The reads of one wiki; `connect` gives it, the same one each time. */
  private final class LiveWiki(connect: () => Wiki[Identity]) extends WikiReads:

    private def wiki: Wiki[Identity] = connect()

    /** `title` with the canonical prefix of `ns`, which every wiki takes. A prefix of another
      * namespace is a part of the name.
      */
    private def titleIn(ns: Namespace, title: String): PageTitle =
      PageTitle(s"${Namespace.CanonicalNames(ns)}:${nameIn(ns, title)}")

    /** `title` without the prefix of `ns`, written with or without it. */
    private def nameIn(ns: Namespace, title: String): String =
      wiki.site.titleCodec.parse(title).toOption.filter(_.ns == ns).fold(title)(_.text.value)

    def category(title: String): CategoryRead =
      wiki
        .pager(CategoryMembers(Category(nameIn(Namespace.Category, title))))
        .foldLeft(CategoryRead(Vector.empty, 0)) { (read, member) =>
          if member.ns == Namespace.Category then read.copy(subcategories = read.subcategories + 1)
          else read.copy(pages = read.pages :+ PageRef(member.ns, member.title))
        }

    def template(title: String): Vector[PageRef] =
      val params = EmbeddedInParams()
        .title(titleIn(Namespace.Template, title))
        .namespace(Namespace.Main, Namespace.Talk)
      wiki.pager(EmbeddedIn(params)).map(page => PageRef(page.ns, page.title)).all

    def linkedUsers(page: String): Vector[String] =
      val links = Links(LinksParams().namespace(Namespace.User, Namespace.UserTalk))
      wiki.query
        .titles(Vector(PageTitle(page)))
        .redirects()
        .prop(links)
        .pages
        .all
        .collect { case PageResult.Found(_, _, _, props, _) => props.links }
        .flatten
        .map(link => Title.fromPrefixed(link.ns, link.title.value).text.value.takeWhile(_ != '/'))
        .distinct

    def articles(titles: Vector[PageTitle], period: Period): ArticlesRead =
      val pages = wiki.query.titles(titles).prop(Info()).pages.all
      val existing = pages
        .collect { case PageResult.Found(id, _, title, props, _) =>
          (id, title, props.info.redirect)
        }
        .distinctBy((id, _, _) => id)
      val absent = pages.filter {
        case PageResult.Found(_, _, _, _, _) => false
        case _                               => true
      }
      val logged = creationsIn(period, existing.map((id, _, _) => id).toSet)
      val found = for
        (id, title, redirect) <- existing
        creation <- logged.get(id).orElse(firstRevision(id))
      yield ArticleFacts(id, title, redirect, creation.by, creation.at)
      // A page deleted since it was found has no first revision.
      ArticlesRead(found, absent.flatMap(_.title).distinct.size + existing.size - found.size)

    /** The creations of `pages` the wiki logged in `period`, by the page's id, which a move keeps;
      * none for a period too long to read its log. A creation that is hidden, older than the log or
      * made without an entry (an import) is not there.
      */
    private def creationsIn(period: Period, pages: Set[PageId]): Map[PageId, Creation] =
      val days = Duration.between(period.from, period.until).toDays
      if pages.isEmpty || days > LoggedDays then Map.empty
      else
        val params = LogEventsParams()
          .`type`(LogEventsParams.Type.Create)
          .namespace(Namespace.Main)
          .start(period.from)
          .end(lastSecondBefore(period.until))
          .dir(LogEventsParams.Dir.Newer)
        wiki
          .pager(LogEvents(CreationFields, params))
          .foldLeft(Map.empty[PageId, Creation]) { (seen, entry) =>
            entry.logpage.filter(id => pages(id) && !seen.contains(id)).fold(seen) { id =>
              val by = actor(entry.user, entry.userhidden)
              seen.updated(id, Creation(by, entry.timestamp))
            }
          }

    private def firstRevision(page: PageId): Option[Creation] =
      val params = RevisionsParams().dir(RevisionsParams.Dir.Newer).limit(1)
      wiki.pager(Revisions.historyById(page, FirstRevision, params)).take(1).headOption.map { row =>
        Creation(actor(row.user, row.userhidden), row.timestamp)
      }

    def edits(article: PageTitle, period: Period): Vector[Edit] =
      val params = RevisionsParams()
        .start(period.from)
        .end(lastSecondBefore(period.until))
        .dir(RevisionsParams.Dir.Newer)
      val rows = wiki.pager(Revisions.history(article, EditFields, params)).all
      val read = rows.map(row => row.revid -> row.bytes).toMap
      val sizes = read ++ sizesOf(rows.flatMap(_.parentid).filterNot(read.contains))
      rows.map { row =>
        val before = row.parentid.fold(Option(0L))(sizes.get)
        Edit(
          actor(row.user, row.userhidden),
          row.timestamp,
          before.fold(0L)(row.bytes - _),
          row.tags.contains(RevertedTag),
          row.tags.exists(RestoringTags)
        )
      }

    /** The sizes of the revisions that can be read: a deleted one is left out. */
    private def sizesOf(revisions: Vector[RevisionId]): Map[RevisionId, Long] =
      if revisions.isEmpty then Map.empty
      else
        wiki.query
          .revIds(revisions)
          .prop(Revisions(Revisions.ids ++ Revisions.size))
          .pages
          .all
          .collect { case PageResult.Found(_, _, _, props, _) => props.revisions }
          .flatten
          .map(row => row.revid -> row.bytes)
          .toMap

    def files(category: String, withAuthor: Boolean): Vector[FileFacts] =
      for
        file <- listed(Category(nameIn(Namespace.Category, category)), withAuthor)
        first <- firstVersion(file)
      yield FileFacts(
        file.title,
        actor(first.user, first.userhidden),
        first.timestamp,
        file.author
      )

    /** The category's files. A redirect to a file is left out: the wiki answers it with its
      * target's versions, so it would count the target again.
      */
    private def listed(category: CategoryTitle, withAuthor: Boolean): Vector[ListedFile] =
      val members =
        CategoryMembersParams().title(category).`type`(CategoryMembersParams.Type.File)
      val files = wiki.query
        .generator(CategoryMembers(members))
        .prop(Info())
        .prop(ImageInfo(VersionFields, ImageInfoParams().limit(TwoVersions)))
      // Each answer's texts are read for the author and dropped.
      val answers =
        if withAuthor then
          files.prop(Revisions(Revisions.content)).pages.map {
            case PageResult.Found(_, ns, title, props, _) if !props.info.redirect =>
              val text = props.revisions.headOption.flatMap(_.content)
              title
                .asFile(ns)
                .map(ListedFile(_, props.imageinfo, text.flatMap(AuthorField.account)))
            case _ => None
          }
        else
          files.pages.map {
            case PageResult.Found(_, ns, title, props, _) if !props.info.redirect =>
              title.asFile(ns).map(ListedFile(_, props.imageinfo, None))
            case _ => None
          }
      answers.all.flatten

    /** The file's oldest version that has a time, else its oldest; `None` only for a page of the
      * namespace without a file.
      */
    private def firstVersion(file: ListedFile): Option[VersionFields.Row] =
      val all =
        if file.versions.size < TwoVersions then file.versions
        else wiki.pager(ImageInfo.history(file.title, VersionFields)).all
      all.findLast(_.timestamp.nonEmpty).orElse(all.lastOption).orElse(file.versions.lastOption)

    def accounts(names: Vector[String]): Map[String, AccountFacts] =
      val found = names
        .grouped(Users.MaxNames)
        .flatMap(asked => wiki.pager(Users.byNames(asked.map(UserName(_)), AccountFields)).all)
        .collect { case UserLookup.Found(row) =>
          row.name.value -> AccountFacts(
            row.name.value,
            row.registration,
            row.groups.contains(BotGroup)
          )
        }
        .toMap
      val answered = for
        name <- names
        written <- AccountName.normal(name)
        account <- found.get(written)
      yield name -> account
      answered.toMap

    def editedIn(name: String, period: Period): Boolean =
      hasEdit(wiki, contributions(name, period))

    def tagged(account: String, tag: Hashtag, period: Period): Vector[TaggedEdit] =
      for
        edit <- wiki.pager(UserContribs(SummaryFields, contributions(account, period))).all
        if !edit.commenthidden && edit.comment.exists(tag.isIn)
      yield TaggedEdit(
        PageRef(edit.ns, edit.title),
        edit.timestamp,
        edit.tags.contains(RevertedTag),
        edit.tags.exists(RestoringTags)
      )
