package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Entry, Mark}
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction

/** What the numbers propose for an entry of a rulebook; a person confirms it.
  *
  * @param why
  *   the reason in plain words, with the numbers it rests on
  */
enum Verdict(val why: String):

  /** It improves its own metric and harms no other.
    *
    * @param note
    *   what the verdict could not take into account
    */
  case Accept(override val why: String, note: Option[String]) extends Verdict(why)

  /** It breaks a rule that has no exceptions. */
  case Refuse(override val why: String) extends Verdict(why)

  /** It makes its own metric, or the score, worse. */
  case Reject(override val why: String) extends Verdict(why)

  /** It cannot be shown to help, and so is only something to maintain. */
  case LeaveOut(override val why: String) extends Verdict(why)

  /** It decides no link, so there is nothing to judge: what it changes is told. */
  case Unjudged(override val why: String) extends Verdict(why)

object Verdict:

  /** A stop may cost this part of what the overlap loses, not more. */
  private val Cost = 0.1

  private val NoVote = "there is no vote: this rests on reach and overlap alone"

  /** The verdict on `entry` by the numbers of the rulebook without it and with it.
    *
    * An entry that follows is judged by the certain reach, one that stops, a lock among them, by
    * the possible overlap. A `share`, `nested` or `avoid` line has no verdict; whether the rulebook
    * takes it is [[ua.org.wikimedia.mediawiki4s.bots.topics.book.Rulebook.refusals]]'s to say.
    *
    * @param before
    *   the numbers of the rulebook without the entry
    * @param after
    *   those of the rulebook with it
    */
  def of(entry: Entry, before: Scores, after: Scores): Verdict =
    val compared = Comparison(before, after)
    entry match
      case Entry.OfRule(rule)                          => directed(rule.direction, compared)
      case Entry.OfMark(Mark.Link(direction, _, _, _)) => directed(direction, compared)
      case Entry.OfMark(Mark.Lock(_, _))               => stop(compared)
      case Entry.OfMark(_)                             => Unjudged(compared.declared)

  private def directed(direction: Direction, compared: Comparison): Verdict = direction match
    case Direction.Follow => follow(compared)
    case Direction.Stop   => stop(compared)

  private def follow(compared: Comparison): Verdict =
    val broken = compared.newLoops ++ compared.newInside ++ compared.newPairs
    val rises = compared.reachCertain.exists(_ > Comparison.Step)
    val falls = compared.reachCertain.exists(_ < -Comparison.Step)
    def because(reason: String): String = s"$reason: ${compared.certain}"
    if broken.nonEmpty then Refuse(because(broken.mkString("; ")))
    else if falls && !rises then Reject(because("certain reach falls"))
    else
      weighed(compared, because) {
        if !rises then Left("certain reach does not rise")
        else if falls then Left("certain reach rises from one side and falls from the other")
        else if compared.right.exists(_.falls) then Left("right falls")
        else Right("certain reach rises and right does not fall")
      }

  private def stop(compared: Comparison): Verdict =
    val gained = -compared.overlapPossible
    def because(reason: String): String = s"$reason: ${compared.possible}"
    if gained < -Comparison.Step then Reject(because("possible overlap rises"))
    else
      weighed(compared, because) {
        if gained <= Comparison.Step then Left("possible overlap does not fall")
        else if compared.reachLost >= gained * Cost then
          Left("possible reach loses a tenth or more of what the overlap loses")
        else if compared.keptLost >= gained * Cost then
          Left("kept loses a tenth or more of what the overlap loses")
        else Right("possible overlap falls and hardly anything is lost")
      }

  /** What holds for every entry that decides links, then its `own` reason to be left out or
    * accepted.
    */
  private def weighed(compared: Comparison, because: String => String)(
      own: => Either[String, String]
  ): Verdict =
    if compared.score.exists(_.falls) then Reject(because("the score falls"))
    else if compared.helpsOneHalf then
      LeaveOut(because("it helps one half of the topics only and harms the other"))
    else
      own match
        case Left(reason)  => LeaveOut(because(reason))
        case Right(reason) =>
          Accept(because(reason), Option.unless(compared.hasVote)(NoVote))
