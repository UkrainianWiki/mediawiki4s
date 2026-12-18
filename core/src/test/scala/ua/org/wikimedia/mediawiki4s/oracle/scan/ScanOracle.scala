package ua.org.wikimedia.mediawiki4s.oracle.scan

import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.Comparator

import scala.concurrent.duration.FiniteDuration
import scala.concurrent.duration.NANOSECONDS
import scala.util.Random
import scala.util.Try
import scala.util.control.NonFatal

import sttp.client4.Backend
import sttp.client4.DefaultSyncBackend
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.oracle.{
  Catalogue,
  ModuleRun,
  Observed,
  Observer,
  OracleContainer,
  OracleModule,
  OracleModules,
  OracleRefusals,
  OracleRun,
  OracleTable,
  Seeded,
  Seeder,
  Timings
}
import ua.org.wikimedia.mediawiki4s.{ContainerWiki, Wiki}

/** The response oracle's reporting mode, for a version scan: on the scan's container of the version
  * `MEDIAWIKI4S_SCAN_VERSION` names, it seeds tolerantly ([[SeedAttempts.tolerant]]: a step that
  * fails is a gap), judges every module against the unchanged tables, each inside its own `Try` (a
  * module whose units, observation or judgement fails is [[ModuleOutcome.NotObserved]] at its
  * [[Layer]]), and writes `target/version-scan/{version}/response-oracle/` ([[Report.write]]'s
  * files) and `response.json` ([[ResponseJson]]). A failed login of the readers or of the seeding,
  * or a failure that escapes the tolerant seeding, is [[Blocked]]: `response.json` then has no
  * modules, only the gaps the seeding recorded before it, and the report folder is removed.
  *
  * Run with `MEDIAWIKI4S_SCAN_VERSION={version} sbt "core/Test/runMain
  * ua.org.wikimedia.mediawiki4s.oracle.scan.ScanOracle [{endpoint}]"` after `eval "$(
  * scripts/mediawiki-container.sh --scan env)"` in the same shell: the accounts' passwords come
  * from that env, and so does `MEDIAWIKI4S_CONTAINER_URL`, which must name the scan's endpoint (the
  * argument, else the scan's port, [[ScanTarget.endpoint]]), so that the everyday wiki's env is
  * refused. Whatever it finds, it ends normally; only a failure of the tool itself (no variable, a
  * version outside the scan, a wiki of another version, an unwritable folder) is thrown, never
  * `sys.exit`, because the main runs inside sbt's JVM.
  */
object ScanOracle:

  val FileName = "response.json"

  /** The report folder's name, which [[Report.write]] requires. */
  val ReportFolder = "response-oracle"

  /** The steps before the tolerant seeding, and the seeding itself, as a [[Blocked]] names them. */
  val ReadersStep = "readers' logins"
  val SeederStep = "seeding's logins"
  val SeedingStep = "seeding"

  private final case class Timed[A](value: A, took: FiniteDuration)

  private def timed[A](work: => A): Timed[A] =
    val started = System.nanoTime
    val value = work
    Timed(value, FiniteDuration(System.nanoTime - started, NANOSECONDS))

  private val NoTime = FiniteDuration(0, NANOSECONDS)

  /** One module's outcome, how long its observation and its judgement took, and its newer prop
    * values ([[NewerValues]]; none for a module not observed).
    */
  private final case class Judged(
      outcome: ModuleOutcome,
      observing: FiniteDuration,
      probing: FiniteDuration,
      newer: Vector[NewerValue]
  )

  /** The seeding and every module's outcome. */
  private final case class Scanned(
      seeded: Seeded,
      seeding: FiniteDuration,
      modules: Vector[Judged]
  )

  def main(args: Array[String]): Unit =
    val endpoint = args.toVector match
      case Vector()         => None
      case Vector(argument) => Some(argument)
      case _                => throw IllegalArgumentException("usage: ScanOracle [{endpoint}]")
    val line = run(sys.env, endpoint, DefaultSyncBackend())
    // The run's one line of output, at the command's edge.
    println(line) // scalafix:ok DisableSyntax.println

  /** Checks the variable, the version, the endpoint and the wiki's version, then scans and writes
    * the files; gives the line that counts what was found.
    */
  def run(
      env: Map[String, String],
      endpoint: Option[String],
      backend: Backend[Identity]
  ): String =
    val version = env
      .get(ScanTarget.VersionVariable)
      .filter(_.nonEmpty)
      .getOrElse(
        throw IllegalArgumentException(
          s"${ScanTarget.VersionVariable} is not set: it selects the oracle's reporting mode"
        )
      )
    val directory = ScanTarget.directory(version)
    val target = ScanTarget.endpoint(endpoint, env)
    if ContainerWiki.endpoint.toString != target.toString then
      throw IllegalStateException(
        s"MEDIAWIKI4S_CONTAINER_URL names ${ContainerWiki.endpoint}, not the scan's $target: " +
          "evaluate scripts/mediawiki-container.sh --scan env"
      )
    val log = ExchangeLog(backend)
    val mediawiki = ScanTarget.requireGenerator(Wiki(ScanTarget.config(target), log), version)
    val runId = Seeder.runId(Instant.now, Random())
    val report = directory.resolve(ReportFolder)
    val file = directory.resolve(FileName)
    // Kept here, so that a run blocked after the seeding started still writes the gaps it recorded.
    val attempts = SeedAttempts.tolerant(log)
    scan(log, attempts, runId, directory) match
      case Left(blocked) =>
        remove(report)
        ScanJson.write(
          file,
          ResponseJson(
            version,
            mediawiki,
            Some(blocked),
            attempts.gaps,
            Vector.empty,
            Vector.empty,
            Vector.empty,
            Some(runId)
          )
        )
        s"target/version-scan/$version/$FileName: blocked at ${blocked.layer} (${blocked.step})"
      case Right(scanned) =>
        val seeded = scanned.seeded
        val runs = scanned.modules.collect { case Judged(ModuleOutcome.Observed(run), _, _, _) =>
          run
        }
        val outcome = OracleRun.conclude(
          runs,
          seeded,
          OracleTable.entries,
          OracleRefusals.entries,
          Catalogue.all
        )
        OracleRun.report(
          report,
          outcome,
          Timings(
            scanned.seeding,
            scanned.modules.map(_.observing).foldLeft(NoTime)(_ + _),
            scanned.modules.map(_.probing).foldLeft(NoTime)(_ + _),
            seeded.waits
          )
        )
        // After the report, which clears its folder.
        NewerValues.write(
          report.resolve(NewerValues.FileName),
          ScanPropValues.available(directory),
          scanned.modules.collect {
            case Judged(ModuleOutcome.Observed(run), _, _, newer) if newer.nonEmpty =>
              run.module.path -> newer
          }.toMap
        )
        ScanJson.write(
          file,
          ResponseJson(
            version,
            mediawiki,
            None,
            seeded.gaps,
            scanned.modules.map(_.outcome),
            outcome.stale,
            OracleRun.stateGaps(outcome.states, Catalogue.Unobserved),
            Some(runId)
          )
        )
        summary(version, scanned, runs, outcome.stale.size)

  private def summary(
      version: String,
      scanned: Scanned,
      runs: Vector[ModuleRun],
      stale: Int
  ): String =
    val notObserved = scanned.modules.size - runs.size
    val failing = runs.map(_.verdict.failing.size).sum
    val accepted = runs.map(_.verdict.accepted.size).sum
    s"target/version-scan/$version/$FileName: ${runs.size} modules observed, $notObserved not, " +
      s"${scanned.seeded.gaps.size} seeding gaps, $failing failing and $accepted accepted " +
      s"findings, $stale stale entries; seeding ${scanned.seeding.toSeconds} s"

  /** The readers, the seeder and the tolerant seeding, each a step whose failure blocks the run;
    * then every module judged on its own, the prop values the version in `directory` lists beyond
    * 1.43's asked too ([[ScanPropValues.newer]]).
    */
  private def scan(
      log: ExchangeLog,
      attempts: SeedAttempts,
      runId: String,
      directory: Path
  ): Either[Blocked, Scanned] =
    for
      readers <- step(log, ReadersStep)(OracleContainer.readers(log))
      seeder <- step(log, SeederStep)(OracleContainer.seeder(log, attempts))
      seeding <- step(log, SeedingStep)(timed(seeder.seed(runId)))
    yield
      val newer = ScanPropValues.newer(directory)
      val observer = Observer.forScan(readers, newer)
      Scanned(
        seeding.value,
        seeding.took,
        OracleModules.all.map(judged(log, observer, newer, seeding.value))
      )

  private def step[A](log: ExchangeLog, name: String)(work: => A): Either[Blocked, A] =
    val before = log.last
    try Right(work)
    catch
      case NonFatal(error) =>
        val exchange = log.since(before)
        Left(
          Blocked(
            Layer.of(error, exchange),
            name,
            SeedAttempts.code(error),
            SeedAttempts.detail(error),
            exchange
          )
        )

  /** The module's units, its observation and its judgement against the unchanged tables, as in the
    * strict run ([[OracleRun.judge]]); any non-fatal failure is the module's alone. The judgement
    * takes the observation without the newer prop values ([[NewerValues.split]]), so the verdict is
    * what it would be without them; the run's facts are then taken from every answer, so the module
    * files and schemas carry the keys the newer values brought.
    */
  private def judged(
      log: ExchangeLog,
      observer: Observer,
      newer: OracleModule => Vector[String],
      seeded: Seeded
  )(module: OracleModule): Judged =
    val before = log.last
    val started = System.nanoTime
    Try {
      val units = module.units(seeded)
      val observing = timed(observer.observe(module, seeded))
      val split = NewerValues.split(observing.value)
      val probing = timed(
        OracleRun.judge(
          module,
          units,
          split.rated,
          seeded,
          OracleTable.entries,
          OracleRefusals.entries
        )
      )
      val observed =
        Observed(module.path, module.rows, observing.value.answers, seeded, module.maps)
      Judged(
        ModuleOutcome.Observed(probing.value.copy(observed = observed)),
        observing.took,
        probing.took,
        NewerValues.of(newer(module), split.newerRefusals, observed)
      )
    }.recover { case error =>
      val exchange = log.since(before)
      Judged(
        ModuleOutcome.NotObserved(
          module.path,
          Layer.of(error, exchange),
          SeedAttempts.detail(error),
          exchange
        ),
        FiniteDuration(System.nanoTime - started, NANOSECONDS),
        NoTime,
        Vector.empty
      )
    }.get

  /** Removes the folder and everything in it, when it exists. */
  private def remove(dir: Path): Unit =
    if Files.isDirectory(dir) then
      val stream = Files.walk(dir)
      try stream.sorted(Comparator.reverseOrder[Path]()).forEach(Files.delete(_))
      finally stream.close()
