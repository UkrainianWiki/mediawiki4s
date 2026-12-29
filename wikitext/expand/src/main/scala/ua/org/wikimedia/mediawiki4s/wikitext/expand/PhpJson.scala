package ua.org.wikimedia.mediawiki4s.wikitext.expand

import scala.annotation.tailrec
import scala.collection.immutable.VectorMap
import scala.collection.mutable
import scala.util.control.NoStackTrace

/** A value of JSON as PHP has it, an object apart from a list (`json_decode` into objects). */
private[wikitext] enum PhpJson:
  case Null
  case Bool(is: Boolean)
  case Whole(number: Long)
  case Real(number: Double)
  case Text(text: String)
  case Items(all: Vector[PhpJson])
  case Record(fields: VectorMap[String, PhpJson])

/** JSON as MediaWiki reads and writes it (`FormatJson`). */
private[wikitext] object PhpJson:

  /** What is wrong with a text, by the message of MediaWiki that tells it. */
  enum Fault(val message: String) extends RuntimeException(message) with NoStackTrace:
    case Depth extends Fault("json-error-depth")
    case Mismatch extends Fault("json-error-state-mismatch")
    case Control extends Fault("json-error-ctrl-char")
    case Syntax extends Fault("json-error-syntax")
    case Utf8 extends Fault("json-error-utf8")
    case Utf16 extends Fault("json-error-utf16")
    case PropertyName extends Fault("json-error-invalid-property-name")

  /** So many brackets in one another are too many for PHP. */
  val MostDepth: Int = 512

  def read(text: String): Either[Fault, PhpJson] = Reader(text).read()

  /** `text` read, and when its syntax is wrong once more without the commas that end a list
    * (`FormatJson::parse` with `TRY_FIXING`).
    */
  def readFixing(text: String): Either[Fault, PhpJson] =
    read(text) match
      case Left(Fault.Syntax) => read(withoutLastCommas(text)).left.map(_ => Fault.Syntax)
      case other              => other

  /** `text` without each comma before a bracket that ends a line, with no quote after it there, or
    * that begins one.
    */
  def withoutLastCommas(text: String): String =
    val out = StringBuilder()
    val end = text.length
    def after(from: Int, blanks: String): Int =
      val found = text.indexWhere(blanks.indexOf(_) < 0, from)
      if found < 0 then end else found
    def isBracket(at: Int) = at < end && (text.charAt(at) == '}' || text.charAt(at) == ']')
    def isLineEnd(at: Int) = at < end && (text.charAt(at) == '\n' || text.charAt(at) == '\r')
    // The next quote or end of a line is looked for only once
    @tailrec def from(copied: Int, at: Int, known: Int): Unit =
      val comma = text.indexOf(',', at)
      if comma < 0 then out ++= text.substring(copied): Unit
      else
        val next = after(comma + 1, " \t")
        if isBracket(next) then
          val stop = if known > next then known else endOfPart(text, next)
          if stop < end && text.charAt(stop) == '"' then from(copied, comma + 1, stop)
          else
            out ++= text.substring(copied, comma)
            from(comma + 1, (stop + 1).min(end), stop)
        else if isLineEnd(next) then
          val last = after(next, " \t\r\n")
          if isBracket(last) then
            out ++= text.substring(copied, comma)
            from(comma + 1, last + 1, known)
          else from(copied, last, known)
        else from(copied, comma + 1, known)
    from(0, 0, -1)
    out.toString

  /** The first quote or end of a line from `from` on, else the end of `text`. */
  private def endOfPart(text: String, from: Int): Int =
    val found = text.indexWhere("\"\r\n".indexOf(_) >= 0, from)
    if found < 0 then text.length else found

  /** `text` without its comments, as MediaWiki finds them: a quote after a backslash is never the
    * end of a string (`FormatJson::stripComments`).
    */
  def withoutComments(text: String): String =
    val out = StringBuilder()
    @tailrec def from(copied: Int, at: Int, isInString: Boolean): Unit =
      val next = text.indexWhere(char => char == '"' || char == '/', at)
      if next < 0 then out ++= text.substring(copied): Unit
      else if text.charAt(next) == '"' then
        val isMark = next == 0 || text.charAt(next - 1) != '\\'
        from(copied, next + 1, isInString != isMark)
      else if isInString then from(copied, next + 1, isInString)
      else
        endOfComment(text, next) match
          case Some(end) =>
            out ++= text.substring(copied, next)
            from(end, end, isInString)
          case None => from(copied, next + 1, isInString)
    from(0, 0, false)
    out.toString

  /** The end of the comment that begins at the slash at `at`, when there is one. MediaWiki takes
    * the first three characters of a comment of several lines for a whole one when the third is a
    * slash.
    */
  private def endOfComment(text: String, at: Int): Option[Int] =
    def after(mark: String) =
      val found = text.indexOf(mark, at + 1)
      if found < 0 then text.length else found + mark.length
    if text.startsWith("//", at) then Some(after("\n"))
    else if text.startsWith("/*", at) then Some(after("*/"))
    else None

  /** `value` with slashes and letters as they are. Empty when a number in it has no end, which PHP
    * cannot write.
    */
  def write(value: PhpJson): String =
    val out = StringBuilder()
    if written(value, out) then out.toString else ""

  private def written(value: PhpJson, out: StringBuilder): Boolean = value match
    case Null         => add(out, "null")
    case Bool(is)     => add(out, is.toString)
    case Whole(value) => add(out, value.toString)
    case Real(value)  => !value.isInfinite && add(out, PhpNumber.exact(value))
    case Text(text)   => quoted(text, out)
    case Items(all)   => within("[", "]", all, out)(written(_, out))
    case Record(all)  =>
      within("{", "}", all, out): (name, value) =>
        quoted(name, out) && add(out, ":") && written(value, out)

  private def add(out: StringBuilder, text: String): Boolean =
    out ++= text
    true

  private def within[A](open: String, close: String, all: Iterable[A], out: StringBuilder)(
      each: A => Boolean
  ): Boolean =
    add(out, open) &&
      all.iterator.zipWithIndex.forall((one, index) =>
        (index == 0 || add(out, ",")) && each(one)
      ) &&
      add(out, close)

  private def quoted(text: String, out: StringBuilder): Boolean =
    out += '"'
    text.foreach: char =>
      val index = Escaped.indexOf(char)
      if index >= 0 then out += '\\' += Escapes.charAt(index)
      else if char < ' ' || char == LineSeparator || char == ParagraphSeparator then
        out ++= f"\\u${char.toInt}%04x"
      else out += char
    add(out, "\"")

  private val Escaped = "\"\\\b\f\n\r\t"
  private val Escapes = "\"\\bfnrt"
  private val LineSeparator = '\u2028'
  private val ParagraphSeparator = '\u2029'

  private final class Reader(text: String) extends PhpJsonReader[String, PhpJson](text, true):
    protected def nothing: PhpJson = Null
    protected def truth(is: Boolean): PhpJson = Bool(is)
    protected def whole(number: Long): PhpJson = Whole(number)
    protected def real(number: Double): PhpJson = Real(number)
    protected def words(text: String): PhpJson = Text(text)
    protected def key(name: String): String = name
    protected def items(all: Vector[PhpJson]): PhpJson = Items(all)
    protected def record(all: mutable.LinkedHashMap[String, PhpJson]): PhpJson =
      Record(VectorMap.from(all))
    // An object of PHP's has no such property
    override protected def readField(key: String, value: PhpJson): Unit =
      if key.startsWith("\u0000") then throw Fault.PropertyName
