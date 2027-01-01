package ua.org.wikimedia.mediawiki4s.cli.mwx

import scala.collection.mutable.ArrayBuffer
import scala.util.control.ControlThrowable

import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.cli.StopSignal

/** What a step of a chain did: its number (from 1), its action, the requests it sent, the rows its
  * answers gave and the rows a condition of a link left out.
  */
private[mediawiki4s] final case class StepCount(
    step: Int,
    action: String,
    requests: Int,
    rows: Int,
    leftOut: Int
)

/** How a chain ended. */
private[mediawiki4s] enum ChainEnd:

  /** Every row of every step was read. */
  case Complete

  /** The last step had what its bound asks (`--rows`, or its first answer), and more was left. */
  case Cut

  /** A stop signal (Ctrl-C) stopped it before a request. */
  case Stopped

  /** Stdout failed: nothing more was sent. */
  case OutputLost

  /** A request of step `step` (from 1) failed with `error`: the request is `sent`. */
  case Failed(step: Int, error: Throwable, sent: ApiRequest)

  /** A row of step `step`'s input gives no value: `problem` says why. */
  case BadRow(step: Int, problem: RowProblem)

/** How a chain ended, and what each step did. */
private[mediawiki4s] final case class ChainResult(end: ChainEnd, counts: Vector[StepCount])

/** Runs the steps of a chain: each row of a step's input fills its template ([[StepTemplate]]); its
  * units are gathered into a batch, at most the wiki's multi-value limit (one when a hole is in a
  * parameter of one value), each value once ([[SentValues]]); a full batch is read at once
  * ([[Rows.read]]), and each row of its answers goes to the next step, the last step's to `emit`.
  * The last step's bound (`extent`) paces the whole chain: once it has what the bound asks, nothing
  * more is read, so a step above it reads only as far as the rows it needed, stdin too.
  */
private[mediawiki4s] object Chain:

  private final class Ended(val end: ChainEnd) extends ControlThrowable

  /** The chain of `steps`, its first fed by `input` (a first step without holes, `None`, is read
    * once); a stop requested on `stop` is read before each request; `outFailed` after each row
    * printed. Every request is read as `readAs` names it.
    */
  def run(
      wiki: Wiki[Identity],
      steps: Vector[StepTemplate],
      input: Option[Iterator[Row]],
      extent: Extent,
      stop: StopSignal,
      readAs: ApiRequest => ResumeToken.Read,
      emit: ujson.Value => Unit,
      outFailed: () => Boolean,
      raw: Boolean
  ): ChainResult =
    val state = State(wiki, steps, extent, stop, readAs, emit, outFailed, raw)
    val end =
      try state.drive(input)
      catch case ended: Ended => ended.end
    ChainResult(end, state.counts)

  /** One run's batches, records and counts. Used by one thread. */
  private final class State(
      wiki: Wiki[Identity],
      steps: Vector[StepTemplate],
      extent: Extent,
      stop: StopSignal,
      readAs: ApiRequest => ResumeToken.Read,
      emit: ujson.Value => Unit,
      outFailed: () => Boolean,
      raw: Boolean
  ):
    private val last = steps.size - 1
    private val limit = wiki.multiValueLimit
    private val capacities = steps.map(_.capacity(limit))
    private val batches = Vector.fill(steps.size)(ArrayBuffer.empty[Filled])
    private val sent = Vector.fill(steps.size)(SentValues())
    private val requests = Array.fill(steps.size)(0)
    private val rows = Array.fill(steps.size)(0)
    private val leftOut = Array.fill(steps.size)(0)
    private val numbers = Array.fill(steps.size)(0)
    private var printed = 0 // scalafix:ok DisableSyntax.var

    /** Whether the row being fed to the first step has units not yet in its batch. */
    private var rowLeft = false // scalafix:ok DisableSyntax.var

    /** The rows that feed the first step, while they are being fed. */
    private var feeding: Option[Iterator[Row]] = None // scalafix:ok DisableSyntax.var

    /** The step whose last batch is being read, once the input has ended; -1 before. */
    private var draining = -1 // scalafix:ok DisableSyntax.var

    def counts: Vector[StepCount] = steps.indices.toVector.map(i =>
      StepCount(i + 1, steps(i).action, requests(i), rows(i), leftOut(i))
    )

    /** Feeds the input through, then reads each step's last batch, in order. */
    def drive(input: Option[Iterator[Row]]): ChainEnd =
      input match
        case Some(rowsIn) =>
          feeding = Some(rowsIn)
          rowsIn.foreach(row => feed(0, row))
        case None => read(0, steps(0).request(Vector.empty))
      steps.indices.foreach { i =>
        draining = i
        flush(i)
      }
      ChainEnd.Complete

    private def feed(step: Int, row: Row): Unit =
      steps(step).fill(row) match
        case Left(RowProblem.LeftOut) => leftOut(step) += 1
        case Left(problem)            => throw Ended(ChainEnd.BadRow(step + 1, problem))
        case Right(fills)             =>
          leftOut(step) += fills.leftOut
          fills.units.zipWithIndex.foreach { (unit, index) =>
            if sent(step).add(unit.values) then
              batches(step) += unit
              if batches(step).size >= capacities(step) then
                if step == 0 then rowLeft = index < fills.units.size - 1
                flush(step)
          }
          if step == 0 then rowLeft = false

    private def flush(step: Int): Unit =
      if batches(step).nonEmpty then
        val units = batches(step).toVector
        batches(step).clear()
        read(step, steps(step).request(units))

    private def read(step: Int, request: ApiRequest): Unit =
      if stop.requested then throw Ended(ChainEnd.Stopped)
      val isLast = step == last
      requests(step) += 1
      val outcome = Rows.read(
        wiki,
        request,
        Rows.mode(request, raw),
        if isLast then bound else Extent.All,
        None,
        readAs(request),
        stop,
        row => answered(step, isLast, row)
      )
      outcome match
        case Left((error, _)) => throw Ended(ChainEnd.Failed(step + 1, error, request))
        case Right(token)     =>
          if stop.requested then throw Ended(ChainEnd.Stopped)
          if isLast && reached then
            // A chain of one step looks one row ahead, which the Ended below never feeds; a step
            // above the last may have rows left, which are not known.
            // It looks only when nothing else tells, as stdin may be a pipe that waits.
            def ahead =
              if last == 0 && draining < 0 then rowLeft || feeding.exists(_.hasNext)
              else draining != last
            val more = token.isDefined || batches(last).nonEmpty || ahead
            throw Ended(if more then ChainEnd.Cut else ChainEnd.Complete)

    /** A row an answer of `step` gave: printed, or fed to the next step. */
    private def answered(step: Int, isLast: Boolean, row: ujson.Value): Unit =
      rows(step) += 1
      if isLast then
        emit(row)
        printed += 1
        if outFailed() then throw Ended(ChainEnd.OutputLost)
      else
        numbers(step + 1) += 1
        feed(step + 1, Row.Json(row, numbers(step + 1)))

    /** How far the last step's next read goes. */
    private def bound: Extent = extent match
      case Extent.Rows(n) => Extent.Rows(n - printed)
      case other          => other

    /** Whether the last step has what its bound asks. */
    private def reached: Boolean = extent match
      case Extent.FirstAnswer => true
      case Extent.Rows(n)     => printed >= n
      case Extent.All         => false
