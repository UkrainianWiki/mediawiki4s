package ua.org.wikimedia.mediawiki4s.wikitext.api

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Duration, Instant}
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.{
  ConcurrentHashMap,
  ConcurrentLinkedQueue,
  CountDownLatch,
  Executors,
  Semaphore,
  TimeUnit
}

import scala.concurrent.duration.FiniteDuration
import scala.jdk.CollectionConverters.*

import sttp.client4.*
import sttp.model.{HeaderNames, Method, StatusCode, Uri}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{TimelineAsked, TimelineFile}

/** Looks for the pictures of `<timeline>`s in the folder `address` of Wikimedia's uploads, for one
  * page no longer than `within`: whether there is one, and the file of its areas where the text may
  * have links. What cannot be had in that time is left out, and no failure is thrown. A picture is
  * looked for once, since its name follows from its text; one that is not there may be drawn later,
  * so it is looked for again after [[LiveWiki.KeptFor]].
  *
  * The pages take turns: each has no more questions waiting than may be asked at the same time, and
  * those of all wait in one line. After a question without an answer nobody asks for
  * [[LiveTimelines.Pause]].
  *
  * @param answersWithin
  *   how long one question may take
  */
final private[api] class LiveTimelines(
    address: String,
    backend: Backend[Identity],
    agent: UserAgent,
    within: FiniteDuration,
    answersWithin: FiniteDuration,
    clock: () => Instant
):
  import LiveTimelines.*

  private val places = Semaphore(AtOnce, true)

  /** When each question was asked that has no answer yet. */
  private val open = ConcurrentHashMap[Object, Long]()
  private val silentUntil = AtomicReference(Instant.MIN)
  private val shelf = Kept.Shelf[Told](MostKept, keptFor)
  // [[look]] fills it: what was not answered is not known, and is asked for again
  private val known =
    Kept.onShelves[TimelineAsked, Told](clock, _ => shelf, weightOf)(_ => Map.empty)

  /** How many questions wait for their turn. */
  private[api] def waiting: Int = places.getQueueLength

  def apply(all: Vector[TimelineAsked]): Map[String, TimelineFile] =
    val here = known.here(all)
    val told = here ++ look(all.distinct.filterNot(here.contains).take(MostOfPage))
    told.collect { case (one, Told.Of(file)) => one.name -> file }

  /** Asks about `all`, several at once. What is not done in time is cancelled, and all is when the
    * thread that waits is interrupted.
    */
  private def look(all: Vector[TimelineAsked]): Map[TimelineAsked, Told] =
    val left = ConcurrentLinkedQueue(all.asJava)
    val told = ConcurrentHashMap[TimelineAsked, Told]()
    val workers = AtOnce.min(all.size)
    val done = CountDownLatch(workers)
    val asks: Runnable = () =>
      try
        Iterator
          .continually(Option(left.poll()))
          .takeWhile(_.isDefined)
          .flatten
          .foreach(one => fileOf(one).foreach(told.put(one, _)))
      finally done.countDown()
    val threads = Executors.newVirtualThreadPerTaskExecutor()
    try
      for _ <- 1 to workers do threads.submit(asks): Unit
      if !done.await(within.toMillis, TimeUnit.MILLISECONDS) && isSilent then lost(): Unit
    finally threads.shutdownNow(): Unit
    val found = told.asScala.toMap
    known.keep(found)
    found

  /** `None` when nobody answered. */
  private def fileOf(one: TimelineAsked): Option[Told] =
    ask(Method.HEAD, s"${one.name}.svg") match
      case Answer.Missing                      => Some(Told.Of(TimelineFile.NotDrawn))
      case Answer.Refused                      => Some(Told.Nothing)
      case Answer.Lost                         => None
      case Answer.Here(_) if !one.mayHaveLinks => Some(Told.Of(TimelineFile.Drawn(None)))
      case Answer.Here(_)                      =>
        ask(Method.GET, s"${one.name}.map") match
          case Answer.Here(areas) => Some(Told.Of(TimelineFile.Drawn(Some(areas))))
          case Answer.Missing     => Some(Told.Of(TimelineFile.Drawn(None)))
          case Answer.Refused     => Some(Told.Nothing)
          case Answer.Lost        => None

  /** Whether to ask is looked at when it is this question's turn: those that waited behind one
    * without an answer do not each wait for theirs.
    */
  private def ask(method: Method, name: String): Answer =
    places.acquire()
    try if clock().isBefore(silentUntil.get) then Answer.Lost else answer(method, name)
    finally places.release()

  /** One byte more than the most is read, by which a longer file is told. */
  private def answer(method: Method, name: String): Answer =
    val request = basicRequest
      .method(method, Uri.unsafeParse(s"$address/$name"))
      .header(HeaderNames.UserAgent, agent.value)
      .followRedirects(false)
      .readTimeout(answersWithin)
      .response(asInputStreamAlways(_.readNBytes(MostBytes + 1)))
    val question = Object()
    open.put(question, System.nanoTime): Unit
    try
      val response = request.send(backend)
      response.code match
        case StatusCode.NotFound                                => Answer.Missing
        case StatusCode.Ok if response.body.length <= MostBytes =>
          Answer.Here(String(response.body, UTF_8))
        case StatusCode.TooManyRequests => lost()
        case code if code.isServerError => lost()
        case _                          => Answer.Refused
    catch
      // The page is out of time or is not needed any more: see [[look]].
      case stopped: InterruptedException        => throw stopped
      case _: Exception if Thread.interrupted() => throw InterruptedException()
      case _: Exception                         => lost()
    finally open.remove(question): Unit

  /** Whether a question has waited too long for its answer. */
  private def isSilent: Boolean =
    val now = System.nanoTime
    open.values.asScala.exists(now - _ >= answersWithin.toNanos)

  private def lost(): Answer =
    silentUntil.set(clock().plus(Pause))
    Answer.Lost

private[api] object LiveTimelines:

  /** The folder of the timelines of a wiki whose files lie at `uploads`, as `FileRules` has it:
    * `None` for one that does not keep them with Wikimedia's.
    */
  def addressOf(uploads: String): Option[String] =
    val secure = if uploads.startsWith("//") then s"https:$uploads" else uploads
    Option.when(secure.startsWith(Uploads) && Uri.parse(secure).isRight)(s"$secure/timeline")

  val MostBytes: Int = 5_000_000

  /** How long nothing is asked of a host that did not answer. */
  val Pause: Duration = LiveEntities.Pause

  private val Uploads = "https://upload.wikimedia.org/"

  /** How many timelines are looked for for one page. The page with the most in the Ukrainian
    * Wikipedia (its dump of 2026-12-01) writes 10 itself, and its templates may bring more.
    */
  private[api] val MostOfPage: Int = 500

  /** As many as the library asks a wiki for at the same time. */
  private val AtOnce = 3

  /** How many characters of areas are kept; a picture without any counts as one. */
  private val MostKept = 32_000_000L

  /** A text has one picture for good. */
  private val AlwaysKept = Duration.ofDays(365)

  /** What is known of a timeline. */
  private enum Told:
    case Of(file: TimelineFile)

    /** The host answered, but by nothing that is of use, such as a file that is too long. */
    case Nothing

  private def keptFor(told: Told): Duration = told match
    case Told.Of(TimelineFile.Drawn(_)) => AlwaysKept
    case _                              => LiveWiki.KeptFor

  private def weightOf(told: Told): Long = told match
    case Told.Of(TimelineFile.Drawn(Some(areas))) => 1L + areas.length
    case _                                        => 1L

  private enum Answer:
    case Here(body: String)
    case Missing

    /** It is not told whether there is a file, or the file is too long. */
    case Refused

    /** The host did not answer, or not now. */
    case Lost
