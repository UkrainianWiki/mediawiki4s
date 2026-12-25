package ua.org.wikimedia.mediawiki4s.bots.popular

import java.util.concurrent.atomic.AtomicLong

/** The phases of a count that take long, in their order. */
enum Phase:
  /** The page views of each month and day are fetched. */
  case Views

  /** The wiki's redirects are read, from its database dump or from the wiki. */
  case Redirects

  /** What has changed on the wiki since the redirects were read there is asked. */
  case Changes

  /** The wiki is asked where the redirects lead that the dump does not settle. */
  case Targets

  /** The most read pages are looked up as they are today. */
  case Articles

/** How far a part of a count is: `done` of `total`, `None` when it is not known how much there is.
  */
final case class Progress(phase: Phase, done: Long, total: Option[Long]):

  /** The whole percent done, at most 100; `None` without a total. */
  def percent: Option[Int] =
    total.filter(_ > 0).map(all => math.min(done * Progress.All / all, Progress.All).toInt)

object Progress:
  private val All = 100L

  /** Tells `advanced` how much of `phase`'s `total` is done, only when its whole percent changes.
    */
  def meter(phase: Phase, total: Long, advanced: Progress => Unit): Long => Unit =
    val last = AtomicLong(-1)
    done =>
      val progress = Progress(phase, done, Some(total))
      val percent = progress.percent.fold(0L)(_.toLong)
      if last.getAndSet(percent) != percent then advanced(progress)
