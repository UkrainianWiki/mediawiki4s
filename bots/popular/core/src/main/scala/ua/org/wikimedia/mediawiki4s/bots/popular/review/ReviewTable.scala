package ua.org.wikimedia.mediawiki4s.bots.popular.review

import cats.syntax.all.*
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.tables.{Columns as TableColumns, *}
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** A person's decisions on one article, read from a review table: `pageId` when the row has one,
  * else the article is found by `title`; a name for the cards instead of the suggested one, and a
  * reason to leave the article out of the list.
  */
final case class Decision(
    pageId: Option[PageId],
    title: PageTitle,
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
    title: PageTitle,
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

  private val TitleField = Field.optionalText(Title).requireColumn
  private val PageIdField = Field.optionalText(PageIdColumn)
  private val CardNameField = Field.optionalText(CardName)
  private val LeaveOutField = Field.optionalText(LeaveOut).requireColumn
  private val Reading = ReadOptions(Some('#'), true)

  /** The decisions of a table's lines, or why they cannot be read, naming `file` (and the line).
    * Blank lines and lines that start with `#` are skipped; cells are trimmed and an empty one is
    * none; `_` in a title reads as a space. A file with no header row has no decisions.
    */
  def read(lines: Seq[String], file: String): Either[String, Vector[Decision]] =
    for
      records <- Tsv
        .records(lines.iterator, file, Vector(TitleField, LeaveOutField), Reading)
        .left
        .map(_.text)
      decisions <- records.toVector.traverse(decision)
      _ <- unique(decisions, file)
    yield decisions

  private def decision(record: Record): Either[String, Decision] =
    def cell(field: Field[Option[String]]): Either[String, Option[String]] =
      record(field).map(_.map(_.trim).filter(_.nonEmpty)).left.map(_.text)
    for
      title <- cell(TitleField)
      named <- title.map(PageTitle(_)).toRight(s"${record.where}: a row without a title")
      idText <- cell(PageIdField)
      pageId <- idText.traverse(text =>
        text.toLongOption
          .map(PageId(_))
          .toRight(s"${record.where}: page_id $text is not a whole number")
      )
      cardName <- cell(CardNameField)
      leaveOut <- cell(LeaveOutField)
    yield Decision(pageId, named, cardName, leaveOut)

  /** Whether no two rows are for one article: the same page id, or the same title without one. */
  private def unique(decisions: Vector[Decision], file: String): Either[String, Unit] =
    decisions
      .foldLeft(Right(Set.empty[String]): Either[String, Set[String]]) { (seen, decision) =>
        seen.flatMap { keys =>
          val key =
            decision.pageId.fold(s"$Title:${decision.title.value}")(id =>
              s"$PageIdColumn:${id.value.toString}"
            )
          if keys.contains(key) then Left(s"$file: two rows for ${decision.title.value}")
          else Right(keys + key)
        }
      }
      .map(_ => ())

  /** The table's text: the header and a line a row, each ending in a line break. */
  def write(rows: Vector[TableRow], allTraffic: Boolean): String =
    val all =
      Vector(Column.optionalLong[TableRow](AllTraffic)(_.allTraffic)).filter(_ => allTraffic)
    val columns = Vector(
      Column.optionalInt[TableRow](Place)(_.place),
      Column.optionalLong[TableRow](PageIdColumn)(_.pageId.map(_.value)),
      Column.text[TableRow](Title)(_.title.value),
      Column.optionalLong[TableRow](Readers)(_.readers)
    ) ++ all ++ Vector(
      Column.optionalInt[TableRow](Mobile)(_.mobile),
      Column.optionalText[TableRow](FlagColumn)(row => Option.when(row.flagged)(Flag)),
      Column.optionalText[TableRow](SuggestedName)(_.suggestedName),
      Column.optionalText[TableRow](CardName)(_.cardName),
      Column.optionalText[TableRow](LeaveOut)(_.leaveOut)
    )
    Tsv.text(TableColumns(columns*), rows)
