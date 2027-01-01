package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.{Random, Using}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.DumpError
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.item.{Calendar, TimePrecision, TimeValue}

class DateRunsSpec extends AnyFlatSpec with Matchers:

  private def listed(folder: Path): Vector[Path] =
    Using.resource(Files.list(folder))(_.iterator.asScala.toVector)

  private def merged(runs: DateRuns, property: Int): Vector[(Long, Long)] =
    val found = Vector.newBuilder[(Long, Long)]
    runs.merged(property)((year, rest) => found += ((year, rest)))
    found.result()

  private def rest(item: Int): Long = DateRecord.rest(
    item,
    TimeValue(1, 0, 0, TimePrecision.Year, Calendar.Gregorian),
    isBest = true,
    isUncertain = false
  )

  "Dates" should "come out of the runs sorted by property, year and item, however many runs they take" in {
    val random = Random(1)
    val all = Vector
      .fill(10000)(
        (
          Vector(569, 570, 577)(random.nextInt(3)),
          random.nextInt(200) - 100L,
          rest(1 + random.nextInt(5000))
        )
      )
      .distinct
    for together <- Vector(700, 100000) do
      temporary: root =>
        Using.resource(DateRuns(root)): runs =>
          for (property, year, rest) <- all do
            runs.add(property, year, rest)
            if runs.held == together then runs.end()
          runs.end()
          runs.held shouldBe 0
          listed(root).size shouldBe (all.size + together - 1) / together
          runs.properties shouldBe Vector(569, 570, 577)
          for property <- runs.properties do
            merged(runs, property) shouldBe
              all.collect { case (`property`, year, rest) => year -> rest }.sorted
        listed(root) shouldBe empty
  }

  "A property" should "be told only when it has dates" in {
    temporary: root =>
      Using.resource(DateRuns(root)): runs =>
        runs.end()
        runs.properties shouldBe Vector.empty
        runs.add(570, 1956, rest(1))
        runs.held shouldBe 1
        runs.end()
        runs.properties shouldBe Vector(570)
        merged(runs, 569) shouldBe Vector.empty
  }

  "A run that changed on the disk" should "be told" in {
    temporary: root =>
      Using.resource(DateRuns(root)): runs =>
        for item <- 1 to 3000 do runs.add(570, item % 7, rest(item))
        runs.end()
        val file = listed(root).head
        val bytes = Files.readAllBytes(file)
        for at <- Vector(0, 5, 20, bytes.length - 1) do
          Files.write(file, bytes.updated(at, (bytes(at) ^ 1).toByte)): Unit
          withClue(s"at $at: ")(a[DumpError.Damaged] should be thrownBy merged(runs, 570))
  }
