package ua.org.wikimedia.mediawiki4s.bots.popular.review

import ua.org.wikimedia.mediawiki4s.bots.popular.*
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** A count with the review table's decisions applied.
  *
  * @param list
  *   the published list: the counted articles not left out, the first `--top` of them
  * @param leftOut
  *   the articles left out above the list's last one, each with its reason
  * @param cardNames
  *   the names the table gives the counted articles for the cards, by page id
  * @param kept
  *   the table's rows for articles this count does not have, kept for a later period
  * @param shortBy
  *   how many articles the list lacks for `--top`, 0 when it is whole
  * @param spareUnused
  *   the counted articles after the list's last one
  * @param conflicts
  *   the titles of rows without a page id whose article has its own row by page id, which wins: the
  *   person meant one of the two, so the run stops rather than pick
  */
final case class Reviewed(
    list: Vector[Ranked],
    leftOut: Vector[LeftOut],
    cardNames: Map[PageId, String],
    kept: Vector[Decision],
    shortBy: Int,
    spareUnused: Int,
    conflicts: Vector[PageTitle]
)

/** Applies a review table to a count. The numbers always come from the count. */
object Review:
  private val Percent = 100

  def apply(counted: Vector[Ranked], decisions: Vector[Decision], selection: Selection): Reviewed =
    val stays =
      counted.filter(row => decisionOf(row.article, decisions).forall(_.leaveOut.reason.isEmpty))
    val (list, shortBy) = selection match
      case Selection.Top(count) => (stays.take(count), math.max(0, count - stays.size))
      case Selection.AtLeast(_) => (stays, 0)
    // The list's end in the count: after its last article, or the whole count when it is short or
    // is every article of a threshold.
    val end = selection match
      case Selection.Top(_) if shortBy == 0 =>
        list.lastOption.fold(counted.size)(last => counted.indexOf(last) + 1)
      case _ => counted.size
    val leftOut = counted.take(end).flatMap { row =>
      decisionOf(row.article, decisions)
        .flatMap(_.leaveOut.reason)
        .map(why => LeftOut(row.article.title, row.views.total, Reason.Excluded(why)))
    }
    val cardNames = counted.flatMap { row =>
      decisionOf(row.article, decisions).flatMap(_.cardName).map(row.article.pageId -> _)
    }.toMap
    val conflicts = counted.flatMap { row =>
      val article = row.article
      Option.when(
        decisions.exists(_.pageId.contains(article.pageId)) &&
          decisions.exists(d => d.pageId.isEmpty && d.title == article.title)
      )(article.title)
    }
    Reviewed(
      list,
      leftOut,
      cardNames,
      kept(counted, decisions),
      shortBy,
      counted.size - end,
      conflicts
    )

  /** `decisions` with the counted articles that `flag` marks and nobody decided on left out, as the
    * review page has them. An article left out so by an earlier count is open again: `flag`
    * decides.
    */
  def prefilled(
      counted: Vector[Ranked],
      decisions: Vector[Decision],
      flag: MobileFlag
  ): Vector[Decision] =
    val open = decisions.map { decision =>
      if decision.leaveOut == Verdict.Flagged then decision.copy(leaveOut = Verdict.Open)
      else decision
    }
    counted.filter(row => flag.flags(row.views)).foldLeft(open) { (settled, row) =>
      val article = row.article
      decisionOf(article, settled) match
        case None =>
          settled :+ Decision(Some(article.pageId), article.title, None, Verdict.Flagged)
        case Some(decision) if decision.leaveOut == Verdict.Open =>
          settled.updated(settled.indexOf(decision), decision.copy(leaveOut = Verdict.Flagged))
        case Some(_) => settled
    }

  /** The table to write: the counted articles in their order with the decisions on them, then the
    * rows for articles this count does not have. `suggested` holds the suggested card names by page
    * id.
    */
  def table(
      counted: Vector[Ranked],
      decisions: Vector[Decision],
      suggested: Map[PageId, String],
      flag: MobileFlag
  ): Vector[TableRow] =
    val rows = counted.zipWithIndex.map { (row, index) =>
      val decision = decisionOf(row.article, decisions)
      TableRow(
        Some(index + 1),
        Some(row.article.pageId),
        row.article.title,
        Some(row.views.total),
        row.allTraffic,
        Some(math.round(row.views.mobileShare * Percent).toInt),
        flag.flags(row.views),
        suggested.get(row.article.pageId),
        decision.flatMap(_.cardName),
        decision.fold(Verdict.Open)(_.leaveOut)
      )
    }
    rows ++ kept(counted, decisions).map(decision =>
      TableRow(
        None,
        decision.pageId,
        decision.title,
        None,
        None,
        None,
        false,
        None,
        decision.cardName,
        decision.leaveOut
      )
    )

  /** What the review did, a line each: the card names it gave, the rows it keeps for a later period
    * and the list's size.
    */
  def notes(reviewed: Reviewed, selection: Selection): Vector[String] =
    val names = reviewed.list.flatMap(row =>
      reviewed.cardNames
        .get(row.article.pageId)
        .map(name => s"card name: ${row.article.title.value} -> $name")
    )
    val kept = Option.when(reviewed.kept.nonEmpty)(
      s"rows of the review not in this count: ${reviewed.kept.size.toString}"
    )
    val left = reviewed.leftOut.size.toString
    val size = selection match
      case Selection.Top(count) =>
        s"list: ${reviewed.list.size.toString} of ${count.toString} articles ($left left out, " +
          s"${reviewed.spareUnused.toString} spare unused)"
      case Selection.AtLeast(views) =>
        s"list: ${reviewed.list.size.toString} articles of at least ${views.toString} views " +
          s"($left left out)"
    names ++ kept :+ size

  /** The decision on an article: the row with its page id, else a row without one with its title.
    */
  private def decisionOf(article: Article, decisions: Vector[Decision]): Option[Decision] =
    decisions
      .find(_.pageId.contains(article.pageId))
      .orElse(decisions.find(d => d.pageId.isEmpty && d.title == article.title))

  /** The decisions on no counted article. */
  private def kept(counted: Vector[Ranked], decisions: Vector[Decision]): Vector[Decision] =
    val used = counted.flatMap(row => decisionOf(row.article, decisions)).toSet
    decisions.filterNot(used.contains)
