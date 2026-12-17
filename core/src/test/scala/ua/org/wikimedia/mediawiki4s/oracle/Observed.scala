package ua.org.wikimedia.mediawiki4s.oracle

/** What the answers show of one key path. `presentWith`: a prop value v is in it when some answer
  * holding the key sent exactly `{v}` (a fixed row's `{""}` is one value); when no single-value
  * answer holds the key, the union of the props of the holding answers with the fewest values.
  * Baseline answers add nothing; examples count as presence evidence. `zeroOrEmptySeen`: some
  * answer other than a baseline (an example too) held the key, under the rows, with the value 0 or
  * "", the value an `optionalId` or a text field reads as none.
  */
final case class KeyFacts(
    path: KeyPath,
    types: Set[JsonType],
    presentWith: Set[String],
    absentIn: Set[(StateId, Reader)],
    fromExamplesOnly: Boolean,
    zeroOrEmptySeen: Boolean
)

final case class Observed(module: String, keys: Map[KeyPath, KeyFacts], own: Set[KeyPath])

object Observed:

  private final case class Seen(answer: Answer, paths: Set[KeyPath])

  /** Facts per key path under `rows` (the whole body when rows is None); `own` holds the paths seen
    * in AllValues or Unit answers and never in Baseline answers. Example answers add presence and
    * types only. An absence of K is recorded in a row of a non-example, non-baseline answer that
    * requested one of K's prop values, when K's parent is there and lacks K.
    */
  def apply(module: String, rows: Option[KeyPath], answers: Seq[Answer], seeded: Seeded): Observed =
    val rowPath = rows.map(rowElements)
    val seen = answers.map(answer => Seen(answer, KeyPath.of(answer.body)))
    val all = seen.flatMap(_.paths).toSet
    val keys = all.iterator.map { path =>
      val held = seen.filter(_.paths.contains(path))
      val presentWith = presentValues(held.filterNot(_.answer.isBaseline).map(_.answer.props))
      val facts = KeyFacts(
        path,
        held.flatMap(s => KeyPath.at(s.answer.body, path).map(JsonType.of)).toSet,
        presentWith,
        absences(path, presentWith, seen, rowPath, seeded),
        held.forall(_.answer.isExample),
        strictlyUnder(path, rowPath) &&
          held.exists(s =>
            !s.answer.isBaseline && KeyPath.at(s.answer.body, path).exists(zeroOrEmpty)
          )
      )
      path -> facts
    }.toMap
    val baseline = seen.filter(_.answer.isBaseline).flatMap(_.paths).toSet
    val own = seen
      .filter(s =>
        s.answer.shape match
          case Shape.AllValues | Shape.Unit(_) => true
          case _                               => false
      )
      .flatMap(_.paths)
      .toSet -- baseline
    Observed(module, keys, own)

  private def zeroOrEmpty(value: ujson.Value): Boolean = value match
    case ujson.Num(number) => number == 0
    case ujson.Str(text)   => text.isEmpty
    case _                 => false

  private def rowElements(rows: KeyPath): KeyPath =
    if rows.segments.lastOption.contains(KeyPath.Elements) then rows else rows.elements

  /** The values that single-value answers sent, else those of the answers with the fewest. */
  private def presentValues(sent: Seq[Set[String]]): Set[String] =
    val single = sent.filter(_.size == 1).flatten.toSet
    if single.nonEmpty || sent.isEmpty then single
    else
      val fewest = sent.map(_.size).min
      sent.filter(_.size == fewest).flatten.toSet

  private def strictlyUnder(path: KeyPath, rows: Option[KeyPath]): Boolean =
    rows.forall(r => r.isPrefixOf(path) && path.segments.size > r.segments.size)

  private def absences(
      path: KeyPath,
      presentWith: Set[String],
      seen: Seq[Seen],
      rows: Option[KeyPath],
      seeded: Seeded
  ): Set[(StateId, Reader)] =
    val key = path.segments.lastOption.filter(_ != KeyPath.Elements)
    key.filter(_ => strictlyUnder(path, rows)).fold(Set.empty[(StateId, Reader)]) { last =>
      seen
        .filter(s => !s.answer.isExample && !s.answer.isBaseline)
        .filter(s => s.answer.props.exists(presentWith.contains))
        .flatMap(s => absentStates(s.answer, path, last, rows, seeded).map(_ -> s.answer.reader))
        .toSet
    }

  /** A parent object reached from a row, with the state of the nearest seeded element on the way.
    */
  private final case class Parent(obj: ujson.Obj, state: Option[StateId])

  private def absentStates(
      answer: Answer,
      path: KeyPath,
      last: String,
      rows: Option[KeyPath],
      seeded: Seeded
  ): Vector[StateId] =
    val skip = rows.fold(0)(_.segments.size)
    val parent = path.segments.drop(skip).dropRight(1)
    val starts = rows.fold(Vector(answer.body))(KeyPath.at(answer.body, _))
    val parents = starts.flatMap { row =>
      val state = row match
        case obj: ujson.Obj => seeded.stateOf(obj)
        case _              => None
      walk(row, parent, rows.fold(state.orElse(Some(StateId.Unconditional)))(_ => state), seeded)
    }
    parents.filterNot(_.obj.value.contains(last)).flatMap(_.state)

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
      case (ujson.Obj(fields), Some(key)) if key != KeyPath.Elements =>
        fields.get(key).toVector.flatMap(walk(_, segments.drop(1), state, seeded))
      case _ => Vector.empty
