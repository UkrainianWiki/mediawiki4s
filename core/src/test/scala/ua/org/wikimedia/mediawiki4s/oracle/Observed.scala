package ua.org.wikimedia.mediawiki4s.oracle

/** What the answers show of one key path. */
final case class KeyFacts(
    path: KeyPath,
    types: Set[JsonType],
    presentWith: Set[String],
    absentIn: Set[(StateId, Reader)],
    fromExamplesOnly: Boolean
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
    val seen = answers.map(answer => Seen(answer, pathsUnder(answer.body, rowPath)))
    val all = seen.flatMap(_.paths).toSet
    val keys = all.iterator.map { path =>
      val held = seen.filter(_.paths.contains(path))
      val presentWith = held.flatMap(_.answer.props).toSet
      val facts = KeyFacts(
        path,
        held.flatMap(s => KeyPath.at(s.answer.body, path).map(JsonType.of)).toSet,
        presentWith,
        absences(path, presentWith, seen, rowPath, seeded),
        held.forall(_.answer.isExample)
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

  private def rowElements(rows: KeyPath): KeyPath =
    if rows.segments.lastOption.contains(KeyPath.Elements) then rows else rows.elements

  private def pathsUnder(body: ujson.Value, rows: Option[KeyPath]): Set[KeyPath] =
    val all = KeyPath.of(body)
    rows.fold(all)(r => all.filter(p => r.isPrefixOf(p) && p.segments.size > r.segments.size))

  private def absences(
      path: KeyPath,
      presentWith: Set[String],
      seen: Seq[Seen],
      rows: Option[KeyPath],
      seeded: Seeded
  ): Set[(StateId, Reader)] =
    val key = path.segments.lastOption.filter(_ != KeyPath.Elements)
    key.fold(Set.empty[(StateId, Reader)]) { last =>
      seen
        .filter(s => !s.answer.isExample && !s.answer.isBaseline)
        .filter(s => s.answer.props.exists(presentWith.contains))
        .flatMap(s => absentStates(s.answer, path, last, rows, seeded).map(_ -> s.answer.reader))
        .toSet
    }

  private def absentStates(
      answer: Answer,
      path: KeyPath,
      last: String,
      rows: Option[KeyPath],
      seeded: Seeded
  ): Vector[StateId] =
    val rowValues = rows.fold(Vector(answer.body))(KeyPath.at(answer.body, _))
    val skip = rows.fold(0)(_.segments.size)
    val parent = KeyPath(path.segments.drop(skip).dropRight(1))
    rowValues.flatMap { row =>
      val state = rows match
        case None =>
          Some(row match
            case obj: ujson.Obj => seeded.stateOf(obj).getOrElse(StateId.Unconditional)
            case _              => StateId.Unconditional)
        case Some(_) =>
          row match
            case obj: ujson.Obj => seeded.stateOf(obj)
            case _              => None
      state.toVector
        .filter(_ =>
          KeyPath.at(row, parent).exists {
            case obj: ujson.Obj => !obj.value.contains(last)
            case _              => false
          }
        )
    }
