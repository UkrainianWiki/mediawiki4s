package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.util.regex.Pattern

import scala.annotation.tailrec

/** The path of a field in a row, as `id-keys.tsv` writes one: names joined by `.`, a name followed
  * by `[]` going through each element of an array (`revid`, `merged[].id`, `revisions[].revid`).
  */
private[mediawiki4s] final case class FieldPath(segments: Vector[FieldPath.Segment]):
  override def toString: String = segments.mkString(FieldPath.Separator.toString)

/** What a row holds at a field's path. */
private[mediawiki4s] enum FieldValue:

  /** A name of the path is not in the row (or is `null`). */
  case Missing

  /** The path ends at an object or an array, no value to send. */
  case NotAValue

  /** The values at the path: one, or one for each element a `[]` went through. */
  case Values(values: Vector[String])

private[mediawiki4s] object FieldPath:

  /** A name of the path, with `each` when it is followed by `[]`. */
  final case class Segment(name: String, each: Boolean):
    override def toString: String = if each then name + Each else name

  private[mwx] val Separator = '.'
  private val Each = "[]"

  /** The path of `text`, if it is one: each name a letter, then letters, digits or `_`. */
  def parse(text: String): Option[FieldPath] =
    // Every name, the empty ones too (`a..b`, `a.`), which no path has.
    val names = text.split(Pattern.quote(Separator.toString), -1).toVector
    val segments = names.map { name =>
      val each = name.endsWith(Each)
      val bare = if each then name.dropRight(Each.length) else name
      Option.when(named(bare))(Segment(bare, each))
    }
    Option.when(text.nonEmpty && segments.forall(_.isDefined))(FieldPath(segments.flatten))

  private def named(name: String): Boolean =
    name.headOption.exists(c => c.isLetter && c < Ascii) &&
      name.forall(c => (c.isLetterOrDigit && c < Ascii) || c == '_')

  /** The characters of a name are ASCII ones. */
  private val Ascii = '\u0080'

  /** What `row` holds at `path`: a string as it is, a whole number by its digits, a boolean as
    * `true` or `false`; `[]` over an array gives each element's value.
    */
  def read(path: FieldPath, row: ujson.Value): FieldValue =
    at(path.segments, row).fold(FieldValue.Missing) { values =>
      val texts = values.map(text)
      if texts.exists(_.isEmpty) then FieldValue.NotAValue
      else FieldValue.Values(texts.flatten)
    }

  /** The objects of `row` that hold the last name of `path`, or would: the row itself, or each
    * element of an array.
    */
  def holders(path: FieldPath, row: ujson.Value): Vector[ujson.Obj] =
    at(path.segments.dropRight(1), row)
      .getOrElse(Vector.empty)
      .collect { case holder: ujson.Obj => holder }

  /** The values at the end of `segments`; none when a name of them is missing. */
  private def at(segments: Vector[Segment], row: ujson.Value): Option[Vector[ujson.Value]] =
    segments.foldLeft[Option[Vector[ujson.Value]]](Some(Vector(row))) { (at, segment) =>
      at.flatMap { values =>
        val inner = values.map(child(_, segment.name))
        if inner.exists(_.isEmpty) then None
        else
          val got = inner.flatten
          if !segment.each then Some(got)
          else
            val arrays = got.map {
              case ujson.Arr(items) => Some(items.toVector)
              case _                => None
            }
            Option.when(arrays.forall(_.isDefined))(arrays.flatten.flatten)
      }
    }

  private def child(value: ujson.Value, name: String): Option[ujson.Value] = value match
    case ujson.Obj(fields) => fields.get(name).filter(_ != ujson.Null)
    case _                 => None

  /** The largest integer a double holds exactly: beyond it a number is written as it is. */
  private val ExactLimit = 9007199254740992.0

  private def text(value: ujson.Value): Option[String] = value match
    case ujson.Str(s)                                           => Some(s)
    case ujson.Num(n) if n.isWhole && math.abs(n) <= ExactLimit => Some(n.toLong.toString)
    case ujson.Num(n)                                           => Some(n.toString)
    case ujson.Bool(b)                                          => Some(b.toString)
    case _                                                      => None

/** A piece of a parameter's value as written. */
private[mediawiki4s] enum Part:

  /** Text sent as it is. */
  case Literal(text: String)

  /** A field of the row. */
  case Field(path: FieldPath)

  /** The whole line of stdin (`{}`). */
  case Whole

/** A parameter's value with its placeholders: `{}`, the whole line, and `{field}`. Braces in a run
  * of two or more are literal (wikitext's `{{…}}` and `{{{1}}}`), `\{` is a literal brace, and a
  * brace that opens no placeholder (`{2}`, `{ x }`, one never closed) is literal too.
  */
private[mediawiki4s] final case class Template(parts: Vector[Part]):

  /** No placeholder: the value is sent as written. */
  def plain: Boolean = parts.forall {
    case Part.Literal(_) => true
    case _               => false
  }

  /** Whether the value takes the whole line (`{}`). */
  def whole: Boolean = parts.contains(Part.Whole)

  /** The fields the value takes, each once, in order. */
  def fields: Vector[FieldPath] = parts.collect { case Part.Field(path) => path }.distinct

  /** The value with each field's value from `values` and the whole line `line`. */
  def render(values: Map[FieldPath, String], line: String): String =
    parts.map {
      case Part.Literal(text) => text
      case Part.Field(path)   => values.getOrElse(path, "")
      case Part.Whole         => line
    }.mkString

private[mediawiki4s] object Template:

  private val Open = '{'
  private val Close = '}'
  private val Escape = '\\'

  /** An escape and the brace it escapes. */
  private val EscapedLength = 2

  /** The value's parts, the literal text between placeholders joined into one part. */
  def parse(value: String): Template =
    // The literal text is built in one builder, not by joining strings (quadratic in a long value).
    val literal = StringBuilder()
    def flushed(parts: Vector[Part]): Vector[Part] =
      if literal.isEmpty then parts
      else
        val text = literal.result()
        literal.clear()
        parts :+ Part.Literal(text)
    @tailrec
    def scan(at: Int, parts: Vector[Part]): Vector[Part] =
      if at >= value.length then flushed(parts)
      else
        val c = value(at)
        if c == Escape && value.lift(at + 1).contains(Open) then
          literal += Open
          scan(at + EscapedLength, parts)
        else if c != Open then
          literal += c
          scan(at + 1, parts)
        else
          val end = value.indexWhere(_ != Open, at) match
            case -1   => value.length
            case next => next
          if end - at > 1 then
            literal ++= value.substring(at, end)
            scan(end, parts)
          else
            val close = value.indexOf(Close, at + 1)
            // A closing brace in a run of two or more is literal too (`{name}}`).
            val inner =
              if close < 0 || value.lift(close + 1).contains(Close) then None
              else Some(value.substring(at + 1, close))
            inner.flatMap(text =>
              if text.isEmpty then Some(Part.Whole) else FieldPath.parse(text).map(Part.Field(_))
            ) match
              case Some(part) => scan(close + 1, flushed(parts) :+ part)
              case None       =>
                literal += c
                scan(at + 1, parts)
    Template(scan(0, Vector.empty))
