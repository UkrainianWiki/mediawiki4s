package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.time.{Duration, Instant}

import ua.org.wikimedia.mediawiki4s.bots.popular.{Phase, Progress}

/** A count under way, as the page tells it.
  *
  * @param started
  *   when it began
  * @param stopping
  *   whether a person has asked it to stop
  * @param reached
  *   how far it is; `None` before its first step
  */
final case class Ongoing(started: Instant, stopping: Boolean, reached: Option[Reached]):

  /** The count that is at `progress` at `now`. It never goes back: not to an earlier step, which a
    * later one may ask a little more of, nor within a step.
    */
  def advanced(progress: Progress, now: Instant): Ongoing =
    reached match
      case Some(at) if at.progress.phase.ordinal > progress.phase.ordinal => this
      case Some(at) if at.sameRound(progress) => copy(reached = Some(at.to(progress, now)))
      case _ => copy(reached = Some(Reached(progress, now, progress.done, now)))

  /** The time since the count began: `45 s`, `3 min 12 s` or `1 h 5 min`. */
  def elapsed(now: Instant): String =
    val time = Duration.between(started, now)
    if time.toHours > 0 then s"${time.toHours.toString} h ${time.toMinutesPart.toString} min"
    else if time.toMinutes > 0 then
      s"${time.toMinutes.toString} min ${time.toSecondsPart.toString} s"
    else s"${time.toSeconds.toString} s"

  /** About how long the step still takes, by its pace so far; `None` while there is none to go by.
    */
  def left(now: Instant): Option[String] = reached.flatMap(_.left(now)).map { time =>
    val minutes = math.round(time.toMillis.toDouble / Ongoing.Minute.toMillis)
    if time.compareTo(Ongoing.Minute) < 0 then "less than a minute"
    else s"about ${minutes.toString} min"
  }

object Ongoing:
  private val Minute = Duration.ofMinutes(1)

  /** A count that begins at `started`. */
  def apply(started: Instant): Ongoing = Ongoing(started, stopping = false, None)

/** How far a count is: at `progress` since `last`, and at `from` of the same step at `since`, from
  * where its pace is measured.
  */
final case class Reached(progress: Progress, since: Instant, from: Long, last: Instant):

  /** Whether `next` is the same step with the same total. */
  private[ui] def sameRound(next: Progress): Boolean =
    next.phase == progress.phase && next.total == progress.total

  /** At `next` of the same round. A month kept from an earlier count comes at once, so it tells
    * nothing of the pace of those still to fetch: the pace is measured from after it.
    */
  private[ui] def to(next: Progress, now: Instant): Reached =
    if next.done <= progress.done then this
    else if next.phase == Phase.Views && Duration.between(last, now).compareTo(Reached.Kept) < 0
    then Reached(next, now, next.done, now)
    else copy(progress = next, last = now)

  private[ui] def left(now: Instant): Option[Duration] =
    val took = Duration.between(since, last)
    val done = progress.done - from
    progress.total
      .map(_ - progress.done)
      .filter(more => more > 0 && done > 0 && took.compareTo(Reached.Pace) >= 0)
      .map { more =>
        val whole = Duration.ofMillis(took.toMillis * more / done)
        val rest = whole.minus(Duration.between(last, now))
        if rest.isNegative then Duration.ZERO else rest
      }

private object Reached:

  /** What comes sooner after the one before was not fetched. */
  private val Kept = Duration.ofSeconds(1)

  /** How long a step has to go on before its pace says something. */
  private val Pace = Duration.ofSeconds(5)
