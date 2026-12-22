package ua.org.wikimedia.mediawiki4s.bots.popular.review

import cats.syntax.all.*
import ua.org.wikimedia.mediawiki4s.pageviews.PageId

/** A person's decisions on one article, read from a review table: `pageId` when the row has one,
  * else the article is found by `title`; a name for the cards instead of the suggested one, and a
  * reason to leave the article out of the list.
  */
final case class Decision(
    pageId: Option[PageId],
    title: String,
    cardName: Option[String],
    leaveOut: Option[String]
)

/** A row of the review table as the bot writes it: the count's figures for an article of this count
  * (`place` and the numbers are `None` for a row kept from an earlier table), the flag and the
  * suggested name, and the person's decisions.
  */
final case class TableRow(
    place: Option[Int],
    pageId: Option[PageId],
    title: String,
    readers: Option[Long],
    allTraffic: Option[Long],
    mobile: Option[Int],
    flagged: Boolean,
    suggestedName: Option[String],
    cardName: Option[String],
    leaveOut: Option[String]
)

/** The review table: a TSV file with a header row, whose columns are found by their header. */
object ReviewTable:
  private val Place = "place"
  private val PageIdColumn = "page_id"
  private val Title = "title"
  private val Readers = "readers"
  private val AllTraffic = "all_traffic"
  private val Mobile = "mobile"
  private val FlagColumn = "flag"
  private val SuggestedName = "suggested_name"
  private val CardName = "card_name"
  private val LeaveOut = "leave_out"

  /** The columns the bot writes, in order; `all_traffic` only when all traffic was counted. */
  val Columns: Vector[String] = Vector(
    Place,
    PageIdColumn,
    Title,
    Readers,
    AllTraffic,
    Mobile,
    FlagColumn,
    SuggestedName,
    CardName,
    LeaveOut
  )

  /** The flag's text: the mobile share is outside the cut-offs. */
  val Flag: String = "perhaps not readers"

  private val Required = Vector(Title, LeaveOut)
  private val ByteOrderMark = "\uFEFF"
  private val Tab = "\t"
  private val LineBreaks = "[\t\r\n]".r

  /** The decisions of a table's lines, or why they cannot be read, naming `file` (and the line).
    * Blank lines and lines that start with `#` are skipped; cells are trimmed and an empty one is
    * none; `_` in a title reads as a space. A file with no header row has no decisions.
    */
  def read(lines: Seq[String], file: String): Either[String, Vector[Decision]] =
    val numbered = lines.toVector.zipWithIndex
      .map((line, index) => (index + 1, line.stripPrefix(ByteOrderMark).stripSuffix("\r")))
      .filterNot((_, line) => line.isBlank || line.startsWith("#"))
    numbered.headOption.fold(Right(Vector.empty)) { (_, header) =>
      val columns = cells(header).zipWithIndex.toMap
      for
        _ <- Required.find(!columns.contains(_)).toLeft(()).left.map { missing =>
          s"$file: the header has no $missing column"
        }
        decisions <- numbered
          .drop(1)
          .traverse((number, line) => decision(cells(line), columns, s"$file:${number.toString}"))
        _ <- unique(decisions, file)
      yield decisions
    }

  private def cells(line: String): Vector[String] = line.split(Tab, -1).toVector.map(_.trim)

  private def decision(
      cells: Vector[String],
      columns: Map[String, Int],
      where: String
  ): Either[String, Decision] =
    def cell(name: String) = columns.get(name).flatMap(cells.lift).filter(_.nonEmpty)
    for
      title <- cell(Title).map(_.replace('_', ' ')).toRight(s"$where: a row without a title")
      pageId <- cell(PageIdColumn).traverse(text =>
        text.toLongOption.map(PageId(_)).toRight(s"$where: page_id $text is not a whole number")
      )
    yield Decision(pageId, title, cell(CardName), cell(LeaveOut))

  /** Whether no two rows are for one article: the same page id, or the same title without one. */
  private def unique(decisions: Vector[Decision], file: String): Either[String, Unit] =
    decisions
      .foldLeft(Right(Set.empty[String]): Either[String, Set[String]]) { (seen, decision) =>
        seen.flatMap { keys =>
          val key =
            decision.pageId.fold(s"$Title:${decision.title}")(id =>
              s"$PageIdColumn:${id.value.toString}"
            )
          if keys.contains(key) then Left(s"$file: two rows for ${decision.title}")
          else Right(keys + key)
        }
      }
      .map(_ => ())

  /** The table's text: the header and a line a row, each ending in a line break. */
  def write(rows: Vector[TableRow], allTraffic: Boolean): String =
    val columns = Columns.filter(allTraffic || _ != AllTraffic)
    def line(row: TableRow): String =
      val values = Map(
        Place -> row.place.map(_.toString),
        PageIdColumn -> row.pageId.map(_.value.toString),
        Title -> Some(row.title),
        Readers -> row.readers.map(_.toString),
        AllTraffic -> row.allTraffic.map(_.toString),
        Mobile -> row.mobile.map(_.toString),
        FlagColumn -> Option.when(row.flagged)(Flag),
        SuggestedName -> row.suggestedName,
        CardName -> row.cardName,
        LeaveOut -> row.leaveOut
      )
      columns.map(column => values(column).fold("")(LineBreaks.replaceAllIn(_, " "))).mkString(Tab)
    (columns.mkString(Tab) +: rows.map(line)).mkString("", "\n", "\n")
