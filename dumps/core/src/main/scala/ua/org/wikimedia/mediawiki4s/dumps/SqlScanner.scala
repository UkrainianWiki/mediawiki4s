package ua.org.wikimedia.mediawiki4s.dumps

import java.io.{ByteArrayInputStream, ByteArrayOutputStream, InputStream, SequenceInputStream}
import java.lang.Byte.toUnsignedInt
import java.lang.Math.{min, multiplyExact, negateExact, subtractExact}
import java.nio.charset.StandardCharsets.{US_ASCII, UTF_8}
import java.util.Objects.checkIndex
import java.util.{Arrays, NoSuchElementException}

import scala.annotation.tailrec

/** The values of the current row, by position; valid until the next row. */
private[mediawiki4s] trait RowView:

  /** How many values the row has; 0 when there is no row. */
  def size: Int

  def isNull(index: Int): Boolean

  /** A whole number, read from its digits; a `NumberFormatException` when the value is not one that
    * a `Long` holds, `NULL` included. Its message does not hold the value.
    */
  def long(index: Int): Long

  /** The value as text, its escapes read; bytes that are not UTF-8 become replacement characters. A
    * `NULL` has no text: a `NoSuchElementException`.
    */
  def text(index: Int): String

  /** A copy of the value's bytes, its escapes read. A `NULL` has none: a `NoSuchElementException`.
    */
  def bytes(index: Int): Array[Byte]

  /** Whether the value's bytes, its escapes read, are those of `value`; the row's are not copied. A
    * `NULL` has none: a `NoSuchElementException`.
    */
  def holds(index: Int, value: Array[Byte]): Boolean

/** Reads the rows of one table from a MySQL or MariaDB dump (`mysqldump`) as bytes. It is itself
  * the view of its current row: it finds where each value starts and ends, and decodes a value only
  * when it is asked for, so a row makes no objects.
  *
  * It reads the statements of the dump one after another: the table's `CREATE TABLE` gives the
  * columns, its `INSERT` statements the rows, and other statements and comments are passed over
  * whole. Text that does not read so, or that ends inside a statement, fails with
  * [[DumpError.Damaged]], naming `source` and never a row's values; a failed read of `in` is passed
  * on as it is. After a failure the scanner is of no more use.
  *
  * @param source
  *   how a failure names the text: the table, after the file when it is known
  * @param read
  *   the array for what is read, which is then the scanner's own
  * @param filled
  *   how many bytes it already holds
  * @param from
  *   where in the dump the text starts
  * @param known
  *   the columns, when the text starts after the `CREATE TABLE`
  */
private[dumps] final class SqlScanner private (
    in: InputStream,
    table: String,
    source: String,
    read: Array[Byte],
    filled: Int,
    from: SqlScanner.Place,
    known: Vector[String]
) extends RowView:

  import SqlScanner.*

  def this(in: InputStream, table: String, bufferSize: Int) =
    this(
      in,
      table,
      TableReader.tableSource(table),
      new Array[Byte](bufferSize),
      0,
      SqlScanner.Place.Start,
      Vector.empty
    )

  /** A scanner whose failures name the text as `source`. */
  def this(in: InputStream, table: String, source: String) =
    this(
      in,
      table,
      source,
      new Array[Byte](SqlScanner.BufferSize),
      0,
      SqlScanner.Place.Start,
      Vector.empty
    )

  private val create = ascii(s"CREATE TABLE `$table`")
  private val insert = ascii(s"INSERT INTO `$table`")

  // The state of a hot loop, kept in fields rather than made anew for every row.
  // scalafix:off DisableSyntax.var

  /** What was read and not yet passed is at `pos` until `limit`. */
  private var buffer = read
  private var pos = 0
  private var limit = filled

  private var place = from

  private var names = known

  /** Where the current row starts in the buffer, which keeps it whole; `NoRow` between rows. */
  private var row = NoRow

  /** The row's values so far, and for each where it starts and ends, counted from `row`, and how it
    * is written.
    */
  private var count = 0
  private var starts = new Array[Int](names.size)
  private var ends = new Array[Int](names.size)
  private var forms = new Array[Byte](names.size)
  // scalafix:on DisableSyntax.var

  /** The table's columns in the order of its rows' values, read up to the end of its `CREATE TABLE`
    * on first use.
    */
  def columns: Vector[String] =
    if place == Place.Start then
      names = readColumns()
      starts = new Array[Int](names.size)
      ends = new Array[Int](names.size)
      forms = new Array[Byte](names.size)
      place = Place.Statements
    names

  /** The text after the opening of the table's first `INSERT`, for [[Blocks]] to cut; `None` when
    * the table has no rows. The scanner is of no more use.
    */
  def afterOpening(): Option[InputStream] =
    columns: Unit
    Option.when(toInsert()) {
      SequenceInputStream(ByteArrayInputStream(buffer, pos, limit - pos), in)
    }

  /** Moves to the next row; `false` when there is none. */
  def next(): Boolean =
    val expected = columns.size
    count = 0
    row = NoRow
    if !toRow() then false
    else
      row = pos
      readValues()
      place = Place.AfterRow
      if count == expected then true
      else throw damaged(s"a row has ${count.toString} values, not ${expected.toString}")

  def size: Int = count

  def isNull(index: Int): Boolean = forms(checkIndex(index, count)) == Null

  def long(index: Int): Long =
    val from = row + starts(checkIndex(index, count))
    val until = row + ends(index)
    val negative = from < until && buffer(from) == '-'
    val first = if negative then from + 1 else from
    if forms(index) == Null || first == until then throw notWhole(index)
    try
      val below = negated(first, until, index)
      if negative then below else negateExact(below)
    catch case _: ArithmeticException => throw notWhole(index)

  def text(index: Int): String =
    val from = present(index)
    if forms(index) == Escaped then String(bytes(index), UTF_8)
    else String(buffer, from, row + ends(index) - from, UTF_8)

  def bytes(index: Int): Array[Byte] =
    val from = present(index)
    val until = row + ends(index)
    if forms(index) == Escaped then unescaped(from, until)
    else Arrays.copyOfRange(buffer, from, until)

  def holds(index: Int, value: Array[Byte]): Boolean =
    val from = present(index)
    val until = row + ends(index)
    if forms(index) == Escaped then holdsEscaped(from, until, value)
    else Arrays.equals(buffer, from, until, value, 0, value.length)

  private def holdsEscaped(from: Int, until: Int, value: Array[Byte]): Boolean =
    @tailrec
    def loop(at: Int, length: Int): Boolean =
      if at == until || length == value.length then at == until && length == value.length
      else if buffer(at) == '\\' then
        escapeOf(buffer(at + 1)) == value(length) && loop(at + EscapeLength, length + 1)
      else buffer(at) == value(length) && loop(at + 1, length + 1)
    loop(from, 0)

  /** Where a value that is not `NULL` starts in the buffer. */
  private def present(index: Int): Int =
    if isNull(index) then
      throw NoSuchElementException(s"value ${index.toString} of the row is NULL")
    row + starts(index)

  /** The number of these digits below zero, where a `Long` reaches one further than above it. */
  private def negated(from: Int, until: Int, index: Int): Long =
    @tailrec
    def loop(at: Int, value: Long): Long =
      if at == until then value
      else if !isDigit(buffer(at)) then throw notWhole(index)
      else loop(at + 1, subtractExact(multiplyExact(value, Radix), (buffer(at) - '0').toLong))
    loop(from, 0L)

  private def notWhole(index: Int) =
    NumberFormatException(s"value ${index.toString} of the row is not a whole number")

  private def unescaped(from: Int, until: Int): Array[Byte] =
    val read = new Array[Byte](until - from)
    @tailrec
    def loop(at: Int, length: Int): Int =
      if at == until then length
      else if buffer(at) == '\\' then
        read(length) = escapeOf(buffer(at + 1))
        loop(at + EscapeLength, length + 1)
      else
        read(length) = buffer(at)
        loop(at + 1, length + 1)
    Arrays.copyOf(read, loop(from, 0))

  private def damaged(what: String) = DumpError.Damaged(s"$source: $what")

  /** The failure for a byte that is not what the dump's form asks for, or for the end of the text.
    */
  private def unexpected(byte: Int, what: String) =
    damaged(if byte == End then EndsInside else what)

  // Statements

  /** Moves to the start of the next row; `false` when there is none. */
  @tailrec
  private def toRow(): Boolean = place match
    case Place.Start | Place.Statements =>
      if toInsert() then
        place = Place.BeforeRow
        toRow()
      else false
    case Place.BeforeRow =>
      skipSpace() match
        case '(' => true
        case c   => throw unexpected(c, "a row does not start with (")
    case Place.AfterRow =>
      skipSpace() match
        case ',' => place = Place.BeforeRow
        case ';' => place = Place.Statements
        case c   => throw unexpected(c, "rows are not separated by commas")
      pos += 1
      toRow()

  /** Passes the opening of the table's next `INSERT`; `false` at the end of the text. */
  @tailrec
  private def toInsert(): Boolean =
    if !toStatement() then false
    else if take(insert) then
      skipSpace(): Unit
      if take(Values) then true
      else throw damaged("an INSERT without VALUES after the table's name")
    else
      skipStatement()
      toInsert()

  @tailrec
  private def readColumns(): Vector[String] =
    if !toStatement() then throw damaged("no CREATE TABLE")
    else if take(create) then
      val c = skipSpace()
      if c != '(' then throw unexpected(c, "a CREATE TABLE without columns")
      pos += 1
      val defined = definitions(Vector.empty)
      skipStatement()
      defined
    else if take(insert) then throw damaged("no CREATE TABLE before its rows")
    else
      skipStatement()
      readColumns()

  /** The names of the columns among a `CREATE TABLE`'s definitions; those of keys and constraints
    * start with a word, a column's with its quoted name.
    */
  @tailrec
  private def definitions(done: Vector[String]): Vector[String] =
    val now =
      if skipSpace() != '`' then done
      else
        pos += 1
        done :+ name(ByteArrayOutputStream())
    if skipDefinition(0) then definitions(now) else now

  @tailrec
  private def name(read: ByteArrayOutputStream): String =
    val c = peek()
    if c == End then throw damaged(EndsInside)
    pos += 1
    if c == '`' then read.toString(UTF_8)
    else
      read.write(c)
      name(read)

  /** Passes over the rest of a definition and the comma or parenthesis that ends it; `true` when
    * another follows. `depth` counts the parentheses open inside it.
    */
  @tailrec
  private def skipDefinition(depth: Int): Boolean =
    val c = peek()
    if depth == 0 && (c == ',' || c == ')') then
      pos += 1
      c == ','
    else
      skipPart(c)
      skipDefinition(if c == '(' then depth + 1 else if c == ')' then depth - 1 else depth)

  /** Passes over spaces, comments and empty statements; `false` at the end of the text. */
  @tailrec
  private def toStatement(): Boolean =
    skipSpace() match
      case End => false
      case ';' =>
        pos += 1
        toStatement()
      case _ => if skipComment() then toStatement() else true

  /** Passes over the rest of a statement and its semicolon, or up to the opening of the table's
    * `INSERT` when that comes first, so that a statement that does not end hides no rows.
    */
  @tailrec
  private def skipStatement(): Unit =
    val c = peek()
    if c != 'I' || !startsWith(insert) then
      skipPart(c)
      if c != ';' then skipStatement()

  /** Passes over the next byte `c`, or the quoted text or the comment that it starts, so that what
    * is written inside one is not taken for a part of the statement.
    */
  private def skipPart(c: Int): Unit = c match
    case End        => throw damaged(EndsInside)
    case '\'' | '"' =>
      pos += 1
      skipQuoted(c)
    case '/' | '-' => if !skipComment() then pos += 1
    case _         => pos += 1

  @tailrec
  private def skipQuoted(quote: Int): Unit =
    val c = peek()
    if c == End then throw damaged(NotClosed)
    pos += 1
    if c == '\\' then
      if peek() == End then throw damaged(NotClosed)
      pos += 1
    if c != quote then skipQuoted(quote)

  /** Passes over a comment (a block comment, or two hyphens to the line's end) when one starts
    * here.
    */
  private def skipComment(): Boolean =
    if take(BlockComment) then
      skipBlockComment()
      true
    else if take(LineComment) then
      skipLine()
      true
    else false

  @tailrec
  private def skipBlockComment(): Unit =
    if !take(BlockCommentEnd) then
      if peek() == End then throw damaged("a comment is not closed")
      pos += 1
      skipBlockComment()

  @tailrec
  private def skipLine(): Unit =
    val c = peek()
    if c != End then
      pos += 1
      if c != '\n' then skipLine()

  // Rows

  /** Reads the values of the row that starts here, its parentheses included. */
  @tailrec
  private def readValues(): Unit =
    pos += 1 // the opening parenthesis, or the comma after a value
    readValue()
    skipSpace() match
      case ',' => readValues()
      case ')' => pos += 1
      case c   => throw unexpected(c, "a row's values are not separated by commas")

  private def readValue(): Unit =
    val c = skipSpace()
    if c == '\'' then readString()
    else if c == '-' || isDigit(c) then readNumber()
    else if c == 'N' then
      if !take(NullText) then throw damaged("a value is not NULL")
      keep(pos - row, pos - row, Null)
    else throw unexpected(c, "a value is neither a number, a string nor NULL")

  /** Keeps where a value is; one more than the table has columns is only counted. */
  private def keep(start: Int, end: Int, form: Byte): Unit =
    if count < starts.length then
      starts(count) = start
      ends(count) = end
      forms(count) = form
    count += 1

  private def readString(): Unit =
    pos += 1
    val start = pos - row
    val form = toQuote(Plain)
    keep(start, pos - row, form)
    pos += 1

  /** Moves to the quote that closes a string, and gives the string's form. */
  @tailrec
  private def toQuote(form: Byte): Byte =
    pos = quoteOrBackslash(buffer, pos, limit)
    val c = peek()
    if c == '\'' then form
    else if c == End then throw damaged(NotClosed)
    else if c == '\\' then
      pos += 1
      if peek() == End then throw damaged(NotClosed)
      pos += 1
      toQuote(Escaped)
    else toQuote(form) // the buffer was filled again, and the string goes on

  /** A number: its digits, a decimal point, and an exponent with its sign (`0.87`, `1.5e-7`), as
    * `mysqldump` writes a `double`.
    */
  private def readNumber(): Unit =
    val start = pos - row
    pos += 1
    toNumberEnd(false)
    keep(start, pos - row, Plain)

  /** `exponent` when the last byte was the `e` of an exponent, which a sign may follow. */
  @tailrec
  private def toNumberEnd(exponent: Boolean): Unit =
    val c = peek()
    val e = c == 'e' || c == 'E'
    if isDigit(c) || c == '.' || e || (exponent && (c == '+' || c == '-')) then
      pos += 1
      toNumberEnd(e)

  // Bytes

  /** The next byte, not passed; `End` at the end of the text. */
  private def peek(): Int =
    if pos < limit || fill() then toUnsignedInt(buffer(pos)) else End

  /** Passes over spaces and line breaks and gives the next byte, not passed. */
  @tailrec
  private def skipSpace(): Int =
    val c = peek()
    if isSpace(c) then
      pos += 1
      skipSpace()
    else c

  /** Whether `text` is next. */
  @tailrec
  private def startsWith(text: Array[Byte]): Boolean =
    if limit - pos >= text.length then
      Arrays.equals(buffer, pos, pos + text.length, text, 0, text.length)
    else fill() && startsWith(text)

  /** Passes over `text` when it is next. */
  private def take(text: Array[Byte]): Boolean =
    val next = startsWith(text)
    if next then pos += text.length
    next

  /** Reads more bytes after those the buffer has; `false` at the end of the text. A full buffer
    * first drops what was passed, but for the current row, and is made larger when that fills it.
    */
  @tailrec
  private def fill(): Boolean =
    if limit == buffer.length then makeRoom()
    in.read(buffer, limit, buffer.length - limit) match
      case End  => false
      case 0    => fill()
      case read =>
        limit += read
        true

  private def makeRoom(): Unit =
    val from = if row == NoRow then pos else row
    if from == 0 then
      if limit == LargestArray then throw damaged("a row is too long to read")
      buffer = Arrays.copyOf(buffer, min(limit.toLong + limit + 1, LargestArray).toInt)
    else
      System.arraycopy(buffer, from, buffer, 0, limit - from)
      pos -= from
      limit -= from
      if row != NoRow then row = 0

private[dumps] object SqlScanner:

  val BufferSize: Int = 1 << 20

  /** A scanner of one block of a dump, whose columns are known. A block that does not start as it
    * says, or that ends inside a statement, is [[DumpError.Damaged]]. The scanner takes the block's
    * array for its own.
    */
  def ofRows(
      block: Blocks.Block,
      table: String,
      columns: Vector[String],
      source: String
  ): SqlScanner =
    val from = if block.startsInRows then Place.BeforeRow else Place.Statements
    new SqlScanner(
      InputStream.nullInputStream(),
      table,
      source,
      block.bytes,
      block.length,
      from,
      columns
    )

  /** Where the scanner is in the text. */
  private enum Place:
    /** Before the table's `CREATE TABLE`. */
    case Start

    /** Between statements. */
    case Statements

    /** In the table's `INSERT`, where a row must follow. */
    case BeforeRow

    /** In the table's `INSERT`, where a comma or the statement's end must follow. */
    case AfterRow

  /** What a read gives at the end of the text. */
  private val End = -1

  private val NoRow = -1
  private val Radix = 10L

  /** A backslash and the byte after it. */
  private val EscapeLength = 2

  private val LargestArray = Int.MaxValue - 8

  /** How a value is written: as its own bytes, with escapes, or as `NULL`. */
  private val Plain: Byte = 0
  private val Escaped: Byte = 1
  private val Null: Byte = 2

  private val Values = ascii("VALUES")
  private val NullText = ascii("NULL")
  private val LineComment = ascii("--")
  private val BlockComment = ascii("/*")
  private val BlockCommentEnd = ascii("*/")

  private val EndsInside = "the text ends inside a statement"
  private val NotClosed = "a string is not closed"

  private def ascii(text: String): Array[Byte] = text.getBytes(US_ASCII)

  private def isDigit(byte: Int): Boolean = byte >= '0' && byte <= '9'

  private def isSpace(byte: Int): Boolean =
    byte == ' ' || (byte >= '\t' && byte <= '\r')

  /** Where the first quote or backslash is, or `until`. */
  @tailrec
  private def quoteOrBackslash(bytes: Array[Byte], from: Int, until: Int): Int =
    if from == until || bytes(from) == '\'' || bytes(from) == '\\' then from
    else quoteOrBackslash(bytes, from + 1, until)

  /** The byte that a backslash and `byte` stand for in MySQL's quoting. */
  private def escapeOf(byte: Byte): Byte = byte.toChar match
    case '0' => 0
    case 'b' => '\b'
    case 'n' => '\n'
    case 'r' => '\r'
    case 't' => '\t'
    case 'Z' => '\u001a'
    case _   => byte
