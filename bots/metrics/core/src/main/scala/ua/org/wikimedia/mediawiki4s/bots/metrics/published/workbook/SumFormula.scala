package ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.PublishedText

/** What a formula adds up, `minus` taken away: a cell stands in both where a range has it and it is
  * then taken away. The sum is multiplied by `times` and rounded to a whole multiple of `roundedTo`
  * (10 for tens), where the formula does so.
  */
final case class SumFormula(
    plus: Vector[CellRef],
    minus: Vector[CellRef],
    times: Option[BigDecimal],
    roundedTo: Option[Int]
)

/** Reads the formulas of totals: `SUM` of ranges and cells, `+` and `-`, a cell alone, one of these
  * times a number, and `ROUND` of it to units, tens and so on.
  */
object SumFormula:

  /** `None` for any other formula, one with a cell of another sheet or a number added too. */
  def read(formula: String): Option[SumFormula] =
    if formula.length > FormulaTokens.MaxLength then None
    else
      for
        read <- whole(FormulaTokens.of(formula).filterNot(_.isBlank).toList)
        if read.rest.isEmpty
        sum <- read.found.cells
      yield sum

  /** More cells than any total has. */
  private val MostCells = 10_000L

  /** Of parentheses, one in another. */
  private val MostDepth = 32

  private val Sum = "(?i)SUM".r
  private val Round = "(?i)ROUND".r
  private val Decimal = s"${PublishedText.Decimal}|\\.[0-9]{1,20}".r

  /** As many zeros as an `Int` can have. Spreadsheets drop a fraction here: `-0.5` is units. */
  private val Zeros = """([0-9])(?:\.[0-9]+)?""".r
  private val Ten = 10

  /** What was read, and the tokens after it. */
  private final case class Read[A](found: A, rest: List[String])

  private final case class Span(cells: CellRange, isMinus: Boolean)

  private final case class Total(
      spans: Vector[Span],
      times: Option[BigDecimal],
      roundedTo: Option[Int]
  ):

    def cells: Option[SumFormula] =
      Option.when(spans.map(_.cells.size).sum <= MostCells) {
        val (minus, plus) = spans.partition(_.isMinus)
        SumFormula(plus.flatMap(_.cells.cells), minus.flatMap(_.cells.cells), times, roundedTo)
      }

  private object Cell:
    def unapply(token: String): Option[CellRef] = CellRef.read(token)

  /** `+` or `-`, and whether it is `-`. */
  private object Sign:
    def unapply(token: String): Option[Boolean] =
      Option.when(token == "+" || token == "-")(token == "-")

  private object Separator:
    def unapply(token: String): Boolean = token == "," || token == ";"

  private def whole(tokens: List[String]): Option[Read[Total]] = tokens match
    case Round() :: "(" :: rest =>
      for
        Read(total, after) <- scaled(rest)
        Read(unit, end) <- unit(after)
      yield Read(total.copy(roundedTo = Some(unit)), end)
    case _ => scaled(tokens)

  /** The second argument of `ROUND` with its separator and the `)`, as what it rounds to. */
  private def unit(tokens: List[String]): Option[Read[Int]] = tokens match
    case Separator() :: Zeros("0") :: ")" :: rest          => Some(Read(1, rest))
    case Separator() :: "-" :: Zeros(zeros) :: ")" :: rest =>
      Some(Read(List.fill(zeros.toInt)(Ten).product, rest))
    case _ => None

  /** One term times a number, since `B4+C4*0.9` multiplies `C4` alone, or a sum. */
  private def scaled(tokens: List[String]): Option[Read[Total]] =
    val (isMinus, unsigned) = signed(tokens)
    term(unsigned, 0) match
      case Some(Read(spans, "*" :: (times @ Decimal()) :: rest)) =>
        Some(Read(Total(turned(spans, isMinus), Some(BigDecimal(times)), None), rest))
      case _ =>
        sum(tokens, 0).map { case Read(spans, rest) => Read(Total(spans, None, None), rest) }

  private def sum(tokens: List[String], depth: Int): Option[Read[Vector[Span]]] =
    val (isMinus, unsigned) = signed(tokens)
    terms(Vector.empty, isMinus, unsigned, depth)

  /** Whether a `-` stands first, and what comes after the sign. */
  private def signed(tokens: List[String]): (Boolean, List[String]) = tokens match
    case Sign(isMinus) :: rest => (isMinus, rest)
    case _                     => (false, tokens)

  private def turned(spans: Vector[Span], isMinus: Boolean): Vector[Span] =
    spans.map(span => span.copy(isMinus = span.isMinus != isMinus))

  /** Reads a term, which is taken away when `isMinus`, and those after it. */
  @tailrec
  private def terms(
      before: Vector[Span],
      isMinus: Boolean,
      tokens: List[String],
      depth: Int
  ): Option[Read[Vector[Span]]] =
    term(tokens, depth) match
      case None                    => None
      case Some(Read(spans, rest)) =>
        val all = before ++ turned(spans, isMinus)
        rest match
          case Sign(isNextMinus) :: next => terms(all, isNextMinus, next, depth)
          case _                         => Some(Read(all, rest))

  private def term(tokens: List[String], depth: Int): Option[Read[Vector[Span]]] = tokens match
    case _ if depth > MostDepth => None
    case Sum() :: "(" :: rest   => arguments(Vector.empty, rest, depth + 1)
    case "(" :: rest            =>
      sum(rest, depth + 1).collect { case Read(spans, ")" :: after) => Read(spans, after) }
    case Cell(ref) :: rest => Some(Read(Vector(Span(CellRange.of(ref, ref), false)), rest))
    case _                 => None

  @tailrec
  private def arguments(
      before: Vector[Span],
      tokens: List[String],
      depth: Int
  ): Option[Read[Vector[Span]]] =
    argument(tokens, depth) match
      case Some(Read(spans, Separator() :: rest)) => arguments(before ++ spans, rest, depth)
      case Some(Read(spans, ")" :: rest))         => Some(Read(before ++ spans, rest))
      case _                                      => None

  private def argument(tokens: List[String], depth: Int): Option[Read[Vector[Span]]] =
    tokens match
      case Cell(one) :: ":" :: Cell(other) :: rest =>
        Some(Read(Vector(Span(CellRange.of(one, other), false)), rest))
      case _ => sum(tokens, depth)
