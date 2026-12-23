package ua.org.wikimedia.mediawiki4s.oracle

import scala.util.control.NonFatal

/** What a unit's decoder does with the keys of its samples.
  *
  * @param reads
  *   the paths some alteration changes the result at or fails the decode
  * @param requires
  *   the paths whose removal fails the decode
  * @param absentAsNone
  *   the leaves of `reads` (no other read path below them) that name a key (not `x[]`) whose
  *   removal never fails, changes the result, and changes only values that stand for none
  *   (`ValueDiff.isNone`)
  * @param zeroOrEmptyAsNone
  *   the leaves of `reads` that name a key and that 0, or an empty value, turns into `None` or
  *   `false` without failing
  * @param failures
  *   the decode failures of the unaltered samples, `sample {index}: {error}`
  * @param samples
  *   how many samples were given
  * @param lookups
  *   the paths the decoder looked up in the unaltered samples it decoded, found or not
  *   ([[Lookups]]); none for a decoder that walks its objects rather than looking keys up
  */
final case class ProbeResult(
    unit: ClaimUnit,
    reads: Set[KeyPath],
    requires: Set[KeyPath],
    absentAsNone: Set[KeyPath],
    zeroOrEmptyAsNone: Set[KeyPath],
    failures: Vector[String],
    samples: Int,
    lookups: Set[KeyPath]
)

object Probe:

  /** Runs `unit.decode` on each sample, [[Seeded.strip]]ped of the observer's state key, and on
    * each alteration of each key path in `region` that the sample holds, but the page flags of a
    * unit over `query.pages` ([[Claims.PageFlags]], which classify the page rather than carry a
    * field), and records the keys it looks up in each sample it decodes ([[Lookups]]). An
    * alteration that matches nothing, and a sample whose own decoding fails, give no evidence. Only
    * a leaf of `reads` can read as none: a path with a read key below it holds what is read (the
    * rows, a nested object), and removing or emptying it empties a collection or reads its keys as
    * absent, which is no reading of the path itself as none. Its own scalar elements read (`tags[]`
    * of a list of strings) are its value, not a key below it; elements that are rows are not.
    */
  def apply(unit: ClaimUnit, samples: Seq[ujson.Value], region: Set[KeyPath]): ProbeResult =
    val decoded = samples.toVector.map(Seeded.strip).zipWithIndex.map { case (sample, index) =>
      Decoded(index, sample, attempt(unit.decode, sample))
    }
    val failures = decoded.collect { case Decoded(index, _, Left(error)) =>
      s"sample $index: $error"
    }
    val altered = if unit.overPages then region -- Claims.PageFlags else region
    val observations = decoded.flatMap {
      case Decoded(_, sample, Right(before)) => observe(unit, sample, before, altered)
      case Decoded(_, _, Left(_))            => Vector.empty
    }
    val reads = observations.filter(_.outcome != Outcome.Same).map(_.path).toSet
    // A read of a path's own scalar elements (`tags[]` of a list of strings, `x{}` of a map of
    // numbers) reads its value: the path is still a leaf. A read of a key below it
    // (`revisions[].revid`), or of elements that are rows (`revisions[]` of objects), is not.
    val stripped = samples.toVector.map(Seeded.strip)
    def scalars(path: KeyPath): Boolean =
      stripped.flatMap(KeyPath.at(_, path)).forall {
        case _: ujson.Obj | _: ujson.Arr => false
        case _                           => true
      }
    def keyBelow(path: KeyPath, other: KeyPath): Boolean =
      other != path && path.isPrefixOf(other) &&
        !(other.segments.drop(path.segments.size).forall(KeyPath.Wildcards) && scalars(other))
    val leaves = reads.filterNot(path => reads.exists(keyBelow(path, _)))
    def asNone(alteration: Alteration, none: Any => Boolean): Set[KeyPath] =
      observations
        .filter(_.alteration == alteration)
        .groupMap(_.path)(_.outcome)
        .collect {
          case (path, seen)
              if leaves(path) && names(path) && seen.exists(changed) &&
                seen.forall(meansNone(_, none)) =>
            path
        }
        .toSet
    ProbeResult(
      unit = unit,
      reads = reads,
      requires = observations.collect { case Observation(path, Alteration.Remove, Outcome.Failed) =>
        path
      }.toSet,
      absentAsNone = asNone(Alteration.Remove, ValueDiff.isNone),
      zeroOrEmptyAsNone =
        asNone(Alteration.SetZero, denotesNone) ++ asNone(Alteration.SetEmpty, denotesNone),
      failures = failures,
      samples = samples.size,
      lookups = decoded.flatMap {
        case Decoded(_, sample, Right(_)) => Lookups.of(unit.decode, sample)
        case Decoded(_, _, Left(_))       => Set.empty
      }.toSet
    )

  /** Whether the path names a key: an array's elements (`x[]`) or a map's values (`x{}`) name none,
    * and removing or emptying them leaves the key `x` there, so they never read as absent or none.
    */
  private def names(path: KeyPath): Boolean = path.segments.lastOption.exists(!KeyPath.Wildcards(_))

  private final case class Decoded(index: Int, sample: ujson.Value, result: Either[Throwable, Any])

  private final case class Observation(path: KeyPath, alteration: Alteration, outcome: Outcome)

  private enum Outcome:
    case Failed
    case Same
    case Changed(changes: Vector[(Any, Any)])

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
      path <- region.toVector if KeyPath.at(sample, path).nonEmpty
      alteration <- Alteration.values.toVector
      altered <- Alteration(sample, path, alteration).toVector
    yield Observation(path, alteration, outcome(before, attempt(unit.decode, altered)))

  private def outcome(before: Any, after: Either[Throwable, Any]): Outcome = after match
    case Left(_)      => Outcome.Failed
    case Right(value) =>
      val changes = ValueDiff.changes(before, value)
      if changes.isEmpty then Outcome.Same else Outcome.Changed(changes)

  private def changed(outcome: Outcome): Boolean = outcome match
    case Outcome.Changed(_) => true
    case _                  => false

  /** Unchanged, or changed only to values `none` holds for (each change's after side). */
  private def meansNone(outcome: Outcome, none: Any => Boolean): Boolean = outcome match
    case Outcome.Failed           => false
    case Outcome.Same             => true
    case Outcome.Changed(changes) => changes.forall { case (_, after) => none(after) }

  /** What a decoder gives for none: an empty string or collection read from "" or [] is the value
    * passed through, not a reading of it as none.
    */
  private def denotesNone(value: Any): Boolean = value match
    case None | false => true
    case _            => false
