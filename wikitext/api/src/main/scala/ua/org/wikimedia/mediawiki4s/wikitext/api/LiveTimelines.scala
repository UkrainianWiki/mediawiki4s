package ua.org.wikimedia.mediawiki4s.wikitext.api

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Duration, Instant}
import java.util.concurrent.{Callable, Executors, Future, Semaphore, TimeUnit}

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
  */
final private[api] class LiveTimelines(
    address: String,
    backend: Backend[Identity],
    agent: UserAgent,
    within: FiniteDuration,
    clock: () => Instant
):
  import LiveTimelines.*

  private val places = Semaphore(AtOnce, true)
  private val shelf = Kept.Shelf[TimelineFile](MostKept, keptFor)
  private val known =
    Kept.onShelves[TimelineAsked, TimelineFile](clock, _ => shelf, weightOf)(look)

  def apply(all: Vector[TimelineAsked]): Map[String, TimelineFile] =
    known(all).map((one, file) => one.name -> file)

  /** All at once, each in its turn. Those not done in time are cancelled, and all are when the
    * thread that waits is interrupted.
    */
  private def look(all: Vector[TimelineAsked]): Map[TimelineAsked, TimelineFile] =
    val threads = Executors.newVirtualThreadPerTaskExecutor()
    try
      val tasks = all.map(one => (() => fileOf(one)): Callable[Option[TimelineFile]])
      val done = threads.invokeAll(tasks.asJava, within.toMillis, TimeUnit.MILLISECONDS).asScala
      all
        .zip(done)
        .flatMap((one, task) => answerOf(task).map(one -> _))
        .toMap
    finally threads.shutdownNow(): Unit

  private def answerOf(task: Future[Option[TimelineFile]]): Option[TimelineFile] =
    Option.when(task.state == Future.State.SUCCESS)(task.resultNow).flatten

  private def fileOf(one: TimelineAsked): Option[TimelineFile] =
    ask(Method.HEAD, s"${one.name}.svg") match
      case Answer.Missing                      => Some(TimelineFile.NotDrawn)
      case Answer.Lost                         => None
      case Answer.Here(_) if !one.mayHaveLinks => Some(TimelineFile.Drawn(None))
      case Answer.Here(_)                      =>
        ask(Method.GET, s"${one.name}.map") match
          case Answer.Here(areas) => Some(TimelineFile.Drawn(Some(areas)))
          case Answer.Missing     => Some(TimelineFile.Drawn(None))
          case Answer.Lost        => None

  /** One byte more than the most is read, by which a longer file is told. */
  private def ask(method: Method, name: String): Answer =
    val request = basicRequest
      .method(method, Uri.unsafeParse(s"$address/$name"))
      .header(HeaderNames.UserAgent, agent.value)
      .followRedirects(false)
      .readTimeout(within)
      .response(asInputStreamAlways(_.readNBytes(MostBytes + 1)))
    places.acquire()
    val response =
      try request.send(backend)
      finally places.release()
    response.code match
      case StatusCode.NotFound                                => Answer.Missing
      case StatusCode.Ok if response.body.length <= MostBytes =>
        Answer.Here(String(response.body, UTF_8))
      case _ => Answer.Lost

private[api] object LiveTimelines:

  /** The folder of the timelines of a wiki whose files lie at `uploads`, as `FileRules` has it:
    * `None` for one that does not keep them with Wikimedia's.
    */
  def addressOf(uploads: String): Option[String] =
    val secure = if uploads.startsWith("//") then s"https:$uploads" else uploads
    Option.when(secure.startsWith(Uploads) && Uri.parse(secure).isRight)(s"$secure/timeline")

  val MostBytes: Int = 5_000_000

  private val Uploads = "https://upload.wikimedia.org/"

  /** As many as the library asks a wiki for at the same time. */
  private val AtOnce = 3

  /** How many characters of areas are kept; a picture without any counts as one. */
  private val MostKept = 32_000_000L

  /** A text has one picture for good. */
  private val AlwaysKept = Duration.ofDays(365)

  private def keptFor(file: TimelineFile): Duration = file match
    case TimelineFile.Drawn(_) => AlwaysKept
    case TimelineFile.NotDrawn => LiveWiki.KeptFor

  private def weightOf(file: TimelineFile): Long = file match
    case TimelineFile.Drawn(Some(areas)) => 1L + areas.length
    case _                               => 1L

  private enum Answer:
    case Here(body: String)
    case Missing

    /** Nothing is known: the host refused, or its file is too long. */
    case Lost
