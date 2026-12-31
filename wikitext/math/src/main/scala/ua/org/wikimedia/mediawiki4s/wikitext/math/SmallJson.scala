package ua.org.wikimedia.mediawiki4s.wikitext.math

import scala.Nothing as NoValue
import scala.annotation.tailrec

/** A value of JSON, as the tables of the extension Math have it. */
private[math] enum SmallJson:
  case Text(value: String)
  case Number(value: Double)
  case Flag(value: Boolean)
  case Nothing
  case Items(values: Vector[SmallJson])

  /** The fields in the order of the file. */
  case Fields(values: Vector[(String, SmallJson)])

private[math] object SmallJson:

  /** Reads the JSON of our own two resources, so what is not JSON is a mistake of the build. */
  def read(json: String): SmallJson = Reader(json).whole

  private final case class Read[A](value: A, end: Int)

  private final class Reader(json: String):

    def whole: SmallJson =
      val read = value(blanks(0))
      if blanks(read.end) != json.length then wrong(read.end)
      read.value

    private def wrong(at: Int): NoValue =
      throw IllegalStateException(s"not JSON at $at")

    @tailrec private def blanks(at: Int): Int =
      if at < json.length && json.charAt(at).isWhitespace then blanks(at + 1) else at

    private def value(at: Int): Read[SmallJson] =
      if at >= json.length then wrong(at)
      json.charAt(at) match
        case '"' =>
          val read = text(at)
          Read(SmallJson.Text(read.value), read.end)
        case '['                                 => items(blanks(at + 1), Vector.empty)
        case '{'                                 => fields(blanks(at + 1), Vector.empty)
        case _ if json.startsWith("true", at)    => Read(SmallJson.Flag(true), at + "true".length)
        case _ if json.startsWith("false", at)   => Read(SmallJson.Flag(false), at + "false".length)
        case _ if json.startsWith("null", at)    => Read(SmallJson.Nothing, at + "null".length)
        case char if char == '-' || char.isDigit =>
          val number = json.substring(at).takeWhile(NumberChars.contains(_))
          Read(SmallJson.Number(number.toDouble), at + number.length)
        case _ => wrong(at)

    @tailrec private def items(at: Int, done: Vector[SmallJson]): Read[SmallJson] =
      if json.startsWith("]", at) then Read(SmallJson.Items(done), at + 1)
      else
        val read = value(at)
        items(afterOne(read.end, ']'), done :+ read.value)

    @tailrec private def fields(at: Int, done: Vector[(String, SmallJson)]): Read[SmallJson] =
      if json.startsWith("}", at) then Read(SmallJson.Fields(done), at + 1)
      else
        val name = text(at)
        val colon = blanks(name.end)
        if !json.startsWith(":", colon) then wrong(colon)
        val read = value(blanks(colon + 1))
        fields(afterOne(read.end, '}'), done :+ (name.value -> read.value))

    /** After the comma that follows an item, or at the bracket that closes them. */
    private def afterOne(at: Int, close: Char): Int =
      val next = blanks(at)
      if json.startsWith(",", next) then blanks(next + 1)
      else if json.startsWith(close.toString, next) then next
      else wrong(next)

    private def text(at: Int): Read[String] =
      if !json.startsWith("\"", at) then wrong(at)
      val out = StringBuilder()
      @tailrec def next(at: Int): Int =
        if at >= json.length then wrong(at)
        json.charAt(at) match
          case '"'  => at + 1
          case '\\' =>
            val letter = if at + 1 < json.length then json.charAt(at + 1) else wrong(at)
            if letter == 'u' then
              val start = at + Escape.length
              val code = json.slice(start, start + CodeLength)
              out.append(Integer.parseInt(code, Hex).toChar)
              next(start + CodeLength)
            else
              out.append(Escapes.getOrElse(letter, wrong(at)))
              next(at + Escape.length)
          case char =>
            out.append(char)
            next(at + 1)
      val end = next(at + 1)
      Read(out.toString, end)

  private val NumberChars = "+-.0123456789eE"

  /** A backslash and the letter after it. */
  private val Escape = "\\n"
  private val CodeLength = 4
  private val Hex = 16
  private val Escapes = Map(
    '"' -> '"',
    '\\' -> '\\',
    '/' -> '/',
    'b' -> '\b',
    'f' -> '\f',
    'n' -> '\n',
    'r' -> '\r',
    't' -> '\t'
  )
