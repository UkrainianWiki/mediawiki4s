package ua.org.wikimedia.mediawiki4s.oracle

import java.nio.file.Files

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
  *
  * The modules without a binding ([[RecordedModules]]) are observed after them and their facts
  * written beside the others'. Nothing of them is judged, but a module without a kept row, a
  * refusal that [[OracleRefusals.recorded]] does not expect, or a state made for them that labels
  * none of their rows fails.
  */
class ResponseOracleSpec extends AnyFlatSpec with Matchers:

  private final case class Timed[A](value: A, took: FiniteDuration)

  private def timed[A](work: => A): Timed[A] =
    val started = System.nanoTime
    val value = work
    Timed(value, FiniteDuration(System.nanoTime - started, NANOSECONDS))

  private lazy val outcome: OracleRun.Outcome =
    val seeding = OracleContainer.shared
    val seeded = seeding.seeded
    val readers = OracleContainer.readers()
    val observer = Observer(readers)
    val recorder = Observer.recording(readers)
    val modules = OracleModules.all
    val observing = timed(modules.map(module => module -> observer.observe(module, seeded)))
    val recording =
      timed(RecordedModules.all.map(module => module -> recorder.observe(module, seeded)))
    val probing = timed(
      OracleRun.withRecorded(
        OracleRun.outcome(
          observing.value,
          seeded,
          OracleTable.entries,
          OracleRefusals.entries,
          Catalogue.bound
        ),
        recording.value,
        seeded,
        OracleRefusals.recorded,
        RecordedModules.shownBy
      )
    )
    OracleRun.report(
      Report.directory,
      probing.value,
      Timings(seeding.took, observing.took + recording.took, probing.took, seeded.waits)
    )
    info(
      s"seeding ${seeding.took.toMillis} ms, observing ${observing.took.toMillis} ms, " +
        s"recording ${recording.took.toMillis} ms, probing ${probing.took.toMillis} ms"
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

  RecordedModules.all.map(_.path).foreach { path =>
    it should s"record $path, which has no binding" taggedAs Container in {
      val recorded = outcome.recorded.filter(_.module.path == path)
      recorded should have size 1
      recorded.foreach(run =>
        val kept = Reader.values.toVector
          .map(reader => s"$reader ${run.observed.keptByReader.getOrElse(reader, 0)}")
        info(
          s"${run.observed.keptRows} kept rows (${kept.mkString(", ")}), " +
            s"${run.observed.own.size} own keys"
        )
      )
      withClue(s"see $summary: ")(recorded.flatMap(_.problems) shouldBe empty)
      Files.exists(Report.directory.resolve(s"$path.json")) shouldBe true
    }
  }

  it should "keep a row of every state made for a recorded module in that module" taggedAs
    Container in {
      val counts = OracleRun.shown(
        outcome.recorded,
        OracleContainer.shared.seeded,
        RecordedModules.shownBy
      )
      counts.collect { case (state, 0) => state } shouldBe empty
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
