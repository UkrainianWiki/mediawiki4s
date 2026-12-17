package ua.org.wikimedia.mediawiki4s.oracle

import scala.util.Try

/** What the oracle made of one module: its observation, the inferred facts, each unit's probe and
  * the verdict against the table.
  */
final case class ModuleRun(
    module: OracleModule,
    observation: Observation,
    observed: Observed,
    probes: Vector[ProbeResult],
    verdict: Verdict
)

/** The wiring of one run, offline: which answers each unit's probe takes, and the verdicts. */
object OracleRun:

  private val FailurePattern = """(?s)sample (\d+): (.*)""".r

  /** Whether the answer is the unit's own: its Unit shape and its request. */
  def isUnitAnswer(unit: ClaimUnit, answer: Answer): Boolean =
    answer.module == unit.module && answer.shape == Shape.Unit(unit.label) &&
      answer.request == unit.request

  /** The answers a unit's probe takes, reader by reader: the unit's own Unit answers and its
    * module's AllValues answers of the same reader, whose real answers read a gated field's key
    * even when the unit's own answer lacks it.
    */
  def samples(unit: ClaimUnit, answers: Seq[Answer]): Vector[Answer] =
    Reader.values.toVector.flatMap { reader =>
      answers.toVector.filter(answer =>
        answer.reader == reader && answer.module == unit.module &&
          (isUnitAnswer(unit, answer) || answer.shape == Shape.AllValues)
      )
    }

  /** The unit probed on its [[samples]] (the server's bodies) over `region`, each failure naming
    * the reader, the shape and the request of its sample, each lookup with the keys of the `maps`
    * written as "{}" ([[KeyPath.generalise]]), as the observed paths are.
    */
  def probe(
      unit: ClaimUnit,
      answers: Seq[Answer],
      region: Set[KeyPath],
      maps: Set[KeyPath]
  ): ProbeResult =
    val taken = samples(unit, answers)
    val result = Probe(unit, taken.map(_.serverBody), region)
    result.copy(
      failures = result.failures.map(located(_, taken)),
      lookups = result.lookups.map(KeyPath.generalise(_, maps))
    )

  /** `sample {i}: {error}` with the sample's reader, shape and request after its index. */
  def located(failure: String, taken: Vector[Answer]): String = failure match
    case FailurePattern(index, error) =>
      taken
        .lift(index.toInt)
        .fold(failure)(answer =>
          s"sample $index (${answer.reader}, ${answer.shape}, ${answer.request}): $error"
        )
    case _ => failure

  /** The module's facts from its answers, each unit probed over the module's observed paths, and
    * the verdict against `table`: without the goal-1 findings the decoder did without
    * ([[tolerated]], which become notes with their sample), and with a [[Finding.Refused]] for each
    * refusal no entry of `expected` matches.
    */
  def judge(
      module: OracleModule,
      units: Vector[ClaimUnit],
      observation: Observation,
      seeded: Seeded,
      table: Seq[Accepted],
      expected: Seq[ExpectedRefusal]
  ): ModuleRun =
    val observed = Observed(module.path, module.rows, observation.answers, seeded, module.maps)
    val region = observed.keys.keySet
    val probes = units.map(probe(_, observation.answers, region, module.maps))
    val verdict = Compare(observed, probes, table)
    val tolerance = verdict.failing.map(finding =>
      finding -> tolerated(module, units, observation.answers, seeded)(finding)
    )
    val kept = tolerance.collect { case (finding, None) => finding }
    val notes = tolerance.collect { case (finding, Some(sample)) =>
      Note.Tolerated(finding, describe(sample))
    }
    ModuleRun(
      module,
      observation,
      observed,
      probes,
      verdict.copy(
        failing = kept ++ unexpected(observation.refusals, expected),
        notes = verdict.notes ++ notes
      )
    )

  /** The refusals no entry of `expected` matches, as findings. */
  def unexpected(refusals: Seq[Refusal], expected: Seq[ExpectedRefusal]): Vector[Finding] =
    refusals.toVector
      .filterNot(refusal => expected.exists(_.matches(refusal)))
      .map(refusal => Finding.Refused(refusal.module, refusal.reader, refusal.shape, refusal.code))

  /** The entries of `expected` that no refusal of `runs` matched. */
  def staleRefusals(expected: Seq[ExpectedRefusal], runs: Seq[ModuleRun]): Vector[Finding] =
    val refusals = runs.flatMap(_.observation.refusals)
    expected.toVector
      .filterNot(entry => refusals.exists(entry.matches))
      .map(Finding.StaleRefusal(_))

  private def describe(answer: Answer): String =
    s"${answer.reader}, ${answer.shape}, ${answer.request}"

  /** The sample of a goal-1 finding the decoder already did without: a sample of a unit of its
    * label, of its reader, decoded unaltered although a row of its state lacked the key. Such a row
    * is another variant of the rows (a missing user's, an unblocked account's) that the decoder
    * reads without the key; a row the decoder cannot do without fails its sample (goal 5). None for
    * any other finding.
    */
  private def tolerated(
      module: OracleModule,
      units: Vector[ClaimUnit],
      answers: Seq[Answer],
      seeded: Seeded
  )(finding: Finding): Option[Answer] = finding match
    case Finding.PlainOmitted(_, label, path, state, reader) =>
      val decoded = for
        unit <- units.iterator.filter(_.label == label)
        answer <- samples(unit, answers).iterator
        if answer.reader == reader &&
          Observed.absencesIn(answer, path, module.rows, seeded).contains(state -> reader) &&
          Try(unit.decode(answer.serverBody)).isSuccess
      yield answer
      decoded.nextOption()
    case _ => None

  /** The entries of `table` that no module's verdict used, or that name what no longer exists. */
  def stale(table: Seq[Accepted], runs: Seq[ModuleRun]): Vector[Finding] =
    Compare.stale(
      table,
      runs.flatMap(_.verdict.accepted.map(_.entry)),
      runs.map(_.observed),
      runs.flatMap(_.probes)
    )

  /** Every module's verdict in one, the stale entries among the failing findings. */
  def verdict(runs: Seq[ModuleRun], stale: Seq[Finding]): Verdict =
    Verdict(
      runs.toVector.flatMap(_.verdict.failing) ++ stale,
      runs.toVector.flatMap(_.verdict.accepted),
      runs.toVector.flatMap(_.verdict.notes)
    )
