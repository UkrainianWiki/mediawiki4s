package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.KeptCell

/** Which sums of the project's lines a workbook gives, as the person says who has it read. */
enum Fills:
  case Requested, Granted, Reported

/** What reading a workbook makes of the lines kept. `lines` are all lines of the file as they are
  * to be written when the person agrees, those of other funds and years as they were.
  *
  * `added` are new, and `changed` as they were and as they are. `sourcesOnly` counts the lines of
  * which nothing but the sources changes: what they have was read at a public address now. `gone`
  * are those that the workbook has no more and no other has: `lines` has them only where a move or
  * a pair names them, or one that stands under them.
  *
  * `reworded` are the lines that were found under another name, by their number and sum or by alike
  * words: each as it was, with its name in the workbook, also one that is not `changed` itself. A
  * person has to look at them. It is empty where the reading leaves `lines` as they were.
  *
  * `leavesGranted` is whether a report's budgeted sums were left out, since the grant's workbook or
  * a person gave what was granted. `grantedDiffers` are the lines, the total too, of which such a
  * sum is not the one that is kept as granted, each with the report's.
  */
final case class Merged(
    lines: Vector[Line],
    added: Vector[Line],
    changed: Vector[(Line, Line)],
    sourcesOnly: Int,
    gone: Vector[Line],
    reworded: Vector[(Line, String)],
    leavesGranted: Boolean,
    grantedDiffers: Vector[(Line, BigDecimal)]
)

/** Puts what was read of a workbook into the lines kept.
  *
  *   - A workbook that changes nothing is found first, as [[KnownReading]] does. Else a line is
  *     found by its name and its parent's, or by its number and sum where it was reworded, as
  *     [[LineMatcher]] does; one that is not found for certain is added.
  *   - Only the sums that the workbook `fills` are changed; one that it does not know is left.
  *   - What was granted is of one sort of source in a fund and year: a report's budgeted sums fill
  *     it only where no workbook of the grant and no person gave any, and make way for those of
  *     such a workbook. A report without a column of what was spent has it as its budgeted sums.
  *   - A line kept that the workbook lacks loses the sums that one of its sort gave, and stays
  *     while it has others or came from another sort.
  *   - A name keeps its spelling, unless it came from a workbook that filled the same sums. A
  *     number does so too, and a note is only put where there is none.
  *   - What a workbook at a public address has as it is kept is from there, where it came from a
  *     file or a person before; never the other way. It is so of names and of the sums that the
  *     reading fills, not of the budgeted ones that a report only repeats.
  *   - The revenues are not kept: the lines are of expenses.
  */
object Merge:

  /** The lines `kept` of the whole file, whose `sources` tell the sort of each workbook, with the
    * `read` fund, which is the project's `fund`, in its currency, and of `year` where it is looked
    * at by year. `source` is where it was read, and `named` are the keys that a move or a pair has.
    */
  def of(
      kept: Vector[Line],
      sources: Vector[Source],
      read: ReadFund,
      source: Source,
      fund: Fund,
      year: Option[Int],
      fills: Fills,
      named: Set[LineKey]
  ): Merged =
    val sorts = sources.flatMap(of => of.fills.map(of.id -> _)).toMap + (source.id -> fills)
    val hidden =
      if source.isPublished then sources.filterNot(_.isPublished).map(_.id).toSet
      else Set.empty[SourceId]
    Merge(kept, sorts, hidden, read, source.id, fund.id, year, fills, named).merged

  private val TotalName = "Total"

  /** Before what was asked for earlier, in the note of the total. */
  private val Before = "requested before: "
  private val BetweenNotes = "; "

  /** The sums that a line of a workbook gives: of the column that it fills, and those granted by a
    * report.
    */
  private final case class Given(sum: Option[BigDecimal], granted: Option[BigDecimal])

  extension (line: Line)

    private def withSum(of: Fills, sum: Option[BigDecimal], from: Option[SourceId]): Line =
      of match
        case Fills.Requested =>
          line.copy(requested = sum, from = line.from.copy(requested = from))
        case Fills.Granted  => line.copy(granted = sum, from = line.from.copy(granted = from))
        case Fills.Reported => line.copy(reported = sum, from = line.from.copy(reported = from))

    private def hasSum: Boolean = Fills.values.exists(line.sum(_).isDefined)

  private def namedKept(lines: Vector[Line]): Vector[Named] =
    val positions = lines.zipWithIndex.map((line, at) => line.key -> at).toMap
    lines.map(line => Named(LineName.of(line.name), line.under.flatMap(positions.get), line.number))

  /** A text of a workbook as the file gives it back, or `None` for a blank one. */
  private def written(text: Option[String]): Option[String] =
    text.map(KeptCell.line).filter(_.nonEmpty)

  private def isNothing(sum: Option[BigDecimal]): Boolean = sum.forall(_.signum == 0)

private final class Merge(
    kept: Vector[Line],
    sorts: Map[SourceId, Fills],
    /** The sources in whose place this one comes where it has the same. */
    hidden: Set[SourceId],
    read: ReadFund,
    source: SourceId,
    fund: String,
    year: Option[Int],
    fills: Fills,
    named: Set[LineKey]
):

  import Merge.*

  private val (ownTotal, own) = kept.filter(isOwn).partition(_.isTotal)

  private val positions: Map[LineKey, Int] = own.map(_.key).zipWithIndex.toMap

  private val ofRead: Vector[Named] =
    read.lines.map(line => Named(LineName.of(line.name), line.under, written(line.number)))

  private val ofKept: Vector[Named] = namedKept(own)

  /** Whether a report tells what was spent only as its budgeted sums. */
  private val hasOneColumn =
    read.spent.isEmpty && (read.lines ++ read.revenues).forall(_.spent.isEmpty)

  private val hasBudgeted = read.budgeted.isDefined || read.lines.exists(_.budgeted.isDefined)

  /** Whether the grant's workbook or a person gave what was granted, of any line. */
  private val isGranted =
    kept.filter(isOwn).flatMap(_.from.granted).exists(!isOf(_, Fills.Reported))

  private val tellsGranted = fills == Fills.Reported && !hasOneColumn && hasBudgeted
  private val fillsGranted = tellsGranted && !isGranted
  private val leavesGranted = tellsGranted && isGranted

  private val sums: Vector[Given] = read.lines.map(line => givenBy(line.budgeted, line.spent))

  private def isOf(from: SourceId, sort: Fills): Boolean = sorts.get(from).contains(sort)

  def merged: Merged =
    val known =
      KnownReading(ofRead.map(_.under), ofKept.map(_.under), isSame, mayLack).ways.iterator
        .map(Placed(_))
        .find(_.changesNothing)
    val placed = known.getOrElse(
      Placed(LineMatcher(ofRead, ofKept, Vector(sameSum, sameBudgeted), isReworded).matches)
    )
    val total = totalLine
    val lines = among(placed.lines ++ total)
    // The sources that change by the address alone are looked at last: they make no other line.
    def openly(line: Line): Line =
      if line.isTotal then withSource(line, None, givenBy(read.budgeted, read.spent))
      else placed.readAs(line.key).fold(line)(at => withSource(line, Some(at), sums(at)))
    val (same, changed) =
      (placed.changed ++ ownTotal.zip(total)).partition((before, line) => before == line)
    Merged(
      lines = lines.map(line => if isOwn(line) then openly(line) else line),
      added = placed.added ++ total.filter(_ => ownTotal.isEmpty),
      changed = changed.map((before, line) => before -> openly(line)),
      sourcesOnly = same.count((_, line) => openly(line) != line),
      gone = placed.gone,
      reworded = if lines == kept then Vector.empty else placed.reworded,
      leavesGranted = leavesGranted,
      grantedDiffers =
        if leavesGranted then
          placed.budgeted.appendedAll(ownTotal.zip(read.budgeted)).filter(isOtherGranted)
        else Vector.empty
    )

  /** `line` with this source for what it has as the line read `at` this position has it, where a
    * hidden one gave it. The source of a name is that of its number too, so both are the same.
    */
  private def withSource(line: Line, at: Option[Int], sums: Given): Line =
    def isHere(of: Fills, sum: Option[BigDecimal]) =
      sum.isDefined && line.sum(of) == sum && line.source(of).exists(hidden)
    val hasName = hidden(line.from.name) && at.exists(of =>
      KeptCell.line(read.lines(of).name) == line.name &&
        ofRead(of).number.forall(line.number.contains)
    )
    val named = if hasName then line.copy(from = line.from.copy(name = source)) else line
    val filled =
      if isHere(fills, sums.sum) then named.withSum(fills, sums.sum, Some(source)) else named
    if isHere(Fills.Granted, sums.granted) then
      filled.withSum(Fills.Granted, sums.granted, Some(source))
    else filled

  private def isOtherGranted(line: Line, budgeted: BigDecimal): Boolean =
    line.granted.exists(sum => (sum - budgeted).abs >= BudgetRows.Tolerance)

  private def isSame(at: Int, of: Int): Boolean =
    val isNamed = ofRead(at).name.isOneWith(ofKept(of).name) ||
      ofRead(at).number.isDefined && ofRead(at).number == ofKept(of).number && isReworded(at, of)
    isNamed && filled(at, own(of)) == own(of)

  /** Whether a line may stay as it is without the workbook having it. */
  private def mayLack(of: Int): Boolean =
    keptByName(of) || aboveOthers(of) && cleared(own(of)) == own(of)

  private def sameSum(at: Int, of: Int): Boolean =
    val sum = sums(at).sum
    !isNothing(sum) && sum == own(of).sum(fills)

  private def sameBudgeted(at: Int, of: Int): Boolean =
    val sum = read.lines(at).budgeted
    !isNothing(sum) && budgetedOf(own(of)).contains(sum)

  /** The sums that a line's budgeted one may be: a report's is what was granted, where that is
    * known.
    */
  private def budgetedOf(line: Line): Vector[Option[BigDecimal]] =
    if fills == Fills.Reported then Vector(line.granted.orElse(line.requested))
    else Vector(line.requested, line.granted)

  /** Whether two lines of one place and number are one, of another name: their budgeted sums are
    * the same, or both have none and the names are alike.
    */
  private def isReworded(at: Int, of: Int): Boolean =
    val haveNone =
      isNothing(read.lines(at).budgeted) && budgetedOf(own(of)).forall(isNothing)
    sameBudgeted(at, of) || haveNone && ofRead(at).name.isLike(ofKept(of).name)

  /** The lines that a move or a pair names, and those that they stand under. */
  private val keptByName: Set[Int] =
    withAbove(own.indices.filter(at => named(own(at).key)).toSet, _ => false)

  /** The lines that another source has, and those that they stand under. */
  private val aboveOthers: Set[Int] = withAbove(own.indices.filter(isOfOthers).toSet, _ => false)

  /** These lines and all above them, up to one that `ends` the way. */
  private def withAbove(lines: Set[Int], ends: Int => Boolean): Set[Int] =
    @tailrec def extended(found: Set[Int], last: Set[Int]): Set[Int] =
      val above = last
        .flatMap(own(_).under)
        .flatMap(positions.get)
        .filterNot(at => ends(at) || found(at))
      if above.isEmpty then found else extended(found ++ above, above)
    extended(lines, lines)

  /** The lines after this reading, where `lineOf` is the line kept of each line read. */
  private final class Placed(lineOf: Map[Int, Int]):

    private val readOf: Map[Int, Int] = lineOf.map((at, of) => of -> at)

    /** The key of each line read, by its position. */
    private val keys: Vector[LineKey] =
      read.lines.indices.toVector
        .foldLeft((Vector.empty[LineKey], positions.keySet)) { case ((before, taken), at) =>
          val key = lineOf.get(at).fold(LineKey.of(read.lines(at).name, taken))(own(_).key)
          (before :+ key, taken + key)
        } match
        case (all, _) => all

    private val lacked: Vector[Int] = own.indices.toVector.filterNot(readOf.contains)

    /** The lines that the workbook lacks and another source has, with those above them. */
    private val others: Set[Int] = withAbove(lacked.filter(isOfOthers).toSet, readOf.contains)

    private val now: Vector[Option[Line]] = own.indices.toVector.map(of =>
      readOf.get(of) match
        case Some(at)           => Some(filled(at, own(of)).copy(under = under(at, of)))
        case None if others(of) => Some(cleared(own(of)))
        case None               => Option.when(keptByName(of))(own(of))
    )

    private val news: Map[Int, Line] =
      read.lines.indices.filterNot(lineOf.contains).map(at => at -> newLine(at, keys)).toMap

    private val byKey: Map[LineKey, Int] = lineOf.map((at, of) => own(of).key -> at)

    /** The position in the workbook of a line that was kept. */
    def readAs(key: LineKey): Option[Int] = byKey.get(key)

    def added: Vector[Line] = read.lines.indices.toVector.flatMap(news.get)

    def changed: Vector[(Line, Line)] =
      own.zip(now).collect { case (before, Some(line)) => before -> line }

    def gone: Vector[Line] = lacked.filterNot(others).map(own)

    def reworded: Vector[(Line, String)] =
      for
        at <- read.lines.indices.toVector
        of <- lineOf.get(at)
        if !ofRead(at).name.isOneWith(ofKept(of).name)
      yield own(of) -> KeptCell.line(read.lines(at).name)

    /** The lines kept with the budgeted sums that the workbook has of them. */
    def budgeted: Vector[(Line, BigDecimal)] =
      for
        at <- read.lines.indices.toVector
        of <- lineOf.get(at)
        sum <- read.lines(at).budgeted
      yield own(of) -> sum

    def changesNothing: Boolean = lines == own

    /** The lines in the order of the workbook, by which it is found again the next time; one that
      * the workbook lacks stays after the line that was before it.
      */
    def lines: Vector[Line] =
      val before =
        own.indices.scanLeft(Option.empty[Int])((last, of) => readOf.get(of).orElse(last))
      val lackedAfter = lacked.groupBy(before)
      def after(at: Option[Int]): Vector[Line] =
        lackedAfter.getOrElse(at, Vector.empty).flatMap(now)
      after(None) ++ read.lines.indices.flatMap(at =>
        lineOf.get(at).flatMap(now).orElse(news.get(at)) ++ after(Some(at))
      )

    /** What the line read `at` this position, kept as `of`, stands under: as before, where only
      * headings that the workbook lacks are between it and its parent there.
      */
    private def under(at: Int, of: Int): Option[LineKey] =
      val parent = read.lines(at).under.map(keys)
      @tailrec def isUnder(above: Option[LineKey]): Boolean =
        above.flatMap(positions.get) match
          case Some(one) if !readOf.contains(one) => others(one) && isUnder(own(one).under)
          case _                                  => above == parent
      if isUnder(own(of).under) then own(of).under else parent

  /** Whether a line that the workbook lacks is still another's. */
  private def isOfOthers(of: Int): Boolean =
    cleared(own(of)).hasSum || !isOf(own(of).from.name, fills)

  private def isOwn(line: Line): Boolean = line.fund == fund && line.year == year

  /** The lines of the file with these in the place of the fund's and year's own. */
  private def among(lines: Vector[Line]): Vector[Line] =
    val (before, rest) = kept.span(!isOwn(_))
    before ++ lines ++ rest.filterNot(isOwn)

  private def givenBy(budgeted: Option[BigDecimal], spent: Option[BigDecimal]): Given =
    if fills != Fills.Reported || hasOneColumn then Given(budgeted, None)
    else Given(spent, budgeted.filter(_ => fillsGranted))

  /** `line` with the sums that the workbook knows, each with its source where it is another. */
  private def withGiven(line: Line, by: Given): Line =
    val bare = if fills == Fills.Granted then withoutReports(line) else line
    val known = by.sum
      .filterNot(bare.sum(fills).contains)
      .fold(bare)(sum => bare.withSum(fills, Some(sum), Some(source)))
    if !fillsGranted || by.granted == known.granted then known
    else known.withSum(Fills.Granted, by.granted, by.granted.map(_ => source))

  /** `line` without a granted sum that a report gave. */
  private def withoutReports(line: Line): Line =
    if line.from.granted.exists(isOf(_, Fills.Reported)) then
      line.withSum(Fills.Granted, None, None)
    else line

  /** A line kept with what the line read `at` this position tells of it. */
  private def filled(at: Int, line: Line): Line =
    val by = read.lines(at)
    val number = ofRead(at).number
    val spelt =
      if !isOf(line.from.name, fills) then line.copy(number = line.number.orElse(number))
      else
        val name = KeptCell.line(by.name)
        val from = if name == line.name then line.from.name else source
        line.copy(
          name = name,
          number = number.orElse(line.number),
          from = line.from.copy(name = from)
        )
    withGiven(spelt.copy(note = line.note.orElse(written(by.note))), sums(at))

  /** A line that the workbook lacks, without the sums that one of its sort gave. */
  private def cleared(line: Line): Line =
    val bare =
      if line.source(fills).exists(isOf(_, fills)) then line.withSum(fills, None, None) else line
    if fills == Fills.Requested then bare else withoutReports(bare)

  /** The lines of the year before by those of this workbook, by names and order alone: a number may
    * be another line's by now.
    */
  private lazy val yearBefore: Map[Int, Line] =
    val before = kept.filter(line =>
      line.fund == fund && year.exists(now => line.year.contains(now - 1)) && !line.isTotal
    )
    def unnumbered(lines: Vector[Named]) = lines.map(_.copy(number = None))
    LineMatcher(
      unnumbered(ofRead),
      unnumbered(namedKept(before)),
      sameSums = Vector.empty,
      isReworded = (_, _) => false
    ).matches.map((at, of) => at -> before(of))

  /** The line read `at` this position as a new one, where `keys` are those of all lines read. */
  private def newLine(at: Int, keys: Vector[LineKey]): Line =
    val by = read.lines(at)
    val before = yearBefore.get(at)
    withGiven(
      blank(keys(at), KeptCell.line(by.name)).copy(
        under = by.under.map(keys),
        number = ofRead(at).number,
        of = before.fold(LineOf.Nothing)(_.of),
        activity = before.flatMap(_.activity),
        note = written(by.note)
      ),
      sums(at)
    )

  private def blank(key: LineKey, name: String): Line = Line(
    fund = fund,
    year = year,
    key = key,
    under = None,
    number = None,
    name = name,
    requested = None,
    granted = None,
    reported = None,
    of = LineOf.Nothing,
    activity = None,
    note = None,
    from = Origins(source, None, None, None)
  )

  /** The workbook's own total; one kept stays where the workbook tells none. */
  private def totalLine: Option[Line] =
    val by = givenBy(read.budgeted, read.spent)
    ownTotal.headOption match
      case Some(line) =>
        val granted = by.granted.orElse(line.granted)
        Some(withEarlier(line, withGiven(line, by.copy(granted = granted))))
      case None =>
        Option.when(by.sum.isDefined || by.granted.isDefined)(
          withGiven(blank(LineKey.Total, TotalName), by)
        )

  /** A grant may be asked for twice, for all its years and again for one: the note of the total
    * keeps what was asked for before, each sum once.
    */
  private def withEarlier(before: Line, now: Line): Line =
    if before.requested.forall(now.requested.contains) then now
    else
      val notes = now.note.fold(Vector.empty)(_.split(BetweenNotes).toVector)
      val asked = before.requested.map(sum => Before + sum.bigDecimal.toPlainString)
      val present = now.requested.map(sum => Before + sum.bigDecimal.toPlainString)
      val all = (notes ++ asked).distinct.filterNot(present.contains)
      now.copy(note = Option.when(all.nonEmpty)(all.mkString(BetweenNotes)))
