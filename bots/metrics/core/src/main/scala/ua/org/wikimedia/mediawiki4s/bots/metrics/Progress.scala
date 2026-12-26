package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.time.{Duration, Instant}
import java.util.concurrent.atomic.AtomicReference

/** The stages of a run, in the order it has them; a run leaves out those it has no work for. */
enum RunStage(val id: String):

  /** The edit history files that the folder lacks are downloaded, before any wiki is asked. */
  case Download extends RunStage("download")

  /** The lists of the activities whose edits come from the files are read. */
  case Lists extends RunStage("lists")

  /** The edit history files are read. */
  case History extends RunStage("history")

  /** Each activity is counted; without the files its lists are read here too. */
  case Counting extends RunStage("counting")

  /** The editors of the cohorts are followed. */
  case Later extends RunStage("later")

  case Writing extends RunStage("writing")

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

private object OnceASecond:
  private val Pause = Duration.ofSeconds(1)

/** How large the categories of a register are, by their wiki and title; one that is not here is not
  * known.
  */
private[metrics] final case class CategorySizes(known: Map[(String, String), CategorySize]):

  /** How much the lists of `activity` have, by the rows of which that is known; `None` when it is
    * of none.
    */
  def of(activity: Activity): Option[Int] =
    val rows = activity.sources.map { source =>
      source.reading match
        case Reading.Accounts(_, names, _)                               => Some(names.size)
        case Reading.Typed(_, _) | Reading.Wlx(_) | Reading.Proofread(_) => Some(0)
        case Reading.Category(_, _) | Reading.PeopleCategory(_, _) => of(source).map(_.members)
        case Reading.Template(_, _) | Reading.PeoplePage(_, _) | Reading.Hashtag(_) => None
    }
    val all = rows.flatten.sum
    Option.when(all > 0 || rows.forall(_.nonEmpty))(all)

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

  /** So many `things` of the row that is being done are done by now. */
  def reached(step: ActivityStep, things: Int): Unit =
    during(step)(row => row.copy(done = math.max(row.done, things)))

  /** So many `answers` of a read, by its `method`, were kept from before. */
  def kept(method: String, answers: Int): Unit =
    ByMethod
      .get(method)
      .foreach(
        during(_)(row => row.copy(done = row.done + answers, kept = row.kept + answers))
      )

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
    Map("begun" -> ActivityStep.Beginnings, "edits" -> ActivityStep.Edits)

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
      ActivityStep.Accounts -> Count.of(Vector.empty, isShown = byAccounts)
    )
