package ua.org.wikimedia.mediawiki4s.bots.topics.facts

import java.io.{BufferedReader, BufferedWriter, EOFException, InputStreamReader, OutputStreamWriter}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.StandardOpenOption.{CREATE_NEW, WRITE}
import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.util.zip.{GZIPInputStream, GZIPOutputStream, ZipException}

import scala.annotation.tailrec
import scala.util.{Try, Using}

import ua.org.wikimedia.mediawiki4s.dumps.categories.ItemId
import ua.org.wikimedia.mediawiki4s.tables.ReadError

/** The file [[Statements]] are kept in, gzip TSV:
  *
  * {{{
  * mediawiki4s-statements	3	{wiki}	{date}	{origin}	{property} {scope}	…
  * {property}	{item}	{value}
  * end	{rows}
  * }}}
  *
  * with `service`, `dump` or `cut-dump` for the origin ([[StatementOrigin]]; version 2 had none,
  * and was always the service's), and a cell in the first line for each set that was fetched, its
  * scope `whole`, `pages` or `topics` ([[Scope]]), then a line per statement, `P31`, `Q42` and `Q5`
  * as Wikidata writes them, sorted by property, item and value, so that the same statements give
  * the same bytes (the gzip header holds no time). The last line counts the lines between the first
  * and itself, so a file cut short is noticed.
  */
private[topics] object StatementsFile:

  private val Magic = "mediawiki4s-statements"

  /** Raised when the layout changes. */
  private val Version = "3"

  /** The version whose first line told no origin: the service's. */
  private val OfService = "2"

  /** The version whose first line held the date alone. */
  private val Unnamed = "1"

  private val OfWhole = "whole"
  private val OfPages = "pages"
  private val OfTopics = "topics"

  private val Service = "service"
  private val OfDump = "dump"
  private val OfCutDump = "cut-dump"

  private val End = "end"
  private val Tab = "\t"

  def write(statements: Statements, file: Path): Unit = write(statements, file, _ => ())

  /** Writes the file and gives what `about` says of it, asked before it takes its place, where
    * another process may replace it at once.
    */
  def write[A](statements: Statements, file: Path, about: Path => A): A =
    Files.createDirectories(file.toAbsolutePath.getParent): Unit
    Replacement.whole(file) { part =>
      Using.resource(writer(part))(written(statements, _))
      about(part)
    }

  private def writer(file: Path): BufferedWriter =
    BufferedWriter(
      OutputStreamWriter(GZIPOutputStream(Files.newOutputStream(file, CREATE_NEW, WRITE)), UTF_8)
    )

  private def written(statements: Statements, out: BufferedWriter): Unit =
    def line(cells: String*): Unit =
      out.write(cells.mkString(Tab))
      out.write('\n')
    val sets = statements.fetched.map(cell)
    val origin = cell(statements.origin)
    line(Vector(Magic, Version, statements.wiki, statements.date.toString, origin) ++ sets*)
    val rows = statements.rows.foldLeft(0L) { case (count, (property, item, value)) =>
      line(property.text, item.text, value.text)
      count + 1
    }
    line(End, rows.toString)

  /** How the first line names an origin. */
  def cell(origin: StatementOrigin): String = origin match
    case StatementOrigin.Service     => Service
    case StatementOrigin.Dump(true)  => OfDump
    case StatementOrigin.Dump(false) => OfCutDump

  /** The origin that a cell of the first line names. */
  def origin(cell: String): Option[StatementOrigin] = cell match
    case Service   => Some(StatementOrigin.Service)
    case OfDump    => Some(StatementOrigin.Dump(true))
    case OfCutDump => Some(StatementOrigin.Dump(false))
    case _         => None

  /** How the first line names a set. */
  def cell(set: Wanted): String = s"${set.property.text} ${word(set.scope)}"

  private def word(scope: Scope): String = scope match
    case Scope.Whole       => OfWhole
    case Scope.PagesOf(_)  => OfPages
    case Scope.TopicsOf(_) => OfTopics

  /** The set of `wiki` that a cell of the first line names. */
  def set(wiki: String, cell: String): Option[Wanted] =
    cell.split(" ", -1) match
      case Array(property, scope) =>
        for
          parsed <- Property.parse(property)
          within <- scope match
            case OfWhole  => Some(Scope.Whole)
            case OfPages  => Some(Scope.PagesOf(wiki))
            case OfTopics => Some(Scope.TopicsOf(wiki))
            case _        => None
        yield Wanted(parsed, within)
      case _ => None

  def read(file: Path): Either[ReadError, Statements] =
    Using.resource(Files.newInputStream(file)) { stored =>
      val reading = Reading(file.toString)
      // The gzip stream reads its header when it is made, so a file that is not gzip fails here.
      try
        Using.resource(GZIPInputStream(stored)) { unpacked =>
          reading.statements(BufferedReader(InputStreamReader(unpacked, UTF_8)))
        }
      catch case _: ZipException | _: EOFException => reading.error("the file is cut or corrupt")
    }

  /** How many lines are read before they are taken apart, and how many of them a thread takes. */
  private val ReadLines = 1 << 19
  private val BatchLines = 1 << 15

  private final case class Statement(property: Property, item: ItemId, value: ItemId)

  /** What a batch of lines holds: its statements, up to the first line that is none, and that line,
    * its number and its cells.
    */
  private final case class Batch(statements: Vector[Statement], other: Option[Other])

  private final case class Other(line: Long, cells: Vector[String])

  /** One reading of the file named `file`, which knows the line it is at. */
  private final class Reading(file: String):

    // The number of the line last read, from 1; an error tells it.
    private var line = 0L // scalafix:ok DisableSyntax.var

    def error[A](message: String): Either[ReadError, A] = failure(line, None, message)

    private def failure[A](
        at: Long,
        column: Option[String],
        message: String
    ): Either[ReadError, A] =
      Left(ReadError(file, Some(at).filter(_ > 0), column, message))

    def statements(in: BufferedReader): Either[ReadError, Statements] =
      line += 1
      Option(in.readLine()).map(cells) match
        case Some(Magic +: Version +: wiki +: date +: from +: sets) =>
          for
            known <- origin(from)
              .fold(error[StatementOrigin]("not a source of statements"))(Right(_))
            made <- builder(wiki, date, known, sets)
            read <- rows(in, made, 0)
          yield read
        case Some(Magic +: OfService +: wiki +: date +: sets) =>
          builder(wiki, date, StatementOrigin.Service, sets).flatMap(rows(in, _, 0))
        case Some(Magic +: Unnamed +: _) =>
          error(s"a statements file of version $Unnamed, which does not name its wiki")
        case _ => error(s"not a statements file of version $Version")

    private def cells(text: String): Vector[String] = text.split(Tab, -1).toVector

    private def builder(
        wiki: String,
        date: String,
        origin: StatementOrigin,
        sets: Vector[String]
    ): Either[ReadError, Statements.Builder] =
      val fetched = sets.flatMap(set(wiki, _))
      for
        _ <- if StatementSource.isWiki(wiki) then Right(()) else error("not a wiki")
        day <- Try(LocalDate.parse(date)).toOption.fold(error[LocalDate]("not a date"))(Right(_))
        _ <-
          if fetched.length == sets.length then Right(())
          else error("not a property and its scope")
      yield Statements.builder(wiki, day, fetched, origin)

    /** The lines from the first statement on, `read` statements having been added to `builder`.
      * Several batches are read, then taken apart at once: that is most of the work.
      */
    @tailrec
    private def rows(
        in: BufferedReader,
        builder: Statements.Builder,
        read: Long
    ): Either[ReadError, Statements] =
      val before = line
      val lines = next(in, ReadLines)
      line += lines.size
      val starts = lines.indices.by(BatchLines).toVector
      val batches = AtOnce(starts)(from => batch(lines, from, before + 1))
      val until = batches.indexWhere(_.other.isDefined)
      val whole = if until < 0 then batches else batches.take(until + 1)
      whole.foreach(_.statements.foreach(of => builder.add(of.property, of.item, of.value)))
      val count = read + whole.map(_.statements.size.toLong).sum
      whole.lastOption.flatMap(_.other) match
        case Some(other)           => end(in, other, builder, count)
        case None if lines.isEmpty =>
          line += 1
          error("no end line")
        case None => rows(in, builder, count)

    private def next(in: BufferedReader, count: Int): Array[String] =
      Iterator.continually(in.readLine()).takeWhile(Option(_).isDefined).take(count).toArray

    /** The batch of `lines` that starts at `from`; the first of the lines has the number `first`.
      */
    private def batch(lines: Array[String], from: Int, first: Long): Batch =
      val held = Vector.newBuilder[Statement]
      val until = math.min(from + BatchLines, lines.length)
      @tailrec def next(at: Int): Option[Other] =
        if at == until then None
        else
          statement(lines(at)) match
            case Some(found) =>
              held += found
              next(at + 1)
            case None => Some(Other(first + at, cells(lines(at))))
      val other = next(from)
      Batch(held.result(), other)

    /** The statement of a line, `None` when it holds none. */
    private def statement(text: String): Option[Statement] =
      text.split(Tab, -1) match
        case Array(property, item, value) =>
          for
            parsed <- Property.parse(property)
            subject <- itemOf(item)
            target <- itemOf(value)
          yield Statement(parsed, subject, target)
        case _ => None

    private def itemOf(text: String): Option[ItemId] = ItemId.parse(text).filter(Statements.holds)

    /** What a line that holds no statement ends the reading with: the statements when it is the
      * last line and counts them, else why it is wrong.
      */
    private def end(
        in: BufferedReader,
        other: Other,
        builder: Statements.Builder,
        read: Long
    ): Either[ReadError, Statements] =
      def wrong(column: String, message: String) = failure(other.line, Some(column), message)
      other.cells match
        case End +: count =>
          if count != Vector(read.toString) then
            failure(other.line, None, s"the end line does not count ${read.toString} rows")
          // Reading on also has the gzip stream check the file's checksum.
          else if other.line < line || Option(in.readLine()).isDefined then
            failure(other.line + 1, None, "a line after the end line")
          else Right(builder.result())
        case Vector(property, item, _) =>
          if Property.parse(property).isEmpty then wrong("property", "not a property")
          else if itemOf(item).isEmpty then wrong("item", "not an item")
          else wrong("value", "not an item")
        case _ => failure(other.line, None, "not three cells")
