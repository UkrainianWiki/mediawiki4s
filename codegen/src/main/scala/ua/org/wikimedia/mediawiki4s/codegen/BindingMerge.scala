package ua.org.wikimedia.mediawiki4s.codegen

import java.util.Locale

import Cell.{Open, Settled}

/** What a recording shows of a module, put into its metadata file. A recording fills in what is
  * open and never changes what is settled: where it says otherwise, that is a contradiction to
  * report. What it cannot show stays open, with a suggestion where there is one: that a key is
  * always there, that 0 or "" means none, and, but for the `*` lines of `id-keys.tsv`, which thing
  * an id or a name is of.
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
    val facts = Facts(recording, asked, everywhere)
    val known = before.fold(Map.empty[String, BindingLine])(_.lines.map(l => l.key -> l).toMap)
    val seen = facts.keys.filter(fact => known.contains(fact.path) || !facts.folded(fact.path))
    val lines = seen.map { fact =>
      known.get(fact.path).fold(facts.lineOf(fact))(filled(_, facts.lineOf(fact), fact))
    }
    val notSeen = known.keySet -- recording.keys.map(_.path)
    val file = BindingFile(
      recording.path,
      before.fold(recording.rows)(_.rows),
      before.fold(asked.generator)(_.generator),
      before.flatMap(_.default),
      facts.unanswered.toVector.sorted,
      (lines ++ notSeen.toVector.map(known)).sortBy(_.key)
    )
    val rows = before
      .map(_.rows)
      .filter(_ != recording.rows)
      .map(rows => s"$Rows: $rows, but recorded at ${recording.rows}")
    val contradictions = for
      fact <- seen if !fact.examplesOnly
      line <- known.get(fact.path).toVector
      problem <- facts.contradictions(line, fact)
    yield problem
    Merged(file, rows.toVector ++ contradictions, notSeen.toVector.sorted)

  private val Rows = "rows"

  // The remarks of a note, `{label}: {item}, {item}`, joined by `; `.
  private val MissingIn = "missing in"
  private val RecordedAs = "recorded as"
  private val Seen = "seen"
  private val SeenIn = "seen in"
  private val ZeroOrEmpty = "0 or empty"
  private val False = "false"
  private val Reads = "reads"
  private val Match = "values match"
  private val NotAnswered = "not answered to"
  private val RemarkEnd = "; "
  private val ItemEnd = ", "

  private final case class Remark(label: String, items: Set[String]):
    def text: String = s"$label: ${items.toVector.sorted.mkString(ItemEnd)}"

  private def itemsOf(note: String, label: String): Option[Set[String]] =
    note
      .split(RemarkEnd)
      .find(_.startsWith(s"$label: "))
      .map(_.stripPrefix(s"$label: ").split(ItemEnd).toSet)

  private def noteOf(remarks: Vector[Remark]): String = remarks.map(_.text).mkString(RemarkEnd)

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

  /** `line` with its open cells filled in from `fresh`, what the recording says by itself. */
  private def filled(line: BindingLine, fresh: BindingLine, fact: KeyFact): BindingLine =
    if line.open.isEmpty || fact.examplesOnly then line
    else
      val (tpe, typeBasis) =
        if takesType(line, fresh) then (fresh.tpe, fresh.typeBasis) else (line.tpe, line.typeBasis)
      val (presence, presenceBasis) =
        if takesPresence(line, fresh) then presenceFrom(line, fresh)
        else (line.presence, line.presenceBasis)
      val prop = propFrom(line.prop, fresh.prop)
      // The examples' remark is no longer true once a seeded row has the key.
      val kept = line.note.split(RemarkEnd).filterNot(_ == ExamplesRemark.text).mkString(RemarkEnd)
      line.copy(
        group = if line.group.isOpen then groupOf(line.key, prop) else line.group,
        prop = prop,
        tpe = tpe,
        presence = presence,
        typeBasis = typeBasis,
        presenceBasis = presenceBasis,
        note = noted(kept, fresh.note)
      )

  /** Whether an open type takes what the recording says: not one with a suggestion, since a match
    * that is gone is no evidence against a kind, and not one of which an earlier recording saw two
    * JSON types; a `*` line settles any.
    */
  private def takesType(line: BindingLine, fresh: BindingLine): Boolean = line.tpe match
    case Settled(_)    => false
    case Open(Some(_)) => fresh.typeBasis.contains(Basis.Table)
    case Open(None)    =>
      fresh.typeBasis.contains(Basis.Table) || itemsOf(line.note, RecordedAs).isEmpty

  /** Whether an open presence does: not one where an earlier recording saw an empty value, and not
    * an absence for a recording that was never without the key.
    */
  private def takesPresence(line: BindingLine, fresh: BindingLine): Boolean = line.presence match
    case Settled(_)                          => false
    case Open(Some(BindingFile.NoneIfEmpty)) => false
    case Open(Some(BindingFile.Flag))        => !fresh.presence.isOpen
    case Open(_)                             => true

  /** The recording's presence; a flag only where no earlier recording saw the key with `false`. */
  private def presenceFrom(line: BindingLine, fresh: BindingLine): (Cell, Option[Basis]) =
    val wasFalse = itemsOf(line.note, Seen).exists(_(False))
    fresh.presence match
      case Settled(BindingFile.Flag) if wasFalse =>
        (Settled(BindingFile.Optional), fresh.presenceBasis)
      case _ => (fresh.presence, fresh.presenceBasis)

  /** An open `prop` with what the recording says: to suggested values it adds its own, since the
    * rows of other states show other values and take none away.
    */
  private def propFrom(before: Cell, fresh: Cell): Cell = (before, fresh) match
    case (Settled(_), _)                                             => before
    case (Open(Some(BindingFile.Always)), _) | (Open(None), _)       => fresh
    case (Open(_), Settled(BindingFile.Always))                      => fresh
    case (Open(_), Open(None)) | (_, Open(Some(BindingFile.Always))) => before
    case (Open(Some(known)), Settled(seen))    => Open(Some(joined(known, seen)))
    case (Open(Some(known)), Open(Some(seen))) => Open(Some(joined(known, seen)))

  private def joined(values: String*): String =
    values.flatMap(_.split('|')).distinct.sorted.mkString("|")

  private def nested(key: String): Boolean = key.contains('.')

  /** The prop value's own name when there is one; a nested key belongs to its parent's. */
  private def groupOf(key: String, prop: Cell): Cell = prop match
    case _ if nested(key)                                                      => Settled("")
    case Settled(value) if value != BindingFile.Always && !value.contains('|') => Settled("")
    case _                                                                     => Open(None)

  private val ExamplesRemark = Remark(SeenIn, Set("MediaWiki's examples only"))

  private val Elements = "[]"
  private val Values = "{}"

  private val Integer = "integer"
  private val Text = "string"
  private val Truth = "boolean"
  private val Array = "array"
  private val Object = "object"
  private val EmptyOrObject = Set(Array, Object)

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
  private def jsonOf(tpe: String): Option[String] =
    if tpe == BindingFile.Json then None
    else if tpe == BindingFile.Truth then Some(Truth)
    else if TextTypes(tpe) then Some(Text)
    else if elementOf(tpe).isDefined then Some(Array)
    else Some(Integer)

  private val VectorType = """Vector\[(.+)\]""".r

  private def elementOf(tpe: String): Option[String] = tpe match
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

  private val NumbersWithZero = Set(IdKeys.NamespaceKind, BindingFile.Number)

  /** The facts of one recording, as lines. */
  private final class Facts(
      recording: Recording,
      asked: Asked,
      everywhere: Map[String, String]
  ):
    private val byPath = recording.keys.map(fact => fact.path -> fact).toMap

    /** The keys that get a line: an array's elements and a map's values are in their parent's. */
    val keys: Vector[KeyFact] =
      recording.keys.filterNot(fact => fact.path.endsWith(Elements) || fact.path.endsWith(Values))

    /** The prop values that brought any key; a module without a prop parameter has "" alone. */
    private val bringing = keys.filter(_.singleValued).flatMap(_.presentWith).toSet

    /** The readers that got no answer with any value that brought a key. */
    val unanswered: Set[String] = recording.notAnswered.collect {
      case (reader, values) if bringing.nonEmpty && bringing.subsetOf(values) => reader
    }.toSet
    private val allValues = if asked.propValues.isEmpty then Set("") else asked.propValues

    private def parentOf(path: String): String = path.take(path.lastIndexOf('.') + 1)
    private def nameOf(path: String): String = path.drop(parentOf(path).length)

    private val User = "user"
    private val ActorFlags = Set("anon", "temp")
    private val FoldedFlags = ActorFlags + "userhidden"

    /** The flags beside the user at `path`, when it is one read by its flags. */
    private def flagsOf(path: String): Set[String] =
      val beside = FoldedFlags.filter(flag => byPath.contains(parentOf(path) + flag))
      if nameOf(path) == User && beside.exists(ActorFlags) then beside else Set.empty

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
          None,
          ExamplesRemark.text
        )
      else
        val prop = propOf(fact)
        val typed = typeOf(fact)
        val (presence, presenceBasis) = presenceOf(fact, typed)
        BindingLine(
          fact.path,
          groupOf(fact.path, prop),
          None,
          prop,
          typed.cell,
          presence,
          typed.basis,
          presenceBasis,
          noteOf(remarksOf(fact, typed))
        )

    private def propOf(fact: KeyFact): Cell =
      if !fact.singleValued || fact.presentWith.isEmpty then Open(None)
      else if fact.presentWith == allValues then Settled(BindingFile.Always)
      // A value that brought no key at all, as one that was refused, shows nothing of this one.
      else if bringing.sizeIs > 1 && fact.presentWith == bringing then
        Open(Some(BindingFile.Always))
      else
        val values = joined(fact.presentWith.toVector*)
        // Another prop value can bring the flag in a state that was not seeded.
        if missingFlag(fact) && fact.presentWith.size > 1 then Open(Some(values))
        else Settled(values)

    /** A boolean that some state lacks and that is never written as `false`: it is there in one
      * state alone, as of a hidden user.
      */
    private def missingFlag(fact: KeyFact): Boolean =
      fact.types == Set(Truth) && fact.absentIn.nonEmpty && !fact.falseSeen

    /** Whether the key is somewhere under a value of more than one JSON type: what such a value
      * holds is data of any shape, and the recording shows some of it.
      */
    private def underMixed(path: String): Boolean =
      val parent = parentOf(path).stripSuffix(".")
      def holders(at: String): Vector[String] =
        if at.endsWith(Elements) || at.endsWith(Values) then
          at +: holders(at.dropRight(Elements.length))
        else Vector(at)
      parent.nonEmpty &&
      (holders(parent).exists(at => byPath.get(at).exists(mixed)) || underMixed(parent))

    /** PHP writes an object without keys as an empty array, which is no second shape. */
    private def mixed(fact: KeyFact): Boolean =
      fact.types.size > 1 &&
        (fact.types != EmptyOrObject || byPath.contains(fact.path + Elements))

    private def typeOf(fact: KeyFact): Typed =
      val typed = typeAlone(fact)
      if underMixed(fact.path) then typed.asSuggestion else typed

    private def typeAlone(fact: KeyFact): Typed =
      val flags = flagsOf(fact.path)
      fact.types.toVector match
        case Vector(Text) if flags.nonEmpty => Typed.recorded(BindingFile.ActorByFlags)
        case Vector(Array)                  => elementsOf(fact.path)
        case Vector(json)                   => tableOf(fact.path, json).getOrElse(named(fact, json))
        case _ if flags.nonEmpty            => Typed.suggested(BindingFile.ActorByFlags)
        case _                              => Typed.Unknown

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
            named(element.copy(path = path.stripSuffix("s")), json).vector
          case _ => Typed.Unknown
      }

    private def named(fact: KeyFact, json: String): Typed =
      hintOf(nameOf(fact.path), json) match
        case Some(Hint.Of(tpe)) => Typed.suggested(tpe)
        case Some(Hint.SomeId)  =>
          fact.matches.filter(IdKinds).toVector match
            case Vector(kind) if json == Integer => Typed.suggested(kind)
            case _                               => Typed.Unknown
        case None if json == Text && fact.matches.exists(NameKinds) =>
          fact.matches.filter(NameKinds).toVector match
            case Vector(kind) => Typed.suggested(kind)
            case _            => Typed.Unknown
        case None => PlainTypes.get(json).fold(Typed.Unknown)(Typed.recorded)

    private def presenceOf(fact: KeyFact, typed: Typed): (Cell, Option[Basis]) =
      // 0 is a number like others, and the main namespace.
      val zeroCounts = typed.cell match
        case Settled(tpe)    => NumbersWithZero(tpe)
        case Open(suggested) => suggested.exists(NumbersWithZero)
      if missingFlag(fact) then
        // Data of any shape can lack the key for another reason.
        if underMixed(fact.path) then (Open(Some(BindingFile.Flag)), None)
        else (Settled(BindingFile.Flag), Some(Basis.Recorded))
      else if fact.zeroOrEmptySeen && !zeroCounts then (Open(Some(BindingFile.NoneIfEmpty)), None)
      else if fact.absentIn.nonEmpty then (Settled(BindingFile.Optional), Some(Basis.Recorded))
      else (Open(Some(BindingFile.Always)), None)

    private def remarksOf(fact: KeyFact, typed: Typed): Vector[Remark] =
      val suggested = typed.cell match
        case Open(Some(tpe)) => Set(elementOf(tpe).getOrElse(tpe))
        case _               => Set.empty[String]
      val denied = recording.notAnswered.collect {
        case (reader, values) if fact.presentWith.nonEmpty && fact.presentWith.subsetOf(values) =>
          reader
      }
      val seen = Set(ZeroOrEmpty -> fact.zeroOrEmptySeen, False -> fact.falseSeen)
      Vector(
        Remark(Reads, flagsOf(fact.path)),
        Remark(RecordedAs, if fact.types.size > 1 then fact.types else Set.empty),
        Remark(Match, byPath.getOrElse(fact.path + Elements, fact).matches.intersect(suggested)),
        Remark(MissingIn, fact.absentIn.map((state, _) => state).toSet),
        Remark(Seen, seen.collect { case (value, true) => value }),
        Remark(NotAnswered, denied.toSet -- unanswered)
      ).filter(_.items.nonEmpty)

    /** Where the recording says otherwise than a settled cell of `line`. */
    def contradictions(line: BindingLine, fact: KeyFact): Vector[String] =
      (ofProp(line, fact) ++ ofType(line, fact) ++ ofPresence(line, fact))
        .map(problem => s"${line.key}: $problem")

    private def ofProp(line: BindingLine, fact: KeyFact): Vector[String] = line.prop match
      case Settled(value) if fact.singleValued =>
        val settled =
          if value == BindingFile.Always then allValues.intersect(bringing)
          else value.split('|').toSet
        // A flag's values are those of the states that were seeded.
        val lacking = if missingFlag(fact) then Set.empty else settled -- fact.presentWith
        lacking.toVector.sorted
          .map(one => s"brought by $one, but not in this recording") ++
          (fact.presentWith -- settled).toVector.sorted
            .map(one => s"brought by $one too, which the line lacks")
      case _ => Vector.empty

    private def ofType(line: BindingLine, fact: KeyFact): Vector[String] = line.tpe match
      case Open(_)      => Vector.empty
      case Settled(tpe) =>
        def others(tpe: String, types: Set[String]): Option[String] =
          val known = jsonOf(tpe).fold(types)(Set(_)) ++
            itemsOf(line.note, RecordedAs).getOrElse(Set.empty)
          Some(types -- known).filter(_.nonEmpty).map(_.toVector.sorted.mkString(ItemEnd))
        val elements = for
          element <- elementOf(tpe)
          seen <- byPath.get(fact.path + Elements)
          types <- others(element, seen.types)
        yield s"$tpe, but its elements recorded as $types"
        others(tpe, fact.types).map(types => s"$tpe, but recorded as $types").toVector ++ elements

    private def ofPresence(line: BindingLine, fact: KeyFact): Vector[String] = line.presence match
      case Settled(BindingFile.Always) =>
        fact.absentIn.map((state, reader) => s"`always`, but missing in $state for $reader")
      case Settled(BindingFile.Flag) if fact.falseSeen => Vector("`flag`, but seen false")
      case _                                           => Vector.empty
