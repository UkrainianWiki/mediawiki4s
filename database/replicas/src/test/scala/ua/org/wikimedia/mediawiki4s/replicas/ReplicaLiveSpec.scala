package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.exceptions.TestFailedException
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.{Canceled, Failed, Outcome}

import java.nio.file.Path
import java.time.Instant
import java.time.temporal.ChronoUnit

import scala.concurrent.duration.{Duration, DurationInt, DurationLong, FiniteDuration}

import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.modules.CategoryMembersParams
import ua.org.wikimedia.mediawiki4s.record.{PageRecord, Sha1}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, Title, TitleText}
import ua.org.wikimedia.mediawiki4s.user.UserName

/** The lookups on Wikimedia's own replicas, compared with what the wikis' API answers right after.
  * It runs by hand, through a tunnel to `ukwiki`, `enwiki`, `commonswiki` and `links.commonswiki`,
  * and is canceled when the tunnel or the account is missing.
  *
  * '''What is compared''' is older than an hour, and older than the replica is behind the wiki. The
  * wikis move while the spec runs, so what differs is read once more from both sides after a pause,
  * and a member of a list whose page was touched in that hour is left out. What is left out is
  * counted and told apart from what is compared, and a test fails when that is too much, or when
  * too little is left ([[Comparison]]). A difference that both readings have fails the test, and is
  * one of three things: the lookup reads something wrongly; the two tell a field by different
  * rules, which belongs in [[ComparedFields]] with its reason; or the replica is behind by more
  * than [[ReplicaLiveSpec.LongestPause]], as the line of the lag tells, and does not know yet that
  * a page was deleted.
  *
  * '''What it tells''' are numbers, times, ids and the names of fields, each line after
  * [[ReplicaLiveSpec.Prefix]]: never a name, a title, a summary or a value. So of an error that is
  * neither the module's own nor a comparison's it tells the class alone.
  */
class ReplicaLiveSpec extends AnyFlatSpec:
  import LiveQuestions.*
  import ReplicaLiveSpec.*
  import Comparison.mostOf

  private lazy val lacking: Option[String] =
    LiveReplicas.missing(
      Hosts,
      sys.env,
      Path.of(sys.props("user.home")),
      LiveReplicas.listening
    )

  private lazy val replicas = Replicas.fromEnv().within(LongestQuery)
  private lazy val uk = Copy("ukwiki", replicas.wiki("ukwiki"), say)
  private lazy val en = Copy("enwiki", replicas.wiki("enwiki"), say)
  private lazy val commons = Copy("commonswiki", replicas.wiki("commonswiki"), say)

  private val asked = LiveQuestions()

  /** The day, before the time that [[uk]] is compared up to, on which most pages were edited last.
    */
  private lazy val day: Period =
    val from = asked.busiestDay(uk.until)
    val end = from.plus(1, ChronoUnit.DAYS)
    Period(from, if end.isBefore(uk.until) then end else uk.until)

  override def withFixture(test: NoArgTest): Outcome =
    lacking.fold(told(test.name, super.withFixture(test)))(lack => Canceled(Prefix + lack))

  /** `outcome` without what the text of an error may hold. */
  private def told(name: String, outcome: Outcome): Outcome = outcome match
    case Failed(_: TestFailedException) => outcome
    case Failed(error: ReplicaError)    => Failed(s"$Prefix$name: ${error.getMessage}")
    case Failed(error: QuestionLost)    => Failed(s"$Prefix$name: ${error.getMessage}")
    case Failed(error)                  => Failed(s"$Prefix$name: ${error.getClass.getSimpleName}")
    case _                              => outcome

  "lag" should "be told for both wikis" taggedAs Replica in:
    say(s"lag: ukwiki is ${uk.replica.lag.toMillis} ms behind")
    say(s"lag: commonswiki is ${commons.replica.lag.toMillis} ms behind")

  "linksLag" should "be told for both wikis" taggedAs Replica in:
    say(s"linksLag: ukwiki's links are ${uk.replica.linksLag.toMillis} ms behind")
    say(s"linksLag: commonswiki's links are ${commons.replica.linksLag.toMillis} ms behind")

  "pages" should "be the API's" taggedAs Replica in:
    def read(ids: Vector[PageId]) =
      reading(byPage(uk.replica.pages(ids)))(asked.uk.pages(ids))(_.before(uk.until)(_.touched))
    val ids = asked.pages.map(_.pageId)
    compare("pages", ids.size, mostOf(ids.size), uk, ComparedFields.Pages)(read(ids)): differing =>
      read(ids.filter(id => differing(id.value)))

  it should "come 500 at a time" taggedAs Replica in:
    val ids = asked.manyPages.map(_.pageId)
    time("pages", ids.size, mostOf(ids.size))(uk.replica.pages(ids).size)

  "pagesByTitle" should "be the API's" taggedAs Replica in:
    def read(pages: Vector[PageRecord]) =
      // By the id of the page that had the title when it was chosen.
      def byAsked(found: Map[Title, PageRecord]) =
        pages.flatMap(page => found.get(page.title).map(page.pageId.value -> _)).toMap
      reading(
        byAsked(uk.replica.pagesByTitle(pages.map(_.title)).view.mapValues(_.toRecord).toMap)
      )(byAsked(asked.uk.pagesByTitle(pages.map(prefixed))))(_.before(uk.until)(_.touched))
    val pages = asked.pages
    compare("pagesByTitle", pages.size, mostOf(pages.size), uk, ComparedFields.Pages)(read(pages)):
      differing => read(pages.filter(page => differing(page.pageId.value)))

  "accounts" should "be the API's" taggedAs Replica in:
    def read(names: Vector[UserName]) =
      reading(byAccount(uk.replica.accounts(names).values))(asked.uk.accounts(names))()
    val names = asked.accounts
    val first = read(names)
    sayGrown("accounts", first)
    compare("accounts", names.size, mostOf(names.size), uk, ComparedFields.Accounts)(first):
      differing => read(first.sides.items(differing).map(_.name).distinct)

  it should "come 500 at a time" taggedAs Replica in:
    val names = asked.manyAccounts
    time("accounts", names.size, mostOf(names.size))(uk.replica.accounts(names).size)

  "accountsById" should "be the API's" taggedAs Replica in:
    val ids = asked.uk.accounts(asked.accounts).values.map(_.id).toVector
    def read(names: Vector[UserName]) =
      reading(byAccount(uk.replica.accountsById(ids).values))(asked.uk.accounts(names))()
    val first = read(asked.accounts)
    sayGrown("accountsById", first)
    compare("accountsById", ids.size, mostOf(ids.size), uk, ComparedFields.Accounts)(first): _ =>
      read(asked.accounts)

  "tagsOf" should "be the API's" taggedAs Replica in:
    def read(revisions: Vector[RevisionId]) =
      reading(uk.replica.tagsOf(revisions).map((id, tags) => id.value -> tags))(
        asked.uk.tagsOf(revisions)
      )()
    val edits = asked.latestEdits.values.toVector
    // The tags of an edit of the last hour may not have reached the replica.
    val revisions = edits.filter(_.at.isBefore(uk.until)).map(_.revision)
    // Few revisions have a tag, and one without is on neither side.
    compare("tagsOf", edits.size, 1, uk, ComparedFields.Tags)(
      read(revisions).copy(late = edits.size - revisions.size)
    )(differing => read(revisions.filter(id => differing(id.value))))

  "firstRevisions" should "be the API's" taggedAs Replica in:
    def read(ids: Vector[PageId]) =
      reading(uk.replica.firstRevisions(ids).map((id, first) => id.value -> first.toRecord))(
        asked.uk.firstRevisions(ids)
      )(_.before(uk.until)(first => Some(first.timestamp)))
    val ids = asked.pages.map(_.pageId)
    compare("firstRevisions", ids.size, mostOf(ids.size), uk, ComparedFields.Revisions)(read(ids)):
      differing => read(ids.filter(id => differing(id.value)))

  it should "come 500 at a time" taggedAs Replica in:
    val ids = asked.manyPages.map(_.pageId)
    time("firstRevisions", ids.size, mostOf(ids.size))(uk.replica.firstRevisions(ids).size)

  "revisionsOf" should "be the API's for a day" taggedAs Replica in:
    def read(ids: Vector[PageId]) =
      reading(
        uk.replica
          .revisionsOf(ids, day.from, day.until)
          .toVector
          .map(revision => revision.record.revId.value -> revision.toRecord)
          .toMap
      )(asked.uk.revisionsOf(ids, day.from, day.until))()
    val ids = asked.pages.map(_.pageId)
    val first = read(ids)
    compare("revisionsOf", ids.size, 1, uk, ComparedFields.Revisions)(first): differing =>
      read(first.sides.items(differing).flatMap(_.pageId).distinct)

  it should "come for 500 pages, all their time" taggedAs Replica in:
    val ids = asked.manyPages.map(_.pageId)
    time("revisionsOf", ids.size, mostOf(ids.size))(
      count(uk.replica.revisionsOf(ids, Instant.EPOCH, uk.until))
    )

  "revisionsBy" should "be the API's for a day" taggedAs Replica in:
    def answers() =
      reading(
        uk.replica
          .revisionsBy(asked.users, day.from, day.until)
          .toVector
          .map { revision =>
            val edit =
              UserEdit(
                revision.toRecord,
                revision.delta,
                Some(revision.parent),
                parentHidden = false
              )
            revision.record.revId.value -> edit
          }
          .toMap
      )(asked.uk.revisionsBy(asked.users, day.from, day.until))()
    def read() =
      val came = answers()
      val hidden = asked.uk.hiddenTexts(ComparedFields.doubtfulParents(came.sides))
      val api = came.sides.api.view.mapValues(edit =>
        edit.copy(parentHidden = edit.record.parentId.exists(hidden))
      )
      came.copy(sides = came.sides.copy(api = api.toMap))
    compare("revisionsBy", asked.users.size, 1, uk, ComparedFields.Edits)(read())(_ => read())

  "revisionsMentioning" should "come for a day and for 30 days" taggedAs Replica in:
    for days <- Vector(1, LongPeriod) do
      val from = uk.until.minus(days, ChronoUnit.DAYS)
      val came = timed(count(uk.replica.revisionsMentioning(Mentioned, from, uk.until)))
      say(s"revisionsMentioning: $days days, ${came.value} came in ${came.millis} ms")
      // A quiet day may have none.
      if days == LongPeriod then require("revisionsMentioning", came.value, 1)

  "categoryMembers" should "be the API's" taggedAs Replica in:
    def read() = reading(listed(uk.replica.categoryMembers(PageCategory)))(
      asked.uk.members(PageCategory, None)
    )()
    compare("categoryMembers", 1, 1, uk, ComparedFields.Members)(read()): differing =>
      read().without(touched(asked.uk, differing, uk.until))

  it should "be the API's for the files of a category of Commons" taggedAs Replica in:
    def read() = reading(listed(commons.replica.categoryMembers(FileCategory, Namespace.File)))(
      asked.commons.members(FileCategory, Some(CategoryMembersParams.Type.File))
    )()
    compare("categoryMembers of files", 1, 1, commons, ComparedFields.Members)(read()): differing =>
      read().without(touched(asked.commons, differing, commons.until))

  "embeddedIn" should "be the API's" taggedAs Replica in:
    def read() = reading(listed(uk.replica.embeddedIn(RareTemplate)))(
      asked.uk.embeddedIn(prefixed(RareTemplate))
    )()
    compare("embeddedIn", 1, 1, uk, ComparedFields.Embedding)(read()): differing =>
      read().without(touched(asked.uk, differing, uk.until))

  it should "come for a namespace of a widely used template" taggedAs Replica in:
    time("embeddedIn, a wide template in one namespace", 1, 1)(
      count(uk.replica.embeddedIn(CommonTemplate, Namespace.Template))
    )

  "pagesOfProject" should "be the API's" taggedAs Replica in:
    def read() = reading(assessed(en.replica.pagesOfProject(Project)))(
      asked.en.ofProject(Project)
    )()
    compare("pagesOfProject", 1, Many, en, ComparedFields.Assessed)(read()): differing =>
      read().without(touched(asked.en, differing, en.until))

  "uploads" should "be the API's" taggedAs Replica in:
    def found(files: Vector[PageRecord]) =
      val uploads = commons.replica.uploads(files.map(nameOf))
      files.flatMap(file => uploads.get(nameOf(file)).map(file.pageId.value -> _)).toMap
    def read(files: Vector[PageRecord]) =
      reading(found(files))(asked.commons.uploads(files))(
        _.before(commons.until)(_.latest.flatMap(_.timestamp))
      )
    val files = asked.files
    compare("uploads", files.size, mostOf(files.size), commons, ComparedFields.Uploads)(
      read(files)
    ): differing =>
      read(files.filter(file => differing(file.pageId.value)))

  it should "come 500 at a time" taggedAs Replica in:
    val names = asked.manyFiles.map(nameOf)
    time("uploads", names.size, mostOf(names.size))(commons.replica.uploads(names).size)

  /** `uploads` fails at the first hash that does not read, so the hashes it reads are asked for
    * alone.
    */
  it should "have hashes that read" taggedAs Replica in:
    val files = asked.manyFiles.map(file => Sql.title(TitleText(nameOf(file).value)))
    val hashes = commons.replica.listed(files, "the files' hashes", Vector("fr_sha1"))(part =>
      Vector(
        Sql("SELECT v.fr_sha1 FROM file f JOIN filerevision v ON v.fr_file = f.file_id WHERE ") ++
          Sql.in("f.file_name", part) ++ Sql(" AND f.file_deleted = 0 AND v.fr_deleted & 1 = 0")
      )
    )(_.optional(0)(_.text(_)).getOrElse(""))
    val noted = hashes.filter(_.nonEmpty)
    val unread = noted.count(Sha1.fromBase36(_).isEmpty)
    val text = s"hashes: ${files.size} files, ${hashes.size} versions, " +
      s"${hashes.size - noted.size} without a hash, $unread that do not read"
    say(text)
    if unread > 0 then fail(Prefix + text)
    require("hashes", noted.size, mostOf(files.size))

  /** The pages of `differing` that the API says were touched at `until` or later. More than
    * [[Many]] are no change of the last hour, and the API is not asked about them.
    */
  private def touched(api: WikiAnswers, differing: Set[Long], until: Instant): Set[Long] =
    if differing.size > Many then Set.empty
    else
      api
        .pages(differing.toVector.map(PageId(_)))
        .filter((_, page) => page.touched.exists(!_.isBefore(until)))
        .keySet

  /** Tells what became of the items of `first`, and fails with the differences that `again` still
    * has, when fewer than `least` items are compared or when too many are left out.
    */
  private def compare[A](
      lookup: String,
      count: Int,
      least: Int,
      copy: Copy,
      fields: Vector[Field[A]]
  )(first: Reading[A])(again: Set[Long] => Reading[A]): Unit =
    val lasting = Differences.lasting(first.sides, fields): differing =>
      Thread.sleep(copy.pause.toMillis)
      again(differing).sides
    val result = Comparison(
      count,
      first.sides.ids.size - lasting.gone,
      first.late + lasting.gone,
      lasting.differences
    )
    say(
      s"$lookup: $count asked, ${first.came} came in ${first.took.toMillis} ms; " +
        s"${result.compared} compared, ${result.differences.size} differ, " +
        s"${result.excused} left out as changed meanwhile${slow(first.took)}"
    )
    result.wrong(least).foreach(why => fail(s"$Prefix$lookup: $why"))

  /** Times a lookup of `count` values alone, of which `least` have to come; `ask` gives how many
    * did.
    */
  private def time(lookup: String, count: Int, least: Int)(ask: => Int): Unit =
    val came = timed(ask)
    say(
      s"$lookup: $count asked, ${came.value} came in ${came.millis} ms, " +
        s"not compared${slow(came.took)}"
    )
    require(lookup, came.value, least)

  private def require(lookup: String, came: Int, least: Int): Unit =
    Comparison.lacking(came, least).foreach(lack => fail(s"$Prefix$lookup: $lack"))

  private def sayGrown(lookup: String, accounts: Reading[Account]): Unit =
    say(
      s"$lookup: ${ComparedFields.grown(accounts.sides)} accounts have more edits in the API's " +
        s"answer, which is allowed up to ${ComparedFields.EditsBetween}"
    )

  private def slow(took: FiniteDuration): String =
    if took > Slow then s", SLOW: over ${Slow.toSeconds} s" else ""

  private def say(line: String): Unit = info(Prefix + line)

object ReplicaLiveSpec:

  /** What each line starts with, by which `grep` finds it in the output of sbt. */
  val Prefix: String = "replica live: "

  /** How long the second reading waits for a replica that is behind. */
  val LongestPause: FiniteDuration = 1.minute

  private val Hosts = Vector("ukwiki", "enwiki", "commonswiki", "links.commonswiki")

  /** More than a lookup should take; the server then stops it. */
  private val LongestQuery = 5.minutes

  /** What a lookup of up to 500 values should take at most. */
  private val Slow = 5.seconds

  private val Settled = 1.hour
  private val Margin = 5.seconds

  private val LongPeriod = 30
  private val Mentioned = "#"

  private final case class Period(from: Instant, until: Instant)

  /** The replica of the wiki `name` and up to when it is compared. */
  private final class Copy(name: String, val replica: WikiReplica, tell: String => Unit):

    /** How far the replica is behind, nothing when it does not tell, which is said once. */
    private lazy val behind: FiniteDuration =
      try replica.lag.max(replica.linksLag)
      catch
        case _: ReplicaError =>
          tell(s"$name: the lag could not be read, so only what is older than an hour is compared")
          Duration.Zero

    lazy val until: Instant =
      val age = Settled.max(behind + Margin)
      Instant.now().minusMillis(age.toMillis).truncatedTo(ChronoUnit.SECONDS)

    /** How long to wait before a second reading. */
    def pause: FiniteDuration = (behind + Margin).min(LongestPause)

  private final case class Timed[A](value: A, took: FiniteDuration):
    def millis: Long = took.toMillis

  private def timed[A](ask: => A): Timed[A] =
    val start = System.nanoTime()
    val value = ask
    Timed(value, (System.nanoTime() - start).nanos)

  /** Both answers to one question without the items that changed too late, how many these are, and
    * of the replica's answer how many came and how long it took.
    */
  private final case class Reading[A](
      sides: Sides[A],
      late: Int,
      came: Int,
      took: FiniteDuration
  ):

    /** Without the items of `ids`. */
    def without(ids: Set[Long]): Reading[A] = copy(sides = sides.without(ids))

  /** Asks `replica`, then `api`, and leaves of them what `settled` does. */
  private def reading[A](replica: => Map[Long, A])(api: => Map[Long, A])(
      settled: Sides[A] => Sides[A] = identity[Sides[A]]
  ): Reading[A] =
    val answer = timed(replica)
    val all = Sides(answer.value, api)
    val old = settled(all)
    Reading(old, all.ids.size - old.ids.size, answer.value.size, answer.took)

  private def byPage(pages: Map[PageId, Page]): Map[Long, PageRecord] =
    pages.map((id, page) => id.value -> page.toRecord)

  private def listed(pages: Rows[Page]): Map[Long, PageRecord] =
    pages.toVector.map(page => page.id.value -> page.toRecord).toMap

  private def assessed(pages: Rows[AssessedPage]): Map[Long, AssessedRecord] =
    pages.toVector
      .map(one =>
        one.page.id.value ->
          AssessedRecord(one.page.toRecord, one.quality, one.importance, one.item)
      )
      .toMap

  private def byAccount(accounts: Iterable[Account]): Map[Long, Account] =
    accounts.map(account => account.id.value -> account).toMap

  /** How many rows there are, none of them kept. */
  private def count[A](rows: Rows[A]): Int = rows.foreach(_ => ()).toInt
