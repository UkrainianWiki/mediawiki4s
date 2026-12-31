package ua.org.wikimedia.mediawiki4s.bots.metrics.reads

import java.text.Normalizer
import java.time.{Duration, Instant}
import java.util.concurrent.atomic.AtomicReference

import scala.concurrent.duration.{DurationInt, FiniteDuration}
import scala.jdk.DurationConverters.*

import ua.org.wikimedia.mediawiki4s.bots.metrics.count.PageKey
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{AccountName, Hashtag, Period}
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.{ActivityStep, ReadProgress}
import ua.org.wikimedia.mediawiki4s.id.{PageId, UserId}
import ua.org.wikimedia.mediawiki4s.record.{Contributor, FileSummary}
import ua.org.wikimedia.mediawiki4s.replicas.{Account, Page, ReplicaError, Replicas, Revision}
import ua.org.wikimedia.mediawiki4s.session.UserGroup
import ua.org.wikimedia.mediawiki4s.title.{PageRef as _, *}
import ua.org.wikimedia.mediawiki4s.user.UserName

/** A wiki's replica cannot be read, or is too far behind, so the run stops: `line` says why and
  * what to do.
  */
private[metrics] final class ReplicaRefused(val line: String) extends RuntimeException(line)

/** The wikis of `under`, with accounts, the pages of a category or with a template, the first
  * versions of files, who began a page, and edits answered by the wikis' replicas; `tables` gives
  * that of a wiki by its id, `titles` how a wiki writes its titles, and `creations` what its log
  * has of the pages created in a period, as [[LiveReads.creations]].
  *
  * What a replica that answers cannot tell (the length of a hidden text, a page it does not have
  * yet) is asked of `under`, but nothing in place of a replica that fails. When one cannot be read,
  * or is more than [[CachedReads.MaxAge]] behind, the read fails with a [[ReplicaRefused]], and so
  * does every read after it, of any wiki, since the run is to stop.
  *
  * An answer is as old as the replica was behind when it was asked; [[timed]] tells it.
  */
final class ReplicaReads private[metrics] (
    under: Wikis,
    tables: String => WikiTables,
    titles: String => TitleCodec,
    creations: (String, Set[PageId], Period) => Map[PageId, Begun],
    now: () => Instant
) extends Wikis:
  all =>
  import ReplicaReads.*

  /** Why the run is to stop; `None` while it goes on. */
  private val refusal = AtomicReference(Option.empty[ReplicaRefused])

  /** How old what this thread was given in the [[timed]] read that runs is. */
  private val oldest = ThreadLocal.withInitial[Option[Instant]](() => None)

  /** The replicas tell `progress` of a read once it is whole. */
  override def tellingTo(progress: ReadProgress): Wikis = Heard(progress)

  /** These same wikis, telling `progress`: a refusal stops them all. */
  private final class Heard(progress: ReadProgress) extends Wikis:
    private val live = under.tellingTo(progress)
    export all.{editedAnywhereBefore, hashtagTool, ready, registeredGlobally, source, timed}
    def apply(wiki: String): WikiReads = readsOf(wiki, live, Some(progress))

  def source: ReadSource = ReadSource.Replicas

  def ready(wikis: Vector[String]): Unit =
    under.ready(wikis)
    for wiki <- wikis.distinct do
      ask(wiki, _.lag)(_ => ())
      ask(wiki, _.linksLag)(_ => ())

  def apply(wiki: String): WikiReads = readsOf(wiki, under, None)

  private def readsOf(wiki: String, live: Wikis, progress: Option[ReadProgress]): WikiReads =
    goOn()
    ReplicaWiki(wiki, live(wiki), progress)

  /** An answer of a replica is asked for now, however far that is behind, and so is one for which a
    * replica was asked beside a kept answer of the wiki.
    */
  def timed[A](read: => A): (A, Option[AnswerAge]) =
    val before = oldest.get
    oldest.set(None)
    try
      val (answer, ofUnder) = under.timed(read)
      val at = (ofUnder.map(_.at).toVector ++ oldest.get).minOption
      answer -> at.map(AnswerAge(_, oldest.get.isEmpty && ofUnder.exists(_.wasSaved)))
    finally oldest.set((before.toVector ++ oldest.get).minOption)

  def registeredGlobally(name: String): Option[Instant] =
    goOn()
    under.registeredGlobally(name)

  def editedAnywhereBefore(name: String, at: Instant): Option[Boolean] =
    goOn()
    under.editedAnywhereBefore(name, at)

  def hashtagTool(wiki: String, tag: Hashtag, period: Period): ToolRead =
    goOn()
    under.hashtagTool(wiki, tag, period)

  private def goOn(): Unit = refusal.get.foreach(refused => throw refused)

  /** What `read` gives of the tables of `wiki`, its age noted by how far `behind` they were just
    * before.
    */
  private def ask[A](wiki: String, behind: WikiTables => FiniteDuration)(read: WikiTables => A): A =
    goOn()
    val asked = now()
    try
      val of = replicaOf(wiki)
      val lag = behind(of).toJava
      if lag.compareTo(CachedReads.MaxAge) > 0 then
        stop(wiki, s"it is ${lag.toHours.toString} hours behind the wiki")
      val answer = read(of)
      oldest.set((oldest.get.toVector :+ asked.minus(lag)).minOption)
      answer
    catch case e: ReplicaError => stop(wiki, e.getMessage)

  private def replicaOf(wiki: String): WikiTables =
    try tables(wiki)
    // The id names no database.
    catch case e: IllegalArgumentException => stop(wiki, e.getMessage)

  private def stop(wiki: String, why: String): Nothing =
    val refused = ReplicaRefused(s"the replica of $wiki cannot be read: $why: $InsteadOfReplicas")
    throw refusal.updateAndGet(_.orElse(Some(refused))).getOrElse(refused)

  /** One wiki: what its replica tells, and all else from `live`. How many things of a step a read
    * of the replica has done is told to `progress`, as [[LiveReads]] tells it of the same read;
    * what the wiki is asked in the replica's place, `live` tells.
    */
  private final class ReplicaWiki(
      wiki: String,
      live: WikiReads,
      progress: Option[ReadProgress]
  ) extends WikiReads:

    // An account's own edits with a hashtag (`tagged`) are never asked: `allTagged` has everybody's.
    export live.{
      accounts as _,
      accountsById as _,
      allTagged as _,
      begun as _,
      category as _,
      creators as _,
      editedIn as _,
      edits as _,
      files as _,
      namesAtOnce as _,
      template as _,
      *
    }

    private def told(step: ActivityStep, things: Int): Unit = progress.foreach(_.more(step, things))

    def namesAtOnce: Int = AtOnce

    def accounts(names: Vector[String]): Map[String, AccountFacts] =
      val written = for
        name <- names
        normal <- AccountName.normal(name)
      yield name -> UserName(normal)
      if written.isEmpty then Map.empty
      else
        val found =
          ask(wiki, _.lag)(_.accounts(written.map((_, normal) => normal).distinct))
        told(ActivityStep.Accounts, names.size)
        written.flatMap((name, normal) => found.get(normal).map(name -> factsOf(_))).toMap

    def accountsById(ids: Vector[UserId]): Map[UserId, AccountFacts] =
      if ids.isEmpty then Map.empty
      else
        ask(wiki, _.lag)(_.accountsById(ids.distinct)).map((id, account) => id -> factsOf(account))

    /** A title that the wiki would not take is given to it, so that its refusal is the same. */
    def category(title: String): CategoryRead =
      titleIn(Namespace.Category, title).fold(live.category(title)) { category =>
        val members = ask(wiki, _.linksLag)(_.members(nameOf(category)))
        told(ActivityStep.Lists, members.size)
        val (subcategories, pages) = members.partition(_.title.ns == Namespace.Category)
        CategoryRead(refsOf(pages), subcategories.size)
      }

    def template(title: String): Vector[PageRef] =
      titleIn(Namespace.Template, title).fold(live.template(title)) { template =>
        refsOf(
          ask(wiki, _.linksLag)(of =>
            of.withTemplate(template, Namespace.Main) ++ of.withTemplate(template, Namespace.Talk)
          )
        )
      }

    /** The author is in a page's text, which only the wiki gives, and it gives the versions with
      * it.
      */
    def files(category: String, withAuthor: Boolean): Vector[FileFacts] =
      if withAuthor then live.files(category, withAuthor)
      else
        titleIn(Namespace.Category, category).fold(live.files(category, withAuthor)) { of =>
          val members = ask(wiki, _.linksLag)(_.members(nameOf(of), Namespace.File))
          val names = members
            .filterNot(_.redirect)
            .map(page => FileName(page.title.text.value))
            .sortBy(_.value)
          val versions = uploadsOf(names)
          told(ActivityStep.Files, members.size)
          for
            name <- names
            file <- versions.get(name)
            first <- file.first
          yield FileFacts(
            name.title,
            first.contributor.fold(Actor.Hidden)(actor),
            first.timestamp,
            None
          )
        }

    /** What the wiki logged comes first, as from the wiki itself: a page may have been given older
      * revisions since.
      */
    def begun(pages: Vector[PageFacts], period: Period): Map[PageId, Begun] =
      val ids = pages.map(_.id).distinct
      if ids.isEmpty then Map.empty
      else
        goOn()
        val (logged, age) = under.timed(creations(wiki, ids.toSet, period))
        if age.exists(_.wasSaved) then
          progress.foreach(_.saved(ActivityStep.Beginnings, logged.size))
        else told(ActivityStep.Beginnings, logged.size)
        val first = firstOf(ids.filterNot(logged.contains))
        told(ActivityStep.Beginnings, first.size)
        val known =
          logged ++ first.map((id, one) => id -> Begun(one.record.timestamp, Some(madeBy(one))))
        known ++ ofWiki(pages.filterNot(page => known.contains(page.id)))(live.begun(_, period))

    def creators(pages: Vector[PageFacts]): Map[PageId, Actor] =
      val known = firstOf(pages.map(_.id).distinct).map((id, one) => id -> madeBy(one))
      known ++ ofWiki(pages.filterNot(page => known.contains(page.id)))(live.creators)

    /** What the wiki itself answers about `pages`, which the replica cannot tell: it may be behind,
      * and lacks the length of a text that is hidden.
      */
    private def ofWiki[A](pages: Vector[PageFacts])(
        ask: Vector[PageFacts] => Map[PageId, A]
    ): Map[PageId, A] =
      if pages.isEmpty then Map.empty
      else
        goOn()
        ask(pages)

    private def firstOf(pages: Vector[PageId]): Map[PageId, Revision] =
      if pages.isEmpty then Map.empty else ask(wiki, _.lag)(_.firstRevisions(pages))

    /** A page with a change whose size the replica does not have is asked of the wiki. */
    def edits(pages: Vector[PageFacts], period: Period): Map[PageId, Vector[Edit]] =
      val ids = pages.map(_.id).distinct
      if ids.isEmpty then Map.empty
      else
        val (made, tags) = ask(wiki, _.lag) { of =>
          val made = of.revisionsOf(ids, period).sortBy(inTime)
          (made, of.tagsOf(made.map(_.record.revId)))
        }
        val byPage = made.groupBy(_.record.pageId)
        val (lacking, whole) = pages
          .distinctBy(_.id)
          .partition(page => byPage.get(Some(page.id)).exists(_.exists(_.delta.isEmpty)))
        val known = whole.map { page =>
          val edits = for
            one <- byPage.getOrElse(Some(page.id), Vector.empty)
            delta <- one.delta
          yield
            val marks = tags.getOrElse(one.record.revId, Set.empty)
            Edit(
              madeBy(one),
              one.record.timestamp,
              delta,
              marks.contains(LiveReads.RevertedTag),
              marks.exists(LiveReads.RestoringTags)
            )
          page.id -> edits
        }
        told(ActivityStep.Edits, whole.size)
        known.toMap ++ ofWiki(lacking)(live.edits(_, period))

    /** The edits on a page deleted since are not in the replica, and nothing tells of them. The
      * replica is asked for every summary with a `#`, since it does not take the same letters for
      * one as [[Hashtag.isIn]] does; it reads all summaries of the period in either case. That is
      * every edit of the wiki, so it is asked about a week at a time, each within its own time
      * limit.
      */
    def allTagged(tag: Hashtag, period: Period): Option[AllTagged] =
      val (made, tags, found) = ask(wiki, _.lag) { of =>
        val made = weeksOf(period)
          .flatMap(
            of.mentioning(Hashtag.Sign, _)(one =>
              !isImported(one) && one.record.comment.exists(tag.isIn)
            )
          )
          .sortBy(inTime)
        val pages = made.flatMap(_.record.pageId).distinct
        (made, of.tagsOf(made.map(_.record.revId)), of.pages(pages))
      }
      val edits = for
        one <- made
        id <- one.record.pageId
        page <- found.get(id)
      yield
        val marks = tags.getOrElse(one.record.revId, Set.empty)
        madeBy(one) -> TaggedEdit(
          Some(id),
          refOf(page.title),
          one.record.revId,
          one.record.timestamp,
          marks.contains(LiveReads.RevertedTag),
          marks.exists(LiveReads.RestoringTags)
        )
      // Deleted between the two questions.
      val gone = made.flatMap(_.record.pageId).distinct.filterNot(found.contains)
      Some(AllTagged(edits, gone.map(GonePage(_, None))))

    def editedIn(names: Set[String], period: Period): Set[String] =
      val written = for
        name <- names.toVector
        normal <- AccountName.normal(name)
      yield name -> normal
      if written.isEmpty then Set.empty
      else
        val asked = written.map((_, normal) => UserName(normal)).distinct
        val found = ask(wiki, _.lag)(_.editorsAmong(asked, period)).flatMap(nameOf)
        written.collect { case (name, normal) if found(normal) => name }.toSet

    /** The versions of `files`: those that the wiki only shows are Commons'. */
    private def uploadsOf(files: Vector[FileName]): Map[FileName, FileSummary] =
      if files.isEmpty then Map.empty
      else
        val own = ask(wiki, _.lag)(_.uploads(files))
        val shared = files.filterNot(own.contains)
        if shared.isEmpty || PageKey.isCommons(wiki) then own
        else own ++ ask(Commons, _.lag)(_.uploads(shared))

    /** `title`, written with or without the prefix of `ns`, as the wiki writes it. A prefix of
      * another namespace is a part of the name. Its letters are composed (Unicode's NFC) and its
      * direction marks taken off first, as the wiki does. `None` for a text that is no title there,
      * or that only the wiki itself can tell.
      */
    private def titleIn(ns: Namespace, title: String): Option[Title] =
      val codec = titles(wiki)
      def read(text: String) = codec.parse(text).toOption.filter(of => of.ns == ns && isHere(of))
      val clean = Normalizer.normalize(Invisible.replaceAllIn(title, ""), Normalizer.Form.NFC)
      if OnlyByTheWiki.findFirstIn(clean).nonEmpty then None
      else read(clean).orElse(read(s"${Namespace.CanonicalNames(ns)}:$clean"))

    /** Sorted, since a replica promises no order. */
    private def refsOf(pages: Vector[Page]): Vector[PageRef] =
      pages.map(page => refOf(page.title)).sortBy(page => (page.ns.value, page.title.value))

    private def refOf(title: Title): PageRef =
      PageRef(title.ns, titles(wiki).title(title.ns, title.text).getOrElse(title.text.inMain))

object ReplicaReads:

  /** The wikis of `under`, with those reads by `replicas`; `titles` tells how a wiki writes its
    * titles, and `creations` what its log of created pages has.
    */
  def apply(
      under: Wikis,
      replicas: Replicas,
      titles: String => TitleCodec,
      creations: (String, Set[PageId], Period) => Map[PageId, Begun],
      now: () => Instant
  ): ReplicaReads =
    val limited = replicas.within(QueryLimit)
    new ReplicaReads(under, wiki => LiveTables(limited.wiki(wiki)), titles, creations, now)

  /** What a line about replicas that cannot be read ends with. */
  private[metrics] val InsteadOfReplicas =
    "run again later, or with --no-replicas to ask the wikis' API instead"

  /** How many names or pages one question to a replica takes. */
  private[metrics] val AtOnce = 500

  /** How long the edits of a whole wiki are asked for at once. */
  private val AWeek = Duration.ofDays(7)

  /** `period` in weeks from its beginning, the last one maybe shorter: together all of it, and no
    * instant twice.
    */
  private def weeksOf(period: Period): Vector[Period] =
    val starts =
      Iterator.iterate(period.from)(_.plus(AWeek)).takeWhile(_.isBefore(period.until)).toVector
    starts.map(from => Period(from, Vector(from.plus(AWeek), period.until).min))

  /** How long one query may take. Those of the bot take seconds, a very large category or a week of
    * the largest wikis' edits a minute or two. Without a limit a connection that broke without a
    * word would hold the run for hours.
    */
  private val QueryLimit = 10.minutes

  /** The marks of direction that a wiki drops from a title. They come along with a copied one. */
  private val Invisible = "[\\u200E\\u200F\\u202A-\\u202E]".r

  /** What a wiki refuses in a title, or reads as something else, and `TitleCodec` does not: a
    * percent sequence, a character reference, a signature and a relative path.
    */
  private val OnlyByTheWiki =
    ("""%[0-9A-Fa-f]{2}|&(?:#\d+|#[xX][0-9A-Fa-f]+|[\w\x{80}-\x{10FFFF}]+);|~~~""" +
      """|(?:^|[:/])[\s_]*\.{1,2}(?:/|[\s_]*(?:#|$))""").r

  private val Commons = "commons.wikimedia"

  /** In what order the edits of a page are given: a second may have several. */
  private def inTime(one: Revision): (Instant, Long) =
    (one.record.timestamp, one.record.revId.value)

  private def madeBy(one: Revision): Actor = one.record.contributor.fold(Actor.Hidden)(actor)

  /** Whether the revision was made on another wiki, as [[HistoryReads]] tells it. */
  private def isImported(one: Revision): Boolean = one.record.contributor.exists {
    case Contributor.Unregistered(name) => !AccountName.isAddress(name)
    case _                              => false
  }

  /** The name by which a wiki's revisions show `contributor`. */
  private def nameOf(contributor: Contributor): Option[String] = contributor match
    case Contributor.Named(_, name)     => Some(name.value)
    case Contributor.Temporary(_, name) => Some(name.value)
    case Contributor.Ip(address)        => Some(address)
    case Contributor.Unregistered(name) => Some(name)
    case Contributor.Hidden             => None

  private def isHere(title: Title): Boolean = title.interwiki.isEmpty

  private def nameOf(category: Title): CategoryName = CategoryName(category.text.value)

  private def factsOf(account: Account): AccountFacts =
    AccountFacts(
      account.id,
      account.name.value,
      account.registered,
      account.groups.contains(UserGroup.Bot)
    )

  /** As [[LiveReads.actor]]: an imported name without an account here is an account's all the same.
    */
  private[metrics] def actor(contributor: Contributor): Actor = contributor match
    case Contributor.Named(_, name)  => Actor.Account(name.value)
    case Contributor.Temporary(_, _) => Actor.Temporary
    case Contributor.Ip(_)           => Actor.Ip
    // An old address with its end hidden.
    case Contributor.Unregistered(name) if AccountName.isAddress(name) => Actor.Ip
    case Contributor.Unregistered(name)                                => Actor.Account(name)
    case Contributor.Hidden                                            => Actor.Hidden
