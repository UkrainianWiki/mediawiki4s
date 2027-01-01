package ua.org.wikimedia.mediawiki4s.bots.metrics.run

import java.time.{Duration, Instant}
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import java.util.concurrent.{CountDownLatch, TimeUnit}

import scala.util.control.NonFatal

import ox.uninterruptible
import ua.org.wikimedia.mediawiki4s.bots.metrics.count.PageKey
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Activity, Reading, Source}
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.CategorySize
import ua.org.wikimedia.mediawiki4s.dumps.Http

/** The stages of a run, in the order it has them; a run leaves out those it has no work for. */
enum RunStage(val id: String):

  /** The edit history files that the folder lacks are downloaded, before any wiki is asked. */
  case Download extends RunStage("download")

  /** Each activity is read and counted, those whose edits come from the files in three parts: its
    * lists, the pass over the files of its wikis, and the counting itself.
    */
  case Counting extends RunStage("counting")

  /** The editors of the cohorts are followed. */
  case Later extends RunStage("later")

  case Writing extends RunStage("writing")

/** One pass over the edit history files of `wikis`, about `bytes` of which are to be read, for the
  * `units` whose edits come from these: it begins once the lists of all of them are read. A run
  * makes one pass at a time, and reads each wiki's files in one alone.
  */
final case class HistoryPass(wikis: Vector[String], units: Vector[RunUnit], bytes: Long)

/** What is done for an activity, in the order it is begun. */
enum ActivityStep(val id: String):

  /** The rows' categories, templates and pages are read. */
  case Lists extends ActivityStep("lists")

  /** The files of the categories are read, with who uploaded and who made them. */
  case Files extends ActivityStep("files")

  /** When the articles were begun, and by whom. */
  case Beginnings extends ActivityStep("beginnings")

  /** The edits of the articles. */
  case Edits extends ActivityStep("edits")

  /** The edits with a hashtag. */
  case Tagged extends ActivityStep("tagged")

  /** The accounts: whether they are new, and whether they are bots. */
  case Accounts extends ActivityStep("accounts")

  /** What the edits with a hashtag did to the sources of the articles. */
  case Sources extends ActivityStep("sources")

enum StepState:
  case Waiting, Doing, Done

/** Where a step is that is done for several rows of the register, or several wikis, one after
  * another: at the row `at` of `of`. `part` of them all is done, a row taken to be as long as
  * another.
  */
final case class RowsAt(at: Int, of: Int, part: Double)

/** How far a step of an activity is: `done` of the `of` things there are, `None` while nobody knows
  * how many. The things are pages, files or articles; for the accounts they are the questions about
  * them. Of a step with several rows the things are known once those of every row are, and `rows`
  * tells where it is until then. So many of those done were `kept` from before, and took no time.
  */
final case class StepAt(
    step: ActivityStep,
    done: Int,
    of: Option[Int],
    state: StepState,
    rows: Option[RowsAt],
    kept: Int
)

object StepAt:

  /** That of a step whose things are all of one row, none of them kept from before. */
  def apply(step: ActivityStep, done: Int, of: Option[Int], state: StepState): StepAt =
    StepAt(step, done, of, state, None, 0)

/** Is told how far the long reads of a wiki are, on the thread that reads. */
trait ReadProgress:

  /** So many more `things` of `step` are read. */
  def more(step: ActivityStep, things: Int): Unit

  /** As [[more]], of `things` that an answer kept from before told, so that they took no time. */
  def saved(step: ActivityStep, things: Int): Unit

/** Lets what is told often through once a second, by `now`. */
private[metrics] final class OnceASecond(now: () => Instant):
  import OnceASecond.Pause

  private val last = AtomicReference(Option.empty[Instant])

  /** Does `tell` when nothing was told for a second. */
  def maybe(tell: => Unit): Unit =
    val at = now()
    val before = last.get
    val due = before.forall(earlier => !at.isBefore(earlier.plus(Pause)))
    if due && last.compareAndSet(before, Some(at)) then tell

  /** Does `tell` whenever the last was. */
  def always(tell: => Unit): Unit =
    last.set(Some(now()))
    tell

private[metrics] object OnceASecond:
  private val Pause = Duration.ofSeconds(1)

/** How large the categories of a register are, by their wiki and title; one that is not here is not
  * known.
  */
private[metrics] final case class CategorySizes(known: Map[(String, String), CategorySize]):

  /** How much the lists of `activity` have; `None` while that is not known of each of its rows. */
  def of(activity: Activity): Option[Int] =
    val rows = rowsOf(activity)
    Option.when(rows.forall(_.nonEmpty))(rows.flatten.sum)

  /** What the lists of `activity` have at least: that of the rows of which it is known, when it is
    * not known of them all; `None` when those have nothing, and when [[of]] tells the whole.
    */
  def atLeast(activity: Activity): Option[Int] =
    val rows = rowsOf(activity)
    Option.when(rows.exists(_.isEmpty))(rows.flatten.sum).filter(_ > 0)

  /** How much each row of `activity` lists, where that is known. */
  private def rowsOf(activity: Activity): Vector[Option[Int]] =
    activity.sources.map { source =>
      source.reading match
        case Reading.Accounts(_, names, _)                               => Some(names.size)
        case Reading.Typed(_, _) | Reading.Wlx(_) | Reading.Proofread(_) => Some(0)
        case Reading.Category(_, _) | Reading.PeopleCategory(_, _) => of(source).map(_.members)
        case Reading.Template(_, _) | Reading.PeoplePage(_, _) | Reading.Hashtag(_, _) =>
          None
    }

  /** How large the category of the row `source` is, when it has one that is known. */
  def of(source: Source): Option[CategorySize] =
    CategorySizes.categoryOf(source).flatMap(known.get)

private[metrics] object CategorySizes:
  val Unknown: CategorySizes = CategorySizes(Map.empty)

  /** The wiki and the title of the category that the row `source` lists. */
  def categoryOf(source: Source): Option[(String, String)] = source.reading match
    case Reading.Category(title, _)       => Some(source.wiki -> title)
    case Reading.PeopleCategory(title, _) => Some(source.wiki -> title)
    case _                                => None

/** The sizes of categories, each wiki asked on a thread of its own, so that a wiki that does not
  * answer holds up no other wiki: `known` has what has come so far, and `tell` is given all of it,
  * first by [[begin]] and then whenever a wiki tells more, never after [[close]].
  */
private[metrics] final class SizeQuestions private (wikis: Int, tell: CategorySizes => Unit):
  import SizeQuestions.*

  // Every `tell` is made under it, so that none comes before that of `begin` or after `close`.
  private val lock = ReentrantLock()
  private val sizes = AtomicReference(CategorySizes.Unknown)
  private val phase = AtomicReference(Phase.Asking)
  private val answered = CountDownLatch(wikis)
  private val stopped = AtomicReference(Option.empty[Throwable])
  private val threads = AtomicReference(Vector.empty[Thread])

  /** What the wikis have told by now. */
  def known: CategorySizes = sizes.get

  /** Waits until every wiki has answered or failed, for `patience` at most, and tells what is known
    * then. An interrupt ends the wait, and a question that an interrupt ended fails this too.
    */
  def begin(patience: Duration): Unit =
    allAnswered(patience): Unit
    stopped.get.foreach(throw _)
    locked(if phase.compareAndSet(Phase.Asking, Phase.Telling) then tell(sizes.get))

  /** Whether every wiki has answered or failed, waited for as long as `patience` at most. */
  def allAnswered(patience: Duration): Boolean =
    answered.await(patience.toMillis, TimeUnit.MILLISECONDS)

  /** Ends the questions that are still asked; nothing is told from now on. It waits for the end of
    * their threads, so that none asks a wiki or writes an answer after the run, but not for ever
    * for one that takes no notice of the interrupt; an interrupt of its own cuts no wait short.
    */
  def close(): Unit =
    locked(phase.set(Phase.Closed))
    val asking = threads.get
    asking.foreach(_.interrupt())
    val until = System.nanoTime + EndLimit.toNanos
    // Not within the lock, which a thread that has its answer needs.
    uninterruptible(
      asking.foreach(one => one.join(Duration.ofNanos(math.max(until - System.nanoTime, 0))): Unit)
    )

  /** Takes the `answer` of a wiki. One that fails tells nothing, as the sizes are only shown. */
  private def taking(answer: => Map[(String, String), CategorySize]): Unit =
    try
      val more = answer
      locked {
        sizes.updateAndGet(all => CategorySizes(all.known ++ more)): Unit
        if phase.get == Phase.Telling && more.nonEmpty then tell(sizes.get)
      }
    catch
      case error @ (NonFatal(_) | _: InterruptedException) =>
        if Http.interrupted(error) then stopped.compareAndSet(None, Some(error)): Unit
    finally answered.countDown()

  private def locked[A](act: => A): A =
    lock.lock()
    try act
    finally lock.unlock()

private[metrics] object SizeQuestions:

  /** The name of the virtual threads that ask. */
  val ThreadName: String = "metrics-sizes"

  /** How long [[SizeQuestions.close]] waits for the threads at most. */
  private val EndLimit = Duration.ofSeconds(1)

  private enum Phase:
    case Asking, Telling, Closed

  /** Asks at once, by `ask`, how large the categories of each wiki of `byWiki` are. */
  def asking(byWiki: Map[String, Vector[String]], tell: CategorySizes => Unit)(
      ask: (String, Vector[String]) => Map[String, CategorySize]
  ): SizeQuestions =
    val questions = new SizeQuestions(byWiki.size, tell)
    val threads = byWiki.toVector.map { (wiki, titles) =>
      Thread.ofVirtual
        .name(ThreadName)
        .start(() =>
          questions.taking(ask(wiki, titles).map((title, size) => (wiki, title) -> size))
        )
    }
    questions.threads.set(threads)
    questions

/** Counts how far each step of an activity is, those of `initial` and any other that is done, and
  * gives them all to `tell`: when a step begins, and within one at most once a second.
  *
  * A step may be done several times, for one row of the register after another or for one wiki
  * after another; here each such time is a row. What the rows have to do adds up, and the step is
  * done after the last of them.
  */
private[metrics] final class StepCounter private (
    initial: Map[ActivityStep, StepCounter.Count],
    now: () => Instant,
    tell: Vector[StepAt] => Unit
) extends ReadProgress:
  import StepCounter.*

  private val pace = OnceASecond(now)
  private val steps = AtomicReference(initial)

  /** What `act` gives, done as the next row of `step`, for which there are `of` things to do. */
  def doing[A](step: ActivityStep, of: Option[Int])(act: => A): A =
    change(step)(_.next(of))
    pace.always(told())
    val result = act
    change(step)(_.finished)
    result

  /** The next row of `step` has nothing to do. */
  def skipped(step: ActivityStep): Unit = change(step)(_.skipped)

  /** `step` will have a row for each of `sizes`, so many things where that is known. */
  def expecting(step: ActivityStep, sizes: Vector[Option[Int]]): Unit =
    change(step)(count => count.copy(rows = count.rows ++ sizes.map(Row(0, _, 0, isDone = false))))

  /** More rows of `step` may come that nobody knows of yet, so it is not told as done. */
  def leaveOpen(step: ActivityStep): Unit = change(step)(_.copy(isOpen = true))

  /** The row of `step` that is being done has about `total` things to do. */
  def about(step: ActivityStep, total: Int): Unit = during(step)(_.copy(of = Some(total)))

  def more(step: ActivityStep, things: Int): Unit =
    during(step)(row => row.copy(done = row.done + things))

  def saved(step: ActivityStep, things: Int): Unit =
    during(step)(row => row.copy(done = row.done + things, kept = row.kept + things))

  /** So many `things` of the row that is being done are done by now. */
  def reached(step: ActivityStep, things: Int): Unit =
    during(step)(row => row.copy(done = math.max(row.done, things)))

  /** So many `answers` of a read, by its `method`, were kept from before. */
  def kept(method: String, answers: Int): Unit =
    ByMethod.get(method).foreach(saved(_, answers))

  private def change(step: ActivityStep)(to: Count => Count): Unit =
    steps.updateAndGet(all => all.updated(step, to(all.getOrElse(step, Count.Unasked)))): Unit

  /** Changes the row of `step` that is being done, if one is. */
  private def during(step: ActivityStep)(to: Row => Row): Unit =
    if steps.get.get(step).exists(_.isDoing) then
      change(step)(_.current(to))
      pace.maybe(told())

  private def told(): Unit =
    val all = steps.get
    tell(
      for
        step <- ActivityStep.values.toVector
        count <- all.get(step)
        if count.isShown
      yield count.at(step)
    )

private[metrics] object StepCounter:

  /** One for `activity`, by the steps that its rows need, with as much to do as `sizes` tells. */
  def apply(
      activity: Activity,
      sizes: CategorySizes,
      now: () => Instant,
      tell: Vector[StepAt] => Unit
  ): StepCounter = new StepCounter(neededBy(activity, sizes), now, tell)

  /** One that nobody listens to. */
  def silent: StepCounter = new StepCounter(Map.empty, () => Instant.EPOCH, _ => ())

  /** One time that a step is done: so many things of it, of those there are, and how many of them
    * were kept from before.
    */
  private final case class Row(done: Int, of: Option[Int], kept: Int, isDone: Boolean):

    /** Never less than is done: a total told before may be out of date. */
    def total: Option[Int] = of.map(math.max(_, done))

    def part: Double =
      if isDone then 1 else total.filter(_ > 0).fold(0.0)(of => done.toDouble / of)

    /** Its size is known now, whatever was told of it. */
    def finished: Row =
      val all = total.getOrElse(done)
      copy(done = all, of = Some(all), isDone = true)

  /** The rows of a step that are known of, `begun` of which are done or being done. One that is not
    * `isShown` is told only once it is done.
    */
  private[StepCounter] final case class Count(
      rows: Vector[Row],
      begun: Int,
      isDoing: Boolean,
      isShown: Boolean,
      isOpen: Boolean
  ):
    def next(of: Option[Int]): Count =
      val all = if begun < rows.size then rows else rows :+ Row(0, None, 0, isDone = false)
      copy(rows = all, begun = begun + 1, isDoing = true, isShown = true)
        .current(row => row.copy(of = of.orElse(row.of)))

    def current(to: Row => Row): Count = copy(rows = rows.updated(begun - 1, to(rows(begun - 1))))

    def finished: Count = current(_.finished).copy(isDoing = false)

    def skipped: Count = next(Some(0)).finished.copy(isShown = isShown)

    def at(step: ActivityStep): StepAt =
      val all = Option.when(rows.nonEmpty && rows.forall(_.of.nonEmpty))(rows.flatMap(_.total).sum)
      val state =
        if isDoing then StepState.Doing
        else if begun > 0 && begun >= rows.size && !isOpen then StepState.Done
        else StepState.Waiting
      val on = Option.when(all.isEmpty && begun > 0 && rows.size > 1)(
        RowsAt(begun, rows.size, rows.map(_.part).sum / rows.size)
      )
      StepAt(step, rows.map(_.done).sum, all, state, on, rows.map(_.kept).sum)

  private object Count:

    /** That of a step that no row is known to need. */
    val Unasked: Count = Count(Vector.empty, 0, isDoing = false, isShown = false, isOpen = false)

    /** That of a step with a row for each of `sizes`, so many things where that is known. */
    def of(sizes: Vector[Option[Int]], isShown: Boolean): Count =
      Unasked.copy(rows = sizes.map(Row(0, _, 0, isDone = false)), isShown = isShown)

  /** The reads of [[CachedReads]] that are kept one by one, as steps. */
  private val ByMethod =
    Map(
      "begun" -> ActivityStep.Beginnings,
      "edits" -> ActivityStep.Edits,
      "sourceChanges" -> ActivityStep.Sources
    )

  /** The steps that the rows of `activity` need, with their rows where these are the register's. */
  private def neededBy(
      activity: Activity,
      sizes: CategorySizes
  ): Map[ActivityStep, Count] =
    val readings = activity.sources.map(source => source.wiki -> source.reading)
    val listed = activity.sources.filter(_.reading match
      case _: (Reading.Category | Reading.Template)         => true
      case _: (Reading.PeopleCategory | Reading.PeoplePage) => true
      case _                                                => false)
    val tagged = readings.collect { case (_, _: Reading.Hashtag) => ActivityStep.Tagged }.size
    // Those of another wiki than Commons may have files too, and are then told of.
    val categories = activity.sources.filter(_.reading match
      case _: Reading.Category => true
      case _                   => false)
    val byArticles = readings.exists {
      case (wiki, _: (Reading.Category | Reading.Template | Reading.Hashtag)) =>
        !PageKey.isCommons(wiki)
      case _ => false
    }
    val byAccounts = readings.exists {
      case (_, _: (Reading.Typed | Reading.Wlx)) => false
      case _                                     => true
    }
    Map(
      ActivityStep.Lists -> Count
        .of(listed.map(sizes.of(_).map(_.members)), isShown = listed.nonEmpty),
      ActivityStep.Files ->
        Count.of(
          categories.map(sizes.of(_).map(_.files)),
          isShown = categories.exists(of => PageKey.isCommons(of.wiki))
        ),
      ActivityStep.Beginnings -> Count.of(Vector.empty, isShown = byArticles),
      ActivityStep.Edits -> Count.of(Vector.empty, isShown = byArticles),
      ActivityStep.Tagged -> Count.of(Vector.fill(tagged)(None), isShown = tagged > 0),
      ActivityStep.Accounts -> Count.of(Vector.empty, isShown = byAccounts),
      ActivityStep.Sources ->
        Count.of(activity.sourcesWikis.map(_ => None), isShown = activity.asksForSources)
    )
