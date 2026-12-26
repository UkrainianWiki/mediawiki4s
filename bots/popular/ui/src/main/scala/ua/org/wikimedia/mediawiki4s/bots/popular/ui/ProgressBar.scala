package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.time.{Duration, Instant}
import java.util.Locale

import ua.org.wikimedia.mediawiki4s.bots.popular.{Phase, Progress}

/** A count under way as a page shows it: its step, a bar, and the time so far and about left. */
private[ui] object ProgressBar:

  def apply(count: Ongoing, now: Instant): Html =
    val progress = count.reached.map(_.progress)
    val step =
      if count.stopping then "Stopping: waiting for what is under way."
      else progress.fold("Starting.")(at => s"Step ${place(at.phase)}: ${name(at.phase)}")
    val left = Option.unless(count.stopping)(count.left(now)).flatten
    val times =
      s"${count.elapsed(now)} so far${left.fold("")(time => s", $time left in this step")}"
    val percent = progress.flatMap(percentOf).filterNot(_ => count.stopping)
    html"""<div class="count-progress"><p>$step</p>${bar(
        percent,
        count,
        now
      )}<div class="cdx-progress-bar__labels"><span class="cdx-progress-bar__label cdx-progress-bar__label--start">$times</span><span class="cdx-progress-bar__label cdx-progress-bar__label--end">${progress
        .fold("")(done)}</span></div></div>"""

  /** The percent done; `None` before the first is, when an empty bar would look like a halt. */
  private def percentOf(progress: Progress): Option[Int] =
    progress.percent.filter(_ => progress.done > 0)

  /** Filled to `percent`, or moving when nobody knows how much is done: from where the bar that
    * this one replaces has got to, so that a poll does not make it jump.
    */
  private def bar(percent: Option[Int], count: Ongoing, now: Instant): Html =
    percent match
      case Some(done) =>
        html"""<div class="cdx-progress-bar" role="progressbar" aria-label="Counting" aria-valuemin="0" aria-valuemax="100" aria-valuenow="$done" style="--cdx-progress-value: $done"><div class="cdx-progress-bar__bar cdx-progress-bar__bar--determinate"></div></div>"""
      case None =>
        val into = Duration.between(count.started, now).toMillis % Lap
        html"""<div class="cdx-progress-bar" role="progressbar" aria-label="Counting"><div class="cdx-progress-bar__bar" style="animation-delay: -${into.toString}ms"></div></div>"""

  /** How long Codex's moving bar takes to come round, in milliseconds. */
  private val Lap = 1600L

  private def place(phase: Phase): String =
    s"${(phase.ordinal + 1).toString} of ${Phase.values.length.toString}"

  private def name(phase: Phase): String = phase match
    case Phase.Views     => "fetching the page views"
    case Phase.Redirects => "reading the wiki's redirects"
    case Phase.Changes   => "asking the wiki what has changed since"
    case Phase.Targets   => "following redirects"
    case Phase.Articles  => "looking up the most read articles"

  /** The percent, or the pages looked up while nobody knows how many there will be. */
  private def done(progress: Progress): String =
    percentOf(progress) match
      case Some(percent)             => s"${percent.toString}%"
      case None if progress.done > 0 => String.format(Locale.ENGLISH, "%,d pages", progress.done)
      case None                      => ""
