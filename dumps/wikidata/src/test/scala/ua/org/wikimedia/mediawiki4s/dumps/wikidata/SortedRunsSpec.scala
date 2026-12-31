package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.{Random, Using}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.DumpError
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary

class SortedRunsSpec extends AnyFlatSpec with Matchers:

  private def listed(folder: Path): Vector[Path] =
    Using.resource(Files.list(folder))(_.iterator.asScala.toVector)

  private def merged(runs: SortedRuns, key: Long): Vector[Long] =
    val found = Vector.newBuilder[Long]
    runs.merged(key)(found += _)
    found.result()

  "What was added" should "come out sorted by its keys, however many runs it takes" in {
    val random = Random(1)
    // One key has more than one block, some have few
    val all = Vector
      .fill(200000)(
        (if random.nextInt(10) < 8 then 3L else random.nextInt(50) - 25L) ->
          ItemPairs.of(1 + random.nextInt(Int.MaxValue), random.nextInt(Int.MaxValue))
      )
      .distinct
    val expected = all.groupMap(_(0))(_(1)).view.mapValues(_.sorted).toMap
    for most <- Vector(3000, 70000, 1000000) do
      withClue(s"runs of $most: "):
        temporary: root =>
          Using.resource(SortedRuns(root, most)): runs =>
            for (key, pair) <- all do runs.add(key, pair)
            runs.end()
            runs.keys shouldBe expected.keys.toVector.sorted
            listed(root).size shouldBe (all.size + most - 1) / most
            for key <- runs.keys do merged(runs, key) == expected(key) shouldBe true
            merged(runs, 1000) shouldBe Vector.empty
          listed(root) shouldBe empty
  }

  "The highest and the lowest pair" should "be themselves" in {
    val pairs = Vector((1, 0), (1, Int.MaxValue), (Int.MaxValue, 0), (Int.MaxValue, Int.MaxValue))
    for (item, value) <- pairs do
      val pair = ItemPairs.of(item, value)
      ItemPairs.item(pair) shouldBe item
      ItemPairs.value(pair) shouldBe value
    temporary: root =>
      Using.resource(SortedRuns(root, 3)): runs =>
        for (item, value) <- pairs do runs.add(1, ItemPairs.of(item, value))
        runs.end()
        merged(runs, 1) shouldBe pairs.map(ItemPairs.of(_, _))
  }

  "A run that changed on the disk" should "be told" in {
    temporary: root =>
      Using.resource(SortedRuns(root, 1000)): runs =>
        for item <- 1 to 3000 do runs.add(1, ItemPairs.of(item, item % 7))
        runs.end()
        val file = listed(root).head
        val bytes = Files.readAllBytes(file)
        for at <- Vector(0, 5, 20, bytes.length - 1) do
          Files.write(file, bytes.updated(at, (bytes(at) ^ 1).toByte)): Unit
          withClue(s"at $at: ")(a[DumpError.Damaged] should be thrownBy merged(runs, 1))
        Files.write(file, bytes.dropRight(3)): Unit
        a[DumpError.Damaged] should be thrownBy merged(runs, 1)
  }
