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

  private val Origins =
    Map(
      "service" -> StatementOrigin.Service,
      "dump" -> StatementOrigin.Dump(true),
      "cut-dump" -> StatementOrigin.Dump(false)
    )

  private val End = "end"
  private val Tab = "\t"

  def write(statements: Statements, file: Path): Unit =
    Files.createDirectories(file.toAbsolutePath.getParent): Unit
    Replacement.whole(file)(part => Using.resource(writer(part))(written(statements, _)))

  private def writer(file: Path): BufferedWriter =
    BufferedWriter(
      OutputStreamWriter(GZIPOutputStream(Files.newOutputStream(file, CREATE_NEW, WRITE)), UTF_8)
    )

  private def written(statements: Statements, out: BufferedWriter): Unit =
    def line(cells: String*): Unit =
      out.write(cells.mkString(Tab))
      out.write('\n')
    val sets = statements.fetched.map(set => s"${set.property.text} ${word(set.scope)}")
    val origin = Origins.collect { case (word, at) if at == statements.origin => word }
    line(Vector(Magic, Version, statements.wiki, statements.date.toString) ++ origin ++ sets*)
    val rows = statements.rows.foldLeft(0L) { case (count, (property, item, value)) =>
      line(property.text, item.text, value.text)
      count + 1
    }
    line(End, rows.toString)

  private def word(scope: Scope): String = scope match
    case Scope.Whole       => OfWhole
    case Scope.PagesOf(_)  => OfPages
    case Scope.TopicsOf(_) => OfTopics

  private def set(wiki: String, cell: String): Option[Wanted] =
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

  /** One reading of the file named `file`, which knows the line it is at. */
  private final class Reading(file: String):

    // The number of the line last asked for, from 1; an error tells it.
    private var line = 0L // scalafix:ok DisableSyntax.var

    def error[A](message: String): Either[ReadError, A] = failure(None, message)

    private def failure[A](column: Option[String], message: String): Either[ReadError, A] =
      Left(ReadError(file, Some(line).filter(_ > 0), column, message))

    private def next(in: BufferedReader): Option[Vector[String]] =
      line += 1
      Option(in.readLine()).map(_.split(Tab, -1).toVector)

    def statements(in: BufferedReader): Either[ReadError, Statements] =
      next(in) match
        case Some(Magic +: Version +: wiki +: date +: origin +: sets) =>
          for
            known <- Origins
              .get(origin)
              .fold(error[StatementOrigin]("not a source of statements"))(Right(_))
            made <- builder(wiki, date, known, sets)
            read <- rows(in, made, 0)
          yield read
        case Some(Magic +: OfService +: wiki +: date +: sets) =>
          builder(wiki, date, StatementOrigin.Service, sets).flatMap(rows(in, _, 0))
        case Some(Magic +: Unnamed +: _) =>
          error(s"a statements file of version $Unnamed, which does not name its wiki")
        case _ => error(s"not a statements file of version $Version")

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

    /** The lines from the first statement on, `read` statements having been added to `builder`. */
    @tailrec
    private def rows(
        in: BufferedReader,
        builder: Statements.Builder,
        read: Long
    ): Either[ReadError, Statements] =
      next(in) match
        case None                                          => error("no end line")
        case Some(cells) if cells.headOption.contains(End) => end(in, cells, builder, read)
        case Some(Vector(property, item, value))           =>
          statement(builder, property, item, value) match
            case Left(refused) => Left(refused)
            case Right(())     => rows(in, builder, read + 1)
        case Some(_) => error("not three cells")

    private def statement(
        builder: Statements.Builder,
        property: String,
        item: String,
        value: String
    ): Either[ReadError, Unit] =
      for
        parsed <- Property
          .parse(property)
          .fold(failure[Property](Some("property"), "not a property"))(Right(_))
        subject <- itemOf("item", item)
        target <- itemOf("value", value)
      yield builder.add(parsed, subject, target)

    private def itemOf(column: String, text: String): Either[ReadError, ItemId] =
      ItemId
        .parse(text)
        .filter(Statements.holds)
        .fold(failure[ItemId](Some(column), "not an item"))(Right(_))

    private def end(
        in: BufferedReader,
        cells: Vector[String],
        builder: Statements.Builder,
        read: Long
    ): Either[ReadError, Statements] =
      if cells != Vector(End, read.toString) then
        error(s"the end line does not count ${read.toString} rows")
      // Reading on also has the gzip stream check the file's checksum.
      else if next(in).isDefined then error("a line after the end line")
      else Right(builder.result())
