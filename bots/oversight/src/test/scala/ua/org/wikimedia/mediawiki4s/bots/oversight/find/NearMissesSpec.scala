package ua.org.wikimedia.mediawiki4s.bots.oversight.find

import ua.org.wikimedia.mediawiki4s.bots.oversight.FakeSite
import ua.org.wikimedia.mediawiki4s.bots.oversight.text.{NameLevel, Sensitive}
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.user.UserName

/** A text is counted once however many reads return it. */
class NearMissesSpec extends AnyFlatSpec with Matchers:

  private val site = Site("example", uri"http://localhost/api.php")
  private val sensitive =
    Sensitive(Seq("1 Example Street"), UserName("ExampleVandal"), NameLevel.Metadata)

  "NearMissReader" should "count a log entry read as itself and as a window row once" in {
    val fake = FakeSite(site)
    val at = Instant.parse("2026-01-01T00:00:10Z")
    fake.log(
      "block",
      "block",
      "ExampleUser",
      Some("User:Other"),
      at,
      comment = Some("ExampleVandal2")
    )
    val seen = NearMisses()
    val reader =
      NearMissReader(fake.reader(), sensitive.textMatcher, sensitive.metaMatcher, seen)
    reader.logsAbout(PageTitle("User:Other")).size shouldBe 1
    seen.count shouldBe 1
    reader.window(Instant.EPOCH, 0)((n, rows) => n + rows.size) shouldBe 1
    seen.count shouldBe 1
  }

  it should "count a revision and a log entry of the same number apart" in {
    val fake = FakeSite(site)
    val at = Instant.parse("2026-01-01T00:00:10Z")
    val firstRevision = 100
    (1 until firstRevision).foreach(_ => fake.log("block", "block", "ExampleUser", None, at))
    val logId =
      fake.log("block", "block", "ExampleUser", None, at, comment = Some("ExampleVandal2"))
    val revId = fake.edit("Other", "ExampleUser", "text", "ExampleVandal2", at)
    (logId.value, revId.value) shouldBe (firstRevision.toLong, firstRevision.toLong)
    val seen = NearMisses()
    val reader =
      NearMissReader(fake.reader(), sensitive.textMatcher, sensitive.metaMatcher, seen)
    reader.window(Instant.EPOCH, 0)((n, rows) => n + rows.size) shouldBe firstRevision + 1
    seen.count shouldBe 2
  }
