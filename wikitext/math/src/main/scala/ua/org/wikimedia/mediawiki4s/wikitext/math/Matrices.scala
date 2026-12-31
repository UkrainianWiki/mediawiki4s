package ua.org.wikimedia.mediawiki4s.wikitext.math

import MathMl.{element, mo}
import Tex.{Group, Matrix}

/** Environments: matrices, cases, aligned lines (`Matrix.php`). */
private[math] object Matrices:

  /** `Matrix::toMMLTree` */
  def write(matrix: Matrix, context: Context): MathMl =
    val look = lookOf(matrix.name)
    val table = Columns.of(matrix, look)
    val ofCell = contextOfCells(matrix.name, context)
    val rows = matrix.rows.zipWithIndex.flatMap: (row, index) =>
      val isLast = index == matrix.rows.size - 1
      val hasLineBelow = matrix.rows.lift(index + 1).exists(_.hasLine)
      val cells = row.cells.map(withoutLine)
      // A last row with nothing in it is only the end of the one before.
      if isLast && cells.sizeIs == 1 && cells.forall(_.isEmpty) then None
      else
        Some(element("mtr")(cells.zipWithIndex.map { (cell, column) =>
          val classes = Vector(
            Option.when(row.hasLine)(Above),
            Option.when(hasLineBelow)(Below),
            Option.when(table.hasBorder(column))(Before),
            Option.when(table.hasBorder(column + 1))(After),
            table.align(column).filter(SideColumns.contains).map(side => s"$Align$side")
          ).flatten
          val attributes = spacing(row, look) ++
            (if classes.isEmpty then Attributes.Empty
             else Attributes("class" -> classes.mkString(" ")))
          // amsmath begins each left column with {}.
          val filled =
            if Aligned.contains(matrix.name) && table.align(column).contains("l") then
              Tex.group(Group(Vector.empty, isCurly = true), cell)
            else cell
          element("mtd", attributes = attributes)(TexWriter.write(filled, ofCell))
        }*))
    val ofTable = look.cssClass.fold(Attributes.Empty)(name => Attributes("class" -> name))
    look.fences match
      case None =>
        element("mtable", attributes = ofTable.updated("displaystyle", "true"))(rows*)
      case Some(fences) =>
        val stretched =
          Attributes("data-mwe-fence" -> "true", "stretchy" -> "true", "symmetric" -> "true")
        element("mrow", TexClass.Ord)(
          mo(fences.open, TexClass.Open),
          element("mtable", attributes = ofTable)(rows*),
          mo(fences.close, TexClass.Close, stretched)
        )

  /** The cells of a row side by side, as `\sideset` takes a matrix of one row. */
  def row(name: String, row: MatrixRow, context: Context): MathMl =
    TexWriter.write(Tex.group(row.cells*), contextOfCells(name, context))

  /** Each cell is a formula of its own for TeX, which begins in the style of a text. */
  private def contextOfCells(name: String, context: Context): Context =
    context.forArgument.copy(
      style = TexWriter.argumentStyle(name, 0, MathStyle.Text),
      isInMatrix = lookOf(name).hasVline,
      squashes = context.squashes
    )

  private def lookOf(name: String): MatrixLook =
    Commands.of(name).flatMap(_.matrix).getOrElse(MatrixLook.Plain)

  /** A cell without the first line above it. */
  private def withoutLine(cell: Group): Group =
    if cell.parts.headOption.contains(MatrixRow.Line) then cell.copy(parts = cell.parts.drop(1))
    else cell

  private def spacing(row: MatrixRow, look: MatrixLook): Attributes =
    row.space.fold(Attributes.Empty): length =>
      val space = Lengths.em(math.max(0, look.rowSpacing + length.em))
      Attributes("style" -> s"padding-bottom: $space;")

  /** The columns of an environment: how each is aligned, and before which a line stands. */
  private final case class Columns(aligned: Int => Option[String], borders: Set[Int]):
    def align(column: Int): Option[String] = aligned(column)
    def hasBorder(column: Int): Boolean = borders.contains(column)

  private object Columns:

    /** `renderColumnSpecs` */
    def of(matrix: Matrix, look: MatrixLook): Columns =
      val wanted =
        matrix.columns.getOrElse("").dropWhile(isAround).reverse.dropWhile(isAround).reverse
      if look.align.nonEmpty then
        // The number of columns that alignedat is given, each a pair.
        val repeat = wanted.toDoubleOption.fold(look.repeat.toDouble)(identity)
        val count = repeat * look.align.size
        Columns(
          column => Option.when(column < count)(look.align(column % look.align.size)),
          Set.empty
        )
      else
        val (kinds, borders) = wanted.foldLeft((Vector.empty[String], Set.empty[Int])):
          case ((kinds, borders), '|')                          => (kinds, borders + kinds.size)
          case ((kinds, borders), char) if Kinds.contains(char) =>
            (kinds :+ char.toString, borders)
          case (done, _) => done
        Columns(kinds.lift, borders)

  private def isAround(char: Char): Boolean = "{} \n\r\t\u000b\u0000".contains(char)

  private val Kinds = "rlc"
  private val SideColumns = Set("l", "r")
  private val Aligned = Set("aligned", "alignedat")
  private val Above = "mwe-math-matrix-top"
  private val Below = "mwe-math-matrix-bottom"
  private val Before = "mwe-math-matrix-left"
  private val After = "mwe-math-matrix-right"
  private val Align = "mwe-math-columnalign-"
