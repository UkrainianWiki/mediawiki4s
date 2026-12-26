package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.text.Normalizer
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

import scala.concurrent.duration.{DurationInt, FiniteDuration}
import scala.jdk.DurationConverters.*

import ua.org.wikimedia.mediawiki4s.id.UserId
import ua.org.wikimedia.mediawiki4s.record.{Contributor, FileSummary}
import ua.org.wikimedia.mediawiki4s.replicas.{Account, Page, ReplicaError, Replicas}
import ua.org.wikimedia.mediawiki4s.session.UserGroup
import ua.org.wikimedia.mediawiki4s.title.*
import ua.org.wikimedia.mediawiki4s.user.UserName

/** A wiki's replica cannot be read, or is too far behind, so the run stops: `line` says why and
  * what to do.
  */
private[metrics] final class ReplicaRefused(val line: String) extends RuntimeException(line)

/** The wikis of `under`, with accounts, the pages of a category or with a template, and the first
  * versions of files answered by the wikis' replicas; `tables` gives that of a wiki by its id, and
  * `titles` how a wiki writes its titles.
  *
  * Nothing is asked of `under` in place of a replica. When one cannot be read, or is more than
  * [[CachedReads.MaxAge]] behind, the read fails with a [[ReplicaRefused]], and so does every read
  * after it, of any wiki, since the run is to stop.
  *
  * An answer is as old as the replica was behind when it was asked; [[timed]] tells it.
  */
final class ReplicaReads private[metrics] (
    under: Wikis,
    tables: String => WikiTables,
    titles: String => TitleCodec,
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
    def apply(wiki: String): WikiReads = readsOf(wiki, live, progress.more)

  def source: ReadSource = ReadSource.Replicas

  def ready(wikis: Vector[String]): Unit =
    under.ready(wikis)
    for wiki <- wikis.distinct do
      ask(wiki, _.lag)(_ => ())
      ask(wiki, _.linksLag)(_ => ())

  def apply(wiki: String): WikiReads = readsOf(wiki, under, (_, _) => ())

  private def readsOf(wiki: String, live: Wikis, told: (ActivityStep, Int) => Unit): WikiReads =
    goOn()
    ReplicaWiki(wiki, live(wiki), told)

  /** An answer of a replica is asked for now, however far that is behind. */
  def timed[A](read: => A): (A, Option[AnswerAge]) =
    val before = oldest.get
    oldest.set(None)
    try
      val (answer, ofUnder) = under.timed(read)
      val at = (ofUnder.map(_.at).toVector ++ oldest.get).minOption
      answer -> at.map(AnswerAge(_, ofUnder.exists(_.wasSaved)))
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
    * of the replica has done is `told`, as [[LiveReads]] tells it of the same read.
    */
  private final class ReplicaWiki(
      wiki: String,
      live: WikiReads,
      told: (ActivityStep, Int) => Unit
  ) extends WikiReads:

    export live.{accounts as _, accountsById as _, category as _, files as _, template as _, *}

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

    /** The versions of `files`: those that the wiki only shows are Commons'. */
    private def uploadsOf(files: Vector[FileName]): Map[FileName, FileSummary] =
      if files.isEmpty then Map.empty
      else
        val own = ask(wiki, _.lag)(_.uploads(files))
        val shared = files.filterNot(own.contains)
        if shared.isEmpty || PageKey.isCommons(wiki) then own
        else own ++ ask(Commons, _.lag)(_.uploads(shared))

    /** `title`, written with or without the prefix of `ns`, as the wiki writes it. A prefix of
      * another namespace is a part of the name. `None` for a text that is no title there, or that
      * only the wiki itself can tell.
      */
    private def titleIn(ns: Namespace, title: String): Option[Title] =
      val codec = titles(wiki)
      def read(text: String) = codec.parse(text).toOption.filter(of => of.ns == ns && isHere(of))
      val clean = Normalizer.normalize(Invisible.replaceAllIn(title, ""), Normalizer.Form.NFC)
      if OnlyByTheWiki.findFirstIn(clean).nonEmpty then None
      else read(clean).orElse(read(s"${Namespace.CanonicalNames(ns)}:$clean"))

    /** Sorted, since a replica promises no order. */
    private def refsOf(pages: Vector[Page]): Vector[PageRef] =
      val codec = titles(wiki)
      pages
        .map(page =>
          val text = page.title.text
          PageRef(page.title.ns, codec.title(page.title.ns, text).getOrElse(text.inMain))
        )
        .sortBy(page => (page.ns.value, page.title.value))

object ReplicaReads:

  /** The wikis of `under`, with those reads by `replicas`; `titles` tells how a wiki writes its
    * titles.
    */
  def apply(
      under: Wikis,
      replicas: Replicas,
      titles: String => TitleCodec,
      now: () => Instant
  ): ReplicaReads =
    val limited = replicas.within(QueryLimit)
    new ReplicaReads(under, wiki => LiveTables(limited.wiki(wiki)), titles, now)

  /** What a line about replicas that cannot be read ends with. */
  private[metrics] val InsteadOfReplicas =
    "run again later, or with --no-replicas to ask the wikis' API instead"

  /** How long one query may take. Those of the bot take seconds, a very large category a minute or
    * two. Without a limit a connection that broke without a word would hold the run for hours.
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
    case Contributor.Named(_, name)     => Actor.Account(name.value)
    case Contributor.Temporary(_, _)    => Actor.Temporary
    case Contributor.Ip(_)              => Actor.Ip
    case Contributor.Unregistered(name) => Actor.Account(name)
    case Contributor.Hidden             => Actor.Hidden
