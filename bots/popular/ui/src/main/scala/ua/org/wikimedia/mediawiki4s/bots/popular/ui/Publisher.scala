package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.time.LocalDate
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.{AtomicLong, AtomicReference}
import java.util.concurrent.locks.ReentrantLock

import scala.concurrent.duration.FiniteDuration
import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.bots.popular.*
import ua.org.wikimedia.mediawiki4s.bots.popular.publish.{ListPage, Publishing}
import ua.org.wikimedia.mediawiki4s.cli.StopSignal

/** What the Publish step asks for. */
enum PublishAsked:
  case List(page: String)
  case Cards(cards: CardPublish)

/** Why nothing was previewed. */
enum PublishRefusal:
  /** No count to publish, a list the review holds back, or a publication under way. */
  case Held(why: Vector[String])

  /** Settings refused, each at its field. */
  case Fields(refusals: Vector[(Field, String)])

/** Where a publication is. */
enum Publication:
  case Idle

  /** Shown or, when `confirmed`, written; the lines told so far. */
  case Working(confirmed: Boolean, lines: Vector[String])

  /** What would be written, waiting for the person's word on `id`. */
  case Previewed(id: String, lines: Vector[String])

  /** Ended: written when `ok`, else refused or failed. */
  case Done(lines: Vector[String], ok: Boolean)

/** Opens a publication as the command line does (`LivePublishing.open`): what to publish, the
  * counted wiki, the uploads' comment, where the wikis' warnings go and the stop.
  */
trait OpenPublishing:
  def apply(
      publish: Publish,
      wiki: String,
      comment: String,
      tell: String => Unit,
      stop: StopSignal
  ): Publishing & AutoCloseable

/** The publications of one server, one at a time: a preview, which is the command line's dry run,
  * then on the person's word on that very preview the writes. What was previewed is tied to the
  * review as it stood: a decision or a count made since, or another account, takes a new preview.
  *
  * @param engineFor
  *   the engine that publishes through a port, given where it tells its events
  * @param start
  *   runs a publication's body on a thread of its own
  */
final class Publisher(
    workspace: Workspace,
    engineFor: (Event => Unit, Publishing) => Engine,
    open: OpenPublishing,
    start: (() => Unit) => Unit
):
  import Publisher.*

  private val stopping = StopSignal()
  private val ids = AtomicLong()

  // Every change of `now` is made under the lock, and `ended` tells one that ends a write.
  private val lock = ReentrantLock()
  private val ended = lock.newCondition()
  private val now = AtomicReference(Held(Publication.Idle, None))
  private val savedOn = AtomicReference(Option.empty[Saved])

  def state: Publication = now.get.publication

  /** Starts showing what `asked` would write, in place of an earlier preview. */
  def preview(asked: PublishAsked): Either[PublishRefusal, Unit] =
    for
      run <- workspace.publishable.left.map(PublishRefusal.Held(_))
      // Only what this step asks is read: the rest was checked when the count started.
      refusals = problems(run, asked)
      _ <- Either.cond(refusals.isEmpty, (), PublishRefusal.Fields(refusals))
      _ <- begun(confirmed = false) {
        case Publication.Working(_, _) => Left(PublishRefusal.Held(Vector(UnderWay)))
        case _                         => Right(())
      }
    yield
      val listPage = savedOn.get.filter(_.report eq run.report).map(_.page)
      start(() => show(Pending(run, asked, listPage, None, None)))

  /** Writes what the preview `id` showed; asked again while it does, changes nothing. */
  def confirm(id: String): Either[String, Unit] =
    lock.lock()
    try
      val held = now.get
      (held.publication, held.pending) match
        case (Publication.Working(true, _), Some(pending)) if pending.id.contains(id) => Right(())
        case (Publication.Previewed(`id`, _), Some(pending))
            if workspace.publishable.exists(_ eq pending.run) =>
          now.set(Held(Publication.Working(true, Vector.empty), Some(pending)))
          start(() => write(pending))
          Right(())
        case (Publication.Previewed(`id`, _), _) =>
          now.set(Held(Publication.Idle, None))
          Left(Changed)
        case _ => Left(NotTheLast)
    finally lock.unlock()

  /** Lets the write in flight finish, for `patience` at most, and starts no other. */
  def stop(patience: FiniteDuration): Unit =
    stopping.requestStop()
    lock.lock()
    try
      def writing = now.get.publication match
        case Publication.Working(true, _) => true
        case _                            => false
      val until = System.nanoTime + patience.toNanos
      while writing && until - System.nanoTime > 0 do
        ended.await(until - System.nanoTime, TimeUnit.NANOSECONDS): Unit
    finally lock.unlock()

  private def begun(confirmed: Boolean)(
      allowed: Publication => Either[PublishRefusal, Unit]
  ): Either[PublishRefusal, Unit] =
    lock.lock()
    try
      allowed(now.get.publication).map(_ =>
        now.set(Held(Publication.Working(confirmed, Vector.empty), None))
      )
    finally lock.unlock()

  private def show(pending: Pending): Unit =
    val (ok, account) = published(pending, confirm = false)
    finish { lines =>
      if ok then
        val id = ids.incrementAndGet().toString
        val shown = pending.copy(id = Some(id), account = account)
        Held(Publication.Previewed(id, lines), Some(shown))
      else Held(Publication.Done(lines, false), None)
    }

  private def write(pending: Pending): Unit =
    val (ok, _) = published(pending, confirm = true)
    pending.asked match
      case PublishAsked.List(page) if ok => savedOn.set(Some(Saved(pending.run.report, page)))
      case _                             => ()
    finish(lines => Held(Publication.Done(lines, ok), None))

  /** Publishes, or shows it, telling each line as it comes; whether it went through, and as whom. A
    * failure is a line, and one of a write says that its outcome is not known.
    */
  private def published(pending: Pending, confirm: Boolean): (Boolean, Option[String]) =
    val options = pending.run.options
    val comment = ListPage.summary(options.wiki, options.from, options.to)
    val asked = Publish(
      pending.asked match
        case PublishAsked.List(page) => Some(page)
        case _                       => None
      ,
      pending.asked match
        case PublishAsked.Cards(cards) => Some(cards)
        case _                         => None
      ,
      confirm
    )
    try
      val port = open(asked, options.wiki, comment, line, stopping)
      try
        val same = !confirm || port.account == pending.account
        if !same then line(OtherAccount)
        (same && sent(pending, port, confirm), port.account)
      finally port.close()
    catch
      case NonFatal(e) =>
        line(RunFailure.of(e).text)
        (false, None)
      case e: Throwable =>
        // The page is told before a fatal error or an interrupt goes on.
        line(RunFailure.of(e).text)
        finish(lines => Held(Publication.Done(lines, false), None))
        throw e

  private def sent(pending: Pending, port: Publishing, confirm: Boolean): Boolean =
    val run = pending.run
    val engine = engineFor(event => event.line.foreach(line), port)
    try
      pending.asked match
        case PublishAsked.List(page)   => engine.publishList(run.options, page, run.reviewed)
        case PublishAsked.Cards(cards) =>
          (run.options.cards, run.names) match
            case (Some(drawn), Some(names)) =>
              engine.publishCards(
                run.options,
                drawn,
                pending.listPage,
                cards,
                run.reviewed,
                names,
                workspace.cardAssets(run.options.cache),
                ReplaceHint
              )
            case (None, _) =>
              line(Workspace.NoCards)
              false
            case (_, None) =>
              line(Workspace.NoNames)
              false
    catch
      case NonFatal(e) =>
        line(RunFailure.of(e).text)
        if confirm then line(Unknown)
        false

  private def line(text: String): Unit =
    lock.lock()
    try
      val held = now.get
      held.publication match
        case Publication.Working(confirmed, lines) =>
          now.set(held.copy(publication = Publication.Working(confirmed, lines :+ text)))
        case _ => ()
    finally lock.unlock()

  private def finish(as: Vector[String] => Held): Unit =
    lock.lock()
    try
      now.get.publication match
        case Publication.Working(_, lines) => now.set(as(lines))
        case _                             => ()
      ended.signalAll()
    finally lock.unlock()

object Publisher:

  val UnderWay: String = "a publication is under way"
  val NotTheLast: String = "this preview is not the last one: preview again"
  val Changed: String = "the review has changed since the preview: preview again"
  private val OtherAccount =
    "nothing published: the preview was another account's; preview again"
  private val Unknown =
    "what was sent last may have been saved all the same: look at the page before publishing again"
  private val ReplaceHint = "tick \"Replace the cards that are on Commons\""

  /** What a preview showed: the run as it stood, what was asked, the page the cards link, and the
    * preview's id and account once it has ended.
    */
  private final case class Pending(
      run: CountedRun,
      asked: PublishAsked,
      listPage: Option[String],
      id: Option[String],
      account: Option[String]
  )

  private final case class Held(publication: Publication, pending: Option[Pending])

  /** The page this server saved the list of `report` on. */
  private final case class Saved(report: Report, page: String)

  private val PublishFields = Set(
    Field.PublishList,
    Field.PublishCards,
    Field.CardPrefix,
    Field.CardLicence,
    Field.CardCategory
  )

  private def problems(run: CountedRun, asked: PublishAsked): Vector[(Field, String)] =
    val publish = asked match
      case PublishAsked.List(page)   => Publish(Some(page), None, false)
      case PublishAsked.Cards(cards) => Publish(None, Some(cards), false)
    Options
      .problems(run.options.copy(publish = Some(publish)), LocalDate.MAX)
      .flatMap(problem =>
        problem.fields.filter(PublishFields.contains).map(_ -> problem.text(RunForm.label))
      )
