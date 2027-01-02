package ua.org.wikimedia.mediawiki4s.oracle

import java.nio.file.Path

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
    answer.module == unit.module && answer.shape == Shape.Unit(unit.label, unit.form) &&
      answer.request == unit.request

  /** The answers a unit's probe takes, reader by reader: the unit's own Unit answers and, for a
    * unit of the binding's main form (`withAllValues`), its module's AllValues answers of the same
    * reader, whose real answers read a gated field's key even when the unit's own answer lacks it.
    */
  def samples(unit: ClaimUnit, answers: Seq[Answer]): Vector[Answer] =
    Reader.values.toVector.flatMap { reader =>
      answers.toVector.filter(answer =>
        answer.reader == reader && answer.module == unit.module &&
          (isUnitAnswer(unit, answer) || unit.withAllValues && answer.shape == Shape.AllValues)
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
    unused(expected, runs.flatMap(_.observation.refusals))

  private def unused(expected: Seq[ExpectedRefusal], refusals: Seq[Refusal]): Vector[Finding] =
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

  /** How many kept rows of the modules' counted answers (neither examples nor baselines) each of
    * `states` labels, each row by its own state ([[Seeded.stateOf]], the observer's label first),
    * in the order of `states`, 0 for a state no row has. A module whose answer is one row (`parse`,
    * `siteinfo`) has no rows to count.
    */
  def rowsPerState(
      runs: Seq[ModuleRun],
      seeded: Seeded,
      states: Seq[StateId]
  ): Vector[(StateId, Int)] =
    rowsOf(runs.map(run => run.module -> run.observation), seeded, states)

  /** [[rowsPerState]] of the modules' observations. */
  private def rowsOf(
      observations: Seq[(OracleModule, Observation)],
      seeded: Seeded,
      states: Seq[StateId]
  ): Vector[(StateId, Int)] =
    val labels = for
      (module, observation) <- observations.toVector
      rows <- module.rows.toVector
      answer <- observation.answers if !answer.isExample && !answer.isBaseline
      row <- KeyPath.at(answer.body, rows)
      state <- stateOfRow(seeded, row)
    yield state
    val counts = labels.groupMapReduce(identity)(_ => 1)(_ + _)
    states.toVector.map(state => state -> counts.getOrElse(state, 0))

  private def stateOfRow(seeded: Seeded, row: ujson.Value): Option[StateId] = row match
    case obj: ujson.Obj => seeded.stateOf(obj)
    case _              => None

  /** The states that label no kept row and are not in `unobserved` (each with its reason), then
    * those of `unobserved` that do label one: a state lost on the way (a seeding, labelling or
    * keeping bug) would remove its absences, and its goal-1 findings would pass.
    */
  def stateGaps(
      counts: Seq[(StateId, Int)],
      unobserved: Map[StateId, String]
  ): Vector[String] =
    counts.toVector.collect {
      case (state, 0) if !unobserved.contains(state) => s"no kept row of '${state.name}'"
      case (state, count) if count > 0 && unobserved.contains(state) =>
        s"'${state.name}' labels $count kept rows but is listed as unobserved"
    }

  /** The entries of `table` that no module's verdict used, or that name what no longer exists. */
  def stale(table: Seq[Accepted], runs: Seq[ModuleRun]): Vector[Finding] =
    Compare.stale(
      table,
      runs.flatMap(_.verdict.accepted.map(_.entry)),
      runs.map(_.observed),
      runs.flatMap(_.probes)
    )

  /** What a run of the oracle concludes: each module's run, the stale entries of both tables
    * ([[stale]], then [[staleRefusals]]), the kept rows of each state ([[rowsPerState]]) and the
    * modules without a binding ([[withRecorded]]).
    */
  final case class Outcome(
      runs: Vector[ModuleRun],
      stale: Vector[Finding],
      states: Vector[(StateId, Int)],
      recorded: Vector[RecordedRun] = Vector.empty
  )

  /** What a run recorded of a module without a binding: its observation, the facts, and the
    * refusals no entry expects. Nothing else of it is judged.
    */
  final case class RecordedRun(
      module: OracleModule,
      observation: Observation,
      observed: Observed,
      unexpected: Vector[Finding]
  ):
    /** Why the recording is no evidence, a line each: no row of the run, an unexpected refusal. */
    def problems: Vector[String] =
      Option.when(observed.keptRows == 0)(s"${module.path}: no kept row").toVector ++
        unexpected.map(Report.describe)

  /** `outcome` with the modules without a binding: their facts from `observations`, the entries of
    * `expected` that none of their refusals used among the stale ones, and after the bound modules'
    * states, whose counts stay as they are, those of `shownBy` that are not among them, each
    * counted in its own module ([[shown]]).
    */
  def withRecorded(
      outcome: Outcome,
      observations: Seq[(OracleModule, Observation)],
      seeded: Seeded,
      expected: Seq[ExpectedRefusal],
      shownBy: Map[StateId, String]
  ): Outcome =
    val recorded = observations.toVector.map((module, observation) =>
      RecordedRun(
        module,
        observation,
        Observed(module.path, module.rows, observation.answers, seeded, module.maps),
        unexpected(observation.refusals, expected)
      )
    )
    outcome.copy(
      stale = outcome.stale ++ unused(expected, observations.flatMap((_, seen) => seen.refusals)),
      states = outcome.states ++ shown(
        recorded,
        seeded,
        shownBy -- outcome.states.map((state, _) => state)
      ),
      recorded = recorded
    )

  /** How many kept rows each state of `shownBy` labels in the module named with it, by the states'
    * names; 0 when that module was not recorded.
    */
  def shown(
      recorded: Seq[RecordedRun],
      seeded: Seeded,
      shownBy: Map[StateId, String]
  ): Vector[(StateId, Int)] =
    shownBy.toVector.sortBy((state, _) => state.name).flatMap { (state, path) =>
      val own = recorded.filter(_.module.path == path)
      rowsOf(own.map(run => run.module -> run.observation), seeded, Vector(state))
    }

  /** Each module [[judge]]d on its observation, over its own units of `seeded`, then [[conclude]]d.
    */
  def outcome(
      observations: Seq[(OracleModule, Observation)],
      seeded: Seeded,
      table: Seq[Accepted],
      expected: Seq[ExpectedRefusal],
      states: Seq[StateId]
  ): Outcome =
    val runs = observations.toVector.map((module, observation) =>
      judge(module, module.units(seeded), observation, seeded, table, expected)
    )
    conclude(runs, seeded, table, expected, states)

  /** The runs with the stale entries of `table` and `expected` and the rows per state of `states`.
    */
  def conclude(
      runs: Seq[ModuleRun],
      seeded: Seeded,
      table: Seq[Accepted],
      expected: Seq[ExpectedRefusal],
      states: Seq[StateId]
  ): Outcome =
    Outcome(
      runs.toVector,
      stale(table, runs) ++ staleRefusals(expected, runs),
      rowsPerState(runs, seeded, states)
    )

  /** The report of `outcome` in `dir` ([[Report.write]]): the runs' facts and probes, their
    * [[verdict]] with the stale entries, the `timings`, the refusals and the rows per state.
    */
  def report(dir: Path, outcome: Outcome, timings: Timings): Unit =
    val runs = outcome.runs
    Report.write(
      dir,
      runs.map(_.observed) ++ outcome.recorded.map(_.observed),
      runs.flatMap(_.probes),
      verdict(runs, outcome.stale ++ outcome.recorded.flatMap(_.unexpected)),
      timings,
      runs.flatMap(_.observation.refusals) ++
        outcome.recorded.flatMap(_.observation.refusals),
      outcome.states
    )

  /** Every module's verdict in one, the stale entries among the failing findings. */
  def verdict(runs: Seq[ModuleRun], stale: Seq[Finding]): Verdict =
    Verdict(
      runs.toVector.flatMap(_.verdict.failing) ++ stale,
      runs.toVector.flatMap(_.verdict.accepted),
      runs.toVector.flatMap(_.verdict.notes)
    )
