package ua.org.wikimedia.mediawiki4s.bots.topics

import java.io.{BufferedReader, BufferedWriter, EOFException, InputStreamReader, OutputStreamWriter}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.StandardCopyOption.{ATOMIC_MOVE, REPLACE_EXISTING}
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
  * mediawiki4s-statements	1	{date}
  * {property}	{item}	{value}
  * end	{rows}
  * }}}
  *
  * with a line per statement, `P31`, `Q42` and `Q5` as Wikidata writes them, sorted by property,
  * item and value, so that the same statements give the same bytes (the gzip header holds no time).
  * The last line counts the lines between the first and itself, so a file cut short is noticed.
  */
private[topics] object StatementsFile:

  private val Magic = "mediawiki4s-statements"

  /** Raised when the layout changes. */
  private val Version = "1"

  private val End = "end"
  private val Tab = "\t"

  private val PartialPrefix = ".mediawiki4s-"
  private val PartialSuffix = ".part"

  def write(statements: Statements, file: Path): Unit =
    val folder = file.toAbsolutePath.getParent
    Files.createDirectories(folder): Unit
    val partial = Files.createTempFile(folder, PartialPrefix, PartialSuffix)
    try
      Using.resource(writer(partial))(written(statements, _))
      Files.move(partial, file, ATOMIC_MOVE, REPLACE_EXISTING): Unit
    finally Files.deleteIfExists(partial): Unit

  private def writer(file: Path): BufferedWriter =
    BufferedWriter(OutputStreamWriter(GZIPOutputStream(Files.newOutputStream(file)), UTF_8))

  private def written(statements: Statements, out: BufferedWriter): Unit =
    def line(cells: String*): Unit =
      out.write(cells.mkString(Tab))
      out.write('\n')
    line(Magic, Version, statements.date.toString)
    val rows = statements.rows.foldLeft(0L) { case (count, (property, item, value)) =>
      line(property.text, item.text, value.text)
      count + 1
    }
    line(End, rows.toString)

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
        case Some(Vector(Magic, Version, date)) =>
          Try(LocalDate.parse(date)).toOption
            .fold(error[Statements]("not a date"))(day => rows(in, Statements.builder(day), 0))
        case _ => error(s"not a statements file of version $Version")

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
