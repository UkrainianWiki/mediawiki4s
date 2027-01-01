package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import ua.org.wikimedia.mediawiki4s.bots.Shown
import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Entered, Mark, Place}
import ua.org.wikimedia.mediawiki4s.bots.topics.cycle.{Judged, NoLine, Standing}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, CategoryNode}

/** How a finding offers a line of the rulebook, or says why it offers none. `places` has where the
  * rulebook's entries stand.
  */
private[cli] final class OfferText(graph: CategoryGraph, places: Map[Entered, Place]):

  import OfferText.*

  private val names = Names(graph)

  /** The lines about `line`, a `link` line to open or to close a link for `topic`.
    *
    * @param moves
    *   the articles that come or leave by the line alone
    * @param others
    *   what other topics do by it, which was not counted: `gain` or `lose`
    */
  def forTopic(
      topic: CategoryNode,
      line: Either[NoLine, Mark],
      standing: Option[Standing],
      moves: Judged,
      others: String
  ): Vector[String] = line match
    case Left(why)   => Vector(none(why)) ++ standing.map(held)
    case Right(mark) =>
      val title = names.title(topic)
      val everywhere = s"for every topic (what others $others by it was not counted)"
      val where = standing match
        case None =>
          s"for $title alone in ${ownFile(topic)}, or in $Marks $everywhere:"
        case Some(line @ Standing(_, Some(_))) =>
          s"${held(line)}, and wins for $title over $Marks; write this one in its place:"
        case Some(line @ Standing(_, None)) =>
          s"${held(line)}; for $title alone write this one in ${ownFile(topic)}, where it " +
            s"wins, or put it in the place of that one $everywhere:"
      OfferText.line(mark, thin(moves).toVector :+ where)

  /** Where a person's line for a link stands. */
  def held(standing: Standing): String =
    s"a person's line stands in ${place(standing)}: ${Shown.line(standing.mark.name)}"

  def none(why: NoLine): String =
    val says = why match
      case NoLine.MoreWrong(topic) =>
        s"of what it brings to ${names.title(topic)} more is clearly wrong than belongs"
      case NoLine.NoneBelong  => "no article that it brings is judged to belong"
      case NoLine.NeedsOthers =>
        "alone it brings nothing that belongs, only when links told before it are open too"
      case NoLine.NoJudge(topics) =>
        val more = Findings.more(topics.size - Named, "topic", "").fold("")(" " + _)
        s"no judge speaks of ${topics.take(Named).map(names.title).mkString(", ")}$more"
      case NoLine.NeedsStops =>
        "alone it takes no clearly wrong article away, only when links told before it are stopped " +
          "too"
      case NoLine.SharesStay =>
        "alone it takes none of the shared ones away, only when links told before it are stopped too"
      case NoLine.LosesMore => "more that belongs would leave than is clearly wrong"
    s"no line is offered: $says"

  private def ownFile(topic: CategoryNode): String =
    places.get(Entered.OfTopic(graph.name(topic))).fold("a new file of its own in topics/")(_.file)

  private def place(standing: Standing): String =
    val entered = standing.topic.fold(Entered.OfMark(standing.mark)) { topic =>
      Entered.OfTopicMark(graph.name(topic), standing.mark)
    }
    val otherwise = standing.topic.fold(Marks)(_ => "the topic's file")
    places.get(entered).fold(otherwise) { place =>
      place.file + place.line.fold("")(line => s", line ${line.toString}")
    }

private[cli] object OfferText:

  /** What to know of numbers about the articles `moves`, which come or leave: that the judges speak
    * of few of them.
    */
  def thin(moves: Judged): Option[String] = Option.when(moves.isThin) {
    s"only ${Words.number(moves.judged)} of ${Words.number(moves.articles)} " +
      s"${if moves.judged == 1 then "is" else "are"} judged: the numbers say little"
  }

  val Marks: String = "marks.tsv"

  /** The line of `mark` after what is said `before` it. What is printed has a character that nobody
    * sees as an escape, which the rulebook's reader does not read back: then why there is no line
    * stands in the line's place.
    */
  def line(mark: Mark, before: Vector[String]): Vector[String] =
    val category = escapes(mark.claim)
    val printed =
      if category.nonEmpty then withheld("a category in it has", category, "name another category")
      else
        val reason = escapes(mark.line.stripPrefix(mark.claim))
        if reason.nonEmpty then withheld("its reason has", reason, "have another reason")
        else mark.line
    before :+ printed

  /** The characters of a line's cells that are printed as escapes, as those. */
  private def escapes(cells: String): Vector[String] =
    cells
      .filter(_ != '\t')
      .codePoints()
      .toArray
      .toVector
      .distinct
      .map(Character.toString(_))
      .collect { case one if Shown.line(one) != one => Shown.line(one) }

  private def withheld(who: String, shown: Vector[String], other: String): String =
    s"the line is not printed: $who a character that is not seen, shown here as " +
      s"${shown.mkString(", ")}, so a copy of the line would $other; write it by hand"

  /** How many topics without a judge are named. */
  private val Named = 3
