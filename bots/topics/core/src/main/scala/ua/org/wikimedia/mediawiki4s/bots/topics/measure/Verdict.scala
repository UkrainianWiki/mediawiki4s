package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import java.util.Locale

import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Entry, Mark}
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.Decider
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction

/** What the numbers propose for an entry of a rulebook; a person confirms it.
  *
  * @param reason
  *   why, in plain words
  * @param numbers
  *   the numbers it rests on and what else changes, each with its change; empty for an entry that
  *   is not judged
  * @param note
  *   what stands beside the verdict and did not decide it: a warning of one topic that falls, and
  *   of an accepted entry what the verdict could not take into account
  */
enum Verdict(val reason: String, val numbers: Vector[String], val note: Option[String]):

  /** It improves its own metric and harms no other. */
  case Accept(
      override val reason: String,
      override val numbers: Vector[String],
      override val note: Option[String]
  ) extends Verdict(reason, numbers, note)

  /** It breaks a rule that has no exceptions. */
  case Refuse(override val reason: String, override val numbers: Vector[String])
      extends Verdict(reason, numbers, None)

  /** It makes its own metric, or the score, worse. */
  case Reject(
      override val reason: String,
      override val numbers: Vector[String],
      override val note: Option[String]
  ) extends Verdict(reason, numbers, note)

  /** It cannot be shown to help, and so is only something to maintain. */
  case LeaveOut(
      override val reason: String,
      override val numbers: Vector[String],
      override val note: Option[String]
  ) extends Verdict(reason, numbers, note)

  /** It decides no link, so there is nothing to judge: what it changes is told. */
  case Unjudged(override val reason: String) extends Verdict(reason, Vector.empty, None)

  /** Whether what is behind the link belongs is a question for people, which no number answers. */
  case ToDiscuss
      extends Verdict(
        "the numbers cannot judge a question of scope, so they neither take it nor refuse it",
        Vector.empty,
        None
      )

  /** The same with `text` before what stands beside it; a refusal, and what has no verdict by
    * numbers, are as they were.
    */
  private[measure] def warned(text: String): Verdict =
    val said = Some((text +: note.toVector).mkString("; "))
    this match
      case accept: Accept     => accept.copy(note = said)
      case reject: Reject     => reject.copy(note = said)
      case leaveOut: LeaveOut => leaveOut.copy(note = said)
      case other              => other

  /** The reason and the numbers in one text. */
  def why: String =
    if numbers.isEmpty then reason else s"$reason: ${numbers.mkString("; ")}"

object Verdict:

  /** A stop may cost this part of what the overlap loses, not more. */
  private val Cost = 0.1

  private val Unjudging =
    "no general topic is judged: this rests on reach and overlap alone"
  private val SettlesOnly = "settles links only"

  /** The verdict on `entry` by the numbers of the rulebook without it and with it, which are of the
    * same topics and judges ([[Trial.of]] makes both).
    *
    * An entry that follows is judged by the certain reach, one that stops, a lock among them, by
    * the possible overlap, and both by the joined judges on the general topics. The checks come in
    * this order, and the first that applies gives the verdict: a broken rule (refused); its own
    * metric or the score made worse (rejected); then, each left out, one general topic that a stop
    * takes too much of what belongs from, or that a follow entry brings too much to that is clearly
    * wrong; more of the certain clearly wrong; one half of the topics helped and the other harmed;
    * and no gain. An entry that gains nothing but settled links, and harms nothing, is accepted
    * with a note. That `right` or the score of one topic falls only warns, in the note of whatever
    * verdict but a refusal: the trees may differ, but not bring what is clearly wrong.
    *
    * A `share`, `nested` or `avoid` line has no verdict; whether the rulebook takes it is not said
    * here. Nor has a link to discuss.
    */
  def of(entry: Entry, before: Scores, after: Scores): Verdict =
    val judging = Judging(Comparison(before, after))
    entry match
      case Entry.OfRule(rule)                          => judging.directed(rule.direction)
      case Entry.OfMark(Mark.Link(direction, _, _, _)) => judging.directed(direction)
      case Entry.OfMark(Mark.Lock(_, _))               => judging.stop
      case Entry.OfMark(Mark.Discuss(_, _, _))         => ToDiscuss
      case Entry.OfMark(_)                             => judging.unjudged

  private final class Judging(compared: Comparison):

    private val text = ComparisonText(compared)

    def unjudged: Verdict = Unjudged(text.declared)

    def directed(direction: Direction): Verdict = direction match
      case Direction.Follow => follow
      case Direction.Stop   => stop

    private def follow: Verdict =
      val broken = text.broken
      val rises = compared.reachCertain.exists(Limit.isOver(_, Comparison.Step))
      val falls = compared.reachCertain.exists(change => Limit.isOver(-change, Comparison.Step))
      val numbers = text.certain
      if broken.nonEmpty then Refuse(broken.mkString("; "), numbers)
      else if falls && !rises then Reject("certain reach falls", numbers, warning)
      else
        weighed(numbers, spoils) {
          if falls then Left("certain reach rises from one side and falls from the other")
          else if rightFalls then Left("right falls")
          else if rises then Right(Gain("certain reach rises and right does not fall", None))
          else settles(true, "certain reach does not rise")
        }

    def stop: Verdict =
      val gained = -compared.overlapPossible
      val most = gained * Cost
      val numbers = text.possible
      if Limit.isOver(-gained, Comparison.Step) then
        Reject("possible overlap rises", numbers, warning)
      else
        weighed(numbers, cuts) {
          if !Limit.isOver(gained, Comparison.Step) then
            val harmless = !Limit.isOver(compared.reachLost, 0) &&
              !Limit.isOver(compared.keptLost, 0) && !rightFalls
            settles(harmless, "possible overlap does not fall")
          else if Limit.isReached(compared.reachLost, most) then
            Left("possible reach loses a tenth or more of what the overlap loses")
          else if Limit.isReached(compared.keptLost, most) then
            Left("kept loses a tenth or more of what the overlap loses")
          else Right(Gain("possible overlap falls and hardly anything is lost", None))
        }

    private def rightFalls: Boolean = compared.right.exists(_.falls)

    private def warning: Option[String] =
      compared.harmed.map(topic => s"warning: ${text.fall(topic)}")

    private def cuts: Option[String] =
      compared.cut.map(topic => s"cuts ${text.moved(topic, "kept", _.kept)}")

    private def spoils: Option[String] =
      compared.spoiled
        .map { topic =>
          s"brings clearly wrong articles to ${text.moved(topic, "their share", _.wrongCertain)}"
        }
        .orElse {
          Option.when(compared.wrongCertain.exists(_.rises)) {
            "more of the certain is clearly wrong"
          }
        }

    /** What an entry without a gain of its own is: accepted when it is `harmless` and settles
      * enough links, else left out for the reason `why`.
      */
    private def settles(harmless: Boolean, why: String): Either[String, Gain] =
      if harmless && Limit.isReached(compared.settled, Comparison.SettledStep) then
        Right(Gain("more links are settled and nothing is harmed", Some(SettlesOnly)))
      else Left(why)

    /** What holds for every entry that decides links, then the harm to `one` topic, then its `own`
      * reason to be left out or accepted.
      */
    private def weighed(numbers: Vector[String], one: Option[String])(
        own: => Either[String, Gain]
    ): Verdict =
      if compared.score.exists(_.falls) then Reject("the score falls", numbers, warning)
      else if one.isDefined then LeaveOut(one.mkString, numbers, warning)
      else if compared.helpsOneHalf then
        LeaveOut("it helps one half of the topics only and harms the other", numbers, warning)
      else
        own match
          case Left(reason) => LeaveOut(reason, numbers, warning)
          case Right(gain)  =>
            val notes = gain.note ++ warning ++ judgesNote
            Accept(gain.reason, numbers, Option.when(notes.nonEmpty)(notes.mkString("; ")))

    private def judgesNote: Option[String] =
      val topics = compared.general.size
      if topics == 0 then Some(Unjudging)
      else
        val word = if topics == 1 then "topic is" else "topics are"
        Option.when(topics < Change.Fewest) {
          s"only ${topics.toString} general $word judged: too few for an interval"
        }

  /** Why an entry is accepted, and a note on it. */
  private final case class Gain(reason: String, note: Option[String])

/** An entry tried: the numbers of the rulebook without it and with it, and the verdict.
  *
  * @param unjudged
  *   how many of the articles that come or go, those of all subjects together, are behind links to
  *   discuss, so that the numbers and the verdict do not speak of them; the verdict's note warns of
  *   it. 0 for a link to discuss itself
  */
final case class Trial(before: Scores, after: Scores, verdict: Verdict, unjudged: Int):

  /** What the joined judges say of the general topics' lists, by which the verdict is made. */
  def numbers: TrialNumbers =
    val compared = Comparison(before, after)
    def of(topics: Vector[Compared], number: Voted => Double, change: Option[Change]) =
      Voted
        .mean(topics.map(_.after))
        .zip(change)
        .map((is, by) => Measured(number(is), by.mean))
    TrialNumbers(
      right = of(compared.general.filter(_.judgedBoth), _.right, compared.right),
      found = of(compared.general, _.found, compared.change(_.found)),
      score = of(compared.general, _.score, compared.score)
    )

/** A mean over topics with an entry, and what the entry changes it by. */
final case class Measured(now: Double, change: Double):

  /** `0.867 (+0.0001)`, as a verdict's numbers are written. */
  def text: String = s"${ComparisonText.number(now)} (${ComparisonText.signed(change)})"

/** The three numbers of [[Voted]] that tell the most, `None` where no general topic is judged. */
final case class TrialNumbers(
    right: Option[Measured],
    found: Option[Measured],
    score: Option[Measured]
)

object Trial:

  /** Tries `entry` on the rulebook of `decider`, whether that has it already or not.
    *
    * @param judges
    *   as [[Scores.of]] takes them, the same for both sides: a `share` or `nested` line on trial
    *   does not change what is out of a topic
    */
  def of(decider: Decider, entry: Entry, judges: Judges): Trial =
    of(Subjects(decider.without(entry)), Subjects(decider.withEntry(entry)), entry, judges)

  /** The same of the rulebooks without the entry, `before`, and with it, `after`. The judges are
    * silent on both sides about what is behind a link to discuss on either: a subject is neither
    * paid nor punished for articles that it may not be said to have.
    */
  private[topics] def of(
      before: Subjects,
      after: Subjects,
      entry: Entry,
      judges: Judges
  ): Trial =
    val lists = before.all.zip(after.all)
    val out = lists.map(SubjectList.behind)
    val was = Scores.of(before, judges, out)
    val is = Scores.of(after, judges, out)
    val verdict = Verdict.of(entry, was, is)
    val unjudged =
      if verdict == Verdict.ToDiscuss then 0 else lists.map(SubjectList.unjudged(_, _).size).sum
    val told =
      if unjudged == 0 then verdict
      else
        val count = String.format(Locale.ROOT, "%,d", unjudged)
        verdict.warned(
          s"warning: $count of the articles that come or go are behind links to discuss, so nobody " +
            "judges them here"
        )
    Trial(was, is, told, unjudged)
