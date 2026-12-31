package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import java.util.regex.Matcher

/** Something at a `place` that gave no figure, or that is to be known about those read, and why:
  * the `values` are those of the reason's text.
  */
final case class NotRead(place: String, reason: Reason, values: Vector[String]):

  /** The reason in English. */
  def why: String = Reason.Slot.replaceAllIn(
    reason.text,
    slot => Matcher.quoteReplacement(values.lift(slot.group(1).toInt - 1).getOrElse(""))
  )

object NotRead:

  def apply(place: String, reason: Reason): NotRead = NotRead(place, reason, Vector.empty)

/** Why something of a published report was not read. A reason is kept by its `id`; the `text` is
  * for a person alone, with `$1` for the first value of a note, `$2` for the second.
  */
enum Reason(val id: String, val text: String):

  // Of a document that was not had.
  case NoAnswer extends Reason("no-answer", "it could not be had")
  case NotNow extends Reason("not-now", "the site did not answer now: try later")
  case Gone extends Reason("gone", "it is not there")
  case NotPublic extends Reason("not-public", "it is not public")
  case TooBig extends Reason("too-big", "it is too big to be read")
  case NotWorkbook extends Reason("not-workbook", "what came is no workbook that can be read")
  case OtherHost
      extends Reason("other-host", "its address leads to a site that the bot does not ask")
  case TooLate extends Reason("too-late", "the reading had taken too long, so it was not asked for")
  case TooManyTabs
      extends Reason(
        "too-many-tabs",
        "the page links to $1 tabs; only the first $2 were asked for"
      )
  case TooManySpreadsheets
      extends Reason(
        "too-many-spreadsheets",
        "the pages link to $1 spreadsheets; only the first $2 were asked for"
      )

  // Of the tabs of a year.
  case NoTab extends Reason("no-tab", "it has no tab of $1 in a form that the bot knows")
  case NoYearInName
      extends Reason("no-year-in-name", "its name has no year, so it is not read as that of $1")
  case SeveralResults extends Reason("several-results", "several tabs have the year's results")
  case SeveralTargets extends Reason("several-targets", "several tabs have the year's targets")
  case OtherResults
      extends Reason("other-results", "the page links to another tab with the year's results")
  case OtherTargets
      extends Reason("other-targets", "the page links to another tab with the year's targets")
  case EmptyResults
      extends Reason(
        "empty-results",
        "the page links to another tab with the year's results, which gave no figure"
      )
  case EmptyTargets
      extends Reason(
        "empty-targets",
        "the page links to another tab with the year's targets, which gave no figure"
      )

  /** The other may have the year's results or its targets. */
  case TabNotHad
      extends Reason("tab-not-had", "the page links to another tab, which could not be had")
  case NoProgrammes extends Reason("no-programmes", "figures by programme are missing")
  case NoResults extends Reason("no-results", "the year's results by programme are missing")
  case NoTargets extends Reason("no-targets", "the year's targets by programme are missing")

  // Of a whole table or sheet.
  case OtherYears extends Reason("other-years", "they name $1; read as $2")
  case NoTable extends Reason("no-table", "the page has no such table")
  case SeveralTables extends Reason("several-tables", "the page has several such tables")
  case WideTable extends Reason("wide-table", "the table's merged cells make it too big")
  case UnknownCells
      extends Reason(
        "unknown-cells",
        "a template or HTML leaves unknown which column its cells are in"
      )
  case LooseText extends Reason("loose-text", "it has text in no cell, which is not read")
  case NoColumn extends Reason("no-column", "the table has no column of this name alone")
  case LargeSheet extends Reason("large-sheet", "the sheet is too large, so nothing of it is read")
  case LikeResults
      extends Reason("like-results", "its columns are those of results; read as a plan")
  case LikePlan extends Reason("like-plan", "its columns are those of a plan; read as results")
  case ManyFormulas
      extends Reason(
        "many-formulas",
        "the formulas of its totals take too many cells, not all are read"
      )
  case ManyComments
      extends Reason(
        "many-comments",
        "it has more comments than the bot keeps, the last are left out"
      )
  case SeveralNames extends Reason("several-names", "several columns name totals")
  case SecondTable extends Reason("second-table", "a second table, of which nothing is read")

  // Of a column.
  case SameMeaning extends Reason("same-meaning", "several columns have this meaning")
  case WideHeading extends Reason("wide-heading", "the heading is merged over several columns")

  /** The form has the column, and the bot does not count it: no metric of the bot's can stand in
    * it.
    */
  case ColumnNotCounted extends Reason("column-not-counted", "the bot does not count this column")

  /** Figures under any other heading, which may be another wording of a metric's. */
  case ColumnUnknown extends Reason("column-unknown", "the bot does not know what this column has")

  // Of a row or a cell.
  case ShortRow
      extends Reason("short-row", "the row has not as many cells as the table has columns")
  case Nameless extends Reason("nameless", "a row without a name")
  case SeveralRows extends Reason("several-rows", "several rows have this name")
  case NoTotalRow extends Reason("no-total-row", "the table has no row of its total")
  case RowNotCounted extends Reason("row-not-counted", "the bot does not count this")
  case RowUnknown extends Reason("row-unknown", "a row that the bot does not know")
  case Merged extends Reason("merged", "the cell is merged with others")
  case NotWhole extends Reason("not-whole", "not a whole number")

  /** Of a sum of money. */
  case NotAmount extends Reason("not-amount", "it cannot be told what sum this is")
  case NoValue extends Reason("no-value", "a formula without its value")

  /** The figure is read all the same. */
  case OwnFormula
      extends Reason(
        "own-formula",
        "the bot does not follow its formula, so it is not held against the others of its row"
      )

  // Of the directions of a sheet and their totals.
  case ByOrder
      extends Reason(
        "by-order",
        "directions without a heading of their own are called by their order: $1"
      )
  case SeveralInDirection
      extends Reason("several-in-direction", "several rows of the direction have this name")
  case LikeTotal
      extends Reason("like-total", "it may be a total, and is not one that the bot knows")
  case TotalOfOtherYear extends Reason("total-of-other-year", "a total of another year")
  case NoGrandTotal extends Reason("no-grand-total", """the sheet has no row "Grand total"""")
  case SeveralGrandTotals
      extends Reason("several-grand-totals", """several rows are called "Grand total"""")
  case NoTotal extends Reason("no-total", """the direction has no row "Total"""")
  case WhichDirection
      extends Reason(
        "which-direction",
        "it cannot be told which direction this is, so its totals are not read"
      )
  case NoRows extends Reason("no-rows", "a total without rows of its own")
  case NoBeginning
      extends Reason(
        "no-beginning",
        "it cannot be told where a direction begins, so its totals are not read"
      )
  case OtherTotals
      extends Reason(
        "other-totals",
        "its totals are not one preliminary total and one total below it, so they are not read"
      )
  case FormulasUnread
      extends Reason(
        "formulas-unread",
        "the direction's totals are not read, since not all of their formulas are"
      )
  case OthersRows
      extends Reason(
        "others-rows",
        "the direction's totals are not read, since a formula takes none of its rows"
      )

object Reason:

  private val ById: Map[String, Reason] = Reason.values.map(reason => reason.id -> reason).toMap

  def of(id: String): Option[Reason] = ById.get(id)

  private[published] val Slot = """\$([1-9])""".r
