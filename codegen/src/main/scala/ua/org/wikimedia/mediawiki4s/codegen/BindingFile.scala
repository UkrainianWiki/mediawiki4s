package ua.org.wikimedia.mediawiki4s.codegen

/** One fact of a key: settled, or open with what the recording suggests. */
enum Cell:
  case Settled(value: String)
  case Open(suggestion: Option[String])

  /** The cell as the file writes it: an open one begins with `?`, an empty one is `-`. */
  def text: String = this match
    case Settled("")      => BindingFile.Blank
    case Settled(value)   => value
    case Open(suggestion) => Cell.OpenMark + suggestion.getOrElse("")

  def isOpen: Boolean = this match
    case Open(_)    => true
    case Settled(_) => false

object Cell:
  private[codegen] val OpenMark = "?"

  def parse(text: String): Cell =
    if text.startsWith(OpenMark) then Open(Some(text.stripPrefix(OpenMark)).filter(_.nonEmpty))
    else if text == BindingFile.Blank then Settled("")
    else Settled(text)

/** Where a settled type or presence comes from: a recording, a `*` line of `id-keys.tsv`, or
  * MediaWiki's source, read by a person.
  */
enum Basis(val text: String):
  case Recorded extends Basis("recorded")
  case Table extends Basis("table")
  case Source extends Basis("source")

/** What the file says of one key of a row.
  *
  * @param key
  *   its path under the rows, an array's elements as `[]` and the values of an object keyed by data
  *   as `{}` (`restrictions.pages[].id`)
  * @param group
  *   the selection it belongs to; `Settled("")` for the prop value's own name, and for a nested
  *   key, which belongs to its parent's
  * @param field
  *   the field's name in Scala where it is not the key's
  * @param prop
  *   the prop values, joined by `|`, any of which brings it, or `always`
  * @param tpe
  *   one of [[BindingFile.Types]]
  * @param presence
  *   one of [[BindingFile.Presences]]; a nested key's is that in its parent
  * @param typeBasis
  *   where a settled type comes from; None for an open one
  * @param presenceBasis
  *   the same of the presence
  * @param note
  *   why, for the field's scaladoc; empty for none
  */
final case class BindingLine(
    key: String,
    group: Cell,
    field: Option[String],
    prop: Cell,
    tpe: Cell,
    presence: Cell,
    typeBasis: Option[Basis],
    presenceBasis: Option[Basis],
    note: String
):
  /** The columns that are open, in the file's order. */
  def open: Vector[String] =
    Vector("group" -> group, "prop" -> prop, "type" -> tpe, "presence" -> presence).collect {
      case (column, cell) if cell.isOpen => column
    }

/** The facts of a module's answer, kept by hand from what a recording filled in: the file
  * `bindings/{set}/{path}.tsv`.
  *
  * @param path
  *   the module's path
  * @param rows
  *   where its rows are in the answer (`query.blocks[]`)
  * @param generator
  *   whether the module can be a generator
  * @param default
  *   the groups of the binding's `default`, where they are not those of the prop parameter's own
  *   default
  * @param unanswered
  *   the readers of the last recording that got no answer with any of the keys: nothing here is
  *   known of what they see
  * @param lines
  *   a line a key, sorted by key
  */
final case class BindingFile(
    path: String,
    rows: String,
    generator: Boolean,
    default: Option[Vector[String]],
    unanswered: Vector[String],
    lines: Vector[BindingLine]
):

  /** The key and the column of each open cell. */
  def open: Vector[(String, String)] = lines.flatMap(line => line.open.map(line.key -> _))

  /** The file's text, which [[BindingFile.parse]] reads back; a [[GenerationError]] for facts that
    * it would refuse.
    */
  def render: String =
    val heads = Vector(
      Some(BindingFile.Rows -> rows),
      Some(BindingFile.Generator -> generator.toString),
      default.map(groups => BindingFile.Default -> groups.mkString("|")),
      Option.when(unanswered.nonEmpty)(BindingFile.Unanswered -> unanswered.mkString("|"))
    ).flatten
    val head = heads.map((name, value) => s"# $name: $value") :+ BindingFile.Header
    lines.foreach { line =>
      BindingFile.problemOf(line).foreach { problem =>
        throw GenerationError(s"$path: ${Shown(line.key)}: $problem")
      }
    }
    val text = (head ++ lines.map(BindingFile.textOf)).map(_ + "\n").mkString
    if BindingFile.parse(path, text) != this then
      throw GenerationError(s"$path: the file would not read back as it is")
    text

object BindingFile:

  /** What an empty column holds: an editor that trims lines would cut an empty one at the end. */
  private[codegen] val Blank = "-"

  /** The `prop` of a key that every answer has. */
  val Always: String = "always"
  val Optional: String = "optional"
  val Flag: String = "flag"
  val NoneIfEmpty: String = "none-if-empty"

  /** The reader of a user by its flags (`BindingSupport.actorByFlags`): `user` beside `anon` and
    * `temp`. An `Actor` without them is read from its text.
    */
  val ActorByFlags: String = "actor"
  val Text: String = "String"
  val Number: String = "Long"
  val Truth: String = "Boolean"
  val Time: String = "Instant"
  val Json: String = "Json"

  private val Plain = Set(Text, Number, Truth, Time, Json, ActorByFlags)

  def vectorOf(element: String): String = s"Vector[$element]"

  private val Single = IdKeys.Kinds ++ Plain

  /** The types a key may have: the kinds of `id-keys.tsv`, the plain ones, and a vector of each. */
  val Types: Set[String] = Single ++ Single.map(vectorOf)

  val Presences: Set[String] = Set(Always, Optional, Flag, NoneIfEmpty)

  /** The types whose 0 or "" can mean none. A namespace's 0 is the main one. */
  private[codegen] val WithEmpty = IdKeys.Kinds - IdKeys.NamespaceKind + Text + Time

  /** The types that have no such value of their own, so that 0 or "" always means none. */
  private[codegen] val NoneByEmpty = WithEmpty - Text + ActorByFlags

  /** The types whose absence a recording cannot settle as `optional`: 0 or "" may mean none as
    * well, and that none was seen does not show that there is none.
    */
  private[codegen] val MaybeNone = WithEmpty + ActorByFlags

  /** The types a recording can settle: it does not know which thing an id or a text is of. */
  private val Recordable =
    val single = Set(Text, Number, Truth, Json)
    single ++ single.map(vectorOf) + ActorByFlags

  private val Rows = "rows"
  private val Generator = "generator"
  private val Default = "default"
  private val Unanswered = "unanswered"
  private val Heads = Vector(Rows, Generator, Default, Unanswered)

  private val Columns =
    Vector("key", "group", "field", "prop", "type", "presence", "basis", "note")
  private val Header = Columns.mkString("\t")

  private val HeadLine = "# ([a-z]+): (.+)".r
  private val Word = """[^\s|?]+"""
  private val Words = s"$Word(?:\\|$Word)*".r

  /** Key names joined by `.`, each with its `[]` and `{}`, the last one without. */
  private val KeyPath = """(?:[^\s.\[\]{}]+(?:\[\]|\{\})*\.)*[^\s.\[\]{}]+""".r

  /** The path of the rows, an array's or, of a map's values, an object's. */
  private val RowPath = """[^\s.\[\]{}]+(?:\[\]|\{\})*(?:\.[^\s.\[\]{}]+(?:\[\]|\{\})*)*""".r

  private val Truths = Set(true, false).map(_.toString)

  /** What some editors write at the start of a file. */
  private val ByteOrderMark = "\uFEFF"

  private[codegen] def bad(path: String, number: Int, problem: String): GenerationError =
    GenerationError(s"$path.tsv: line $number: $problem")

  private def textOf(line: BindingLine): String =
    def basis(value: Option[Basis]): String = value.fold(Blank)(_.text)
    def orBlank(text: String): String = if text.isEmpty then Blank else text
    Vector(
      line.key,
      line.group.text,
      line.field.getOrElse(Blank),
      line.prop.text,
      line.tpe.text,
      line.presence.text,
      s"${basis(line.typeBasis)}/${basis(line.presenceBasis)}",
      orBlank(line.note)
    ).mkString("\t")

  /** What is wrong with a line by itself, the first thing found. */
  private[codegen] def problemOf(line: BindingLine): Option[String] =
    def known(cell: Cell, allowed: Set[String], what: String): Option[String] =
      val named = cell match
        case Cell.Settled(value)   => Some(value)
        case Cell.Open(suggestion) => suggestion
      named
        .filterNot(allowed)
        .map(value =>
          s"unknown $what ${Shown.quoted(value)} (one of ${allowed.toVector.sorted.mkString(", ")})"
        )
    def based(cell: Cell, basis: Option[Basis], what: String): Option[String] =
      if cell.isOpen && basis.isDefined then Some(s"an open $what has a basis")
      else if !cell.isOpen && basis.isEmpty then Some(s"a settled $what has no basis")
      else None
    val checks = LazyList(
      () =>
        Option.unless(KeyPath.matches(line.key))(
          s"not the path of a key: ${Shown.quoted(line.key)}"
        ),
      () => propProblem(line.prop),
      () => wordProblem(line.group, line.field),
      () => known(line.tpe, Types, "type"),
      () => known(line.presence, Presences, "presence"),
      () => based(line.tpe, line.typeBasis, "type"),
      () => based(line.presence, line.presenceBasis, "presence"),
      () => pairProblem(line.tpe, line.presence),
      () => basisProblem(line),
      () => noteProblem(line.note)
    )
    checks.flatMap(check => check()).headOption

  private def propProblem(prop: Cell): Option[String] =
    val named = prop match
      case Cell.Settled(value)   => Some(value)
      case Cell.Open(suggestion) => suggestion
    named.flatMap { value =>
      val values = value.split('|').toVector
      if !Words.matches(value) then
        Some(s"prop is `$Always` or values joined by `|`: ${Shown.quoted(value)}")
      else if values.distinct != values then Some(s"a prop value twice: ${Shown.quoted(value)}")
      else if values.contains(Always) && values.size > 1 then
        Some(s"prop is `$Always` alone or values: ${Shown.quoted(value)}")
      else None
    }

  private def wordProblem(group: Cell, field: Option[String]): Option[String] =
    val named = group match
      case Cell.Settled(value)   => Some(value).filter(_.nonEmpty)
      case Cell.Open(suggestion) => suggestion
    (named ++ field)
      .find(word => word.isEmpty || word.exists(c => c.isWhitespace || c.isControl || c == '?'))
      .map(word => s"a group or a field is one word: ${Shown.quoted(word)}")

  private def pairProblem(tpe: Cell, presence: Cell): Option[String] = (tpe, presence) match
    case (Cell.Settled(value), Cell.Settled(Flag)) if value != Truth =>
      Some(s"a `$Flag` is a $Truth, not a $value")
    case (Cell.Open(Some(value)), Cell.Settled(Flag)) if value != Truth =>
      Some(s"a `$Flag` is a $Truth, not a $value")
    case (Cell.Settled(value), Cell.Settled(NoneIfEmpty)) if !WithEmpty(value) =>
      Some(s"a $value has no empty value, so it is not `$NoneIfEmpty`")
    case _ => None

  /** What a basis cannot settle: a recording shows no "always" and no "none", nor that an id is
    * never 0; the table of kinds says nothing of a presence.
    */
  private def basisProblem(line: BindingLine): Option[String] =
    (line.tpe, line.typeBasis) match
      case (Cell.Settled(tpe), Some(Basis.Recorded)) if !Recordable(tpe) =>
        Some(s"a recording does not show that a value is a $tpe")
      case (Cell.Settled(tpe), Some(Basis.Table)) if !IdKeys.Kinds(tpe) =>
        Some(s"id-keys.tsv has no kind $tpe")
      case _ =>
        (line.presence, line.presenceBasis) match
          case (_, Some(Basis.Table)) => Some("id-keys.tsv says nothing of a presence")
          case (Cell.Settled(presence @ (Always | NoneIfEmpty)), Some(Basis.Recorded)) =>
            Some(s"a recording does not show `$presence`")
          case (Cell.Settled(Optional), Some(Basis.Recorded)) =>
            line.tpe match
              case Cell.Settled(tpe) if MaybeNone(tpe) =>
                Some(s"a recording does not show that a $tpe is never 0 or empty")
              case _ => None
          case _ => None

  private def noteProblem(note: String): Option[String] =
    if note.exists(_.isControl) then Some("a note holds a tab, a line break or a control character")
    else if note.contains("*/") || note.contains("/*") then
      Some("a note holds the mark of a comment's start or end")
    else if note != note.trim || note == Blank then
      Some("a note begins or ends with a space, or is `-`")
    else None

  /** The file of the module `path` from its text; a [[GenerationError]] with the file and the line
    * for anything else.
    */
  def parse(path: String, text: String): BindingFile =
    val all = text
      .stripPrefix(ByteOrderMark)
      .split("\r?\n", -1)
      .toVector
      .zipWithIndex
      .map((line, index) => index + 1 -> line)
    val filled = all.filter((_, line) => line.nonEmpty)
    val (heads, rest) = filled.span((_, line) => line.startsWith("#"))
    val head = headOf(path, heads)
    def required(name: String): String =
      head.getOrElse(name, throw GenerationError(s"$path.tsv: no line `# $name: …`"))
    val body = rest match
      case (_, Header) +: lines => lines
      case (number, _) +: _ => throw bad(path, number, s"not the columns ${Columns.mkString(", ")}")
      case _                => throw GenerationError(s"$path.tsv: no line of the columns")
    val lines = body.map((number, line) => number -> lineOf(path, number, line))
    lines.zip(lines.drop(1)).foreach { case ((_, before), (number, line)) =>
      if before.key == line.key then throw bad(path, number, s"the key ${Shown(line.key)} twice")
      if before.key > line.key then
        throw bad(
          path,
          number,
          s"keys are not sorted: ${Shown(line.key)} after ${Shown(before.key)}"
        )
    }
    BindingFile(
      path,
      required(Rows),
      required(Generator).toBoolean,
      head.get(Default).map(_.split('|').toVector),
      head.get(Unanswered).fold(Vector.empty)(_.split('|').toVector),
      lines.map((_, line) => line)
    )

  private def headOf(path: String, lines: Vector[(Int, String)]): Map[String, String] =
    lines.foldLeft(Map.empty[String, String]) { case (found, (number, line)) =>
      line match
        case HeadLine(name, _) if found.contains(name) => throw bad(path, number, s"`$name` twice")
        case HeadLine(Rows, value) if !RowPath.matches(value) =>
          throw bad(path, number, s"`$Rows` is the path of the rows: ${Shown.quoted(value)}")
        case HeadLine(Generator, value) if !Truths(value) =>
          throw bad(path, number, s"`$Generator` is true or false: ${Shown.quoted(value)}")
        case HeadLine(name @ (Default | Unanswered), value) if !Words.matches(value) =>
          throw bad(path, number, s"`$name` is names joined by `|`: ${Shown.quoted(value)}")
        case HeadLine(name, value) if Heads.contains(name) => found + (name -> value)
        case _                                             =>
          throw bad(
            path,
            number,
            s"not a head of ${Heads.mkString(", ")}: ${Shown.quoted(line)}"
          )
    }

  private def lineOf(path: String, number: Int, text: String): BindingLine =
    text.split("\t", -1).toVector match
      case Vector(key, group, field, prop, tpe, presence, basis, note) =>
        if Vector(key, group, field, prop, tpe, presence, basis, note).exists(_.isBlank) then
          throw bad(path, number, s"an empty column, which is written `$Blank`")
        val bases = basis.split("/", -1).toVector.map {
          case Blank => None
          case name  =>
            Basis.values
              .find(_.text == name)
              .orElse(throw bad(path, number, s"unknown basis ${Shown.quoted(name)}"))
        }
        val (typeBasis, presenceBasis) = bases match
          case Vector(ofType, ofPresence) => (ofType, ofPresence)
          case _ => throw bad(path, number, "the basis is `{type}/{presence}`")
        val line = BindingLine(
          key,
          Cell.parse(group),
          Some(field).filter(_ != Blank),
          Cell.parse(prop),
          Cell.parse(tpe),
          Cell.parse(presence),
          typeBasis,
          presenceBasis,
          if note == Blank then "" else note
        )
        problemOf(line).foreach(problem => throw bad(path, number, problem))
        line
      case columns =>
        throw bad(path, number, s"expected ${Columns.size} columns, found ${columns.size}")
