package ua.org.wikimedia.mediawiki4s.oracle

import scala.concurrent.duration.FiniteDuration
import scala.concurrent.duration.NANOSECONDS

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.Container

/** The response oracle against the disposable wiki: a fresh seeding, every typed core read module
  * observed as the three readers, each unit's decoder probed on its answers and judged against
  * [[OracleTable]], its refusals against [[OracleRefusals]]. The report goes to
  * [[Report.directory]]; each module's failing findings (an unexpected refusal among them) fail its
  * own test, a state of the catalogue that labels no kept row of any module one more (unless
  * [[Catalogue.Unobserved]] names it), and the stale entries of both tables the last one.
  */
class ResponseOracleSpec extends AnyFlatSpec with Matchers:

  private final case class Timed[A](value: A, took: FiniteDuration)

  private def timed[A](work: => A): Timed[A] =
    val started = System.nanoTime
    val value = work
    Timed(value, FiniteDuration(System.nanoTime - started, NANOSECONDS))

  private final case class Outcome(
      runs: Vector[ModuleRun],
      stale: Vector[Finding],
      states: Vector[(StateId, Int)]
  )

  private lazy val outcome: Outcome =
    val seeding = timed(OracleContainer.shared)
    val seeded = seeding.value
    val observer = Observer(OracleContainer.readers())
    val modules = OracleModules.all
    val observing = timed(modules.map(module => module -> observer.observe(module, seeded)))
    val probing = timed {
      val runs = observing.value.map((module, observation) =>
        OracleRun.judge(
          module,
          module.units(seeded),
          observation,
          seeded,
          OracleTable.entries,
          OracleRefusals.entries
        )
      )
      Outcome(
        runs,
        OracleRun.stale(OracleTable.entries, runs) ++
          OracleRun.staleRefusals(OracleRefusals.entries, runs),
        OracleRun.rowsPerState(runs, seeded, Catalogue.all)
      )
    }
    val runs = probing.value.runs
    Report.write(
      Report.directory,
      runs.map(_.observed),
      runs.flatMap(_.probes),
      OracleRun.verdict(runs, probing.value.stale),
      Timings(seeding.took, observing.took, probing.took, seeded.waits),
      runs.flatMap(_.observation.refusals),
      probing.value.states
    )
    info(
      s"seeding ${seeding.took.toMillis} ms, observing ${observing.took.toMillis} ms, " +
        s"probing ${probing.took.toMillis} ms"
    )
    probing.value

  private def summary: String = Report.directory.resolve(Report.Summary).toString

  behavior of "The response oracle"

  OracleModules.all.map(_.path).foreach { path =>
    it should s"find no failing difference in $path" taggedAs Container in {
      val failing = outcome.runs.filter(_.module.path == path).flatMap(_.verdict.failing)
      withClue(s"$path: ${failing.size} failing findings, see $summary: ") {
        failing shouldBe empty
      }
    }
  }

  it should "keep a row of every state of the catalogue" taggedAs Container in {
    withClue(s"see $summary: ") {
      OracleRun.stateGaps(outcome.states, Catalogue.Unobserved) shouldBe empty
    }
  }

  it should "use every entry of its tables" taggedAs Container in {
    withClue(s"${outcome.stale.size} stale entries, see $summary: ") {
      outcome.stale shouldBe empty
    }
  }
