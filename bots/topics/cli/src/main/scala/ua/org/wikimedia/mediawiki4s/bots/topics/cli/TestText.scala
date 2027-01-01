package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import ua.org.wikimedia.mediawiki4s.bots.Shown
import ua.org.wikimedia.mediawiki4s.bots.topics.book.Entry
import ua.org.wikimedia.mediawiki4s.bots.topics.cycle.*
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.State
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.Verdict
import ua.org.wikimedia.mediawiki4s.bots.topics.prepare.Kept
import ua.org.wikimedia.mediawiki4s.tables.{Align, Cell, Column, Columns, TextTable}

/** What `test`, `accept` and `reject` print of an entry that was tried. */
private[cli] object TestText:

  /** How many links behind the change the log keeps. */
  private val Logged = 3

  /** The line of the log about an entry that was rejected before. */
  def before(line: LogLine): String =
    s"rejected before, on ${Kept.stamp(line.date)}, with the run ${Kept.stamp(line.run)}: " +
      line.reason

  /** The answer of `test`. With `unknown`, why nothing is known of the entry, no verdict is given
    * but a refusal.
    */
  def would(verdict: Verdict, unknown: Option[String]): String = (verdict, unknown) match
    case (Verdict.Refuse(reason, _), Some(why)) => s"would be refused: $reason; $why"
    case (_, Some(why))                         => s"no verdict: $why"
    case (_, None)                              => would(verdict)

  private def would(verdict: Verdict): String = verdict match
    case Verdict.Accept(reason, _, _)   => s"would be accepted: $reason"
    case Verdict.Refuse(reason, _)      => s"would be refused: $reason"
    case Verdict.Reject(reason, _, _)   => s"would be rejected: $reason"
    case Verdict.LeaveOut(reason, _, _) => s"would be left out: $reason"
    case Verdict.Unjudged(reason)       => s"no verdict, since it decides no link: $reason"
    case Verdict.ToDiscuss              => s"no verdict: ${verdict.why}"

  /** An entry that another one takes the place of. */
  def old(entry: Entry): String = entry match
    case Entry.OfRule(rule) =>
      s"the text of ${VerdictLog.named(entry)}, with the reason: ${rule.reason}"
    case Entry.OfMark(mark) => s"${VerdictLog.named(entry)}, with the reason: ${mark.reason}"

  /** The answer of `accept`, which `reason` may have brought about against the numbers. */
  def accepted(verdict: Verdict, unknown: Option[String], reason: Option[String]): String =
    val said = reason.fold("")(text => s"; your reason: $text")
    verdict match
      case _ if unknown.isDefined =>
        s"accepted, without a verdict: ${unknown.mkString}$said"
      case Verdict.Accept(why, _, _) => s"accepted: $why$said"
      case Verdict.Unjudged(why)     =>
        s"accepted, without a verdict, since it decides no link: $why$said"
      case Verdict.ToDiscuss =>
        s"accepted as a question, without a verdict: ${verdict.why}$said"
      case other => s"accepted, though by the numbers it ${would(other)}$said"

  /** What stands beside the verdict, and that the judges speak of few of the articles that move. */
  def warning(tested: Tested): Vector[String] =
    tested.trial.verdict.note
      .map(note => if note.startsWith("warning") then note else s"note: $note")
      .toVector ++ thin(tested)

  private def thin(tested: Tested): Vector[String] =
    for
      (lists, moves) <- weighed(tested)
      few <- OfferText.thin(moves.both)
    yield s"of the $lists articles that come or go $few"

  /** What the judges say of what moves, by the lists that it comes into or leaves. */
  private def weighed(tested: Tested): Vector[(String, Moves)] =
    tested.weighed.toVector.flatMap { of =>
      Vector("certain" -> of.certain, "certain and undecided" -> of.possible)
    }

  /** What stands between the parts of a reason in the log. */
  val Between: String = " | "

  /** What the log keeps: what was `said`, the person's words first, the verdict and the first links
    * behind it, with the count of all that are decided otherwise.
    */
  def logged(
      names: Names,
      tested: Tested,
      unknown: Option[String],
      said: Vector[String]
  ): String =
    val verdict = tested.trial.verdict
    val by = verdict match
      case _ if unknown.isDefined                  => would(verdict, unknown)
      case Verdict.Unjudged(_) | Verdict.ToDiscuss => would(verdict)
      case _                                       => s"by the numbers it ${would(verdict)}"
    val numbers = (by +: (verdict.note.toVector ++ thin(tested))).mkString("; ")
    val links = tested.leading.take(Logged).map { led =>
      val sign = if led.opened then "+" else "-"
      s"${names.link(led.cause.link)} $sign${Words.number(led.cause.articles)}"
    }
    val changed = tested.blame.changed.map(_.link).distinct.size
    val count =
      if changed <= links.size then "links"
      else s"${links.size.toString} of the ${Words.number(changed)} links decided otherwise"
    val behind = Option.when(links.nonEmpty)(s"$count: ${links.mkString("; ")}")
    (said ++ Vector(numbers) ++ behind).mkString(Between)

  /** The lines below the answer. */
  def apply(names: Names, tested: Tested): Vector[String] =
    does(tested) ++ behind(names, tested) ++ numbers(tested) ++ leftOut(names, tested) ++
      topics(names, tested) ++ judged(tested) ++ BlameText(names, tested.blame) ++
      shown(names, tested)

  private def does(tested: Tested): Vector[String] =
    if tested.selects == 0 then
      tested.trial.verdict match
        case Verdict.Unjudged(_) => Vector.empty
        case _                   => Vector("", "it speaks of no link")
    else
      val decides = s"it speaks of ${Words.counted(tested.selects, "link")} and decides " +
        s"${Words.number(tested.decides)} of them, ${Words.number(tested.settles)} of which " +
        "nothing else decides"
      val against =
        if tested.against.isEmpty then
          Vector("no other entry says the opposite of one of its links")
        else
          "other entries say the opposite of some of its links:" +: tested.against.map { other =>
            s"  ${Shown.line(other.entry)}: ${Words.counted(other.links, "link")}"
          }
      Vector("", decides) ++ against

  private def behind(names: Names, tested: Tested): Vector[String] =
    tested.discussed.toVector.flatMap { of =>
      if of.topics.isEmpty then Vector("", s"${DiscussText.Nothing}, for any subject")
      else Vector("", "what is behind it, by subject:") ++ DiscussText.topics(names, of)
    }

  /** What the judges were not asked about. */
  private def leftOut(names: Names, tested: Tested): Vector[String] =
    val topics = tested.topics
      .zip(tested.trial.after.perTopic)
      .filter((_, score) => score.leftOut > 0)
      .map((of, score) => s"${names.title(of.topic)} ${Words.number(score.leftOut)}")
    if topics.isEmpty then topics
    else
      Vector(
        "",
        "articles behind links to discuss, not judged on either side: " + topics.mkString(", "),
        "Leaving them out moves the numbers by itself. So the numbers here are the same without and " +
          "with the entry in that, but not to be compared with those of a rulebook without links to " +
          "discuss, or with others."
      )

  private def numbers(tested: Tested): Vector[String] =
    val numbers = tested.trial.verdict.numbers
    if numbers.isEmpty then Vector.empty
    else
      Vector("", "the numbers with it, each with its change and the 90% interval of that:") ++
        numbers.map(number => s"  ${Shown.line(number)}")

  private def topics(names: Names, tested: Tested): Vector[String] =
    val (same, changed) = tested.topics.partition(_.isNone)
    val rest = s"${Words.counted(same.size, "subject")} without a change"
    if changed.isEmpty then Vector("", s"no list of a subject changes ($rest)")
    else ("" +: ListsText(names, changed)) :+ rest

  private def judged(tested: Tested): Vector[String] =
    val lines =
      for
        (lists, moves) <- weighed(tested)
        (word, of) <- Vector("come" -> moves.come, "go" -> moves.go)
        if of.articles > 0
      yield s"  $lists, ${Words.number(of.articles)} $word: ${Findings.judged(of)}"
    if lines.isEmpty then lines
    else
      Vector(
        "",
        "what the judges say of the articles that come or go, all subjects together:"
      ) ++ lines

  private def shown(names: Names, tested: Tested): Vector[String] =
    if tested.shown.isEmpty then Vector.empty
    else
      val count = Words.counted(tested.selects, "link")
      val head =
        if tested.shown.size == tested.selects then s"all it speaks of, $count, to read:"
        else
          s"${tested.shown.size.toString} of the $count, to read, drawn at random and the same each " +
            "time:"
      Vector("", head) ++ tested.shown.map { shown =>
        s"  ${names.link(shown.link)}: ${DecidedText(shown.now)}"
      }

/** What comes into the lists of some topics and what goes, as a table. */
private[cli] object ListsText:

  def apply(names: Names, changed: Vector[SubjectChange]): Vector[String] =
    def right(header: String)(of: SubjectChange => String): Column[SubjectChange] =
      Column.cell(header, Align.Right)(row => Cell.Text(of(row)))
    def signed(sign: String, count: Int) =
      if count == 0 then "0" else s"$sign${Words.number(count)}"
    val table = TextTable(None).text(
      Columns[SubjectChange](
        Column.text("articles of")(row => names.title(row.topic)),
        right("certain")(row => Words.number(row.certain.after)),
        right("come")(row => signed("+", row.certain.gained)),
        right("go")(row => signed("-", row.certain.lost)),
        right("with undecided")(row => Words.number(row.possible.after)),
        right(" come")(row => signed("+", row.possible.gained)),
        right(" go")(row => signed("-", row.possible.lost))
      ),
      changed
    )
    table.linesIterator.toVector ++ toDiscuss(names, changed)

  private def toDiscuss(names: Names, changed: Vector[SubjectChange]): Option[String] =
    val some = changed.filter(_.toDiscuss > 0).map { of =>
      s"${names.title(of.topic)} ${Words.number(of.toDiscuss)}"
    }
    Option.when(some.nonEmpty) {
      s"of those that come or go, behind links to discuss and so not judged: ${some.mkString(", ")}"
    }

/** What is decided of a link, and by what. */
private[cli] object DecidedText:

  def apply(decided: Decided): String = decided.by match
    case None     => "undecided"
    case Some(by) =>
      val state = if decided.state == State.Followed then "followed" else "stopped"
      val contested = if by.contested then " (contested)" else ""
      s"$state by ${Shown.line(by.entry)}$contested"

/** The links behind a change. */
private[cli] object BlameText:

  /** How many topics of a link are named. */
  private val Topics = 3

  def apply(names: Names, blame: Blame): Vector[String] =
    if blame.changed.isEmpty then Vector("", "no link is decided otherwise")
    else
      val are = if blame.changed.size == 1 then "is" else "are"
      val count = s"${Words.counted(blame.changed.size, "link")} $are decided otherwise"
      Vector("", s"$count; the links behind what comes and goes, all subjects together:") ++
        moves(names, blame)

  /** The links without the lines above them. */
  def moves(names: Names, blame: Blame): Vector[String] =
    moved(names, "certain articles", blame.certain) ++
      moved(names, "certain and undecided articles", blame.possible)

  private def moved(names: Names, what: String, of: Moved): Vector[String] =
    if of.opened.whole == 0 && of.closed.whole == 0 then Vector("", s"$what: none comes or goes")
    else
      // The same number is in both wholes: what one link loses and another brings.
      val stay = of.opened.whole - of.gained
      val both = Option.when(stay > 0) {
        s"  ${Words.number(stay)} more go by one link and come by another, so the lists keep them"
      }
      Vector("", s"$what: ${Words.number(of.gained)} come and ${Words.number(of.lost)} go") ++
        both ++ shift(names, "opening", "bring", of.opened) ++ shift(
          names,
          "closing",
          "take away",
          of.closed
        )

  private def shift(names: Names, how: String, does: String, of: Shift): Vector[String] =
    if of.whole == 0 then Vector.empty
    else
      val head =
        s"  links by $how $does ${Words.number(of.whole)}, each counted with those above it done:"
      val causes = of.causes.zipWithIndex.flatMap { (cause, at) =>
        val parts = cause.parts.take(Topics).map { part =>
          s"${names.title(part.topic)} ${Words.number(part.articles)}"
        }
        val more = cause.parts.size - Topics
        val rest = if more > 0 then s" and ${Words.counted(more, "further subject")}" else ""
        Vector(
          s"  ${(at + 1).toString}. ${names.link(cause.link)}: ${Words.number(cause.articles)} " +
            s"(${Words.share(cause.soFar)} so far)",
          s"     of ${parts.mkString(", ")}$rest",
          s"     way: ${names.way(cause.way)}"
        )
      }
      val remainder = Option.when(of.remainder > 0) {
        s"  ${Words.number(of.remainder)} by none of these: by other links that move little each, or " +
          "by several only together"
      }
      val lined = Option.when(of.leftOut > 0) {
        s"  ${Words.number(of.leftOut)} not counted: a line of a topic's file decides them"
      }
      (head +: causes) ++ remainder ++ lined
