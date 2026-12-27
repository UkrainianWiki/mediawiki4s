package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.KeptCell

/** Which sums of the project's lines a workbook gives, as the person says who has it read. */
enum Fills:
  case Requested, Granted, Reported

/** What reading a workbook makes of the lines kept. `lines` are all lines of the file as they are
  * to be written when the person agrees, those of other funds and years as they were.
  *
  * `added` are new, and `changed` as they were and as they are. `gone` are those that the workbook
  * has no more and no other gave a sum of: `lines` has them only where a move or a pair names them,
  * or one that stands under them.
  */
final case class Merged(
    lines: Vector[Line],
    added: Vector[Line],
    changed: Vector[(Line, Line)],
    gone: Vector[Line]
)

/** Puts what was read of a workbook into the lines kept.
  *
  *   - A line is found by its name and its parent's, as [[LineMatcher]] does; one that is not found
  *     for certain is added.
  *   - Only the sums that the workbook `fills` are changed; one that it does not know is left. A
  *     report's budgeted sums fill `granted` where that is empty. A report without a column of what
  *     was spent has it as its budgeted sums.
  *   - A line kept that the workbook lacks loses these sums and stays while it has others.
  *   - A name keeps its spelling, unless it came from a workbook that filled the same sums. A
  *     number does so too, and a note is only put where there is none.
  *   - The revenues are not kept: the lines are of expenses.
  */
object Merge:

  /** The lines `kept` of the whole file with the `read` fund, which is the project's `fund`, in its
    * currency, and of `year` where it is looked at by year. `source` is where it was read, and
    * `named` are the keys that a move or a pair has.
    */
  def of(
      kept: Vector[Line],
      read: ReadFund,
      source: Source,
      fund: Fund,
      year: Option[Int],
      fills: Fills,
      named: Set[LineKey]
  ): Merged = Merge(kept, read, source.id, fund.id, year, fills, named).merged

  private val TotalName = "Total"

  /** The sums that a line of a workbook gives: of the column that it fills, and those granted by a
    * report.
    */
  private final case class Given(sum: Option[BigDecimal], granted: Option[BigDecimal])

  extension (line: Line)

    private def sum(of: Fills): Option[BigDecimal] = of match
      case Fills.Requested => line.requested
      case Fills.Granted   => line.granted
      case Fills.Reported  => line.reported

    private def source(of: Fills): Option[SourceId] = of match
      case Fills.Requested => line.from.requested
      case Fills.Granted   => line.from.granted
      case Fills.Reported  => line.from.reported

    private def withSum(of: Fills, sum: Option[BigDecimal], from: Option[SourceId]): Line =
      of match
        case Fills.Requested =>
          line.copy(requested = sum, from = line.from.copy(requested = from))
        case Fills.Granted  => line.copy(granted = sum, from = line.from.copy(granted = from))
        case Fills.Reported => line.copy(reported = sum, from = line.from.copy(reported = from))

    private def hasSum: Boolean = Fills.values.exists(line.sum(_).isDefined)

  private def named(lines: Vector[ReadLine]): Vector[Named] =
    lines.map(line => Named(LineName.of(line.name), line.under))

  private def namedKept(lines: Vector[Line]): Vector[Named] =
    val positions = lines.zipWithIndex.map((line, at) => line.key -> at).toMap
    lines.map(line => Named(LineName.of(line.name), line.under.flatMap(positions.get)))

  /** A text of a workbook as the file gives it back, or `None` for a blank one. */
  private def written(text: Option[String]): Option[String] =
    text.map(KeptCell.line).filter(_.nonEmpty)

private final class Merge(
    kept: Vector[Line],
    read: ReadFund,
    source: SourceId,
    fund: String,
    year: Option[Int],
    fills: Fills,
    named: Set[LineKey]
):

  import Merge.*

  private val (ownTotal, own) =
    kept.filter(isOwn).partition(_.isTotal)

  /** The sources that gave sums of this column: of the workbooks of this sort that were read. */
  private val ofColumn: Set[SourceId] = own.flatMap(_.source(fills)).toSet

  /** Whether a report tells what was spent only as its budgeted sums. */
  private val hasOneColumn =
    read.spent.isEmpty && (read.lines ++ read.revenues).forall(_.spent.isEmpty)

  private val sums: Vector[Given] = read.lines.map(line => givenBy(line.budgeted, line.spent))

  private val lineOf: Map[Int, Int] =
    LineMatcher(
      Merge.named(read.lines),
      namedKept(own),
      likeness,
      isTwin,
      (at, of) => written(read.lines(at).number).exists(own(of).number.contains),
      (at, of) => sums(at).sum.exists(own(of).sum(fills).contains)
    ).matches

  /** By how many signs the line read `at` this position is `of` the one kept, `None` when it would
    * change it.
    */
  private def likeness(at: Int, of: Int): Option[Int] =
    Option.when(filled(at, own(of)) == own(of))(signs(at, of).count(identity))

  private def isTwin(at: Int, of: Int): Boolean = signs(at, of).forall(identity)

  /** Whether the spelling, the number and the sum of the two are the same, and whether the one kept
    * has the sums of this workbook alone.
    */
  private def signs(at: Int, of: Int): Vector[Boolean] =
    val (line, there) = (read.lines(at), own(of))
    val without = Fills.values.foldLeft(there)((of, sort) => of.withSum(sort, None, None))
    val alone = withGiven(without, sums(at))
    Vector(
      KeptCell.line(line.name) == there.name,
      written(line.number) == there.number,
      sums(at).sum == there.sum(fills),
      Fills.values.forall(sort => alone.sum(sort) == there.sum(sort))
    )

  private val readOf: Map[Int, Int] = lineOf.map((at, of) => of -> at)

  /** The key of each line read, by its position. */
  private val keys: Vector[LineKey] =
    val taken = own.map(_.key).toSet
    read.lines.indices.toVector
      .foldLeft((Vector.empty[LineKey], taken)) { case ((before, all), at) =>
        val key = lineOf
          .get(at)
          .fold(LineKey.of(read.lines(at).name, all))(own(_).key)
        (before :+ key, all + key)
      } match
      case (all, _) => all

  private val positions: Map[LineKey, Int] = own.map(_.key).zipWithIndex.toMap

  /** The lines that the workbook lacks, by what each stands under. */
  private val lackedUnder: Map[Option[LineKey], Vector[Int]] =
    own.indices.toVector.filterNot(readOf.contains).groupBy(own(_).under)

  /** Which lines kept, but lacked by the workbook, another source still has. */
  private val others: Set[Int] = lackedAnd(at =>
    val line = own(at)
    val isOfThisSort = line.sum(fills).isDefined || ofColumn(line.from.name)
    !isOfThisSort || cleared(line).hasSum
  )

  /** Which lines stay though the workbook, and every other source, lacks them. */
  private val goneButNamed: Set[Int] = lackedAnd(at => named(own(at).key))

  /** The lines that the workbook lacks for which `holds`, and those that such a one stands under.
    */
  private def lackedAnd(holds: Int => Boolean): Set[Int] =
    @tailrec def withAbove(found: Set[Int], last: Set[Int]): Set[Int] =
      val above = last
        .flatMap(own(_).under)
        .flatMap(positions.get)
        .filterNot(at => readOf.contains(at) || found(at))
      if above.isEmpty then found else withAbove(found ++ above, above)
    val first = lackedUnder.values.flatten.filter(holds).toSet
    withAbove(first, first)

  def merged: Merged =
    val now = own.indices.toVector.map(at =>
      readOf.get(at) match
        case Some(of)           => Some(filled(of, own(at)).copy(under = placed(of, at)))
        case None if others(at) => Some(cleared(own(at)))
        case None               => Option.when(goneButNamed(at))(own(at))
    )
    val news = read.lines.indices.filterNot(lineOf.contains).map(at => at -> added(at)).toMap
    val total = totalLine
    val changes = own.zip(now).collect { case (before, Some(line)) => before -> line } ++
      ownTotal.zip(total)
    Merged(
      lines = among(inOrder(now, news) ++ total),
      added = read.lines.indices.toVector.flatMap(news.get) ++ total.filter(_ => ownTotal.isEmpty),
      changed = changes.filter((before, line) => before != line),
      gone = own.indices.toVector.filterNot(at => readOf.contains(at) || others(at)).map(own)
    )

  /** The lines in the order of the workbook, so that lines of one name are told apart by it the
    * next time; one that the workbook lacks stays after the line that was before it.
    */
  private def inOrder(now: Vector[Option[Line]], news: Map[Int, Line]): Vector[Line] =
    val before = own.indices.scanLeft(Option.empty[Int])((last, at) => readOf.get(at).orElse(last))
    val lacked = own.indices.toVector.filterNot(readOf.contains).groupBy(before)
    def after(at: Option[Int]): Vector[Line] = lacked.getOrElse(at, Vector.empty).flatMap(now)
    after(None) ++ read.lines.indices.flatMap(at =>
      lineOf.get(at).flatMap(now).orElse(news.get(at)) ++ after(Some(at))
    )

  private def isOwn(line: Line): Boolean = line.fund == fund && line.year == year

  /** The lines of the file with these in the place of the fund's and year's own. */
  private def among(lines: Vector[Line]): Vector[Line] =
    val (before, rest) = kept.span(!isOwn(_))
    before ++ lines ++ rest.filterNot(isOwn)

  private def givenBy(budgeted: Option[BigDecimal], spent: Option[BigDecimal]): Given =
    if fills != Fills.Reported || hasOneColumn then Given(budgeted, None)
    else Given(spent, budgeted)

  /** `line` with the sums that the workbook knows, each with its source where it is another. */
  private def withGiven(line: Line, by: Given): Line =
    val own = by.sum.filterNot(line.sum(fills).contains)
    val filled = own.fold(line)(sum => line.withSum(fills, Some(sum), Some(source)))
    by.granted
      .filter(_ => filled.granted.isEmpty)
      .fold(filled)(sum => filled.withSum(Fills.Granted, Some(sum), Some(source)))

  /** A line kept with what the line read `at` this position tells of it. */
  private def filled(at: Int, line: Line): Line =
    val of = read.lines(at)
    val number = written(of.number)
    val spelt =
      if !ofColumn(line.from.name) then line.copy(number = line.number.orElse(number))
      else
        val name = KeptCell.line(of.name)
        val from = if name == line.name then line.from.name else source
        line.copy(
          name = name,
          number = number.orElse(line.number),
          from = line.from.copy(name = from)
        )
    withGiven(spelt.copy(note = line.note.orElse(written(of.note))), sums(at))

  /** A line that the workbook lacks, without the sums that one of its sort gave. */
  private def cleared(line: Line): Line =
    val isOfReport = fills == Fills.Reported && line.from.reported.isDefined &&
      line.from.granted == line.from.reported
    val bare = line.withSum(fills, None, None)
    if isOfReport then bare.withSum(Fills.Granted, None, None) else bare

  /** What the line kept `of` stands under: as before, where only headings that the workbook lacks
    * are between it and its parent there.
    */
  private def placed(at: Int, of: Int): Option[LineKey] =
    @tailrec def isUnder(parent: Option[LineKey], above: Option[LineKey]): Boolean =
      above.flatMap(positions.get) match
        case Some(one) if !readOf.contains(one) => others(one) && isUnder(parent, own(one).under)
        case _                                  => above == parent
    val parent = read.lines(at).under.map(keys)
    if isUnder(parent, own(of).under) then own(of).under else parent

  /** The lines of the year before by those of this workbook, by names and order alone: a number may
    * be another line's by now.
    */
  private lazy val yearBefore: Map[Int, Line] =
    val before = kept.filter(line =>
      line.fund == fund && year.exists(now => line.year.contains(now - 1)) && !line.isTotal
    )
    def never(at: Int, of: Int) = false
    LineMatcher(
      Merge.named(read.lines),
      namedKept(before),
      (_, _) => None,
      isTwin = never,
      sameNumber = never,
      sameSum = never
    ).matches.map((at, of) => at -> before(of))

  private def added(at: Int): Line =
    val of = read.lines(at)
    val before = yearBefore.get(at)
    withGiven(
      Line(
        fund = fund,
        year = year,
        key = keys(at),
        under = of.under.map(keys),
        number = written(of.number),
        name = KeptCell.line(of.name),
        requested = None,
        granted = None,
        reported = None,
        of = before.fold(LineOf.Nothing)(_.of),
        activity = before.flatMap(_.activity),
        note = written(of.note),
        from = Origins(source, None, None, None)
      ),
      sums(at)
    )

  /** The workbook's own total, as it is where the workbook tells none. */
  private def totalLine: Option[Line] =
    val by = givenBy(read.budgeted, read.spent)
    ownTotal.headOption match
      case Some(line) => Some(withEarlier(line, withGiven(line, by)))
      case None       =>
        Option.when(by.sum.isDefined || by.granted.isDefined)(
          withGiven(
            Line(
              fund = fund,
              year = year,
              key = LineKey.Total,
              under = None,
              number = None,
              name = TotalName,
              requested = None,
              granted = None,
              reported = None,
              of = LineOf.Nothing,
              activity = None,
              note = None,
              from = Origins(source, None, None, None)
            ),
            by
          )
        )

  /** A grant may be asked for twice, for all its years and again for one: the note of the total
    * keeps what was asked for before.
    */
  private def withEarlier(before: Line, now: Line): Line =
    before.requested.filterNot(now.requested.contains).fold(now) { sum =>
      val earlier = s"requested before: ${sum.bigDecimal.toPlainString}"
      now.copy(note = Some(now.note.fold(earlier)(note => s"$note; $earlier")))
    }
