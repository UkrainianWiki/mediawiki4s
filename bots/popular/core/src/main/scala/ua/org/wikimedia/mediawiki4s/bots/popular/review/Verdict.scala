package ua.org.wikimedia.mediawiki4s.bots.popular.review

/** Whether an article stays in the list, as the cell `leave_out` of the review table says. */
enum Verdict:
  /** Nobody decided: the article stays, unless the review page's limits flag it. */
  case Open

  /** A person keeps the article, flagged or not. */
  case Keep

  /** A person leaves the article out, for the reason `why` when they gave one. */
  case Out(why: Option[String])

  /** The review page left the article out since its mobile share is outside the limits, and nobody
    * decided otherwise.
    */
  case Flagged

  /** Why the article is left out, `None` for one that stays. */
  def reason: Option[String] = this match
    case Open | Keep => None
    case Out(why)    => Some(why.getOrElse(Verdict.NoReason))
    case Flagged     => Some(ReviewTable.Flag)

  /** The cell of the table, which [[Verdict.read]] reads back. */
  def cell: Option[String] = this match
    case Open     => None
    case Keep     => Some(Verdict.KeepWord)
    case Out(why) => Some(why.getOrElse(Verdict.OutWord))
    case Flagged  => Some(ReviewTable.Flag)

object Verdict:

  /** The cell of an article a person keeps. */
  val KeepWord: String = "no"

  /** The cell of an article a person leaves out without a reason. */
  val OutWord: String = "yes"

  /** What the notes give as the reason where a person gave none. */
  val NoReason: String = "no reason given"

  /** What a cell says: empty is open, `no` and `yes` in any case keep the article and leave it out,
    * the flag's own text is the page's doing, and any other text is a person's reason.
    */
  def read(cell: Option[String]): Verdict = cell match
    case None                                          => Open
    case Some(text) if text.equalsIgnoreCase(KeepWord) => Keep
    case Some(text) if text.equalsIgnoreCase(OutWord)  => Out(None)
    case Some(ReviewTable.Flag)                        => Flagged
    case Some(text)                                    => Out(Some(text))

  /** The verdict of the page's row: whether it is ticked and the reason typed, for an article whose
    * verdict `was` (with [[Flagged]] for one the limits leave out) and that the limits flag or not.
    * What the person did not change stays open, so that the limits go on deciding it; one of the
    * words that [[read]] knows is no reason.
    */
  def chosen(was: Verdict, ticked: Boolean, typed: Option[String], flagged: Boolean): Verdict =
    if ticked then
      read(typed) match
        case Out(Some(why))      => Out(Some(why))
        case _ if was == Flagged => Open
        case _                   => Out(None)
    else if flagged || was == Keep then Keep
    else Open
