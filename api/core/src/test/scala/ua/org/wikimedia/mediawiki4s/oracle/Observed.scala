package ua.org.wikimedia.mediawiki4s.oracle

/** What the answers show of one key path. `presentWith`: a prop value v is in it when some answer
  * holding the key sent exactly `{v}` (a fixed row's `{""}` is one value); when no single-value
  * answer holds the key, the union of the props of the holding answers with the fewest values,
  * among those that sent any (an answer that sent none gives no evidence of a value). Baseline
  * answers add nothing; examples count as presence evidence. `absentInFound`: the absences of
  * `absentIn` in the rows of found pages alone (a page of `query.pages` without a set `invalid`,
  * `special` or `missing` flag, the pages the engine reads with `decode`), the same as `absentIn`
  * for an answer without `query.pages`. `zeroOrEmptySeen`: some answer that is neither a baseline
  * nor an example held the key, under the rows, in an element with a seeded state (the state an
  * absence would be recorded with), with the value 0 or "", the value an `optionalId` or a text
  * field reads as none; an example is never evidence of none. `singleValued`: `presentWith` came
  * from single-value answers, not from the fallback (false also when it is empty). `matches`: the
  * kinds ([[Seeded.kinds]]) whose seeded ids or names every value of the key was among, in the
  * answers that are neither baselines nor examples; a 0 or "" stands for none and is passed over,
  * and a key without another value has no kind. It only suggests a kind: the ids of a small wiki
  * are small numbers, so one can be among another kind's by chance. `falseSeen`: some answer held
  * the key with `false`, in any row, seeded or not, and in a baseline or an example too, as for
  * `types`: where the key is written as `false` even once, a row without it does not say false.
  * `timesSeen` and `timesOnly`: some value, and every value that is not 0 or "", was a time as the
  * API writes one. `someMatches`: the kinds of a name ([[Seeded.NameKinds]]) that some of the key's
  * values was of and another was not; with `matches` it tells a key of names, whose other names the
  * seeding does not know, from a key of free texts. These three are of the values in the answers
  * that are neither baselines nor examples, as `matches` is.
  */
final case class KeyFacts(
    path: KeyPath,
    types: Set[JsonType],
    presentWith: Set[String],
    absentIn: Set[(StateId, Reader)],
    absentInFound: Set[(StateId, Reader)],
    fromExamplesOnly: Boolean,
    zeroOrEmptySeen: Boolean,
    singleValued: Boolean,
    matches: Set[String] = Set.empty,
    falseSeen: Boolean = false,
    timesSeen: Boolean = false,
    timesOnly: Boolean = false,
    someMatches: Set[String] = Set.empty
)

/** The facts of a module's answers.
  *
  * @param rows
  *   where its rows sit; None for an answer that is one row
  * @param keptByReader
  *   how many rows the run seeded each reader's answers hold, every request's together, without the
  *   examples and the baselines; 0 for an answer that is one row
  * @param notAnswered
  *   the prop values that no answer of a reader had although another reader's did, the examples and
  *   the baselines left out: not asked of it (`OracleModule.restrictedValues`) or refused to it. A
  *   key of such a value is not seen absent for that reader, whatever `absentIn` lacks; a module
  *   without a prop parameter has the one value "" ([[Observer.FixedProps]])
  */
final case class Observed(
    module: String,
    keys: Map[KeyPath, KeyFacts],
    own: Set[KeyPath],
    rows: Option[KeyPath] = None,
    keptByReader: Map[Reader, Int] = Map.empty,
    notAnswered: Map[Reader, Set[String]] = Map.empty
):
  /** The rows kept for every reader together. */
  def keptRows: Int = keptByReader.values.sum

object Observed:

  /** The top-level keys the API writes beside any module's answer, never a module's own: its
    * `warnings` (which the pipeline reads as `ApiResponse.warnings`) and the `limits` it echoes for
    * a limit sent as `max` (`ApiResult::addParsedLimit`).
    */
  val Envelope: Set[String] = Set("warnings", "limits")

  private def enveloped(path: KeyPath): Boolean = path.segments.headOption.exists(Envelope)

  /** The states and the reader of the answer's rows that lack the key of `path` while its parent is
    * there, whatever the prop values the answer sent; none for a path that names no key under the
    * rows.
    */
  def absencesIn(
      answer: Answer,
      path: KeyPath,
      rows: Option[KeyPath],
      seeded: Seeded
  ): Set[(StateId, Reader)] =
    keyUnder(path, rows).fold(Set.empty[(StateId, Reader)]) { last =>
      parents(answer, path, rows.map(rowElements), seeded)
        .filterNot(_.obj.value.contains(last))
        .flatMap(_.state)
        .map(_ -> answer.reader)
        .toSet
    }

  private final case class Seen(answer: Answer, paths: Set[KeyPath])

  /** Facts per key path under `rows` (the whole body when rows is None); `own` holds the paths seen
    * in AllValues, PropValue, NewerPropValue or Unit answers and never in Baseline answers, outside
    * the [[Envelope]] (a key that one value brings only when it is asked alone is still own). A
    * path through [[Seeded.StateKey]] is the observer's, not the server's: no key, no `own`, no
    * absence. Example answers add presence and types only. An absence of K is recorded in a row of
    * a non-example, non-baseline answer that requested one of K's prop values, when K's parent is
    * there and lacks K. The keys of an object at one of `maps` are data, not keys: every value of
    * such a map is one path ([[KeyPath.generalise]]), so a key one namespace lacks is absent from
    * the namespaces' path.
    */
  def apply(
      module: String,
      rows: Option[KeyPath],
      answers: Seq[Answer],
      seeded: Seeded,
      maps: Set[KeyPath]
  ): Observed =
    val rowPath = rows.map(rowElements)
    val seen = answers.map(answer =>
      Seen(
        answer,
        KeyPath
          .of(answer.body)
          .filterNot(_.segments.contains(Seeded.StateKey))
          .map(KeyPath.generalise(_, maps))
      )
    )
    val found =
      seen.map(s => s.copy(answer = s.answer.copy(body = Claims.foundPagesOnly(s.answer.body))))
    val all = seen.flatMap(_.paths).toSet
    val kinds = seeded.kinds
    val keys = all.iterator.map { path =>
      val held = seen.filter(_.paths.contains(path))
      val presence = presentValues(held.filterNot(_.answer.isBaseline).map(_.answer.props))
      val everywhere = held.flatMap(s => KeyPath.at(s.answer.body, path))
      val values = valuesAt(path, counted(held))
      val times = values.map(isTime)
      val whole = matches(values, kinds)
      val facts = KeyFacts(
        path,
        everywhere.map(JsonType.of).toSet,
        presence.values,
        absences(path, presence.values, seen, rowPath, seeded),
        absences(path, presence.values, found, rowPath, seeded),
        held.forall(_.answer.isExample),
        zeroOrEmptySeen(path, held, rowPath, seeded),
        presence.single,
        whole,
        everywhere.contains(ujson.False),
        times.contains(true),
        times.nonEmpty && !times.contains(false),
        someMatches(values, kinds) -- whole
      )
      path -> facts
    }.toMap
    val baseline = seen.filter(_.answer.isBaseline).flatMap(_.paths).toSet
    val own = seen
      .filter(s =>
        s.answer.shape match
          case Shape.AllValues | Shape.Unit(_, _) | Shape.PropValue(_) | Shape.NewerPropValue(_) =>
            true
          case _ => false
      )
      .flatMap(_.paths)
      .toSet
      .filterNot(enveloped) -- baseline
    val byReader = counted(seen).map(_.answer).groupBy(_.reader)
    val answered = byReader.values.flatten.flatMap(_.props).toSet
    val readers =
      Reader.values.toVector.map(reader => reader -> byReader.getOrElse(reader, Seq.empty))
    val kept = readers.map((reader, own) =>
      reader -> rowPath.fold(0)(at => own.map(one => KeyPath.at(one.body, at).size).sum)
    )
    val missed = readers.map((reader, own) => reader -> (answered -- own.flatMap(_.props)))
    Observed(
      module,
      keys,
      own,
      rows,
      kept.toMap,
      missed.filter((_, values) => values.nonEmpty).toMap
    )

  /** The facts of answers without maps. */
  def apply(module: String, rows: Option[KeyPath], answers: Seq[Answer], seeded: Seeded): Observed =
    apply(module, rows, answers, seeded, Set.empty)

  private def zeroOrEmpty(value: ujson.Value): Boolean = value match
    case ujson.Num(number) => number == 0
    case ujson.Str(text)   => text.isEmpty
    case _                 => false

  /** The values at the path, without a 0 or "", which stands for none. */
  private def valuesAt(path: KeyPath, seen: Seq[Seen]): Seq[ujson.Value] =
    seen.flatMap(s => KeyPath.at(s.answer.body, path)).filterNot(zeroOrEmpty).distinct

  /** The kinds every value was of ([[KeyFacts.matches]]). */
  private def matches(values: Seq[ujson.Value], kinds: Map[String, Set[String]]): Set[String] =
    val texts = values.map(textOf)
    if texts.isEmpty then Set.empty
    else kinds.collect { case (kind, known) if texts.forall(_.exists(known)) => kind }.toSet

  /** The kinds of a name that some text was of ([[KeyFacts.someMatches]]). */
  private def someMatches(values: Seq[ujson.Value], kinds: Map[String, Set[String]]): Set[String] =
    val texts = values.collect { case ujson.Str(text) => text }
    kinds.collect {
      case (kind, known) if Seeded.NameKinds(kind) && texts.exists(known) => kind
    }.toSet

  private val Time = """\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?Z""".r

  private def isTime(value: ujson.Value): Boolean = value match
    case ujson.Str(text) => Time.matches(text)
    case _               => false

  /** The value as a seeded id or name would be written; None for one that is neither. */
  private def textOf(value: ujson.Value): Option[String] = value match
    case ujson.Num(number) if JsonType.of(value) == JsonType.Integer => Some(number.toLong.toString)
    case ujson.Str(text)                                             => Some(text)
    case _                                                           => None

  private def rowElements(rows: KeyPath): KeyPath =
    if rows.segments.lastOption.contains(KeyPath.Elements) then rows else rows.elements

  /** The values a key came with, and whether single-value answers gave them. */
  private final case class Presence(values: Set[String], single: Boolean)

  /** The values that single-value answers sent, else those of the answers with the fewest; an
    * answer that sent no value (an example without the prop parameter) gives no evidence of one.
    */
  private def presentValues(sent: Seq[Set[String]]): Presence =
    val valued = sent.filter(_.nonEmpty)
    val single = valued.filter(_.size == 1).flatten.toSet
    if single.nonEmpty then Presence(single, single = true)
    else if valued.isEmpty then Presence(Set.empty, single = false)
    else
      val fewest = valued.map(_.size).min
      Presence(valued.filter(_.size == fewest).flatten.toSet, single = false)

  private def strictlyUnder(path: KeyPath, rows: Option[KeyPath]): Boolean =
    rows.forall(r => r.isPrefixOf(path) && path.segments.size > r.segments.size)

  /** The key a path names under the rows, None for an array's elements, a map's values or a path
    * not under them.
    */
  private def keyUnder(path: KeyPath, rows: Option[KeyPath]): Option[String] =
    path.segments.lastOption.filterNot(KeyPath.Wildcards).filter(_ => strictlyUnder(path, rows))

  /** The answers that count as evidence of none: neither baselines nor examples. */
  private def counted(seen: Seq[Seen]): Seq[Seen] =
    seen.filter(s => !s.answer.isExample && !s.answer.isBaseline)

  /** The (state, reader) pairs of the rows that lack the key, in the counted answers that sent a
    * value the key was present with, or, for a key present only in answers that sent no value (a
    * request whose prop the server fills with its defaults), in the counted answers that sent none.
    */
  private def absences(
      path: KeyPath,
      presentWith: Set[String],
      seen: Seq[Seen],
      rows: Option[KeyPath],
      seeded: Seeded
  ): Set[(StateId, Reader)] =
    keyUnder(path, rows).fold(Set.empty[(StateId, Reader)]) { last =>
      counted(seen)
        .filter(s =>
          if presentWith.isEmpty then s.answer.props.isEmpty
          else s.answer.props.exists(presentWith.contains)
        )
        .flatMap { s =>
          parents(s.answer, path, rows, seeded)
            .filterNot(_.obj.value.contains(last))
            .flatMap(_.state)
            .map(_ -> s.answer.reader)
        }
        .toSet
    }

  /** A 0 or "" at path in an element with a seeded state, in a counted answer that held it. */
  private def zeroOrEmptySeen(
      path: KeyPath,
      held: Seq[Seen],
      rows: Option[KeyPath],
      seeded: Seeded
  ): Boolean =
    keyUnder(path, rows).exists { last =>
      counted(held).exists(s =>
        parents(s.answer, path, rows, seeded).exists(parent =>
          parent.state.isDefined && parent.obj.value.get(last).exists(zeroOrEmpty)
        )
      )
    }

  /** A parent object reached from a row, with the state of the nearest seeded element on the way.
    */
  private final case class Parent(obj: ujson.Obj, state: Option[StateId])

  /** The objects that hold (or would hold) the key of path, from each row of the answer. */
  private def parents(
      answer: Answer,
      path: KeyPath,
      rows: Option[KeyPath],
      seeded: Seeded
  ): Vector[Parent] =
    val skip = rows.fold(0)(_.segments.size)
    val parent = path.segments.drop(skip).dropRight(1)
    val starts = rows.fold(Vector(answer.body))(KeyPath.at(answer.body, _))
    starts.flatMap { row =>
      val state = row match
        case obj: ujson.Obj => seeded.stateOf(obj)
        case _              => None
      walk(row, parent, rows.fold(state.orElse(Some(StateId.Unconditional)))(_ => state), seeded)
    }

  private def walk(
      value: ujson.Value,
      segments: Vector[String],
      state: Option[StateId],
      seeded: Seeded
  ): Vector[Parent] =
    (value, segments.headOption) match
      case (obj: ujson.Obj, None)                     => Vector(Parent(obj, state))
      case (ujson.Arr(items), Some(KeyPath.Elements)) =>
        items.toVector.flatMap { item =>
          val inner = item match
            case obj: ujson.Obj => seeded.stateOf(obj).orElse(state)
            case _              => state
          walk(item, segments.drop(1), inner, seeded)
        }
      case (ujson.Obj(fields), Some(KeyPath.Values)) =>
        fields.values.toVector.flatMap(walk(_, segments.drop(1), state, seeded))
      case (ujson.Obj(fields), Some(key)) if key != KeyPath.Elements =>
        fields.get(key).toVector.flatMap(walk(_, segments.drop(1), state, seeded))
      case _ => Vector.empty
