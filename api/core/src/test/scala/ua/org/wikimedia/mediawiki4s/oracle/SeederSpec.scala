package ua.org.wikimedia.mediawiki4s.oracle

import java.time.{Duration, Instant}
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

import scala.collection.mutable.ArrayBuffer
import scala.util.Random

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.oracle.scan.{ExchangeLog, SeedAttempts}

class SeederSpec extends AnyFlatSpec with Matchers:

  private val prefix = "Oracle 12/"

  "Seeder.namesRun" should "accept the run's titles in every form the seeding writes" in {
    Seeder.namesRun(prefix, "Oracle 12/Ordinary") shouldBe true
    Seeder.namesRun(prefix, "Talk:Oracle 12/Ordinary") shouldBe true
    Seeder.namesRun(prefix, "Oracle 12/<Invalid>") shouldBe true
    Seeder.namesRun(prefix, "File:Oracle 12-Two versions.png") shouldBe true
    Seeder.namesRun(prefix, "Special:PrefixIndex/Oracle 12/") shouldBe true
    Seeder.namesRun(prefix, "mediawikiwiki:Oracle 12/Interwiki") shouldBe true
  }

  it should "refuse another run's titles, also one whose run starts with the same digits" in {
    Seeder.namesRun(prefix, "Oracle 123/Ordinary") shouldBe false
    Seeder.namesRun(prefix, "Talk:Oracle 123/Ordinary") shouldBe false
    Seeder.namesRun(prefix, "File:Oracle 123-Two versions.png") shouldBe false
    Seeder.namesRun(prefix, "Special:PrefixIndex/Oracle 123/") shouldBe false
    Seeder.namesRun(prefix, "mediawikiwiki:Oracle 123/Interwiki") shouldBe false
  }

  it should "refuse a file name outside the File namespace and a subpage outside Special" in {
    Seeder.namesRun(prefix, "Oracle 12-Two versions.png") shouldBe false
    Seeder.namesRun(prefix, "Talk:Other/Oracle 12/Ordinary") shouldBe false
  }

  "Seeder.runId" should "tell apart two runs that start in the same second" in {
    val second = Instant.ofEpochSecond(1_700_000_000L)
    val first = Seeder.runId(second, Random(1))
    val other = Seeder.runId(second, Random(2))
    first should not be other
    first should fullyMatch regex "1700000000-[a-z0-9]{4}"
    // Neither run's prefix names the other's titles, in any form the seeding writes.
    Seeder.namesRun(s"Oracle $first/", s"Oracle $other/Ordinary") shouldBe false
    Seeder.namesRun(s"Oracle $first/", s"File:Oracle $other-Two versions.png") shouldBe false
    Seeder.namesRun(s"Oracle $first/", s"File:Oracle $first-Two versions.png") shouldBe true
  }

  /** A clock that only the poll's sleeps move, and the reads it answers in turn. */
  private final class Poll(answers: Vector[Vector[String]]):
    private val clock = AtomicReference(Instant.ofEpochSecond(1_700_000_000L))
    private val count = AtomicInteger(0)
    private val pauses = ArrayBuffer.empty[Duration]
    def reads: Int = count.get
    def sleeps: Vector[Duration] = pauses.toVector
    def await(timeout: Duration, interval: Duration): Duration =
      Seeder.awaitNone("rows of deleted pages", timeout, interval, () => clock.get, sleep)(read)
    private def read(): Vector[String] = answers(math.min(count.getAndIncrement, answers.size - 1))
    private def sleep(pause: Duration): Unit =
      pauses += pause
      clock.updateAndGet(_.plus(pause))

  private val timeout = Duration.ofSeconds(2)
  private val interval = Duration.ofMillis(500)

  "Seeder.awaitNone" should "return at once, without sleeping, when nothing is left" in {
    val poll = Poll(Vector(Vector.empty))
    poll.await(timeout, interval)
    poll.reads shouldBe 1
    poll.sleeps shouldBe empty
  }

  it should "read again after each interval until nothing is left" in {
    val poll = Poll(Vector(Vector("Oracle 12/Deleted"), Vector("Oracle 12/Deleted"), Vector.empty))
    poll.await(timeout, interval) shouldBe interval.multipliedBy(2)
    poll.reads shouldBe 3
    poll.sleeps shouldBe Vector(interval, interval)
  }

  it should "fail naming what is left once the timeout has passed" in {
    val poll = Poll(Vector(Vector("Oracle 12/Deleted", "Oracle 12/Action hidden")))
    val error = the[IllegalStateException] thrownBy poll.await(timeout, interval)
    error.getMessage should include("rows of deleted pages")
    error.getMessage should include("Oracle 12/Deleted")
    error.getMessage should include("Oracle 12/Action hidden")
    error.getMessage should include(timeout.toString)
    // Four intervals reach the timeout; the read at the deadline is the last one.
    poll.sleeps shouldBe Vector.fill(4)(interval)
    poll.reads shouldBe 5
  }

  "Seeder.seed" should "make each state of the recorded modules once" in {
    val wiki = SeededWiki()
    // One log for the seeder's own reads, as a scan has; the accounts' wikis share its state.
    val log = ExchangeLog(wiki.backend("ExampleAdmin"))
    val seeded = Seeder(
      admin = wiki.loggedIn("ExampleAdmin", log),
      anonymous = wiki.loggedIn("ExampleVandal"),
      editor = wiki.loggedIn("ExampleOracle"),
      blocked = wiki.loggedIn("ExampleOracleBlocked"),
      hidden = wiki.loggedIn("ExampleOracleHidden"),
      partial = wiki.loggedIn("ExampleOraclePartial"),
      watcher = wiki.loggedIn("ExamplePatroller"),
      attempts = SeedAttempts.tolerant(log)
    ).seed("1700000000-abcd")

    seeded.gaps.filter(gap => Catalogue.Recorded.exists(gap.states.contains)) shouldBe empty
    Catalogue.Recorded.foreach { state =>
      withClue(state.name)(seeded.targets.getOrElse(state, Vector.empty) should have size 1)
    }
    seeded.users.get("ExampleOraclePartial") shouldBe Some(Catalogue.PartialBlock)
    seeded.users.get(Seeder.BlockedRange) shouldBe Some(Catalogue.RangeBlock)

    val watches = wiki.requests("watch")
    watches.flatMap(_.get("titles")) shouldBe Vector(
      "Oracle 1700000000-abcd/Watched",
      "Oracle 1700000000-abcd/Watched until",
      "Oracle 1700000000-abcd/Watched changed",
      "Oracle 1700000000-abcd/Watched suppressed"
    )
    watches.map(_.get("expiry")) shouldBe Vector(None, Some(Seeder.Until), None, None)
    val created = wiki.requests("protect").filter(_.get("protections").contains("create=sysop"))
    created.flatMap(_.get("expiry")) shouldBe Vector(Seeder.Infinite, Seeder.Until)
    // A deleted file's page is in no later read: its id is read before the deletion.
    val deletedFiles = wiki
      .requests("delete")
      .filterNot(_.contains("oldimage"))
      .flatMap(_.get("title"))
      .filter(_.startsWith("File:"))
    deletedFiles should have size 3
    deletedFiles.map(wiki.firstSave).filterNot(seeded.ids(Seeded.PageIds)) shouldBe empty
    val partial = wiki.requests("block").filter(_.contains("partial"))
    partial.flatMap(_.get("user")) shouldBe Vector("ExampleOraclePartial")
    partial.forall(_.contains("reblock")) shouldBe true
    // The changed page is edited again after it is watched.
    wiki
      .requests("edit")
      .count(_.get("title").contains("Oracle 1700000000-abcd/Watched changed")) shouldBe 2
  }
