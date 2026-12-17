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
    * the reader, the shape and the request of its sample.
    */
  def probe(unit: ClaimUnit, answers: Seq[Answer], region: Set[KeyPath]): ProbeResult =
    val taken = samples(unit, answers)
    val result = Probe(unit, taken.map(_.serverBody), region)
    result.copy(failures = result.failures.map(located(_, taken)))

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
    * the verdict against `table`, without the goal-1 findings the decoder did without
    * ([[tolerated]]).
    */
  def judge(
      module: OracleModule,
      units: Vector[ClaimUnit],
      observation: Observation,
      seeded: Seeded,
      table: Seq[Accepted]
  ): ModuleRun =
    val observed = Observed(module.path, module.rows, observation.answers, seeded, module.maps)
    val region = observed.keys.keySet
    val probes = units.map(probe(_, observation.answers, region))
    val verdict = Compare(observed, probes, table)
    val omittedInVain = tolerated(module, units, observation.answers, seeded)
    ModuleRun(
      module,
      observation,
      observed,
      probes,
      verdict.copy(failing = verdict.failing.filterNot(omittedInVain))
    )

  /** Whether a goal-1 finding is one the decoder already did without: a sample of a unit of its
    * label, of its reader, decoded unaltered although a row of its state lacked the key. Such a row
    * is another variant of the rows (a missing user's, an unblocked account's) that the decoder
    * reads without the key; a row the decoder cannot do without fails its sample (goal 5).
    */
  private def tolerated(
      module: OracleModule,
      units: Vector[ClaimUnit],
      answers: Seq[Answer],
      seeded: Seeded
  )(finding: Finding): Boolean = finding match
    case Finding.PlainOmitted(_, label, path, state, reader) =>
      units
        .filter(_.label == label)
        .exists(unit =>
          samples(unit, answers).exists(answer =>
            answer.reader == reader &&
              Observed.absencesIn(answer, path, module.rows, seeded).contains(state -> reader) &&
              Try(unit.decode(answer.serverBody)).isSuccess
          )
        )
    case _ => false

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
      runs.toVector.flatMap(_.verdict.accepted)
    )
