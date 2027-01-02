package ua.org.wikimedia.mediawiki4s.codegen

import BindingMerge.*
import Cell.{Open, Settled}

/** What made-up rows showed of a module ([[RowFacts]]), put into its metadata file. As a recording
  * ([[BindingMerge]]), they fill in what is open and never change what is settled: where they say
  * otherwise, that is a contradiction to report. A person who has settled a cell against them says
  * so in the line's note, `against the rows: presence`, and why.
  *
  * They settle more than a recording does, for they are every kind of row and not those of one
  * wiki: what brings a key whole, the kind of the column behind it, that 0 or "" stands for none
  * and, where every line of the code ran, that a key is always sent. A number without a kind stays
  * open, for its column may hold an id that nobody has named as one.
  */
object RowMerge:

  /** Merges `facts` into `before`, or into a new file. */
  def apply(facts: RowFacts, asked: Asked, before: Option[BindingFile]): Merged =
    val known = before.fold(Map.empty[String, BindingLine])(_.lines.map(l => l.key -> l).toMap)
    val rows = Rows(facts, asked, known.keySet)
    val lines = rows.keys.map(key => rows.merged(known.getOrElse(key.path, blank(key.path)), key))
    val file = BindingFile(
      facts.path,
      before.fold(facts.rows)(_.rows),
      before.fold(asked.generator)(_.generator),
      before.flatMap(_.model),
      before.flatMap(_.default),
      before.fold(Vector.empty)(_.unanswered),
      before.fold(Vector.empty)(_.lists),
      before.flatMap(_.checked),
      inOrder(before, lines.map(_.line))
    )
    val values = if asked.propValues.isEmpty then Set("") else asked.propValues
    Merged(
      file,
      before.toVector.flatMap(ofHead(_, facts.rows, "the rows are at", asked)) ++
        unknownProps(file, values) ++ lines.flatMap(_.contradictions),
      (known.keySet -- facts.keys.map(_.path)).toVector.sorted
    )

  private val Against = "against the rows"
  private val ImpossibleOnly = "in impossible rows only"

  /** The remarks that each run writes anew, in the order that a new note has them. */
  private val Own =
    Vector(RowTypes, RowElements, RowKinds, Needs, SeenInRows, ImpossibleOnly, SomeBy)

  private val Elements = "[]"
  private val Values = "{}"
  private val Integer = "integer"
  private val Text = "string"
  private val Truth = "boolean"
  private val Array = "array"
  private val Object = "object"

  private val User = "user"
  private val ActorKind = "Actor"

  /** The types that say only what JSON type a value has. */
  private val Plain =
    Set(BindingFile.Text, BindingFile.Number, BindingFile.Truth, BindingFile.Json)

  private def blank(key: String): BindingLine =
    val open = Open(None)
    BindingLine(key, open, None, open, open, open, None, Vector.empty, None, None, None, "", "")

  /** A merged line, and where the rows say otherwise. */
  private final case class Line(line: BindingLine, contradictions: Vector[String])

  private def jsonTypes(key: RowKey): Set[String] =
    key.types.map(json => if json == RowFacts.Time then Text else json)

  /** The note with the remarks of this run in the place of those of the last. */
  private def noted(note: String, remarks: Vector[Remark]): String =
    val fresh = remarks.filter(_.items.nonEmpty)
    val parts = note.split(RemarkEnd).toVector.filter(_.nonEmpty)
    def labelOf(part: String): Option[String] = Own.find(label => part.startsWith(s"$label: "))
    val kept = parts.flatMap(part =>
      labelOf(part) match
        case None        => Some(part)
        case Some(label) => fresh.find(_.label == label).map(_.text)
    )
    val placed = parts.flatMap(labelOf).toSet
    (kept ++ fresh.filterNot(remark => placed(remark.label)).map(_.text)).mkString(RemarkEnd)

  private final class Rows(facts: RowFacts, asked: BindingMerge.Asked, lined: Set[String]):
    private val byPath = facts.keys.map(key => key.path -> key).toMap

    private def parentOf(path: String): String = path.take(path.lastIndexOf('.') + 1)
    private def nameOf(path: String): String = path.drop(parentOf(path).length)

    private def flagsOf(path: String): Set[String] =
      if nameOf(path) == User then ActorFlags.filter(flag => byPath.contains(parentOf(path) + flag))
      else Set.empty

    private def folded(path: String): Boolean =
      flagsOf(parentOf(path) + User)(nameOf(path)) && byPath.contains(parentOf(path) + User)

    /** The keys that get a line: an array's elements and a map's values are in their parent's, and
      * the flags that a user is read by in the user's. That it is hidden from others (`userhidden`)
      * is none of these: no reader of a user tells it.
      */
    val keys: Vector[RowKey] = facts.keys.filterNot(key =>
      key.path.endsWith(Elements) || key.path.endsWith(Values) ||
        (folded(key.path) && !lined(key.path))
    )

    /** The line with its open cells filled in, and where the rows say otherwise. */
    def merged(line: BindingLine, key: RowKey): Line =
      val prop = if key.parts.isEmpty then Open(None) else Settled(Props(key.parts).text)
      val tpe = typeOf(key)
      val (filledType, ofType) = typeFrom(line, tpe)
      val presence = presenceOf(key, filledType)
      val (filledPresence, ofPresence) = presenceFrom(line, presence, filledType)
      val filledProp = if line.prop.isOpen && !prop.isOpen then prop else line.prop
      def basis(before: Cell, after: Cell, known: Option[Basis]): Option[Basis] =
        if before.isOpen && !after.isOpen then Some(Basis.Rows) else known
      val next = line.copy(
        group = if line.group.isOpen then groupOf(line.key, filledProp, asked) else line.group,
        prop = filledProp,
        tpe = filledType,
        presence = filledPresence,
        columns = key.columns,
        propBasis = basis(line.prop, filledProp, line.propBasis),
        typeBasis = basis(line.tpe, filledType, line.typeBasis),
        presenceBasis = basis(line.presence, filledPresence, line.presenceBasis),
        note = noted(line.note, remarks(key, filledType, filledPresence))
      )
      val unfit = BindingFile.problemOf(next)
      val problems = propProblem(line, prop) ++ typeProblem(line, key, tpe) ++ ofType ++
        presenceProblem(line, key, presence) ++ ofPresence ++ unfit
      Line(
        if unfit.isEmpty then next else line,
        problems.toVector.map(problem => s"${Shown(line.key)}: $problem")
      )

    /** The type that the rows settle, suggest or leave open. */
    private def typeOf(key: RowKey): Cell =
      if key.types == Set(Array) then
        byPath.get(key.path + Elements).map(valueType) match
          case Some(Settled(tpe))    => Settled(BindingFile.vectorOf(tpe))
          case Some(Open(Some(tpe))) => Open(Some(BindingFile.vectorOf(tpe)))
          case _                     => Open(None)
      else if flagsOf(key.path).nonEmpty && key.types == Set(Text) then
        Settled(BindingFile.ActorByFlags)
      else valueType(key)

    private def valueType(key: RowKey): Cell = (key.types.toVector, key.kinds.toVector) match
      case (Vector(json), Vector(kind)) =>
        val fits = jsonOf(kind) == jsonTypes(key).headOption &&
          (kind == BindingFile.Time) == (json == RowFacts.Time)
        if fits then Settled(kind) else Open(None)
      case (Vector(Text), Vector())          => Settled(BindingFile.Text)
      case (Vector(Truth), Vector())         => Settled(BindingFile.Truth)
      case (Vector(Object), Vector())        => Settled(BindingFile.Json)
      case (Vector(Integer), Vector())       => Open(Some(BindingFile.Number))
      case (Vector(RowFacts.Time), Vector()) => Open(Some(BindingFile.Time))
      case _                                 => Open(None)

    /** The line's type with what the rows say, and where the line's note has another JSON type that
      * a recording met.
      */
    private def typeFrom(line: BindingLine, rows: Cell): (Cell, Option[String]) =
      (line.tpe, rows) match
        case (Settled(_), _)     => (line.tpe, None)
        case (_, Settled(value)) =>
          def beside(tpe: String, label: String): Set[String] =
            itemsOf(line.note, label)
              .fold(Set.empty)(met => jsonOf(tpe).fold(Set.empty)(met - _))
          val met = beside(value, RecordedAs) ++
            elementOf(value).fold(Set.empty)(beside(_, ElementsAs))
          if met.isEmpty then (rows, None)
          else (line.tpe, Some(s"type `$value` by the rows, but ${said(met)} in the recording"))
        case (Open(None), _) => (rows, None)
        case _               => (line.tpe, None)

    private def said(items: Set[String]): String = items.toVector.sorted.mkString(", ")

    /** What the rows say of the presence, for a value of the type: 0 and "" stand for none of an
      * id, a time, a user and a title, and where the type is open nobody knows yet whether they do.
      */
    private def presenceOf(key: RowKey, tpe: Cell): Cell =
      val absent = key.missing || key.isNull
      val none = key.zero || key.empty
      def sent: Cell =
        if key.needs.nonEmpty && !nested(key.path) then Open(Some(BindingFile.Optional))
        else if facts.covered && key.needs.isEmpty && key.parts.nonEmpty then
          Settled(BindingFile.Always)
        else Open(Some(BindingFile.Always))
      val byAbsence = if absent then Settled(BindingFile.Optional) else sent
      if key.types == Set(Truth) then
        if key.missing && !key.isNull && !key.falseSeen then Settled(BindingFile.Flag)
        else byAbsence
      else
        tpe match
          // There is no reader of such a user whose name may be empty.
          case Settled(BindingFile.ActorByFlags) if none => Open(Some(BindingFile.Optional))
          case Settled(known) if none && BindingFile.NoneByEmpty(known) =>
            Settled(BindingFile.NoneIfEmpty)
          case Open(suggested) if none =>
            if suggested.exists(BindingFile.NoneByEmpty) then Open(Some(BindingFile.NoneIfEmpty))
            else Open(named(byAbsence))
          case _ => byAbsence

    /** The line's presence with what the rows say, and where its note has what a recording met and
      * they did not.
      */
    private def presenceFrom(line: BindingLine, rows: Cell, tpe: Cell): (Cell, Option[String]) =
      def met(states: Option[String]): (Cell, Option[String]) = states match
        case None        => (rows, None)
        case Some(state) =>
          val value = named(rows).getOrElse("")
          (line.presence, Some(s"`$value` by the rows, but $state in the recording"))
      (line.presence, rows) match
        case (Settled(_), _)                  => (line.presence, None)
        case (_, Settled(BindingFile.Always)) =>
          met(
            itemsOf(line.note, MissingIn)
              .map(states => s"missing in ${said(states)}")
              .orElse(zeroMet(line, tpe))
          )
        case (_, Settled(BindingFile.Flag)) =>
          met(Option.when(says(line.note, Seen, False))(False))
        case (_, Settled(BindingFile.Optional))              => met(zeroMet(line, tpe))
        case (_, Settled(_))                                 => (rows, None)
        case (Open(Some(_)), Open(Some(BindingFile.Always))) => (line.presence, None)
        case _                                               => (rows, None)

    private def zeroMet(line: BindingLine, tpe: Cell): Option[String] =
      Option.when(
        named(tpe).exists(BindingFile.NoneByEmpty) && says(line.note, Seen, ZeroOrEmpty)
      )(ZeroOrEmpty)

    private def excused(line: BindingLine, column: String, basis: Option[Basis]): Boolean =
      basis.contains(Basis.Source) && says(line.note, Against, column)

    /** A settled cell and what the rows have for it, unless a person has written down the reason.
      */
    private def against(
        line: BindingLine,
        column: String,
        value: String,
        basis: Option[Basis],
        rows: Option[String]
    ): Option[String] =
      for
        other <- rows
        source <- basis
        if !excused(line, column, basis)
      yield s"$column `$value` (${source.text}), but $other"

    private def byRows(value: String): String = s"`$value` by the rows"

    private def propProblem(line: BindingLine, rows: Cell): Option[String] =
      def same(one: String, other: String): Boolean =
        def sets(text: String) = Props.of(text).parts.map(_.toSet).toSet
        sets(one) == sets(other)
      (line.prop, rows) match
        case (Settled(value), Settled(other)) if !same(value, other) =>
          against(line, "prop", value, line.propBasis, Some(byRows(other)))
        case _ => None

    /** Where a settled type does not read what the rows have, or is another kind than theirs. That
      * a text or a number of no kind has one that a person has read is no fault.
      */
    private def typeProblem(line: BindingLine, key: RowKey, rows: Cell): Option[String] =
      line.tpe match
        case Open(_)      => None
        case Settled(tpe) =>
          def unread(tpe: String, key: RowKey): Set[String] =
            val times = if tpe == BindingFile.Time then key.types - RowFacts.Time else Set.empty
            jsonOf(tpe).fold(Set.empty)(jsonTypes(key) - _) ++ times
          val elements = for
            element <- elementOf(tpe)
            values <- byPath.get(key.path + Elements)
          yield unread(element, values)
          val types = unread(tpe, key) ++ elements.getOrElse(Set.empty)
          // The kind that the columns of a plain type have, where nobody knows which.
          val kinds = byPath
            .get(key.path + Elements)
            .filter(_ => elementOf(tpe).isDefined)
            .getOrElse(key)
            .kinds
          val flagged = flagsOf(key.path).forall(flag => lined(parentOf(key.path) + flag))
          val other = rows match
            case _ if types.nonEmpty => Some(s"${said(types)} in the rows")
            case Settled(BindingFile.ActorByFlags) if flagged && tpe == ActorKind        => None
            case Settled(kind) if kind != tpe && !Plain(elementOf(kind).getOrElse(kind)) =>
              Some(byRows(kind))
            case _ if kinds.size > 1 && Plain(elementOf(tpe).getOrElse(tpe)) =>
              Some(s"of the kinds ${said(kinds)} in the rows")
            case _ => None
          against(line, "type", tpe, line.typeBasis, other)

    private def presenceProblem(line: BindingLine, key: RowKey, rows: Cell): Option[String] =
      line.presence match
        case Open(_)        => None
        case Settled(value) =>
          // Whether an empty text means none is a person's to say, where there is one.
          val readAsNone = value == BindingFile.NoneIfEmpty && key.empty &&
            line.tpe.match
              case Settled(tpe) => !BindingFile.NoneByEmpty(tpe)
              case Open(_)      => true
          val other = rows match
            case Settled(seen) if seen != value && !readAsNone                   => Some(seen)
            case Open(Some(seen)) if seen != value && seen != BindingFile.Always => Some(seen)
            case _                                                               => None
          against(line, "presence", value, line.presenceBasis, other.map(byRows))

    private def remarks(key: RowKey, tpe: Cell, presence: Cell): Vector[Remark] =
      val values = byPath.getOrElse(key.path + Elements, key)
      val untyped = tpe == Open(None)
      def odd(key: RowKey): Set[String] =
        if untyped && (key.types.size > 1 || key.types == Set("float")) then key.types
        else Set.empty
      val states = Vector(
        Zero -> key.zero,
        Empty -> key.empty,
        Missing -> key.missing,
        Null -> key.isNull
      ).collect { case (state, true) => state }.toSet
      val isText =
        named(tpe).exists(tpe => tpe == BindingFile.Text || BindingFile.listOf(tpe).isDefined)
      Vector(
        Remark(RowTypes, odd(key)),
        Remark(
          RowElements,
          if values eq key then Set.empty
          else if untyped && values.types == Set(Array) then values.types
          else odd(values)
        ),
        Remark(RowKinds, if untyped && values.types.size == 1 then values.kinds else Set.empty),
        Remark(Needs, key.needs.toSet),
        Remark(
          SeenInRows,
          if presence.isOpen then states
          else if isText then states.intersect(Set(Empty))
          else Set.empty
        ),
        Remark(ImpossibleOnly, key.onlyImpossible.toSet),
        Remark(SomeBy, key.partly -- key.parts.flatten)
      )
