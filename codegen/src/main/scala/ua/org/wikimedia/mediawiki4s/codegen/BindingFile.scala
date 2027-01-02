package ua.org.wikimedia.mediawiki4s.codegen

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.HexFormat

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

/** Where a settled cell comes from: made-up rows that ran through MediaWiki's code ([[RowFacts]]),
  * a recording, a `*` line of `id-keys.tsv`, or MediaWiki's source, read by a person.
  */
enum Basis(val text: String):
  case Rows extends Basis("rows")
  case Recorded extends Basis("recorded")
  case Table extends Basis("table")
  case Source extends Basis("source")

/** What a request asks for to get a key whole.
  *
  * @param parts
  *   every part is asked for, and one of the alternatives in each: `ids|title&user` is brought
  *   whole by `user` with `ids` or with `title`. A part `always` needs nothing.
  */
final case class Props(parts: Vector[Vector[String]]):

  /** The prop values of all parts, without `always`. */
  def values: Vector[String] = parts.flatten.distinct.filter(_ != BindingFile.Always)

  /** The one prop value that brings the key whole, where it is one alone. */
  def single: Option[String] = parts match
    case Vector(Vector(value)) if value != BindingFile.Always => Some(value)
    case _                                                    => None

  def text: String = parts.map(_.mkString("|")).mkString("&")

object Props:
  def of(text: String): Props = Props(
    text.split("&", -1).toVector.map(_.split("""\|""", -1).toVector)
  )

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
  *   what brings it, as [[Props]] reads it, or `always`
  * @param tpe
  *   one of [[BindingFile.Types]], `one-of:` with a closed list of the head, a type of
  *   [[BindingFile.Shared]], or a vector of one of these
  * @param presence
  *   one of [[BindingFile.Presences]]; a nested key's is that in its parent
  * @param since
  *   the first version of MediaWiki that sends it, where that is later than the oldest supported
  * @param columns
  *   the columns of the database that its value comes from; empty for a computed one
  * @param propBasis
  *   where a settled `prop` comes from; None for an open one
  * @param typeBasis
  *   the same of the type
  * @param presenceBasis
  *   the same of the presence
  * @param doc
  *   what it means, for the field's scaladoc; empty for none yet
  * @param note
  *   the evidence, which no code shows; empty for none
  */
final case class BindingLine(
    key: String,
    group: Cell,
    field: Option[String],
    prop: Cell,
    tpe: Cell,
    presence: Cell,
    since: Option[String],
    columns: Vector[String],
    propBasis: Option[Basis],
    typeBasis: Option[Basis],
    presenceBasis: Option[Basis],
    doc: String,
    note: String
):
  /** What brings the key; None while it is open. */
  def props: Option[Props] = prop match
    case Cell.Settled(value) => Some(Props.of(value))
    case Cell.Open(_)        => None

  /** The columns that are open, in the file's order. */
  def open: Vector[String] =
    Vector("group" -> group, "prop" -> prop, "type" -> tpe, "presence" -> presence).collect {
      case (column, cell) if cell.isOpen => column
    }

/** The values of a key that no extension can add to: `# one-of {name}: {value}, {value}`. */
final case class ClosedList(name: String, values: Vector[String])

/** Whether each group of the file was asked for alone and gave what all prop values give. */
enum Checked:
  /** It was, when the file had this [[BindingFile.fingerprint]]. */
  case By(fingerprint: String)

  /** It can't be, and why. */
  case Unchecked(reason: String)

/** The facts of a module's answer, kept by hand from what a recording filled in: the file
  * `bindings/{set}/{path}.tsv`.
  *
  * @param path
  *   the module's path
  * @param rows
  *   where its rows are in the answer (`query.blocks[]`)
  * @param generator
  *   whether the module can be a generator
  * @param model
  *   the name of the case class, for a module without a prop parameter
  * @param default
  *   the groups of the binding's `default`, where they are not those of the prop parameter's own
  *   default
  * @param unanswered
  *   the readers of the last recording that got no answer with any of the keys: nothing here is
  *   known of what they see
  * @param lists
  *   the closed lists that the types name
  * @param checked
  *   whether the groups were checked; None for not yet
  * @param lines
  *   a line a key, in the order of the fields
  */
final case class BindingFile(
    path: String,
    rows: String,
    generator: Boolean,
    model: Option[String],
    default: Option[Vector[String]],
    unanswered: Vector[String],
    lists: Vector[ClosedList],
    checked: Option[Checked],
    lines: Vector[BindingLine]
):

  /** The key and the column of each open cell. */
  def open: Vector[(String, String)] = lines.flatMap(line => line.open.map(line.key -> _))

  /** What a check of the groups depends on, as 16 hex digits: the default, and the group, the
    * `prop` and the type of every key, for an `actor` is read with its flags.
    * `docker/mediawiki/rows` makes the same of the same file.
    */
  def fingerprint: String =
    val default = this.default.fold(BindingFile.Blank)(_.mkString("|"))
    val keys = lines
      .sortBy(_.key)
      .map(line => Vector(line.key, line.group.text, line.prop.text, line.tpe.text).mkString("\t"))
    val text = (s"${BindingFile.Default}\t$default" +: keys).map(_ + "\n").mkString
    val digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))
    HexFormat.of().formatHex(digest).take(BindingFile.FingerprintLength)

  /** The file's text, which [[BindingFile.parse]] reads back; a [[GenerationError]] for facts that
    * it would refuse.
    */
  def render: String =
    val heads = Vector(
      Some(BindingFile.Rows -> rows),
      Some(BindingFile.Generator -> generator.toString),
      model.map(BindingFile.Model -> _),
      default.map(groups => BindingFile.Default -> groups.mkString("|")),
      Option.when(unanswered.nonEmpty)(BindingFile.Unanswered -> unanswered.mkString("|"))
    ).flatten ++
      lists.map(list => s"${BindingFile.OneOfHead} ${list.name}" -> list.values.mkString(", ")) ++
      checked.map(BindingFile.Checks -> BindingFile.textOf(_))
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

  /** An object whose keys have no lines. */
  val Object: String = "Object"

  private val Plain = Set(Text, Number, Truth, Time, Json, Object, ActorByFlags)

  def vectorOf(element: String): String = s"Vector[$element]"

  private val Single = IdKeys.Kinds ++ Plain

  /** The types a key may have: the kinds of `id-keys.tsv`, the plain ones, and a vector of each. */
  val Types: Set[String] = Single ++ Single.map(vectorOf)

  val Presences: Set[String] = Set(Always, Optional, Flag, NoneIfEmpty)

  /** Types that files name though they are not their own, each with its path in Scala. */
  val Shared: Map[String, String] =
    val fields = 2
    TsvFile
      .entries(TsvFile.read("/bindings/shared.tsv"), fields)
      .map {
        case TsvFile.Entry(_, _, Vector(name, path)) => name -> path
        // entries has checked the count; never reached.
        case TsvFile.Entry(number, line, _) => throw TsvFile.bad(number, line)
      }
      .toMap

  private val VectorOf = """Vector\[(.+)\]""".r
  private val OneOf = "one-of:(.+)".r

  /** The element's type of a vector, else the type itself. */
  private[codegen] def elementOf(tpe: String): String = tpe match
    case VectorOf(element) => element
    case single            => single

  def oneOf(list: String): String = s"one-of:$list"

  /** The closed list that a type names, or that a vector's elements are of. */
  def listOf(tpe: String): Option[String] = elementOf(tpe) match
    case OneOf(list) => Some(list)
    case _           => None

  private def isType(tpe: String): Boolean =
    Types(tpe) || Shared.contains(elementOf(tpe)) || listOf(tpe).isDefined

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

  /** The types that rows can settle: a number may be a count or an id of no column, and that a text
    * is one of a list is not seen from the values met.
    */
  private val ShownByRows =
    val single = Single - Number
    single ++ single.map(vectorOf)

  private val Rows = "rows"
  private val Generator = "generator"
  private val Model = "model"
  private val Default = "default"
  private val Unanswered = "unanswered"
  private val OneOfHead = "one-of"
  private val Checks = "checked"
  private val Heads = Vector(Rows, Generator, Model, Default, Unanswered, Checks)
  private val Unchecked = "no, "
  private val FingerprintLength = 16

  private val Columns =
    Vector("key", "group", "field", "prop", "type", "presence", "since", "column", "basis") ++
      Vector("doc", "note")
  private val Header = Columns.mkString("\t")

  private val HeadLine = "# ([a-z]+): (.+)".r
  private val ListLine = s"# $OneOfHead ([^:]+): (.+)".r
  private val Word = """[^\s|&?]+"""
  private val Words = s"$Word(?:\\|$Word)*".r
  private val TypeName = "[A-Z][A-Za-z0-9]*".r
  private val Version = """1\.[1-9][0-9]*""".r
  private val Column = """[^\s.|]+\.[^\s.|]+""".r
  private val Fingerprint = s"[0-9a-f]{$FingerprintLength}".r

  /** Key names joined by `.`, each with its `[]` and `{}`, the last one without. */
  private val KeyPath = """(?:[^\s.\[\]{}]+(?:\[\]|\{\})*\.)*[^\s.\[\]{}]+""".r

  /** The path of the rows, an array's or, of a map's values, an object's. */
  private val RowPath = """[^\s.\[\]{}]+(?:\[\]|\{\})*(?:\.[^\s.\[\]{}]+(?:\[\]|\{\})*)*""".r

  private val Truths = Set(true, false).map(_.toString)

  /** What some editors write at the start of a file. */
  private val ByteOrderMark = "\uFEFF"

  private[codegen] def bad(path: String, number: Int, problem: String): GenerationError =
    GenerationError(s"$path.tsv: line $number: $problem")

  private def textOf(checked: Checked): String = checked match
    case Checked.By(fingerprint)   => fingerprint
    case Checked.Unchecked(reason) => Unchecked + reason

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
      line.since.getOrElse(Blank),
      orBlank(line.columns.mkString("|")),
      Vector(line.propBasis, line.typeBasis, line.presenceBasis).map(basis).mkString("/"),
      orBlank(line.doc),
      orBlank(line.note)
    ).mkString("\t")

  /** What is wrong with a line by itself, the first thing found. */
  private[codegen] def problemOf(line: BindingLine): Option[String] =
    def known(cell: Cell, is: String => Boolean, allowed: Set[String], what: String) =
      val named = cell match
        case Cell.Settled(value)   => Some(value)
        case Cell.Open(suggestion) => suggestion
      named
        .filterNot(is)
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
      () => known(line.tpe, isType, Types ++ Shared.keySet + oneOf("{list}"), "type"),
      () => known(line.presence, Presences, Presences, "presence"),
      () => sinceProblem(line.since),
      () => columnProblem(line.columns),
      () => based(line.prop, line.propBasis, "prop"),
      () => based(line.tpe, line.typeBasis, "type"),
      () => based(line.presence, line.presenceBasis, "presence"),
      () => pairProblem(line.tpe, line.presence),
      () => basisProblem(line),
      () => docProblem(line.doc),
      () => textProblem("note", line.note)
    )
    checks.flatMap(check => check()).headOption

  private def propProblem(prop: Cell): Option[String] =
    val named = prop match
      case Cell.Settled(value)   => Some(value)
      case Cell.Open(suggestion) => suggestion
    named.flatMap { value =>
      val parts = Props.of(value).parts
      if !value.split("&", -1).forall(Words.matches) then
        Some(
          s"prop is `$Always` or values joined by `|`, in parts joined by `&`: ${Shown.quoted(value)}"
        )
      else if parts.distinct != parts || parts.exists(part => part.distinct != part) then
        Some(s"a prop value or a part twice: ${Shown.quoted(value)}")
      else if parts.exists(part => part.contains(Always) && part.size > 1) then
        Some(s"`$Always` has no alternative: ${Shown.quoted(value)}")
      else None
    }

  private def sinceProblem(since: Option[String]): Option[String] =
    since
      .filterNot(Version.matches)
      .map(value => s"`since` is a version as 1.41: ${Shown.quoted(value)}")

  private def columnProblem(columns: Vector[String]): Option[String] =
    if !columns.forall(Column.matches) then
      Some(s"a column is {table}.{column}: ${Shown.quoted(columns.mkString("|"))}")
    else if columns.distinct != columns then Some("a column twice")
    else None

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
    case (Cell.Settled(value), Cell.Settled(NoneIfEmpty))
        if !WithEmpty(value) && value != listOf(value).fold("")(oneOf) =>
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
      case (Cell.Settled(tpe), Some(Basis.Rows)) if !ShownByRows(tpe) =>
        Some(s"rows do not show that a value is a $tpe")
      case _ if line.propBasis.contains(Basis.Table) => Some("id-keys.tsv says nothing of a prop")
      case _                                         =>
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

  /** What a text for the library's user does not hold: the names of MediaWiki's PHP. */
  private val Code = Vector("::", "()")

  private def docProblem(doc: String): Option[String] =
    Code
      .find(doc.contains)
      .map(mark => s"a doc says what the value means, and not which code sends it: `$mark`")
      .orElse(textProblem("doc", doc))

  private def textProblem(what: String, text: String): Option[String] =
    if text.exists(_.isControl) then
      Some(s"a $what holds a tab, a line break or a control character")
    else if text.contains("*/") || text.contains("/*") then
      Some(s"a $what holds the mark of a comment's start or end")
    else if text != text.trim || text == Blank then
      Some(s"a $what begins or ends with a space, or is `-`")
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
      head.values.getOrElse(name, throw GenerationError(s"$path.tsv: no line `# $name: …`"))
    val body = rest match
      case (_, Header) +: lines => lines
      case (number, _) +: _ => throw bad(path, number, s"not the columns ${Columns.mkString(", ")}")
      case _                => throw GenerationError(s"$path.tsv: no line of the columns")
    val lines = body.map((number, line) => number -> lineOf(path, number, line))
    lines.foldLeft(Set.empty[String]) { case (seen, (number, line)) =>
      if seen(line.key) then throw bad(path, number, s"the key ${Shown(line.key)} twice")
      seen + line.key
    }: Unit
    checkLists(path, head.lists, lines)
    BindingFile(
      path,
      required(Rows),
      required(Generator).toBoolean,
      head.values.get(Model),
      head.values.get(Default).map(_.split('|').toVector),
      head.values.get(Unanswered).fold(Vector.empty)(_.split('|').toVector),
      head.lists.map((_, list) => list),
      head.values.get(Checks).map(checkedOf),
      lines.map((_, line) => line)
    )

  /** What the head says: the values by name, and the closed lists with their lines' numbers. */
  private final case class Head(values: Map[String, String], lists: Vector[(Int, ClosedList)])

  private def checkedOf(value: String): Checked =
    if value.startsWith(Unchecked) then Checked.Unchecked(value.stripPrefix(Unchecked))
    else Checked.By(value)

  /** Each closed list that a line names is in the head, and each of the head is named. */
  private def checkLists(
      path: String,
      lists: Vector[(Int, ClosedList)],
      lines: Vector[(Int, BindingLine)]
  ): Unit =
    val named = for
      (number, line) <- lines
      tpe <- line.tpe match
        case Cell.Settled(tpe)     => Some(tpe)
        case Cell.Open(suggestion) => suggestion
      list <- listOf(tpe)
    yield number -> list
    val known = lists.map((_, list) => list.name).toSet
    named.find((_, list) => !known(list)).foreach { (number, list) =>
      throw bad(path, number, s"no `# $OneOfHead ${Shown(list)}: …` in the head")
    }
    val used = named.map((_, list) => list).toSet
    lists.find((_, list) => !used(list.name)).foreach { (number, list) =>
      throw bad(path, number, s"no line has the type ${oneOf(list.name)}")
    }

  private def headOf(path: String, lines: Vector[(Int, String)]): Head =
    lines.foldLeft(Head(Map.empty, Vector.empty)) { case (found, (number, line)) =>
      def refused(problem: String) = throw bad(path, number, problem)
      line match
        case ListLine(name, values) =>
          if found.lists.exists((_, list) => list.name == name) then
            refused(s"the list $name twice")
          val list = ClosedList(name, values.split(", ", -1).toVector)
          listProblem(list).foreach(refused)
          found.copy(lists = found.lists :+ (number -> list))
        case HeadLine(name, value) if Heads.contains(name) =>
          if found.values.contains(name) then refused(s"`$name` twice")
          headProblem(name, value).foreach(refused)
          found.copy(values = found.values + (name -> value))
        case _ =>
          refused(s"not a head of ${(Heads :+ OneOfHead).mkString(", ")}: ${Shown.quoted(line)}")
    }

  private def headProblem(name: String, value: String): Option[String] =
    val problem = name match
      case Rows if !RowPath.matches(value)               => Some("is the path of the rows")
      case Generator if !Truths(value)                   => Some("is true or false")
      case Model if !TypeName.matches(value)             => Some("is the name of a class")
      case Default | Unanswered if !Words.matches(value) => Some("is names joined by `|`")
      case Checks if !isChecked(value)                   =>
        Some(s"is the file's fingerprint or `$Unchecked{reason}`")
      case _ => None
    problem.map(text => s"`$name` $text: ${Shown.quoted(value)}")

  private def isChecked(value: String): Boolean =
    Fingerprint.matches(value) ||
      (value.startsWith(Unchecked) && !value.stripPrefix(Unchecked).isBlank)

  private def listProblem(list: ClosedList): Option[String] =
    if !TypeName.matches(list.name) then
      Some(s"a list has the name of a class: ${Shown.quoted(list.name)}")
    else if Types(list.name) || Shared.contains(list.name) then
      Some(s"${list.name} is a type already")
    else if list.values.exists(value =>
        value.isBlank || value != value.trim || value.exists(c => c == ',' || c.isControl)
      )
    then Some(s"a list is values joined by `, `: ${Shown.quoted(list.values.mkString(", "))}")
    else if list.values.distinct != list.values then
      Some(s"a value of ${list.name} twice: ${Shown.quoted(list.values.mkString(", "))}")
    else None

  private def lineOf(path: String, number: Int, text: String): BindingLine =
    val cells = text.split("\t", -1).toVector
    if cells.size == Columns.size && cells.exists(_.isBlank) then
      throw bad(path, number, s"an empty column, which is written `$Blank`")
    def filled(cell: String): Option[String] = Some(cell).filter(_ != Blank)
    cells match
      case Vector(key, group, field, prop, tpe, presence, since, columns, basis, doc, note) =>
        val (propBasis, typeBasis, presenceBasis) = basesOf(path, number, basis)
        val line = BindingLine(
          key,
          Cell.parse(group),
          filled(field),
          Cell.parse(prop),
          Cell.parse(tpe),
          Cell.parse(presence),
          filled(since),
          filled(columns).fold(Vector.empty)(_.split("""\|""", -1).toVector),
          propBasis,
          typeBasis,
          presenceBasis,
          filled(doc).getOrElse(""),
          filled(note).getOrElse("")
        )
        problemOf(line).foreach(problem => throw bad(path, number, problem))
        line
      case columns =>
        throw bad(path, number, s"expected ${Columns.size} columns, found ${columns.size}")

  private def basesOf(
      path: String,
      number: Int,
      basis: String
  ): (Option[Basis], Option[Basis], Option[Basis]) =
    val bases = basis.split("/", -1).toVector.map {
      case Blank => None
      case name  =>
        Basis.values
          .find(_.text == name)
          .orElse(throw bad(path, number, s"unknown basis ${Shown.quoted(name)}"))
    }
    bases match
      case Vector(ofProp, ofType, ofPresence) => (ofProp, ofType, ofPresence)
      case _ => throw bad(path, number, "the basis is `{prop}/{type}/{presence}`")
