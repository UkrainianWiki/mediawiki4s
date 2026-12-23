package ua.org.wikimedia.mediawiki4s.dumps

import java.io.{BufferedReader, InputStream, InputStreamReader, PushbackReader}
import java.nio.charset.StandardCharsets.UTF_8

import scala.annotation.tailrec

/** Reads the rows of one table from a MySQL or MariaDB dump (`mysqldump`), as Wikimedia's database
  * dumps write them (`{db}-{date}-{table}.sql.gz`, decompressed).
  */
object SqlDump:

  private val BufferSize = 1 << 16

  private val Null = "NULL"

  /** Gives `use` every row of the `INSERT INTO \`{table}\` VALUES` statements of a dump, however
    * its rows are laid out over lines and statements, as its values: a number or a string as its
    * text (MySQL's backslash escapes read), `NULL` as `None`; and gives their count. The statements
    * of other tables are skipped; a row it cannot read fails with [[DumpError.Damaged]], naming the
    * table.
    */
  def rows(in: InputStream, table: String)(use: Vector[Option[String]] => Unit): Int =
    val reader = PushbackReader(BufferedReader(InputStreamReader(in, UTF_8), BufferSize))
    Scanner(reader, s"INSERT INTO `$table` VALUES", table).statements(use, 0)

  private final class Scanner(r: PushbackReader, statement: String, table: String):

    private def damaged(what: String) = DumpError.Damaged(s"$table table: $what")

    @tailrec
    def statements(use: Vector[Option[String]] => Unit, count: Int): Int =
      if !skipTo(0) then count else statements(use, values(use, count))

    /** Reads up to the end of the next statement's opening; `false` at the end of the text. A
      * quoted text and a comment (a block comment, or two hyphens to the line's end) are passed
      * over whole, so an opening written inside one is not taken for a statement.
      */
    @tailrec
    private def skipTo(matched: Int): Boolean =
      if matched == statement.length then true
      else
        r.read() match
          case -1                                  => false
          case c if c == statement.charAt(matched) => skipTo(matched + 1)
          case c if c == '\'' || c == '"'          =>
            skipQuoted(c)
            skipTo(0)
          case '/' if follows('*') =>
            skipComment(false)
            skipTo(0)
          case '-' if follows('-') =>
            skipLine()
            skipTo(0)
          case c if c == statement.charAt(0) => skipTo(1)
          case _                             => skipTo(0)

    /** Whether the next character is `c`, reading it only when it is. */
    private def follows(c: Char): Boolean =
      val next = r.read()
      if next == c then true
      else
        if next >= 0 then r.unread(next)
        false

    /** Passes over a text quoted with `quote`, its backslash escapes included. */
    @tailrec
    private def skipQuoted(quote: Int): Unit =
      r.read() match
        case -1   => ()
        case '\\' =>
          r.read(): Unit
          skipQuoted(quote)
        case c if c == quote => ()
        case _               => skipQuoted(quote)

    /** Passes over a block comment up to its closing star and slash; `star` when the last character
      * was a star.
      */
    @tailrec
    private def skipComment(star: Boolean): Unit =
      r.read() match
        case -1          => ()
        case '/' if star => ()
        case '*'         => skipComment(true)
        case _           => skipComment(false)

    @tailrec
    private def skipLine(): Unit =
      r.read() match
        case -1 | '\n' => ()
        case _         => skipLine()

    @tailrec
    private def values(use: Vector[Option[String]] => Unit, count: Int): Int =
      if skipSpace() != '(' then throw damaged("a row does not start with (")
      use(fields(Vector.empty))
      skipSpace() match
        case ',' => values(use, count + 1)
        case ';' => count + 1
        case _   => throw damaged("rows are not separated by commas")

    @tailrec
    private def skipSpace(): Int =
      val c = r.read()
      if c >= 0 && Character.isWhitespace(c) then skipSpace() else c

    @tailrec
    private def fields(done: Vector[Option[String]]): Vector[Option[String]] =
      val value = field()
      skipSpace() match
        case ',' => fields(done :+ value)
        case ')' => done :+ value
        case _   => throw damaged("a row's values are not separated by commas")

    private def field(): Option[String] =
      skipSpace() match
        case '\'' => Some(quoted(StringBuilder()))
        case 'N'  =>
          val rest = String(Array.fill(Null.length - 1)(r.read().toChar))
          if rest == Null.drop(1) then None else throw damaged("a value is not NULL")
        case c if c == '-' || Character.isDigit(c) =>
          Some(number(StringBuilder().append(c.toChar)))
        case _ => throw damaged("a value is neither a number, a string nor NULL")

    @tailrec
    private def quoted(text: StringBuilder): String =
      r.read() match
        case -1   => throw damaged("a string is not closed")
        case '\'' => text.toString
        case '\\' => quoted(text.append(unescaped(r.read())))
        case c    => quoted(text.append(c.toChar))

    /** The character a backslash and `c` stand for in MySQL's quoting. */
    private def unescaped(c: Int): Char = c match
      case -1    => throw damaged("a string is not closed")
      case '0'   => '\u0000'
      case 'b'   => '\b'
      case 'n'   => '\n'
      case 'r'   => '\r'
      case 't'   => '\t'
      case 'Z'   => '\u001a'
      case other => other.toChar

    /** A number's text: its digits, a decimal point, and an exponent with its sign (`0.87`,
      * `1.5e-7`), as `mysqldump` writes a `double`.
      */
    @tailrec
    private def number(text: StringBuilder): String =
      val c = r.read()
      val exponent = text.nonEmpty && (text.last == 'e' || text.last == 'E')
      if c >= 0 && (Character.isDigit(c) || c == '.' || c == 'e' || c == 'E' ||
          (exponent && (c == '+' || c == '-')))
      then number(text.append(c.toChar))
      else
        if c >= 0 then r.unread(c)
        text.toString
