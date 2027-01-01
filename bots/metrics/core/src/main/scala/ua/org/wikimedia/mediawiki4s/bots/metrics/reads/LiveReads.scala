package ua.org.wikimedia.mediawiki4s.bots.metrics.reads

import java.time.temporal.ChronoUnit.SECONDS
import java.time.{Duration, Instant}
import java.util.concurrent.{ConcurrentHashMap, ConcurrentLinkedQueue}

import scala.annotation.tailrec

import sttp.model.Uri
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.{Continuation, Pager}
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{AccountName, Hashtag, Period}
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.{ActivityStep, ReadProgress}
import ua.org.wikimedia.mediawiki4s.bots.{ReadingSite, Site}
import ua.org.wikimedia.mediawiki4s.cache.AnswerCache
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.model.UserLookup
import ua.org.wikimedia.mediawiki4s.modules.{Edit as _, *}
import ua.org.wikimedia.mediawiki4s.query.{ListModule, PageResult, TitleMap}
import ua.org.wikimedia.mediawiki4s.session.UserInfo
import ua.org.wikimedia.mediawiki4s.title.{PageRef as TitleRef, *}
import ua.org.wikimedia.mediawiki4s.user.{TemporaryNames, UserName, UserTarget}
import ua.org.wikimedia.mediawiki4s.wikimedia.GlobalUserInfo
import ua.org.wikimedia.mediawiki4s.wikisource.ProofreadInfo
import ua.org.wikimedia.mediawiki4s.wikisource.model.ProofreadSetup
import ua.org.wikimedia.mediawiki4s.{ApiError, Wiki}

/** The Wikimedia wikis, read through the library's bindings, and the hashtag tool. A wiki's id is
  * `{language}.{project}` or a project's own (`Site.wikimediaWiki`).
  *
  * Each wiki is opened with `open` on its first read, once, also when several threads ask at the
  * same time; a wiki that fails to open is tried again by the next read. [[close]] closes those
  * that were opened, once no read is running. `answers` keeps the wikis' answers, when `open` gives
  * wikis whose backend it is over; every read asks on the caller's thread, so it tells their age.
  */
final class LiveReads(
    open: Site => ReadingSite,
    tool: HashtagTool,
    answers: Option[AnswerCache] = None
) extends Wikis,
      AutoCloseable:
  import LiveReads.*

  private val wikis = ConcurrentHashMap[Uri, OnFirstRead]()
  private val opened = ConcurrentLinkedQueue[ReadingSite]()

  /** A lazy value of its own for each wiki, so that opening one keeps no other waiting. */
  private final class OnFirstRead(site: Site):
    lazy val reading: ReadingSite =
      val reading = open(site)
      opened.add(reading): Unit
      reading

  /** The wiki by its address, so that it is one wiki whatever id it is asked by. */
  private def readingOf(site: Site): ReadingSite =
    wikis.computeIfAbsent(site.endpoint, _ => OnFirstRead(site)).reading

  private def wikiOf(site: Site): Wiki[Identity] = readingOf(site).wiki

  def apply(wiki: String): WikiReads = reads(wiki, None)

  private def reads(wiki: String, progress: Option[ReadProgress]): WikiReads =
    LiveWiki(wiki, () => readingOf(Site.wikimediaWiki(wiki)), answers, userOf, progress)

  override def tellingTo(progress: ReadProgress): Wikis = Heard(this, progress)

  def timed[A](read: => A): (A, Option[AnswerAge]) =
    val (answer, oldest) = ageOf(answers)(read)
    (answer, oldest.map(AnswerAge(_, wasSaved = true)))

  def source: ReadSource = ReadSource.Api

  /** A wiki that does not answer keeps no other from being counted, so nothing is asked here. */
  def ready(wikis: Vector[String]): Unit = ()

  /** How a wiki, by its id, writes its titles. */
  def titles(wiki: String): TitleCodec =
    ofSite(answers)(wikiOf(Site.wikimediaWiki(wiki)).site.titleCodec)

  /** The creations of `pages` that a wiki, by its id, logged in `period`, by the page's id, which a
    * move keeps; none for a period too long to read its log. A creation that is hidden, older than
    * the log or made without an entry (an import) is not there.
    */
  private[metrics] def creations(
      wiki: String,
      pages: Set[PageId],
      period: Period
  ): Map[PageId, Begun] = creationsIn(wikiOf(Site.wikimediaWiki(wiki)), period, pages)

  /** The account whose user page, or a subpage of it, the link `target` written on `wiki` leads to,
    * there or on another Wikimedia wiki, by what the wiki it ends at calls its user pages. Each
    * wiki on the way is asked only when the rest of the link may still have a prefix. A wiki that
    * only its members read tells nothing, so a link there names nobody.
    */
  @tailrec
  private def userOf(wiki: Wiki[Identity], target: String): Option[String] =
    ofSite(answers)(wiki.site.titleCodec).parse(target).toOption match
      case Some(Title(_, rest, _, Some(prefix))) if rest.value.contains(':') =>
        wikiAt(ofSite(answers)(wiki.site.info), prefix) match
          case Some(site) if ofSite(answers)(isReadable(wikiOf(site))) =>
            userOf(wikiOf(site), rest.value)
          case _ => None
      case Some(Title(Namespace.User, text, _, None)) =>
        AccountName.normal(text.value.takeWhile(_ != '/'))
      case _ => None

  def registeredGlobally(name: String): Option[Instant] =
    val started = Instant.now()
    val (unified, kept) =
      ageOf(answers)(wikiOf(Central).call(GlobalUserInfo.byName(UserName(name))))
    val asked = kept.getOrElse(started)
    unified.map(_.registration).filter(_.isBefore(asked.minus(StandInMargin)))

  def editedAnywhereBefore(name: String, at: Instant): Option[Boolean] =
    for unified <- wikiOf(Central).call(
        GlobalUserInfo.byName(UserName(name), GlobalUserInfo.merged)
      )
    yield
      // The wiki with the most edits is the likeliest to have an early one.
      unified.merged.filter(_.editCount > 0).sortBy(-_.editCount).exists { account =>
        hasEdit(
          wikiOf(Site.wikimedia(account.wiki, account.url)),
          UserContribsParams(UserContribsParams.By.Users(Seq(UserName(name))))
            .start(lastSecondBefore(at))
        )
      }

  def hashtagTool(wiki: String, tag: Hashtag, period: Period): ToolRead =
    tool.read(wiki, tag, period)

  def close(): Unit =
    Iterator.continually(Option(opened.poll())).takeWhile(_.nonEmpty).flatten.foreach(_.close())

private[metrics] object LiveReads:

  /** The wikis of `under`, telling `progress` how far their long reads are. */
  private final class Heard(under: LiveReads, progress: ReadProgress) extends Wikis:
    export under.{editedAnywhereBefore, hashtagTool, ready, registeredGlobally, source, timed}
    def apply(wiki: String): WikiReads = under.reads(wiki, Some(progress))

  /** The address of an interwiki link to a wiki's page. Others lead to tools, such as Phabricator.
    */
  private val PagesAddress = """https://([^/]+)/wiki/\$1""".r

  /** The code by which a private wiki refuses everybody else. */
  private val PrivateWiki = "readapidenied"

  /** Whether the wiki lets this reader see what it says of itself; it is asked once. */
  private def isReadable(wiki: Wiki[Identity]): Boolean =
    try wiki.site.info.namespaces.nonEmpty
    catch case ApiError(PrivateWiki, _, _, _, _) => false

  /** The Wikimedia wiki to which `prefix` leads from the wiki of `info`. */
  private def wikiAt(info: SiteInfo, prefix: String): Option[Site] =
    info.interwikiMap.find(_.prefix.equalsIgnoreCase(prefix)).map(_.url).collect {
      case PagesAddress(host) if Site.isWikimediaHost(host) =>
        Site.wikimedia(host.stripSuffix(".org"), s"https://$host")
    }

  /** Any wiki of the unified accounts answers about them; Commons is one. */
  private val Central = Site.wikimediaWiki("commons.wikimedia")

  /** CentralAuth writes the time of the request for an account without a date. The server's clock
    * may be behind this one, so a date this close before the read is not taken for a real one.
    */
  private val StandInMargin = Duration.ofMinutes(5)

  /** As [[LiveReads.creations]]. */
  private def creationsIn(
      wiki: Wiki[Identity],
      period: Period,
      pages: Set[PageId]
  ): Map[PageId, Begun] =
    val days = Duration.between(period.from, period.until).toDays
    if pages.isEmpty || days > LoggedDays then Map.empty
    else
      val params = LogEventsParams()
        .`type`(LogEventsParams.Type.Create)
        .page(LogEventsParams.Page.InNamespace(Namespace.Main))
        .start(period.from)
        .end(lastSecondBefore(period.until))
        .dir(LogEventsParams.Dir.Newer)
      wiki
        .pager(LogEvents(CreationFields, params))
        .foldLeft(Map.empty[PageId, Begun]) { (seen, entry) =>
          entry.logpage.filter(id => pages(id) && !seen.contains(id)).fold(seen) { id =>
            val by = actor(entry.user, entry.userhidden)
            seen.updated(id, Begun(entry.timestamp, Some(by)))
          }
        }

  /** The longest period whose creations are read from the log, in whole days: a month, also one
    * with the hour more of a clock change.
    */
  private val LoggedDays = 31

  private[metrics] val RevertedTag = "mw-reverted"

  private val UndoTag = "mw-undo"
  private val RollbackTag = "mw-rollback"
  private val ManualRevertTag = "mw-manual-revert"

  /** The tags of an edit that brings back an earlier text. Other ones need another
    * [[KeptEdits.Format]].
    */
  val RestoringTags: Set[String] = Set(UndoTag, RollbackTag, ManualRevertTag)

  private val BotGroup = "bot"

  /** The code by which a wiki refuses a question for a name that no account can have. */
  private val RefusedName = "baduser"

  /** Into how many parts a refused group of names is cut. */
  private val Halves = 2

  /** Enough versions to tell that the latest is not the first. */
  private val TwoVersions = 2

  private val RevisionActor = Revisions.user ++ Revisions.userhidden
  private val FirstRevision = Revisions.timestamp ++ RevisionActor

  /** How many edits have their texts in memory at a time: as many as one answer gives texts. */
  private[metrics] val TextsAtOnce = 50
  private val TextFields = Revisions.ids ++ Revisions.timestamp ++ Revisions.content
  private val EditFields =
    Revisions.ids ++ Revisions.timestamp ++ RevisionActor ++ Revisions.size ++ Revisions.tags
  private val CreationFields = LogEvents.ids ++ LogEvents.timestamp ++ LogEvents.user ++
    LogEvents.userhidden
  private val VersionFields = ImageInfo.timestamp ++ ImageInfo.user ++ ImageInfo.userhidden
  private val SummaryFields =
    UserContribs.ids ++ UserContribs.title ++ UserContribs.timestamp ++ UserContribs.comment ++
      UserContribs.tags
  private val EditorFields = UserContribs.user ++ UserContribs.timestamp
  private val AccountFields = Users.identity ++ Users.registration ++ Users.groups

  /** A file as its category lists it: its versions, the latest first, two at most. */
  private final case class ListedFile(
      title: FileTitle,
      versions: Vector[VersionFields.Row],
      author: Option[String]
  ):
    /** Whether there may be more versions than are listed. */
    def hasHistory: Boolean = versions.size >= TwoVersions

  /** The API takes a bound as part of the span it asks for, and a wiki's times are whole seconds.
    */
  private def lastSecondBefore(at: Instant): Instant = at.minusNanos(1).truncatedTo(SECONDS)

  /** The contributions of `names` in `period`, the oldest of each first. */
  private def contributions(names: Vector[String], period: Period): UserContribsParams =
    UserContribsParams(UserContribsParams.By.Users(names.map(UserName(_))))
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
  def actor(user: Option[UserTarget.Actor], hidden: Boolean): Actor =
    user.filterNot(_ => hidden) match
      case None                                                           => Actor.Hidden
      case Some(UserTarget.Temp(_))                                       => Actor.Temporary
      case Some(UserTarget.Ip(address)) if AccountName.isAddress(address) => Actor.Ip
      case Some(other) => Actor.Account(other.wire)

  /** The page of an answer when it exists; `redirect` tells whether its row is a redirect's. */
  private def pageFacts[R](page: PageResult[R, ?])(redirect: R => Boolean): Option[PageFacts] =
    page match
      case PageResult.Found(id, ns, title, props, _) =>
        Some(PageFacts(id, ns, title, redirect(props)))
      case _ => None

  /** What `read` tells of a wiki itself: its namespaces, its prefixes and how it writes a title.
    * What is read with them is no older for their age, which is not told.
    */
  private def ofSite[A](answers: Option[AnswerCache])(read: => A): A =
    answers.fold(read)(_.untimed(read))

  /** What `read` gives, and when the oldest of the kept answers it was given was asked for. */
  private def ageOf[A](answers: Option[AnswerCache])(read: => A): (A, Option[Instant]) =
    answers.fold((read, None))(_.timed(read))

  /** The reads of the wiki `id`; `connect` gives it, the same one each time. How far the long ones
    * are is told to `progress`.
    */
  private final class LiveWiki(
      id: String,
      connect: () => ReadingSite,
      answers: Option[AnswerCache],
      userOf: (Wiki[Identity], String) => Option[String],
      progress: Option[ReadProgress]
  ) extends WikiReads:

    private def wiki: Wiki[Identity] = connect().wiki

    private def titleCodec: TitleCodec = ofSite(answers)(wiki.site.titleCodec)

    /** What `read` gives; so many more `things` of `step` are then done. */
    private def done[A](step: ActivityStep, things: Int)(read: => A): A =
      val (answer, oldest) = ageOf(answers)(read)
      told(step, things, oldest.nonEmpty)
      answer

    /** Tells that `things` are done, by an answer that `wasSaved` before or was asked for. */
    private def told(step: ActivityStep, things: Int, wasSaved: Boolean): Unit =
      progress.foreach(to => if wasSaved then to.saved(step, things) else to.more(step, things))

    /** Everything that `pager` gives; those of each answer that are `finished` with are done. */
    private def everyOf[A](pager: Pager[Identity, A], step: ActivityStep)(
        finished: A => Boolean
    ): Vector[A] =
      @tailrec
      def from(at: Option[Continuation], before: Vector[A]): Vector[A] =
        val (answer, oldest) = ageOf(answers)(pager.step(at))
        answer.items.filter(finished).foreach(_ => told(step, 1, oldest.nonEmpty))
        val all = before ++ answer.items
        if answer.next.isEmpty then all else from(answer.next, all)
      from(None, Vector.empty)

    /** `title` with the canonical prefix of `ns`, which every wiki takes. A prefix of another
      * namespace is a part of the name.
      */
    private def titleIn(ns: Namespace, title: String): PageTitle =
      PageTitle(s"${Namespace.CanonicalNames(ns)}:${nameIn(ns, title)}")

    /** `title` without the prefix of `ns`, written with or without it. */
    private def nameIn(ns: Namespace, title: String): String =
      titleCodec.parse(title).toOption.filter(_.ns == ns).fold(title)(_.text.value)

    def userPages: Vector[String] =
      val info = ofSite(answers)(wiki.site.info)
      val names = info.namespaces
        .filter(_.id == Namespace.User)
        .flatMap(of => of.name +: of.canonical.toVector)
      val others = info.namespaceAliases.filter(_.id == Namespace.User).map(_.alias)
      (names ++ others).distinct

    def temporaryNames: TemporaryNames = ofSite(answers)(wiki.site.temporaryNames)

    def category(title: String): CategoryRead =
      val pager = wiki.pager(CategoryMembers(categoryNamed(title)))
      val (subcategories, pages) =
        everyOf(pager, ActivityStep.Lists)(_ => true).partition(_.ns == Namespace.Category)
      CategoryRead(pages.map(page => PageRef(page.ns, page.title)), subcategories.size)

    private def categoryNamed(title: String): CategoryTitle =
      Category(nameIn(Namespace.Category, title))

    def categorySizes(titles: Vector[String]): Map[String, CategorySize] =
      if titles.isEmpty then Map.empty
      else
        val named = titles.distinct.map(title => title -> categoryNamed(title))
        val batches =
          wiki.query
            .titles(named.map((_, category) => category).distinct)
            .prop(CategoryInfo())
            .batches
            .all
        val sizes = for
          case PageResult.Found(_, _, title, props, _) <- batches.flatMap(_.pages)
          info <- props.categoryinfo
        yield title -> CategorySize(info.size, info.files)
        val byTitle = sizes.toMap[PageTitle, CategorySize]
        val asked = batches.map(_.titles).foldLeft(TitleMap.empty)(_ ++ _)
        val found = for
          (title, category) <- named
          size <- byTitle.get(asked.resolve(category))
        yield title -> size
        found.toMap

    def template(title: String): Vector[PageRef] =
      val params = EmbeddedInParams(TitleRef.page(titleIn(Namespace.Template, title)))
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

    def pageText(title: String): Option[PageText] =
      val read = for
        case PageResult.Found(id, _, _, props, _) <-
          wiki.query
            .titles(Vector(PageTitle(title)))
            .redirects()
            .prop(Revisions(TextFields))
            .pages
            .all
        latest <- props.revisions
        text <- latest.content
      yield PageText(id, latest.revid, latest.timestamp, text)
      read.headOption

    def pages(titles: Vector[PageTitle]): PagesRead =
      val all = wiki.query.titles(titles).prop(Info()).pages.all
      val absent = all.filter {
        case PageResult.Found(_, _, _, _, _) => false
        case _                               => true
      }
      PagesRead(
        all.flatMap(page => pageFacts(page)(_.info.redirect)).distinctBy(_.id),
        absent.flatMap(_.title).distinct.size
      )

    def pagesById(ids: Vector[PageId]): PagesRead =
      val asked = ids.distinct
      val all = wiki.query.pageIds(asked).prop(Info()).pages.all
      val found = all.flatMap(page => pageFacts(page)(_.info.redirect))
      PagesRead(found, asked.size - found.size)

    def begun(pages: Vector[PageFacts], period: Period): Map[PageId, Begun] =
      val ids = pages.map(_.id).distinct
      val (logged, oldest) = ageOf(answers)(creationsIn(wiki, period, ids.toSet))
      def inLog(id: PageId) =
        val begun = logged.get(id)
        if begun.nonEmpty then told(ActivityStep.Beginnings, 1, oldest.nonEmpty)
        begun
      val found = for
        id <- ids
        begun <- inLog(id).orElse(done(ActivityStep.Beginnings, 1)(firstRevision(id)))
      yield id -> begun
      found.toMap

    private def firstRevision(page: PageId): Option[Begun] =
      val params = RevisionsParams().dir(RevisionsParams.Dir.Newer).limit(1)
      wiki.pager(Revisions.historyById(page, FirstRevision, params)).take(1).headOption.map { row =>
        Begun(row.timestamp, Some(actor(row.user, row.userhidden)))
      }

    def creators(pages: Vector[PageFacts]): Map[PageId, Actor] =
      val made = for
        id <- pages.map(_.id).distinct
        first <- firstRevision(id)
        by <- first.by
      yield id -> by
      made.toMap

    def edits(pages: Vector[PageFacts], period: Period): Map[PageId, Vector[Edit]] =
      pages
        .map(_.id)
        .distinct
        .map(id => id -> done(ActivityStep.Edits, 1)(editsOf(id, period)))
        .toMap

    private def editsOf(page: PageId, period: Period): Vector[Edit] =
      val params = RevisionsParams()
        .start(RevisionsParams.Start.At(period.from))
        .end(RevisionsParams.End.At(lastSecondBefore(period.until)))
        .dir(RevisionsParams.Dir.Newer)
      val rows = wiki.pager(Revisions.historyById(page, EditFields, params)).all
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
        file <- listed(categoryNamed(category), withAuthor)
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
        CategoryMembersParams(TitleRef.category(category)).`type`(CategoryMembersParams.Type.File)
      val files = wiki.query
        .generator(CategoryMembers(members))
        .prop(Info())
        .prop(ImageInfo(VersionFields, ImageInfoParams().limit(TwoVersions)))
      // Each answer's texts are read for the author and dropped.
      val found =
        if withAuthor then
          files.prop(Revisions(Revisions.content)).pages.map {
            case PageResult.Found(_, ns, title, props, _) if !props.info.redirect =>
              val text = props.revisions.headOption.flatMap(_.content)
              title
                .asFile(ns)
                .map(
                  ListedFile(
                    _,
                    props.imageinfo,
                    text.flatMap(AuthorField.account(_)(userOf(wiki, _)))
                  )
                )
            case _ => None
          }
        else
          files.pages.map {
            case PageResult.Found(_, ns, title, props, _) if !props.info.redirect =>
              title.asFile(ns).map(ListedFile(_, props.imageinfo, None))
            case _ => None
          }
      // One with a history is done with once that was asked for.
      everyOf(found, ActivityStep.Files)(!_.exists(_.hasHistory)).flatten

    /** The file's oldest version that has a time, else its oldest; `None` only for a page of the
      * namespace without a file.
      */
    private def firstVersion(file: ListedFile): Option[VersionFields.Row] =
      val all =
        if file.hasHistory then
          done(ActivityStep.Files, 1)(
            wiki.pager(ImageInfo.history(file.title, VersionFields)).all
          )
        else file.versions
      all.findLast(_.timestamp.nonEmpty).orElse(all.lastOption).orElse(file.versions.lastOption)

    def accounts(names: Vector[String]): Map[String, AccountFacts] =
      val found =
        if names.isEmpty then Map.empty
        else
          names
            .grouped(namesAtOnce)
            .flatMap(asked =>
              done(ActivityStep.Accounts, asked.size)(
                accountsOf(Users.byNames(asked.map(UserName(_)), AccountFields))
              )
            )
            .map(account => account.name -> account)
            .toMap
      val answered = for
        name <- names
        written <- AccountName.normal(name)
        account <- found.get(written)
      yield name -> account
      answered.toMap

    def accountsById(ids: Vector[UserId]): Map[UserId, AccountFacts] =
      if ids.isEmpty then Map.empty
      else
        ids.distinct
          .grouped(namesAtOnce)
          .flatMap(asked =>
            accountsOf(Users(AccountFields, UsersParams().which(UsersParams.Which.Ids(asked))))
          )
          .map(account => account.id -> account)
          .toMap

    private def accountsOf(
        users: ListModule[UserLookup[AccountFields.Row]]
    ): Vector[AccountFacts] =
      wiki.pager(users).all.collect { case UserLookup.Found(row) =>
        AccountFacts(
          row.userid,
          row.name.value,
          row.registration,
          row.groups.contains(BotGroup)
        )
      }

    def namesAtOnce: Int = connect().user.fold(UserInfo.MultiValueLimit)(_.multiValueLimit)

    def editedIn(names: Set[String], period: Period): Set[String] =
      val normal = for
        name <- names.toVector
        written <- AccountName.normal(name)
      yield name -> written
      val found = normal
        .map((_, written) => written)
        .distinct
        .sorted
        .grouped(namesAtOnce)
        .flatMap(editorsAmong(_, period))
        .toSet
      normal.collect { case (name, written) if found(written) => name }.toSet

    /** Those of one group of names, in their normal form, who edited in `period`. The wiki refuses
      * the whole question for one name that it cannot read, so the group is then asked in halves,
      * down to that name.
      */
    private def editorsAmong(group: Vector[String], period: Period): Set[String] =
      try seenOf(group, period)
      catch
        case ApiError(RefusedName, _, _, _, _) =>
          if group.sizeIs == 1 then Set.empty
          else
            val (some, others) = group.splitAt(group.size / Halves)
            editorsAmong(some, period) ++ editorsAmong(others, period)

    /** As [[editorsAmong]]. An answer is cut at the wiki's limit, which one busy account may fill,
      * so while it is cut it is asked anew about those not seen in it. Only an answer that shows
      * none of them is continued.
      */
    private def seenOf(group: Vector[String], period: Period): Set[String] =
      @tailrec
      def ask(left: Vector[String], from: Option[Continuation], found: Set[String]): Set[String] =
        val params = contributions(left, period)
        val answer = wiki.pager(UserContribs(EditorFields, params)).step(from)
        val seen = answer.items.flatMap(edit => AccountName.normal(edit.user.wire)).toSet
        val rest = left.filterNot(seen)
        if answer.next.isEmpty || rest.isEmpty then found ++ seen
        else if rest.size == left.size then ask(left, answer.next, found)
        else ask(rest, None, found ++ seen)
      ask(group, None, Set.empty)

    def tagged(account: String, tag: Hashtag, period: Period): Vector[TaggedEdit] =
      for
        edit <- wiki.pager(UserContribs(SummaryFields, contributions(Vector(account), period))).all
        if !edit.commenthidden && edit.comment.exists(tag.isIn)
      yield TaggedEdit(
        Some(edit.pageid),
        PageRef(edit.ns, edit.title),
        edit.revid,
        edit.timestamp,
        edit.tags.contains(RevertedTag),
        edit.tags.exists(RestoringTags)
      )

    /** The wiki finds an edit by its summary only among an account's contributions. */
    def allTagged(tag: Hashtag, period: Period): Option[AllTagged] = None

    def sourceChanges(revisions: Vector[RevisionId]): Map[RevisionId, SourceChange] =
      revisions.distinct
        .grouped(TextsAtOnce)
        .flatMap(of => done(ActivityStep.Sources, of.size)(changesOf(of)))
        .toMap

    /** Only the changes are given; the texts are in the wiki's own answers, where these are kept.
      */
    private def changesOf(revisions: Vector[RevisionId]): Vector[(RevisionId, SourceChange)] =
      val after = textsOf(revisions)
      val before = textsOf(after.flatMap(_.parentid).distinct)
        .map(row => row.revid -> row.content)
        .toMap
      for
        row <- after
        text <- row.content
        earlier <- row.parentid.fold(Some(None))(id => before.get(id).flatten.map(Some(_)))
      yield row.revid -> SourceChange.between(id, earlier, text)

    /** Those of `revisions` that the wiki still has. */
    private def textsOf(revisions: Vector[RevisionId]): Vector[TextFields.Row] =
      if revisions.isEmpty then Vector.empty
      else
        wiki.query
          .revIds(revisions)
          .prop(Revisions(TextFields))
          .pages
          .all
          .collect { case PageResult.Found(_, _, _, props, _) => props.revisions }
          .flatten

    /** It would take the contributions of each account; only the history files are asked. */
    def editedPages(accounts: Set[UserId], period: Period): Option[Map[UserId, EditedPages]] = None

    def works(page: Option[String]): Option[WorksRead] =
      proofreading.map { of =>
        WorksRead(of.pageNamespace, page.fold(Set.empty)(worksOf(_, of.workNamespace)))
      }

    /** The namespaces of the wiki's scanned pages and works; `None` without ProofreadPage. */
    private lazy val proofreading: Option[ProofreadSetup] =
      try Some(ofSite(answers)(wiki.call(ProofreadInfo())))
      catch case _: ModuleUnavailable => None

    /** The works whose pages of the namespace `index` `page` links to. */
    private def worksOf(page: String, index: Namespace): Set[String] =
      val linked = wiki.query
        .titles(Vector(PageTitle(page)))
        .redirects()
        .prop(Links(LinksParams().namespace(index)))
        .pages
        .all
        .collect { case PageResult.Found(_, _, _, props, _) => props.links.map(_.title) }
        .flatten
        .distinct
      if linked.isEmpty then Set.empty
      else
        val led = wiki.query.titles(linked).redirects().titleMap
        val titles = for
          link <- linked
          title <- led.path(link)
          of <- titleCodec.parse(title.value).toOption
          if of.ns == index
        yield of.text.value
        titles.toSet

    /** The levels are told by the marks of every edit of the works; only the files are asked. */
    def proofread(
        works: WorksRead,
        all: Boolean,
        accounts: Set[UserId],
        period: Period
    ): Option[ProofreadRead] = None

    def editedWorks(
        works: WorksRead,
        all: Boolean,
        accounts: Set[UserId],
        period: Period
    ): Option[WorksEditors] = None
