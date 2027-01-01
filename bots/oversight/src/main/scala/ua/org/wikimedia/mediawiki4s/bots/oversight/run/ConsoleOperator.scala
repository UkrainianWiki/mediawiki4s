package ua.org.wikimedia.mediawiki4s.bots.oversight.run

import java.util.Locale

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.bots.oversight.plan.Stop
import ua.org.wikimedia.mediawiki4s.bots.oversight.site.CleanKind
import ua.org.wikimedia.mediawiki4s.cli.Terminal

/** The [[Operator]] on a console: every question a prompt, every event and the result lines of
  * text. What it prints is the bot's own text: wiki ids, numeric ids, counts, part and reason
  * names, outcome codes, `SafeError` descriptions, and the titles and previews the run masked.
  */
final class ConsoleOperator(terminal: Terminal) extends Operator:
  import ConsoleOperator.*

  private def say(line: String): Unit = terminal.println(line) // scalafix:ok DisableSyntax.println

  /** Says that the run stops after the writes in flight (the first Ctrl-C inside a write window).
    */
  def stopping(): Unit = say(ConsoleOperator.Stopping)

  private def ask(prompt: String): String =
    terminal.readLine(prompt).trim.toLowerCase(Locale.ROOT)

  private def yes(prompt: String): Boolean = ask(prompt) == Yes

  /** One prompt a string, until an empty answer. */
  def sensitiveStrings(): Vector[String] =
    @tailrec
    def go(acc: Vector[String]): Vector[String] =
      val typed = terminal.readHidden(s"sensitive string ${acc.size + 1} (empty to end): ")
      if typed.isEmpty then acc else go(acc :+ typed)
    go(Vector.empty)

  def confirmStopFirst(): Boolean = yes("stop first? (yes / no) ")

  /** `yes`, `per wiki`, or anything else for no. */
  def chooseApply(): ApplyChoice = ask("apply? (yes / no / per wiki) ") match
    case Yes     => ApplyChoice.Yes
    case PerWiki => ApplyChoice.PerWiki
    case _       => ApplyChoice.No

  def confirmGlobalLock(): Boolean = yes("apply the global lock? (yes / no) ")

  def confirmSite(siteId: String): Boolean = yes(s"apply on $siteId? (yes / no) ")

  def tell(event: RunEvent): Unit = lines(event).foreach(say)

  def finished(result: RunResult): Unit = resultLine(result).foreach(say)

object ConsoleOperator:

  /** What the console says when a stopped run's writes have ended. */
  val Stopped: String = "stopped: the writes in flight have ended; nothing more is sent"

  /** What the console says at the first Ctrl-C inside a write window. */
  val Stopping: String = "stopping after the writes in flight; press Ctrl-C again to quit at once"

  private val Yes = "yes"
  private val PerWiki = "per wiki"

  /** Printed first with `--search-strings`, before any string is asked for (the spec's "Search"):
    * names no string.
    */
  val SearchWarning: String =
    "warning: --search-strings sends each string to the wikis' search; search queries are " +
      "logged on the wikis' servers and kept for months, read by people who are not " +
      "oversighters, and suppression does not reach those logs"

  /** An event's lines. */
  def lines(event: RunEvent): Vector[String] = event match
    case RunEvent.SearchWarning       => Vector(SearchWarning)
    case RunEvent.StringsReadFromFile =>
      Vector("the strings were read from the file; the bot does not delete it")
    case RunEvent.NoGlobalAccount => Vector("no global account of that name on the central wiki")
    case RunEvent.LoggedIn(siteId, writers) =>
      Vector(s"wiki $siteId: logged in, $writers writer(s)")
    case RunEvent.CannotStopFirst(siteId, why) =>
      Vector(s"wiki $siteId: cannot be stopped first: $why")
    case RunEvent.NothingToStop               => Vector("stop first: nothing to stop")
    case RunEvent.StopFirstPlan(lock, blocks) =>
      Vector("stop first:") ++
        lock.map(g => s"  global lock (hide name ${Report.yesNo(g.hide)})") ++
        blocks.map(b => s"  wiki ${b.site.id}: ${blockText(b)}")
    case RunEvent.NotStoppedFirst         => Vector("not stopped first")
    case RunEvent.GlobalLockSent(outcome) => Vector(s"global lock: ${Report.outcome(outcome)}")
    case RunEvent.StopFirstBlock(block, outcome, entry) =>
      Vector(
        s"wiki ${block.site.id}: ${blockText(block)}: ${Report.outcome(outcome)}" +
          entry.fold("")(e => s"; its log entry hidden: ${Report.outcome(e)}")
      )
    case RunEvent.RightsShown(siteId, rights) =>
      val shown = rights.map(r => s"${r.right} ${Report.yesNo(r.has)}")
      Vector(s"wiki $siteId: rights: ${shown.mkString(", ")}")
    case RunEvent.PlanShown(plan)   => planLines(plan)
    case RunEvent.NothingToApply    => Vector("nothing to apply")
    case RunEvent.Replanned(reason) =>
      val why = reason match
        case ReplanReason.LockDeclined => "the global lock declined"
        case ReplanReason.LockNotDone  => "the global lock was not done"
      Vector(
        s"$why: the wikis are planned again without it (the author hidden item by item, " +
          "local blocks)"
      )
    case RunEvent.SitePlanShown(site)       => siteLines(site)
    case RunEvent.NothingApplied            => Vector("nothing applied")
    case RunEvent.RunStopped                => Vector(ConsoleOperator.Stopped)
    case RunEvent.ApplyStopped(siteId, why) => Vector(s"wiki $siteId: apply stopped: $why")
    case RunEvent.NotVerified(siteId, why)  => Vector(s"wiki $siteId: not verified: $why")
    case RunEvent.Reported(report)          => reportLines(report)
    case RunEvent.PlanSaved                 => Vector("plan saved")
    case RunEvent.PlanNotSaved(why)         => Vector(s"cannot save the plan: $why")

  /** The result's last line, none for an unfinished run that left nothing but an unsaved plan
    * (which [[RunEvent.PlanNotSaved]] already told).
    */
  def resultLine(result: RunResult): Option[String] = result match
    case RunResult.Clean                                => Some("every wiki verified clean")
    case RunResult.Unfinished(left, _) if left.nonEmpty =>
      val grouped = left.groupMap(_.state)(_.what).toVector.sortBy((state, _) => state)
      Some(
        "something is left: " +
          grouped.map((state, what) => s"$state ${what.mkString(", ")}").mkString("; ")
      )
    case RunResult.Unfinished(_, _) => None
    case RunResult.NoWiki           => Some("no wiki to work on")
    case RunResult.Refused(problem) => Some(problem.message)
    case RunResult.Stopped(why)     => Some(s"stopped: $why")

  /** The plan as the operator reviews it: the global lock, each wiki's lines ([[siteLines]]), and
    * each wiki not searched with why.
    */
  private def planLines(plan: PlanView): Vector[String] =
    val global = plan.global.fold("global lock: none") { g =>
      val done = if plan.lockDoneBeforeSearch then DoneBeforeSearch else ""
      s"global lock (hide name ${Report.yesNo(g.hide)})$done"
    }
    Vector("plan:", global) ++ plan.sites.flatMap(siteLines) ++
      plan.notSearched.map(n => s"not searched: ${n.siteId} (${n.why})")

  /** A wiki's plan: its stop, counts and hand-off reasons, then each clean edit's page with its
    * masked title and preview.
    */
  private def siteLines(view: SiteView): Vector[String] =
    val sp = view.plan
    val stop = sp.stop.fold("none") { b =>
      blockText(b) + (if view.blockDoneBeforeSearch then DoneBeforeSearch else "")
    }
    val items = sp.suppressions.map(_.ids.size).sum
    val reasons = sp.handOffs
      .groupMapReduce(h => Report.reason(h.reason))(_ => 1)(_ + _)
      .toVector
      .sorted
      .map((r, n) => s"$r $n")
    val head = s"wiki ${sp.site.id}: oversighters ${sp.oversighters}; stop: $stop; " +
      s"clean edits ${sp.clean.size}; suppressions ${sp.suppressions.size} requests, " +
      s"$items items; hand-offs ${sp.handOffs.size}" +
      (if reasons.isEmpty then "" else reasons.mkString(" (", ", ", ")"))
    (head +: Report.nearMisses(sp).map("  " + _)) ++ view.clean.map { e =>
      val kind = e.kind match
        case CleanKind.Restore(_) => "restore"
        case CleanKind.Undo(revs) => s"undo ${revs.size}"
        case CleanKind.Redact     => "redact"
      s"  clean page ${e.pageId.value} (${oneLine(e.maskedTitle)}, $kind): ${oneLine(e.preview)}"
    }

  private def reportLines(report: RunReport): Vector[String] =
    val rendered = Report.render(
      report.plan,
      report.global,
      report.outcomes,
      report.checks,
      report.notSearched,
      report.declined
    )
    (rendered.linesIterator ++ Report.handOffs(report.plan, report.outcomes).linesIterator).toVector

  private val DoneBeforeSearch = ", done before the search"

  private def oneLine(text: String): String = text.replace("\r\n", "\n").replace("\n", " ⏎ ")

  private def blockText(b: Stop.LocalBlock): String =
    s"block (hide name ${Report.yesNo(b.hideName)}${
        if b.reblock then ", replacing a block" else ""
      })"
