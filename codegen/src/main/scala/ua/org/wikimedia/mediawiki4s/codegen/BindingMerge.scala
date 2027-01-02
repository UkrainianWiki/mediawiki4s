package ua.org.wikimedia.mediawiki4s.codegen

import java.util.Locale

import Cell.{Open, Settled}

/** What a recording shows of a module, put into its metadata file. A recording fills in what is
  * open and never changes what is settled: where it says otherwise, that is a contradiction to
  * report, and the same recording reports it each time. What it cannot show stays open, with a
  * suggestion where there is one: that a key is always there, that 0 or "" means none, that an id
  * or a name can be absent and never 0 or "", and, but for the `*` lines of `id-keys.tsv`, which
  * thing an id or a name is of. What had left a cell open is in the line's note, so that a later
  * recording that shows less does not settle it.
  *
  * Three things look like a plain number or text and are settled as one: a number with a fraction
  * that was seen whole only, an id or a name that neither its key's name nor a seeded value tells,
  * and a key that has another JSON type in a state that was not seeded.
  */
object BindingMerge:

  /** What the module's snapshot says: its prop values, empty for a module without a prop parameter,
    * and whether it can be a generator.
    */
  final case class Asked(propValues: Set[String], generator: Boolean)

  object Asked:
    private val PropName = "prop"

    def of(module: SnapshotModule): Asked =
      val values = module.parameters
        .find(_.name == PropName)
        .map(prop => prop.values.toSet -- prop.internalValues)
      Asked(values.getOrElse(Set.empty), module.generator)

  /** @param file
    *   the file with what the recording filled in
    * @param contradictions
    *   where the recording says otherwise than a settled cell
    * @param notSeen
    *   the file's keys that the recording does not have, whose lines stay
    */
  final case class Merged(
      file: BindingFile,
      contradictions: Vector[String],
      notSeen: Vector[String]
  )

  /** Merges `recording` into `before`, or into a new file; `everywhere` holds the `*` lines of
    * `id-keys.tsv`, the kind by the key. A [[GenerationError]] when the recording kept no row: it
    * would show nothing and pass for a module without keys.
    */
  def apply(
      recording: Recording,
      asked: Asked,
      everywhere: Map[String, String],
      before: Option[BindingFile]
  ): Merged =
    if recording.keptRows == 0 then
      throw GenerationError(s"${recording.path}: the recording has no kept row of the seeded wiki")
    val known = before.fold(Map.empty[String, BindingLine])(_.lines.map(l => l.key -> l).toMap)
    val facts = Facts(recording, asked, everywhere, known.keySet)
    val ofAnyShape = before.toVector.flatMap(shapeless)
    val lines = facts.keys
      .filter(fact =>
        known.contains(fact.path) ||
          !(facts.folded(fact.path) || ofAnyShape.exists(under(_, fact.path)))
      )
      .map { fact =>
        known
          .get(fact.path)
          .fold(Line(facts.lineOf(fact), Vector.empty))(facts.merged(_, fact))
      }
    val notSeen = known.keySet -- recording.keys.map(_.path)
    val file = BindingFile(
      recording.path,
      before.fold(recording.rows)(_.rows),
      before.fold(asked.generator)(_.generator),
      before.flatMap(_.model),
      before.flatMap(_.default),
      facts.unanswered.toVector.sorted,
      before.fold(Vector.empty)(_.lists),
      before.flatMap(_.checked),
      inOrder(before, lines.map(_.line))
    )
    Merged(
      file,
      before.toVector.flatMap(ofHead(_, recording.rows, "recorded at", asked)) ++
        before.toVector.flatMap(unknownProps(_, facts.allValues)) ++
        lines.flatMap(_.contradictions),
      notSeen.toVector.sorted
    )

  /** The keys whose objects are data of any shape: the rows or a person settled them as JSON, and
    * the file has no line of what is in them. What one wiki has there is no news.
    */
  private def shapeless(file: BindingFile): Vector[String] =
    for
      line <- file.lines
      if line.typeBasis.exists(Set(Basis.Rows, Basis.Source))
      tpe <- named(line.tpe)
      if elementOf(tpe).getOrElse(tpe) == BindingFile.Json
      if !file.lines.exists(other => under(line.key, other.key))
    yield line.key

  private[codegen] def under(holder: String, key: String): Boolean =
    Vector(".", Elements, Values).exists(mark => key.startsWith(holder + mark))

  /** The lines of `before` in its order, those of `merged` in their place, and after them the new
    * ones by name: the order is that of the fields, which a person gives them.
    */
  private[codegen] def inOrder(
      before: Option[BindingFile],
      merged: Vector[BindingLine]
  ): Vector[BindingLine] =
    val old = before.fold(Vector.empty)(_.lines)
    val byKey = merged.map(line => line.key -> line).toMap
    val own = old.map(_.key).toSet
    old.map(line => byKey.getOrElse(line.key, line)) ++
      merged.filterNot(line => own(line.key)).sortBy(_.key)

  /** A merged line, and where the recording says otherwise. */
  private final case class Line(line: BindingLine, contradictions: Vector[String])

  /** Where the head says otherwise than the place of the rows, which `seen` them, and the snapshot.
    */
  private[codegen] def ofHead(
      file: BindingFile,
      rows: String,
      seen: String,
      asked: Asked
  ): Vector[String] =
    Vector(
      Option.when(file.rows != rows)(s"$Rows: ${Shown(file.rows)}, but $seen ${Shown(rows)}"),
      Option.when(file.generator != asked.generator)(
        s"$Generator: ${file.generator}, but ${asked.generator} in the snapshot"
      )
    ).flatten

  /** The settled prop values that the module does not have. */
  private[codegen] def unknownProps(file: BindingFile, values: Set[String]): Vector[String] =
    for
      line <- file.lines
      props <- line.props.toVector
      value <- props.values.filterNot(values)
    yield s"${Shown(line.key)}: ${Shown(value)} is no value of the module's prop"

  private val Rows = "rows"
  private val Generator = "generator"

  // The remarks of a note, `{label}: {item}, {item}`, joined by `; `.
  private val BroughtBy = "brought by"
  private[codegen] val MissingIn = "missing in"
  private[codegen] val RecordedAs = "recorded as"
  private[codegen] val ElementsAs = "elements recorded as"
  private[codegen] val Seen = "seen"
  private val SeenIn = "seen in"
  private[codegen] val ZeroOrEmpty = "0 or empty"
  private[codegen] val False = "false"
  private val Reads = "reads"
  private val SomeTimes = "some times"
  private val Match = "values match"
  private val SomeMatch = "some values match"
  private val Shape = "shape"
  private val NotAnswered = "not answered to"
  // Those of the rows tool's facts (RowMerge).
  private[codegen] val RowTypes = "types in rows"
  private[codegen] val RowElements = "elements in rows"
  private[codegen] val RowKinds = "kinds in rows"
  private[codegen] val SeenInRows = "seen in rows"
  private[codegen] val SomeBy = "some of it by"
  private[codegen] val Needs = "needs"
  private[codegen] val Missing = "missing"
  private[codegen] val Null = "null"
  private[codegen] val Zero = "0"
  private[codegen] val Empty = "empty"
  private[codegen] val RemarkEnd = "; "
  private val ItemEnd = ", "

  private[codegen] final case class Remark(label: String, items: Set[String]):
    def text: String = s"$label: ${items.toVector.sorted.mkString(ItemEnd)}"

  private[codegen] def itemsOf(note: String, label: String): Option[Set[String]] =
    note
      .split(RemarkEnd)
      .find(_.startsWith(s"$label: "))
      .map(_.stripPrefix(s"$label: ").split(ItemEnd).toSet)

  private[codegen] def says(note: String, label: String, item: String): Boolean =
    itemsOf(note, label).exists(_(item))

  /** Whether the note holds a reason for which a type was left open without a suggestion. */
  private def typeLeftOpen(note: String): Boolean =
    (Vector(RecordedAs, ElementsAs, Match, SomeMatch, Shape) ++ RowReasons)
      .exists(itemsOf(note, _).isDefined) || says(note, Seen, SomeTimes)

  /** Why the rows left a type open. */
  private[codegen] val RowReasons = Vector(RowTypes, RowElements, RowKinds)

  /** The note with the remarks, those of one label joined: a note has each label once. */
  private def noteOf(remarks: Vector[Remark]): String =
    remarks
      .map(_.label)
      .distinct
      .map(label => Remark(label, remarks.filter(_.label == label).flatMap(_.items).toSet).text)
      .mkString(RemarkEnd)

  /** A note with the remarks of a newer recording: one with the same label takes the new items too,
    * any other text stays as it is.
    */
  private def noted(note: String, newer: String): String =
    val parts = note.split(RemarkEnd).toVector.filter(_.nonEmpty)
    newer
      .split(RemarkEnd)
      .toVector
      .filter(_.nonEmpty)
      .foldLeft(parts) { (kept, remark) =>
        val label = remark.takeWhile(_ != ':')
        val items = itemsOf(remark, label).getOrElse(Set.empty)
        kept.indexWhere(_.startsWith(s"$label: ")) match
          case -1 => kept :+ remark
          case at =>
            val both = itemsOf(kept(at), label).getOrElse(Set.empty) ++ items
            kept.updated(at, Remark(label, both).text)
      }
      .mkString(RemarkEnd)

  /** An open type with what the recording says: a suggestion where there was none; a settled type
    * in place of a suggestion only from a `*` line or the flags beside a user, and nowhere one
    * where the note has a reason against it. A suggestion that the recording agrees with is
    * settled. A match that is gone is no evidence against a kind.
    */
  private def typeFrom(line: BindingLine, fresh: Typed): Typed =
    val before = Typed(line.tpe, line.typeBasis)
    val strong =
      fresh.basis.contains(Basis.Table) || fresh.cell == Settled(BindingFile.ActorByFlags)
    def againstStrong =
      (Vector(RecordedAs, Shape) ++ RowReasons).exists(itemsOf(line.note, _).isDefined)
    // An array seen empty only is no reason against one with elements, nor against an object,
    // which PHP writes as an empty array where it has no keys.
    def noteFor(tpe: String) =
      if jsonOf(tpe).forall(EmptyOrObject) then
        line.note.split(RemarkEnd).filterNot(_ == EmptyArray.text).mkString(RemarkEnd)
      else line.note
    (before.cell, fresh.cell) match
      case (Settled(_), _) | (Open(Some(_)), Open(_)) => before
      // The rows suggest a number that no column tells more of, and the recording knows no more.
      case (Open(Some(one)), Settled(other)) if one == other && !typeLeftOpen(line.note) => fresh
      case (Open(None), Open(_)) if RowReasons.exists(itemsOf(line.note, _).isDefined)   => before
      case (Open(None), Open(_))                                                         => fresh
      case _ if strong && !againstStrong                                                 => fresh
      case (Open(None), Settled(tpe)) if !typeLeftOpen(noteFor(tpe))                     => fresh
      case _                                                                             => before

  /** The flags that a user is read by, which then get no line. */
  private[codegen] val ActorFlags = Set("anon", "temp")

  private def joined(values: String*): String =
    values.flatMap(_.split('|')).distinct.sorted.mkString("|")

  private[codegen] def nested(key: String): Boolean = key.contains('.')

  /** The prop value's own name when there is one; a nested key belongs to its parent's, and a
    * module without prop values has no groups.
    */
  private[codegen] def groupOf(key: String, prop: Cell, asked: Asked): Cell = prop match
    case _ if nested(key) || asked.propValues.isEmpty      => Settled("")
    case Settled(value) if Props.of(value).single.nonEmpty => Settled("")
    case _                                                 => Open(None)

  private val ExamplesRemark = Remark(SeenIn, Set("MediaWiki's examples only"))

  private val Elements = "[]"
  private val Values = "{}"

  private val Integer = "integer"
  private val Text = "string"
  private val Truth = "boolean"
  private val Array = "array"
  private val Object = "object"
  private val JsonNull = "null"
  private val MayMiss = Set(BindingFile.Optional, BindingFile.NoneIfEmpty)
  private val EmptyOrObject = Set(Array, Object)

  /** What the note of an open type has for an array that was seen without elements only. */
  private val EmptyArray = Remark(RecordedAs, Set(Array))

  /** The type of a JSON value that names nothing. */
  private val PlainTypes = Map(
    Text -> BindingFile.Text,
    Integer -> BindingFile.Number,
    Truth -> BindingFile.Truth,
    Object -> BindingFile.Json
  )

  private val TextTypes =
    IdKeys.TitleKinds ++ IdKeys.UserKinds ++
      Set(BindingFile.Text, BindingFile.Time, BindingFile.ActorByFlags)

  /** The JSON type a value of the type has; None for any. */
  private[codegen] def jsonOf(tpe: String): Option[String] =
    if tpe == BindingFile.Json then None
    else if tpe == BindingFile.Truth then Some(Truth)
    else if tpe == BindingFile.Object then Some(Object)
    else if BindingFile.Shared.contains(tpe) then None
    else if TextTypes(tpe) || BindingFile.listOf(tpe).contains(tpe.stripPrefix("one-of:")) then
      Some(Text)
    else if elementOf(tpe).isDefined then Some(Array)
    else Some(Integer)

  private val VectorType = """Vector\[(.+)\]""".r

  private[codegen] def elementOf(tpe: String): Option[String] = tpe match
    case VectorType(element) => Some(element)
    case _                   => None

  /** A type cell with its basis. */
  private final case class Typed(cell: Cell, basis: Option[Basis]):
    /** The type as no more than a suggestion. */
    def asSuggestion: Typed = cell match
      case Settled(tpe) => Typed.suggested(tpe)
      case Open(_)      => this
    def vector: Typed = copy(cell = cell match
      case Settled(tpe)    => Settled(BindingFile.vectorOf(tpe))
      case Open(suggested) => Open(suggested.map(BindingFile.vectorOf)))

  private object Typed:
    val Unknown: Typed = Typed(Open(None), None)
    def suggested(tpe: String): Typed = Typed(Open(Some(tpe)), None)
    def recorded(tpe: String): Typed = Typed(Settled(tpe), Some(Basis.Recorded))

  /** What a key's name tells of its value: a kind, or only that it is some id. */
  private enum Hint:
    case Of(tpe: String)
    case SomeId

  /** The ends of an integer's name and the kind each tells, the longer before the shorter. */
  private val IdNames: Vector[(String, String)] = Vector(
    "pageid" -> "PageId",
    "userid" -> "UserId",
    "revid" -> "RevisionId",
    "oldid" -> "RevisionId",
    "logid" -> "LogId",
    "rcid" -> "RecentChangeId",
    "namespace" -> IdKeys.NamespaceKind
  )
  private val NamespaceName = "ns"
  private val IdEnd = "id"

  /** The ends of a text's name and the type each tells. */
  private val TextNames: Vector[(String, String)] = Vector(
    "title" -> "PageTitle",
    "user" -> "Actor",
    "timestamp" -> BindingFile.Time,
    "expiry" -> BindingFile.Time
  )

  private def hintOf(name: String, json: String): Option[Hint] =
    val lower = name.toLowerCase(Locale.ROOT)
    def told(names: Vector[(String, String)]): Option[Hint] =
      names.collectFirst { case (end, tpe) if lower.endsWith(end) => Hint.Of(tpe) }
    val someId = Option.when(lower.endsWith(IdEnd))(Hint.SomeId)
    json match
      case Integer if lower == NamespaceName => Some(Hint.Of(IdKeys.NamespaceKind))
      case Integer                           => told(IdNames).orElse(someId)
      // An id written as a text is read as an id or kept as a text: a person decides.
      case Text => told(TextNames).orElse(someId)
      case _    => None

  /** The kinds of a name. Texts are seldom equal by chance, where the ids of a small wiki are small
    * numbers that often are.
    */
  private val NameKinds = IdKeys.TitleKinds ++ IdKeys.UserKinds

  private val IdKinds = IdKeys.Kinds -- TextTypes - IdKeys.NamespaceKind

  /** The type a cell names, settled or suggested. */
  private[codegen] def named(cell: Cell): Option[String] = cell match
    case Settled(tpe)    => Some(tpe)
    case Open(suggested) => suggested

  /** What was seen of a key's presence, in this recording or, by the line's note, in an earlier
    * one.
    */
  private final case class Evidence(missing: Boolean, zeroOrEmpty: Boolean, wasFalse: Boolean)

  private object Evidence:
    def of(fact: KeyFact, note: String): Evidence =
      Evidence(
        fact.absentIn.nonEmpty || Vector(MissingIn, Needs).exists(itemsOf(note, _).isDefined) ||
          Vector(Missing, Null).exists(says(note, SeenInRows, _)),
        fact.zeroOrEmptySeen || says(note, Seen, ZeroOrEmpty) ||
          Vector(Zero, Empty).exists(says(note, SeenInRows, _)),
        fact.falseSeen || says(note, Seen, False)
      )

  /** The facts of one recording, as lines. */
  private final class Facts(
      recording: Recording,
      asked: Asked,
      everywhere: Map[String, String],
      lined: Set[String]
  ):
    private val byPath = recording.keys.map(fact => fact.path -> fact).toMap

    /** The keys that get a line: an array's elements and a map's values are in their parent's. */
    val keys: Vector[KeyFact] =
      recording.keys.filterNot(fact => fact.path.endsWith(Elements) || fact.path.endsWith(Values))

    /** The prop values of the module; one without a prop parameter has "" alone. */
    val allValues: Set[String] = if asked.propValues.isEmpty then Set("") else asked.propValues

    /** The prop values that brought any key. */
    private val bringing =
      keys.filter(fact => fact.singleValued && !fact.examplesOnly).flatMap(_.presentWith).toSet

    /** The readers that got no answer with any value that brought a key. */
    val unanswered: Set[String] = recording.notAnswered.collect {
      case (reader, values) if bringing.nonEmpty && bringing.subsetOf(values) => reader
    }.toSet

    private def parentOf(path: String): String = path.take(path.lastIndexOf('.') + 1)
    private def nameOf(path: String): String = path.drop(parentOf(path).length)

    private val User = "user"

    /** The flags beside the user at `path`, when it is one read by its flags. */
    private def flagsOf(path: String): Set[String] =
      if nameOf(path) == User then ActorFlags.filter(flag => byPath.contains(parentOf(path) + flag))
      else Set.empty

    /** Whether the key is a flag that a user beside it is read by. */
    def folded(path: String): Boolean =
      val user = parentOf(path) + User
      byPath.contains(user) && flagsOf(user)(nameOf(path))

    def lineOf(fact: KeyFact): BindingLine =
      if fact.examplesOnly then
        BindingLine(
          fact.path,
          Open(None),
          None,
          Open(None),
          Open(None),
          Open(None),
          None,
          Vector.empty,
          None,
          None,
          None,
          "",
          ExamplesRemark.text
        )
      else
        val prop = propOf(fact)
        val typed = typeOf(fact)
        val (presence, presenceBasis) = presenceOf(fact, typed.cell, Evidence.of(fact, ""))
        BindingLine(
          fact.path,
          groupOf(fact.path, prop, asked),
          None,
          prop,
          typed.cell,
          presence,
          None,
          Vector.empty,
          basisOf(prop),
          typed.basis,
          presenceBasis,
          "",
          noteOf(
            broughtRemarks(prop, fact.presentWith) ++ typeRemarks(fact, typed) ++ remarksOf(fact)
          )
        )

    /** The line with its open cells filled in, and where the recording says otherwise. A cell that
      * would not fit a settled one is such a place too, and the line stays.
      */
    def merged(line: BindingLine, fact: KeyFact): Line =
      // The examples fill in nothing, but a value of theirs can still say otherwise than a settled
      // cell. That other rows lack the key says nothing.
      if fact.examplesOnly then
        Line(line, (typeProblems(line, fact) ++ flagProblem(line, fact)).map(shown(line, _)))
      else
        val ofType = typeProblems(line, fact)
        val problems = ofProp(line, fact) ++ ofType ++ ofPresence(line, fact)
        val next = if line.open.isEmpty then line else filled(line, fact, ofType.isEmpty)
        val unfit = BindingFile.problemOf(next)
        Line(
          if unfit.isEmpty then next else line,
          (problems ++ unfit).map(shown(line, _))
        )

    private def shown(line: BindingLine, problem: String): String =
      s"${Shown(line.key)}: $problem"

    private def filled(line: BindingLine, fact: KeyFact, typeHolds: Boolean): BindingLine =
      val typed = typeOf(fact)
      val tpe = typeFrom(line, typed)
      // The examples' remark is no longer true once a seeded row has the key.
      val kept = line.note.split(RemarkEnd).filterNot(_ == ExamplesRemark.text).mkString(RemarkEnd)
      // A settled type is not excused by what contradicts it.
      val onType = if line.tpe.isOpen then typeRemarks(fact, typed) else Vector.empty
      val (presence, presenceBasis) =
        if !line.presence.isOpen || !typeHolds then (line.presence, line.presenceBasis)
        else presenceOf(fact, tpe.cell, Evidence.of(fact, line.note))
      val brought =
        broughtBefore(line) ++ (if fact.singleValued then fact.presentWith else Set.empty)
      val prop = propFrom(line.prop, propOf(fact), brought)
      line.copy(
        group = if line.group.isOpen then groupOf(line.key, prop, asked) else line.group,
        prop = prop,
        propBasis = if line.prop.isOpen then basisOf(prop) else line.propBasis,
        tpe = tpe.cell,
        presence = presence,
        typeBasis = tpe.basis,
        presenceBasis = presenceBasis,
        note = noted(kept, noteOf(broughtRemarks(prop, brought) ++ onType ++ remarksOf(fact)))
      )

    /** The basis of a `prop` that the recording filled in. */
    private def basisOf(prop: Cell): Option[Basis] =
      Option.unless(prop.isOpen)(Basis.Recorded)

    private def propOf(fact: KeyFact): Cell =
      if !fact.singleValued || fact.presentWith.isEmpty then Open(None)
      // Every answer of a module with one prop value asked for it, so that nothing tells them apart.
      else if fact.presentWith == allValues && asked.propValues.size != 1 then
        Settled(BindingFile.Always)
      // A value that brought no key at all, as one that was refused, shows nothing of this one.
      else if fact.presentWith == bringing then Open(Some(BindingFile.Always))
      else
        val values = joined(fact.presentWith.toVector*)
        // Another prop value can bring the flag in a state that was not seeded, and one that
        // brought no key at all can bring this one.
        if stateFlag(fact) || bringing != allValues then Open(Some(values)) else Settled(values)

    /** An open `prop` with what the recording says: the rows of other states show other values and
      * take none away, so that it is settled only where this recording shows all of `brought`, the
      * values seen in this and in earlier ones.
      */
    private def propFrom(before: Cell, fresh: Cell, brought: Set[String]): Cell =
      (before, fresh) match
        case (Settled(_), _) | (_, Open(None)) => before
        // A recording does not tell parts from alternatives.
        case (Open(Some(values)), _) if Props.of(values).parts.size > 1       => before
        case (_, Settled(BindingFile.Always)) | (Open(None), _)               => fresh
        case (_, Settled(seen)) if seen == joined(brought.toVector*)          => fresh
        case (Open(Some(BindingFile.Always)), Open(Some(BindingFile.Always))) => before
        case _ if brought == allValues => Open(Some(BindingFile.Always))
        case _                         => Open(Some(joined(brought.toVector*)))

    /** The prop values that earlier recordings saw bring the key of an open `prop`. */
    private def broughtBefore(line: BindingLine): Set[String] = line.prop match
      case Open(Some(BindingFile.Always)) => itemsOf(line.note, BroughtBy).getOrElse(Set.empty)
      case Open(Some(values))             => values.split('|').toSet
      case _                              => Set.empty

    /** Which values are behind a suggested `always`, where the module has more than one. */
    private def broughtRemarks(prop: Cell, brought: Set[String]): Vector[Remark] =
      if prop == Open(Some(BindingFile.Always)) && allValues.size > 1 && brought.nonEmpty then
        Vector(Remark(BroughtBy, brought))
      else Vector.empty

    /** A boolean that was not seen `false`: it is there in some state alone, as of a hidden user,
      * also when every kept row was in that state.
      */
    private def stateFlag(fact: KeyFact): Boolean =
      fact.types == Set(Truth) && !fact.falseSeen

    /** The paths of the objects with the form of any shape: each row has other keys in them. */
    private val varying: Set[String] =
      recording.keys.filter(_.absentIn.nonEmpty).map(fact => holderOf(fact.path)).toSet - ""

    private def holderOf(path: String): String = parentOf(path).stripSuffix(".")

    /** Whether the key is somewhere under a value of more than one JSON type, or in an object whose
      * keys differ between rows: what such a value holds is data of any shape, and the recording
      * shows some of it.
      */
    private def underLoose(path: String): Boolean =
      val parent = holderOf(path)
      def holders(at: String): Vector[String] =
        if at.endsWith(Elements) || at.endsWith(Values) then
          at +: holders(at.dropRight(Elements.length))
        else Vector(at)
      parent.nonEmpty && (varying(parent) ||
        holders(parent).exists(at => byPath.get(at).exists(mixed)) || underLoose(parent))

    /** PHP writes an object without keys as an empty array, which is no second shape. */
    private def mixed(fact: KeyFact): Boolean =
      fact.types.size > 1 &&
        (fact.types != EmptyOrObject || byPath.contains(fact.path + Elements))

    private def typeOf(fact: KeyFact): Typed =
      val typed = typeAlone(fact)
      if underLoose(fact.path) then typed.asSuggestion else typed

    private def typeAlone(fact: KeyFact): Typed =
      val flags = flagsOf(fact.path)
      fact.types.toVector match
        case Vector(Text) if flags.nonEmpty => Typed.recorded(BindingFile.ActorByFlags)
        case Vector(Array)                  => elementsOf(fact.path)
        case Vector(json)        => tableOf(fact.path, json).getOrElse(byName(fact, json))
        case _ if flags.nonEmpty => Typed.suggested(BindingFile.ActorByFlags)
        case _                   => Typed.Unknown

    /** The `*` line of a key of the row itself: the lines are of the object a selection reads. */
    private def tableOf(path: String, json: String): Option[Typed] =
      everywhere
        .get(path)
        .filter(kind => jsonOf(kind).contains(json))
        .map(kind => Typed(Settled(kind), Some(Basis.Table)))

    private def elementsOf(path: String): Typed =
      byPath.get(path + Elements).fold(Typed.Unknown) { element =>
        element.types.toVector match
          case Vector(Array) => Typed.Unknown
          case Vector(json)  =>
            byName(element.copy(path = path.stripSuffix("s")), json).vector
          case _ => Typed.Unknown
      }

    private def byName(fact: KeyFact, json: String): Typed =
      val whole = fact.matches.filter(NameKinds)
      hintOf(nameOf(fact.path), json) match
        case _ if fact.timesOnly => Typed.suggested(BindingFile.Time)
        case Some(Hint.Of(tpe))  => Typed.suggested(tpe)
        case Some(Hint.SomeId)   =>
          fact.matches.filter(IdKinds).toVector match
            case Vector(kind) if json == Integer => Typed.suggested(kind)
            case _                               => Typed.Unknown
        case None if json == Text && (whole ++ fact.someMatches).nonEmpty =>
          (if whole.nonEmpty then whole else fact.someMatches).toVector match
            case Vector(kind) => Typed.suggested(kind)
            case _            => Typed.Unknown
        case None if fact.timesSeen => Typed.Unknown
        case None                   => PlainTypes.get(json).fold(Typed.Unknown)(Typed.recorded)

    /** What is left open, or settled, for the type of the line and what was seen. */
    private def presenceOf(fact: KeyFact, tpe: Cell, seen: Evidence): (Cell, Option[Basis]) =
      def recorded(presence: String) = (Settled(presence), Some(Basis.Recorded))
      def suggested(presence: String) = (Open(Some(presence)), None)
      val emptyIsNone = named(tpe).forall(BindingFile.WithEmpty)
      if fact.types == Set(Truth) && seen.missing && !seen.wasFalse then
        // A nested one can be written as `false` in an object that was not seeded.
        if tpe == Settled(BindingFile.Truth) && !nested(fact.path) then recorded(BindingFile.Flag)
        else suggested(BindingFile.Flag)
      else if seen.zeroOrEmpty && emptyIsNone then suggested(BindingFile.NoneIfEmpty)
      else if seen.missing then
        tpe match
          case Settled(known) if !BindingFile.MaybeNone(known) => recorded(BindingFile.Optional)
          case _                                               => suggested(BindingFile.Optional)
      else suggested(BindingFile.Always)

    /** The fact that holds the values: of an array, its elements'. */
    private def valued(fact: KeyFact): KeyFact = byPath.getOrElse(fact.path + Elements, fact)

    /** What the type was taken from, or why it was left open. */
    private def typeRemarks(fact: KeyFact, typed: Typed): Vector[Remark] =
      val values = valued(fact)
      val kinds = named(typed.cell).map(tpe => elementOf(tpe).getOrElse(tpe)) match
        // Numbers are often equal by chance, so that a match settles nothing; a person sees it.
        case Some(BindingFile.Number) => IdKinds
        case Some(tpe)                => Set(tpe)
        case None                     => NameKinds
      def odd(types: Set[String], plain: Set[String]): Set[String] =
        if types.size > 1 || !types.subsetOf(plain) then types else Set.empty
      val unknown = typed.cell == Open(None)
      val ofType = Vector(
        Remark(Reads, flagsOf(fact.path)),
        Remark(RecordedAs, odd(fact.types, PlainTypes.keySet + Array)),
        if unknown && (values eq fact) && fact.types == Set(Array) then EmptyArray
        else Remark(RecordedAs, Set.empty),
        Remark(
          ElementsAs,
          if values eq fact then Set.empty else odd(values.types, PlainTypes.keySet)
        ),
        Remark(Match, values.matches.intersect(kinds)),
        Remark(SomeMatch, values.someMatches.intersect(kinds)),
        Remark(Seen, if values.timesSeen && !values.timesOnly then Set(SomeTimes) else Set.empty),
        Remark(Shape, if underLoose(fact.path) then Set("differs") else Set.empty)
      )
      ofType.filter(_.items.nonEmpty)

    private def remarksOf(fact: KeyFact): Vector[Remark] =
      val denied = recording.notAnswered.collect {
        case (reader, values) if fact.presentWith.nonEmpty && fact.presentWith.subsetOf(values) =>
          reader
      }
      val seen = Set(ZeroOrEmpty -> fact.zeroOrEmptySeen, False -> fact.falseSeen)
      Vector(
        Remark(MissingIn, fact.absentIn.map((state, _) => state).toSet),
        Remark(Seen, seen.collect { case (value, true) => value }),
        Remark(NotAnswered, denied.toSet -- unanswered)
      ).filter(_.items.nonEmpty)

    /** Where the recording says otherwise than a settled `prop`. A value that brought no key at all
      * says nothing, and a flag's values are those of the states that were seeded. Of several parts
      * one alone may bring the key or not, with a part `always` every value may, and the note has
      * the values that the rows saw bring some of it.
      */
    private def ofProp(line: BindingLine, fact: KeyFact): Vector[String] = line.prop match
      case Settled(value) if fact.singleValued =>
        val props = Props.of(value)
        val settled =
          if props.parts.exists(_.contains(BindingFile.Always)) then allValues
          else props.values.toSet
        val some = itemsOf(line.note, SomeBy).getOrElse(Set.empty)
        val lacking =
          if stateFlag(fact) || props.parts.size > 1 then Set.empty
          else settled.intersect(bringing) -- fact.presentWith
        lacking.toVector.sorted
          .map(one => s"brought by $one, but not in this recording") ++
          (fact.presentWith -- settled -- some).toVector.sorted
            .map(one => s"brought by $one too, which the line lacks")
      case _ => Vector.empty

    /** Where it says otherwise than a settled type. A type that a person read in the source is
      * excused by the JSON types that the note names.
      */
    private def typeProblems(line: BindingLine, fact: KeyFact): Vector[String] = line.tpe match
      case Open(_)      => Vector.empty
      case Settled(tpe) =>
        def excused(label: String): Set[String] =
          if line.typeBasis.contains(Basis.Source) then
            itemsOf(line.note, label).getOrElse(Set.empty)
          else Set.empty
        def others(tpe: String, types: Set[String], label: String): Option[String] =
          // Null is read as missing.
          val none = Set(JsonNull).filter(_ => MayMiss.exists(Settled(_) == line.presence))
          val known = jsonOf(tpe).fold(types)(Set(_)) ++ excused(label) ++ none
          Some(types -- known).filter(_.nonEmpty).map(_.toVector.sorted.mkString(ItemEnd))
        val elements = for
          element <- elementOf(tpe)
          seen <- byPath.get(fact.path + Elements)
          types <- others(element, seen.types, ElementsAs)
        yield s"$tpe, but its elements recorded as $types"
        val unread =
          if tpe == BindingFile.ActorByFlags then Set.empty
          else flagsOf(fact.path).filterNot(flag => lined(parentOf(fact.path) + flag))
        others(tpe, fact.types, RecordedAs)
          .map(types => s"$tpe, but recorded as $types")
          .toVector ++
          elements ++ Option.when(unread.nonEmpty)(
            s"$tpe, which does not read ${unread.toVector.sorted.mkString(ItemEnd)} beside it"
          )

    private def flagProblem(line: BindingLine, fact: KeyFact): Option[String] =
      Option.when(line.presence == Settled(BindingFile.Flag) && fact.falseSeen)(
        "`flag`, but seen false"
      )

    private def ofPresence(line: BindingLine, fact: KeyFact): Vector[String] = line.presence match
      case Settled(BindingFile.Always) =>
        val seen = fact.absentIn.map((state, reader) => s"missing in $state for $reader") ++
          Option.when(fact.zeroOrEmptySeen && undone(line))(s"seen $ZeroOrEmpty")
        seen.map(seen =>
          if line.presenceBasis.contains(Basis.Rows) then
            s"`always` by the rows, but $seen in the recording"
          else s"`always`, but $seen"
        )
      case Settled(BindingFile.Flag) => flagProblem(line, fact).toVector
      case Settled(BindingFile.Optional) if fact.zeroOrEmptySeen && undone(line) =>
        Vector(s"`optional`, but seen $ZeroOrEmpty")
      case _ => Vector.empty

    /** Whether 0 or "" undoes a settled `always` or `optional`: for an id, a name or a time it is
      * none. An empty text may be one, as a person has read then.
      */
    private def undone(line: BindingLine): Boolean =
      named(line.tpe).exists(BindingFile.NoneByEmpty)
