package ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook

/** A formula that the cell `from` has for all cells `within` a range that share it: each reads it
  * as if it had been copied there.
  */
private[published] final case class SharedFormula(from: CellRef, text: String, within: CellRange):

  import SharedFormula.*

  /** Its text for the cell `to`: what stands without `$` moves with the cell. `None` for a cell out
    * of the range, for a reference that would leave the sheet, and for a formula with anything that
    * is not known here (names, whole columns and rows, tables), which might have to move too.
    */
  def at(to: CellRef): Option[String] =
    if !within.contains(to) || text.length > FormulaTokens.MaxLength then None
    else
      val tokens = FormulaTokens.of(text)
      val moved = ("" +: tokens)
        .lazyZip(tokens)
        .lazyZip(tokens.drop(1) :+ "")
        .map((before, token, after) => move(before, token, after, to))
      Option.when(moved.forall(_.isDefined))(moved.flatten.mkString)

  /** A token between its neighbours, `""` where there is none. */
  private def move(before: String, token: String, after: String, to: CellRef): Option[String] =
    val isInRange = before == RangeMark || after == RangeMark
    token match
      case Signs() | Text() | ErrorValue() => Some(token)
      // Blanks beside these could hide what the neighbour is, `LOG10 (B4)` a function.
      case Blanks() =>
        val isHiding = isInRange || before == SheetMark || after == SheetMark ||
          (after == "(" && Reference.matches(before))
        Option.when(!isHiding)(token)
      case QuotedName() =>
        Option.when(before != RangeMark && (after == SheetMark || after.startsWith("'")))(token)
      // `First:Last!B4` reads several sheets, and `First` could be taken for a cell.
      case _ if after == SheetMark => Option.when(before != RangeMark && Word.matches(token))(token)
      case Function() if after == "("                    => Some(token)
      case Number() | Truth()                            => Option.when(!isInRange)(token)
      case Reference(fixedColumn, column, fixedRow, row) =>
        for
          ref <- CellRef.read(column + row)
          moved = CellRef(
            if fixedColumn.isEmpty then ref.column + to.column - from.column else ref.column,
            if fixedRow.isEmpty then ref.row + to.row - from.row else ref.row
          )
          if moved.isInSheet
        yield fixedColumn + moved.text.takeWhile(_.isLetter) + fixedRow +
          moved.text.dropWhile(_.isLetter)
      case _ => None

private[published] object SharedFormula:

  private val RangeMark = ":"
  private val SheetMark = "!"

  private val Signs = """[-+*/^&=<>%(),;:!]""".r
  private val Text = "\"[^\"]*\"".r
  private val QuotedName = "'[^']*'".r
  private val ErrorValue = """#.+""".r
  private val Blanks = """\s+""".r
  private val Word = """[\p{L}\p{N}_.]+""".r
  private val Function = """[A-Za-z_][A-Za-z0-9_.]*""".r
  private val Number = """[0-9]+(?:\.[0-9]*)?(?:[Ee][0-9]+)?|\.[0-9]+""".r
  private val Truth = "(?i)TRUE|FALSE".r
  private val Reference = """(\$?)([A-Za-z]{1,3})(\$?)([0-9]{1,7})""".r

/** Cuts a formula into its parts, which together are the whole formula: texts and quoted names in
  * their quotes, error values, words (names, numbers and references), blanks, and every other
  * character alone.
  */
private[published] object FormulaTokens:

  /** The longest formula that a spreadsheet takes. */
  val MaxLength: Int = 8192

  private val Token =
    ("\"[^\"]*\"|'[^']*'|#(?:REF!|N/A|DIV/0!|VALUE!|NAME\\?|NUM!|NULL!)" +
      """|[\p{L}\p{N}_.$\\?]+|\s+|(?s:.)""").r

  def of(formula: String): Vector[String] = Token.findAllIn(formula).toVector
