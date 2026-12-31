package ua.org.wikimedia.mediawiki4s.bots.metrics.reads

import java.io.IOException
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.{Duration, Instant}
import java.util.concurrent.atomic.{AtomicReference, LongAdder}

import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Hashtag, Period}
import ua.org.wikimedia.mediawiki4s.cache.KeptFile
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.user.TemporaryNames
import upickle.default.{ReadWriter, read, write}

import InstantCodec.given

/** How large the answers are that a run used, in bytes as they are kept: a measure of the work that
  * they were, whether `saved` before the run or `asked` in it.
  */
final class AnswerSizes:
  private val ofSaved = LongAdder()
  private val ofAsked = LongAdder()

  def saved: Long = ofSaved.sum
  def asked: Long = ofAsked.sum

  private[metrics] def addSaved(bytes: Long): Unit = ofSaved.add(bytes)
  private[metrics] def addAsked(bytes: Long): Unit = ofAsked.add(bytes)

/** The wikis of `under`, with each answer kept in `folder` for [[CachedReads.MaxAge]], or for good
  * with `keep`. An answer read after `now` is used only with `keep`.
  *
  * `under` may itself have kept the wikis' answers: an answer here is as old as the oldest of them
  * that it was read from, so none is used for longer than [[CachedReads.MaxAge]].
  *
  * An answer is one gzip file of JSON: when it was read, and what. Its name is the SHA-256 of the
  * number in [[CachedReads.Versions]], the wiki, the method and the arguments, so no title or
  * account is in a name. The files do hold account names. A list of titles, names or ids is asked
  * sorted and without repeats, so their order makes no other read. What is asked of pages (when
  * they were begun, by whom, their edits) is kept a file for each page, so a list asks only for the
  * pages that no earlier one had, and whether somebody edited is kept a file for each account, and
  * what an edit did to the sources a file for each edit. A file is written beside and moved into
  * place, so it is there whole or not at all, also with several threads; one that cannot be read is
  * read anew. A read that fails keeps nothing. A folder that cannot be written fails the read.
  *
  * @param told
  *   is given, before the rest is asked, the method of a list of which some answers were kept one
  *   by one, and how many
  * @param sizes
  *   is added the size of each answer that is given
  */
final class CachedReads(
    under: Wikis,
    folder: Path,
    now: () => Instant,
    keep: Boolean,
    told: (String, Int) => Unit,
    sizes: AnswerSizes
) extends Wikis:
  import CachedReads.*

  def this(under: Wikis, folder: Path, now: () => Instant, keep: Boolean) =
    this(under, folder, now, keep, (_, _) => (), AnswerSizes())

  private val oldest = AtomicReference(Option.empty[Instant])

  /** When the oldest of the answers given so far was read; `None` before the first. */
  def oldestRead: Option[Instant] = oldest.get

  def apply(wiki: String): WikiReads = new WikiReads:

    private def of[A: ReadWriter](method: String, args: String*)(ask: WikiReads => A): A =
      cached(Some(wiki), method, args)(ask(under(wiki)))

    def userPages: Vector[String] = of("userPages")(_.userPages)

    /** Of the wiki itself, so what is read with it is no older for its age, which is not noted. */
    def temporaryNames: TemporaryNames =
      TemporaryNames(
        answerOf(Some(wiki), "temporaryNames", Seq.empty)(under(wiki).temporaryNames.patterns).value
      )

    def category(title: String): CategoryRead = of("category", title)(_.category(title))

    def categorySizes(titles: Vector[String]): Map[String, CategorySize] =
      keptEach("categorySizes", titles, Seq.empty, titles.size.max(1))(title => title)(
        _.categorySizes(_)
      )

    def template(title: String): Vector[PageRef] = of("template", title)(_.template(title))

    def linkedUsers(page: String): Vector[String] = of("linkedUsers", page)(_.linkedUsers(page))

    def pageText(title: String): Option[PageText] = of("pageText", title)(_.pageText(title))

    def pages(titles: Vector[PageTitle]): PagesRead =
      val asked = titles.distinct.sortBy(_.value)
      of("pages", asked.map(_.value)*)(_.pages(asked))

    def pagesById(ids: Vector[PageId]): PagesRead =
      val asked = ids.distinct.sortBy(_.value)
      of("pagesById", asked.map(_.toString)*)(_.pagesById(asked))

    def begun(pages: Vector[PageFacts], period: Period): Map[PageId, Begun] =
      // A read of the wiki goes through its whole log of creations, however few the pages are.
      ofEach("begun", pages, between(period), pages.size.max(1))(_.begun(_, period))

    def creators(pages: Vector[PageFacts]): Map[PageId, Actor] =
      ofEach("creators", pages, Seq.empty, pagesAtOnce)(_.creators(_))

    def edits(pages: Vector[PageFacts], period: Period): Map[PageId, Vector[Edit]] =
      ofEach("edits", pages, between(period), pagesAtOnce)(_.edits(_, period))

    /** The answers about `pages`, kept one for each page. */
    private def ofEach[A: ReadWriter](
        method: String,
        pages: Vector[PageFacts],
        args: Seq[String],
        atOnce: Int
    )(
        ask: (WikiReads, Vector[PageFacts]) => Map[PageId, A]
    ): Map[PageId, A] =
      val byId = pages.map(page => page.id -> page).toMap
      keptEach(method, pages.map(_.id), args, atOnce)(_.toString)((reads, ids) =>
        ask(reads, ids.map(byId))
      )

    /** The answers about each of `things`, kept one for each by its `text`, also that there is
      * none: `ask` is given those without a kept answer, `atOnce` at a time, and its answers are
      * kept before it is asked again.
      */
    private def keptEach[K, A: ReadWriter](
        method: String,
        things: Vector[K],
        args: Seq[String],
        atOnce: => Int
    )(text: K => String)(ask: (WikiReads, Vector[K]) => Map[K, A]): Map[K, A] =
      def path(one: K) = pathOf(Some(wiki), method, args :+ text(one))
      val time = now()
      val asked = things.distinct
      val before = asked.flatMap(one => usable[Option[A]](path(one), time).map(one -> _)).toMap
      val lacking = asked.filterNot(before.contains)
      if before.nonEmpty then told(method, before.size)
      val groups = if lacking.isEmpty then Iterator.empty else lacking.grouped(atOnce)
      val fresh = groups.flatMap { group =>
        val at = now()
        val (answers, age) = under.timed(ask(under(wiki), group))
        group.map { one =>
          val answer = Kept(earliest(at, age), answers.get(one))
          keepAt(path(one), answer, age.exists(_.wasSaved))
          one -> answer
        }
      }
      val all = before ++ fresh
      all.values.foreach(answer => give(answer): Unit)
      all.collect { case (one, Kept(_, Some(answer))) => one -> answer }

    def files(category: String, withAuthor: Boolean): Vector[FileFacts] =
      of("files", category, withAuthor.toString)(_.files(category, withAuthor))

    def accounts(names: Vector[String]): Map[String, AccountFacts] =
      val asked = names.distinct.sorted
      of("accounts", asked*)(_.accounts(asked))

    def accountsById(ids: Vector[UserId]): Map[UserId, AccountFacts] =
      val asked = ids.distinct.sortBy(_.value)
      of("accountsById", asked.map(_.toString)*)(_.accountsById(asked))

    def namesAtOnce: Int = under(wiki).namesAtOnce

    def editedIn(names: Set[String], period: Period): Set[String] =
      val each =
        keptEach("editedIn", names.toVector.sorted, between(period), namesAtOnce)(name => name) {
          (reads, group) =>
            val found = reads.editedIn(group.toSet, period)
            group.map(name => name -> found(name)).toMap
        }
      each.collect { case (name, true) => name }.toSet

    def tagged(account: String, tag: Hashtag, period: Period): Vector[TaggedEdit] =
      of("tagged", between(period) ++ Seq(tag.text, account)*)(_.tagged(account, tag, period))

    /** The wikis' API never tells them. */
    def allTagged(tag: Hashtag, period: Period): Option[AllTagged] = source match
      case ReadSource.Api      => None
      case ReadSource.Replicas =>
        of("allTagged", between(period) :+ tag.text*)(_.allTagged(tag, period))

    def sourceChanges(revisions: Vector[RevisionId]): Map[RevisionId, SourceChange] =
      val asked = revisions.sortBy(_.value)
      keptEach("sourceChanges", asked, Seq.empty, LiveReads.TextsAtOnce)(_.toString)(
        _.sourceChanges(_)
      )

    def editedPages(accounts: Set[UserId], period: Period): Option[Map[UserId, EditedPages]] = None

    def works(page: Option[String]): Option[WorksRead] = of("works", page.toSeq*)(_.works(page))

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

  export under.{ready, source, timed}

  def registeredGlobally(name: String): Option[Instant] =
    cached(None, "registeredGlobally", Seq(name))(under.registeredGlobally(name))

  def editedAnywhereBefore(name: String, at: Instant): Option[Boolean] =
    cached(None, "editedAnywhereBefore", Seq(name, at.toString))(
      under.editedAnywhereBefore(name, at)
    )

  def hashtagTool(wiki: String, tag: Hashtag, period: Period): ToolRead =
    cached(Some(wiki), "hashtagTool", between(period) :+ tag.text)(
      under.hashtagTool(wiki, tag, period)
    )

  private def pagesAtOnce: Int = source match
    case ReadSource.Api      => PagesAtOnce
    case ReadSource.Replicas => ReplicaReads.AtOnce

  private def earliest(started: Instant, age: Option[AnswerAge]): Instant =
    age.map(_.at).filter(_.isBefore(started)).getOrElse(started)

  /** The kept answer of this read while it may be used, else the answer of `ask`, then kept. */
  private def cached[A: ReadWriter](wiki: Option[String], method: String, args: Seq[String])(
      ask: => A
  ): A = give(answerOf(wiki, method, args)(ask))

  /** As [[cached]], with the answer's age, which is not noted. */
  private def answerOf[A: ReadWriter](wiki: Option[String], method: String, args: Seq[String])(
      ask: => A
  ): Kept[A] =
    val path = pathOf(wiki, method, args)
    val time = now()
    usable[A](path, time).getOrElse {
      val (value, age) = under.timed(ask)
      val fresh = Kept(earliest(time, age), value)
      keepAt(path, fresh, age.exists(_.wasSaved))
      fresh
    }

  /** The value of an answer that is given, its age noted. */
  private def give[A](answer: Kept[A]): A =
    oldest.updateAndGet(before => (before.toVector :+ answer.at).minOption): Unit
    answer.value

  private def pathOf(wiki: Option[String], method: String, args: Seq[String]): Path =
    folder.resolve(fileName(source, wiki, method, args))

  /** The answer in `path` when it may be used at `time`. */
  private def usable[A: ReadWriter](path: Path, time: Instant): Option[Kept[A]] =
    val answer = kept[A](path).filter(answer =>
      keep || (!answer.at.isAfter(time) && time.isBefore(answer.at.plus(MaxAge)))
    )
    if answer.nonEmpty then sizes.addSaved(sizeOf(path))
    answer

  /** The answer in `path`; `None` when there is none or the file does not read whole. A read that
    * an interrupt cancelled says nothing about the file, so it fails.
    */
  private def kept[A: ReadWriter](path: Path): Option[Kept[A]] =
    KeptFile.read(path)(file => read[Kept[A]](file.readAllBytes()))

  /** Keeps the answer. One that was read from an answer of the wiki `wasSaved` before took hardly
    * any time, so it counts as saved and not as asked, also when other answers for it were asked.
    * What a wiki calls its user pages and its temporary accounts counts as asked all the same: it
    * is read from the wiki's site info, whose age is not told; it is small.
    */
  private def keepAt[A: ReadWriter](path: Path, answer: Kept[A], wasSaved: Boolean): Unit =
    KeptFile.write(path)(_.write(write(answer).getBytes(UTF_8)))
    if wasSaved then sizes.addSaved(sizeOf(path)) else sizes.addAsked(sizeOf(path))

object CachedReads:

  /** How long a kept answer is used without `keep`. */
  val MaxAge: Duration = Duration.ofDays(1)

  /** The number of the stored form of each kind of read, by the method's name. A change of the form
    * of what one kind keeps, or of what its answers mean, takes a new number for that kind alone,
    * so that no file of its earlier form is read and the answers of the others are still used. A
    * stored type that several kinds share, such as [[PageFacts]], gives each of them a new one. A
    * new field with a default needs none, when an earlier answer without it is right as it reads
    * then. A kind has one number for the wikis' API and their replicas, whose answers are kept
    * apart: a change of what either gives raises it. CachedReadsSpec shows each form beside its
    * number, and fails for a kind that has none.
    *
    * The first kinds begin at 8, which was the one number of them all, so the files kept until then
    * are found; a later one begins at 1. A file's author is told since 9 by what the wiki that the
    * link leads to calls its user pages, since 10 by the Sweble parser, and since 12 by the
    * library's own, which reads a page as MediaWiki does, and since 13 with the codes in names and
    * links decoded; 9 and 10 were numbers of all the kinds in another line of the program, so
    * `files` went on from 8 to 11. So did `works`, since a wiki is asked whether it has
    * ProofreadPage: before, one whose namespaces have other canonical names was taken for one
    * without. Since 9 and 2 the edits of `tagged` and `allTagged` have ids of their own. What Since
    * 9, 2, 9, 14 and 12 the titles of `category`, `categorySizes`, `template`, `files` and `works`
    * begin as the wiki writes them, in Georgian too. What [[Citations]] takes for a source is a
    * part of what the answers of `sourceChanges` mean.
    */
  private[metrics] val Versions: Map[String, Int] = Map(
    "userPages" -> 1,
    "temporaryNames" -> 1,
    "category" -> 9,
    "categorySizes" -> 2,
    "template" -> 9,
    "linkedUsers" -> 8,
    "pageText" -> 8,
    "pages" -> 8,
    "pagesById" -> 8,
    "begun" -> 8,
    "creators" -> 8,
    "edits" -> 8,
    "files" -> 14,
    "accounts" -> 8,
    "accountsById" -> 8,
    "editedIn" -> 8,
    "tagged" -> 9,
    "allTagged" -> 2,
    "sourceChanges" -> 1,
    "works" -> 12,
    "registeredGlobally" -> 8,
    "editedAnywhereBefore" -> 8,
    "hashtagTool" -> 8
  )

  /** How many pages' edits or creators are read before they are kept, so that a run that is stopped
    * loses no more. The wiki is asked about each page by itself, so it costs no request; a replica
    * is asked about [[ReplicaReads.AtOnce]].
    */
  private val PagesAtOnce = 50

  private val Extension = ".json.gz"

  private final case class Kept[A](at: Instant, value: A) derives ReadWriter

  /** The length of the file, 0 when it cannot be looked at: nothing goes by it but a guess. */
  private def sizeOf(path: Path): Long =
    try Files.size(path)
    catch case _: IOException => 0

  private def between(period: Period): Seq[String] =
    Seq(period.from.toString, period.until.toString)

  /** The read written as JSON, so that no two reads give one text, then hashed. A read of no one
    * wiki has a null for it, and one of the replicas their name, so that a run never uses answers
    * of both sources.
    */
  private def fileName(
      source: ReadSource,
      wiki: Option[String],
      method: String,
      args: Seq[String]
  ): String =
    val read = source match
      case ReadSource.Api      => write((Versions(method), wiki, method, args))
      case ReadSource.Replicas => write((Versions(method), OfReplicas, wiki, method, args))
    s"${KeptFile.digest(read)}$Extension"

  /** Another one when more is read from the replicas, so that no answer of the API is taken for one
    * of theirs.
    */
  private val OfReplicas = "replicas 2"
