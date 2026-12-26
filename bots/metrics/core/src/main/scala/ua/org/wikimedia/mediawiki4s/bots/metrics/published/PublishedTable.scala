package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import java.nio.file.Path

import ua.org.wikimedia.mediawiki4s.bots.metrics.{Checked, InputFile, Metric, TargetMetric}
import ua.org.wikimedia.mediawiki4s.tables.{Column, Columns, ReadError, Record, Tsv}

/** A cell of a sheet, by the name of its tab. */
private[published] final case class TabCell(tab: String, at: CellRef)

/** A figure, by its [[PublishedTable.id]], that one of two readings lacks or that is another. */
final case class FigureChange(
    id: String,
    before: Option[PublishedFigure],
    now: Option[PublishedFigure]
)

/** What two readings differ in: `others` counts the figures that are the same and stand elsewhere,
  * or have another comment or formula.
  */
final case class PublishedChanges(figures: Vector[FigureChange], others: Int):
  def isEmpty: Boolean = figures.isEmpty && others == 0

/** The TSV file of a year's published figures, `published-{year}.tsv`, a row for each. A person may
  * edit it, or fill it in for a report that no form reads. Its header must have every column, so
  * that a misspelt one is not read as empty.
  */
object PublishedTable:

  import InputFile.{cell, filled, problem}

  private val PartColumn = "part"
  private val LevelColumn = "level"
  private val NameColumn = "name"
  private val DirectionColumn = "direction"
  private val MetricColumnName = "metric"
  private val FigureColumn = "figure"
  private val PlaceColumn = "place"
  private val CommentColumn = "comment"
  private val SumsColumn = "sums"
  private val TimesColumn = "times"

  private[metrics] def word(part: Part): String = part match
    case Part.Result => "result"
    case Part.Target => "target"

  private[metrics] def word(level: Level): String = level match
    case Level.Year      => "year"
    case Level.Direction => "direction"
    case Level.Programme => "programme"
    case Level.Rows      => "rows"

  private val Parts: Map[String, Part] = Part.values.map(part => word(part) -> part).toMap
  private val Levels: Map[String, Level] = Level.values.map(level => word(level) -> level).toMap

  private def text(name: String)(of: PublishedFigure => String): Column[PublishedFigure] =
    Column.text(name)(figure => KeptCell.written(of(figure)))

  private val Written = Columns[PublishedFigure](
    text(PartColumn)(figure => word(figure.part)),
    text(LevelColumn)(figure => word(figure.level)),
    text(NameColumn)(_.name),
    text(DirectionColumn)(_.direction.getOrElse("")),
    text(MetricColumnName)(_.metric),
    Column.long(FigureColumn)(_.figure),
    text(PlaceColumn)(_.place),
    text(CommentColumn)(_.comment.getOrElse("")),
    text(SumsColumn)(_.sum.fold("")(SumText.names)),
    text(TimesColumn)(_.sum.fold("")(SumText.scale))
  )

  /** The columns of the file. */
  val Header: Vector[String] = Written.headers

  /** The file's text. A comment stands on one line, a tab or a line break in it a space. */
  def write(figures: Vector[PublishedFigure]): String = Tsv.text(Written, figures)

  /** The figures of `file` in its order, or every problem of it. The messages quote no cell. */
  def read(file: Path): Checked[Vector[PublishedFigure]] =
    of(InputFile.kept(file, Header, Vector.empty, "the published figures cannot be read"))

  /** As the other, of the `bytes` that `file` held when they were read. */
  def read(file: Path, bytes: Array[Byte]): Checked[Vector[PublishedFigure]] =
    of(InputFile.kept(file, bytes, Header, Vector.empty))

  private def of(kept: Checked[InputFile.Kept]): Checked[Vector[PublishedFigure]] =
    kept.flatMap { kept =>
      val rows = kept.records.map(record => record -> figure(record))
      val figures = rows.flatMap((record, read) => read.toOption.map(record -> _))
      val problems =
        kept.problems ++ rows.flatMap((_, read) => read.left.getOrElse(Vector.empty)) ++
          givenAgain(figures)
      Either.cond(problems.isEmpty, figures.map((_, figure) => figure), problems.sortBy(_.line))
    }

  /** What tells the figure from every other of its table, the same in each reading of the report
    * where it stands in the same tab.
    */
  def id(figure: PublishedFigure): String =
    val of = key(figure)
    Vector(
      word(of.part),
      word(of.level),
      of.name,
      of.direction.getOrElse(""),
      of.metric,
      of.source
    ).map(_.replace("\\", "\\\\").replace("|", "\\|")).mkString("|")

  /** What a later reading has otherwise than an earlier one: the figures `now` that are new or
    * another, in their order, then those that are gone.
    */
  def changes(before: Vector[PublishedFigure], now: Vector[PublishedFigure]): PublishedChanges =
    val earlier = before.map(figure => id(figure) -> figure).toMap
    val later = now.map(id).toSet
    val (same, others) = now
      .map(figure => FigureChange(id(figure), earlier.get(id(figure)), Some(figure)))
      .partition(change => change.before.map(_.figure) == change.now.map(_.figure))
    val gone = before
      .filterNot(figure => later(id(figure)))
      .map(figure => FigureChange(id(figure), Some(figure), None))
    PublishedChanges(
      others ++ gone,
      same.count(change => write(change.before.toVector) != write(change.now.toVector))
    )

  private def figure(record: Record): Checked[PublishedFigure] =
    val part = oneOf(record, PartColumn, Parts)
    val level = oneOf(record, LevelColumn, Levels)
    val name = level.fold(_ => Right(""), named(record, _))
    val direction = level.fold(_ => Right(None), directionOf(record, _))
    val metric = metricOf(record)
    val number = PublishedText.figure(cell(record, FigureColumn)) match
      case CellFigure.Whole(figure) => Right(figure)
      case _ => Left(problem(record, FigureColumn, "figure is a whole number, as in 1200"))
    val sum = sumOf(record)
    (part, level, name, direction, metric, number, sum) match
      case (Right(p), Right(l), Right(of), Right(in), Right(id), Right(figure), Right(made)) =>
        val comment = Some(cell(record, CommentColumn)).filter(_.nonEmpty)
        val place = cell(record, PlaceColumn)
        Right(PublishedFigure(p, l, of, in, id, figure, place, comment, made))
      case _ =>
        val read = Vector(part, level, name, direction, metric, number, sum)
        Left(read.flatMap(_.left.toOption))

  private def oneOf[A](
      record: Record,
      column: String,
      words: Map[String, A]
  ): Either[ReadError, A] =
    words
      .get(cell(record, column))
      .toRight(problem(record, column, s"$column is ${words.keys.toVector.sorted.mkString(", ")}"))

  private def named(record: Record, level: Level): Either[ReadError, String] =
    if level == Level.Year then ofYear(record, NameColumn).map(_ => "")
    else filled(record, NameColumn)

  private def directionOf(record: Record, level: Level): Either[ReadError, Option[String]] =
    if level == Level.Year then ofYear(record, DirectionColumn).map(_ => None)
    else Right(Some(cell(record, DirectionColumn)).filter(_.nonEmpty))

  private def ofYear(record: Record, column: String): Either[ReadError, Unit] =
    Either.cond(
      cell(record, column).isEmpty,
      (),
      problem(record, column, s"a figure of the year has no $column: leave it empty")
    )

  private val Projects: Vector[String] = FundTable.ProjectOf.values.toVector.distinct.sorted

  /** The id of a metric that the bot knows, or of a project's pages created and improved together;
    * a project must be one that the forms know, so that a misspelt one is told.
    */
  private def metricOf(record: Record): Either[ReadError, String] =
    def refused(message: String) = problem(record, MetricColumnName, message)
    val id = cell(record, MetricColumnName)
    val project = Some(id.indexOf(':')).filter(_ >= 0).map(at => id.drop(at + 1))
    val isMetric = TargetMetric.of(id).exists {
      case TargetMetric.Counted(Metric.Other(_)) => false
      case _                                     => true
    }
    if !isMetric then
      Left(
        refused(
          "metric is not a metric's id, as in files, pages_created:wikipedia or pages:wikipedia"
        )
      )
    else if !project.forall(Projects.contains) then
      Left(refused(s"the project of the metric is not one of ${Projects.mkString(", ")}"))
    else Right(id)

  /** `None` when both cells are empty. A coefficient of unknown rows would tell nothing. */
  private def sumOf(record: Record): Either[ReadError, Option[PublishedSum]] =
    val names = SumText
      .readNames(cell(record, SumsColumn))
      .toRight(problem(record, SumsColumn, "sums has a - without a name after it"))
    val scale = SumText
      .readScale(cell(record, TimesColumn))
      .toRight(
        problem(
          record,
          TimesColumn,
          "times is a coefficient with a point and what the sum is rounded to, as in 0.9 to 10, " +
            "or one of them, as in 0.9 or to 10"
        )
      )
    for
      (rows, without) <- names
      (times, to) <- scale
      isKnown = rows.nonEmpty || without.nonEmpty
      _ <- Either.cond(
        isKnown || times.isEmpty && to.isEmpty,
        (),
        problem(record, SumsColumn, "times without sums: name the rows, or leave both empty")
      )
    yield Option.when(isKnown)(PublishedSum(rows, without, times, to))

  /** What tells one figure from another. Names are compared as [[ProgrammeSheet]] tells its rows
    * apart, so that what it reads is never refused here.
    */
  private final case class Key(
      part: Part,
      level: Level,
      name: String,
      direction: Option[String],
      metric: String,
      source: String
  )

  private def key(figure: PublishedFigure): Key = Key(
    figure.part,
    figure.level,
    PublishedText.name(figure.name),
    // A direction's own total may name it again.
    figure.direction.filter(_ => figure.level == Level.Programme).map(PublishedText.name),
    figure.metric,
    source(figure)
  )

  /** The tab that a figure stands in, or nothing for a page. A page and a sheet may both have a
    * figure of one metric. A programme whose direction is not known is told by its cell, since one
    * name may stand in two directions.
    */
  private def source(figure: PublishedFigure): String =
    cellOf(figure).fold("")(cell =>
      if figure.level == Level.Programme && figure.direction.isEmpty then
        s"${cell.tab}!${cell.at.text}"
      else cell.tab
    )

  /** The cell that a figure was read in; `None` where its place is no cell. */
  private[published] def cellOf(figure: PublishedFigure): Option[TabCell] = cellAt(figure.place)

  /** The cell that a place names, `None` for any other place. */
  private[published] def cellAt(place: String): Option[TabCell] =
    val (tab, cell) = place.splitAt(place.lastIndexOf('!'))
    CellRef.read(cell.stripPrefix("!")).filter(_ => tab.nonEmpty).map(TabCell(tab, _))

  private def givenAgain(rows: Vector[(Record, PublishedFigure)]): Vector[ReadError] =
    for
      same <- rows.groupMap((_, figure) => key(figure))((record, _) => record).values.toVector
      later <- same.drop(1)
    yield problem(
      later,
      FigureColumn,
      s"this figure is given on line ${same.head.line.toString} too"
    )
