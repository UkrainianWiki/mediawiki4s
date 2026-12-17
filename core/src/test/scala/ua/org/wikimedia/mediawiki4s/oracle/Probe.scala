package ua.org.wikimedia.mediawiki4s.oracle

import scala.util.control.NonFatal

/** What a unit's decoder does with the keys of its samples.
  *
  * @param reads
  *   the paths some alteration changes the result at or fails the decode
  * @param requires
  *   the paths whose removal fails the decode
  * @param absentAsNone
  *   the paths whose removal never fails, changes the result, and changes only values that stand
  *   for none (`ValueDiff.isNone`), the rows kept
  * @param zeroOrEmptyAsNone
  *   the paths that 0, or an empty value, turns into `None` or `false` without failing, the rows
  *   kept; never a path that holds an object
  * @param failures
  *   the decode failures of the unaltered samples, `sample {index}: {error}`
  * @param samples
  *   how many samples were given
  */
final case class ProbeResult(
    unit: ClaimUnit,
    reads: Set[KeyPath],
    requires: Set[KeyPath],
    absentAsNone: Set[KeyPath],
    zeroOrEmptyAsNone: Set[KeyPath],
    failures: Vector[String],
    samples: Int
)

object Probe:

  /** Runs `unit.decode` on each sample and on each alteration of each key path in `region` that the
    * sample holds. An alteration that matches nothing, and a sample whose own decoding fails, give
    * no evidence.
    */
  def apply(unit: ClaimUnit, samples: Seq[ujson.Value], region: Set[KeyPath]): ProbeResult =
    val decoded = samples.toVector.zipWithIndex.map { case (sample, index) =>
      Decoded(index, sample, attempt(unit.decode, sample))
    }
    val failures = decoded.collect { case Decoded(index, _, Left(error)) =>
      s"sample $index: $error"
    }
    val observations = decoded.flatMap {
      case Decoded(_, sample, Right(before)) => observe(unit, sample, before, region)
      case Decoded(_, _, Left(_))            => Vector.empty
    }
    def outcomes(alteration: Alteration, of: Vector[Observation]): Map[KeyPath, Vector[Outcome]] =
      of.filter(_.alteration == alteration).groupMap(_.path)(_.outcome)
    // 0 or an empty value stands for none only in place of a scalar or an array: an emptied object
    // (a row, a nested object) reads its fields as absent, which is no reading of 0 or ""
    val notObjects = observations.filterNot(_.holdsObject)
    ProbeResult(
      unit = unit,
      reads = observations.filter(_.outcome != Outcome.Same).map(_.path).toSet,
      requires = observations.collect {
        case Observation(path, Alteration.Remove, Outcome.Failed, _) => path
      }.toSet,
      absentAsNone = asNone(outcomes(Alteration.Remove, observations), ValueDiff.isNone),
      zeroOrEmptyAsNone = asNone(outcomes(Alteration.SetZero, notObjects), denotesNone) ++
        asNone(outcomes(Alteration.SetEmpty, notObjects), denotesNone),
      failures = failures,
      samples = samples.size
    )

  private final case class Decoded(index: Int, sample: ujson.Value, result: Either[Throwable, Any])

  /** One alteration's outcome; `holdsObject` when the sample holds an object at the path. */
  private final case class Observation(
      path: KeyPath,
      alteration: Alteration,
      outcome: Outcome,
      holdsObject: Boolean
  )

  private enum Outcome:
    case Failed
    case Same
    case Changed(changes: Vector[(Any, Any)], rowsKept: Boolean)

  private def attempt(decode: ujson.Value => Any, body: ujson.Value): Either[Throwable, Any] =
    try Right(decode(body))
    catch case NonFatal(error) => Left(error)

  private def observe(
      unit: ClaimUnit,
      sample: ujson.Value,
      before: Any,
      region: Set[KeyPath]
  ): Vector[Observation] =
    for
      path <- region.toVector
      values = KeyPath.at(sample, path) if values.nonEmpty
      holdsObject = values.exists(JsonType.of(_) == JsonType.Object)
      alteration <- Alteration.values.toVector
      altered <- Alteration(sample, path, alteration).toVector
    yield Observation(path, alteration, outcome(before, attempt(unit.decode, altered)), holdsObject)

  private def outcome(before: Any, after: Either[Throwable, Any]): Outcome = after match
    case Left(_)      => Outcome.Failed
    case Right(value) =>
      val changes = ValueDiff.changes(before, value)
      if changes.isEmpty then Outcome.Same else Outcome.Changed(changes, rowsKept(before, value))

  /** The paths whose every outcome is unchanged or a change, the rows kept, of values only to ones
    * `none` holds for, with at least one change.
    */
  private def asNone(
      outcomes: Map[KeyPath, Vector[Outcome]],
      none: Any => Boolean
  ): Set[KeyPath] =
    outcomes.collect {
      case (path, seen) if seen.exists(changed) && seen.forall(meansNone(_, none)) =>
        path
    }.toSet

  private def changed(outcome: Outcome): Boolean = outcome match
    case Outcome.Changed(_, _) => true
    case _                     => false

  private def meansNone(outcome: Outcome, none: Any => Boolean): Boolean = outcome match
    case Outcome.Failed                     => false
    case Outcome.Same                       => true
    case Outcome.Changed(changes, rowsKept) =>
      rowsKept && changes.forall { case (_, after) => none(after) }

  /** What a decoder gives for none: an empty string or collection read from "" or [] is the value
    * passed through, not a reading of it as none.
    */
  private def denotesNone(value: Any): Boolean = value match
    case None | false => true
    case _            => false

  /** Whether the collections that hold the rows kept their sizes down to the rows (the first
    * Products): removing or emptying a key that holds rows loses rows, which is not a value read as
    * none.
    */
  private def rowsKept(before: Any, after: Any): Boolean = (before, after) match
    case (Some(b), Some(a))               => rowsKept(b, a)
    case (b: Iterable[?], a: Iterable[?]) =>
      b.sizeIs == a.size && b.iterator.zip(a.iterator).forall { case (bi, ai) => rowsKept(bi, ai) }
    case _ => true
