package ua.org.wikimedia.mediawiki4s.bots.oversight

import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import sttp.monad.IdentityMonad
import ua.org.wikimedia.mediawiki4s.bots.Site

class HistorySpec extends AnyFlatSpec with Matchers:

  private given sttp.monad.MonadError[sttp.shared.Identity] = IdentityMonad
  private val site = Site("example", uri"http://localhost/api.php")
  private val t0 = Instant.parse("2026-01-01T00:00:00Z")
  private def t(n: Long): Instant = t0.plusSeconds(n)
  private val Vandal = "ExampleVandal"
  private val matcher = Matcher(Seq("1 Example Street"))
  private val base = "intro\nmiddle\nend"

  private def run(fake: FakeSite, ids: Vector[Long]) =
    val reader = fake.reader()
    val revs = reader.revisions(ids)
    History.carriers(revs, matcher, reader)

  "carriers" should "mark exactly the revisions between an addition and its removal" in {
    val fake = FakeSite(site)
    val r1 = fake.edit("Page", "ExampleUser", base, "c", t(1))
    val r2 = fake.edit("Page", Vandal, s"$base\n1 Example Street", "c", t(2))
    val r3 = fake.edit("Page", "ExampleUser", s"$base changed\n1 Example Street", "c", t(3))
    val r4 = fake.edit("Page", "ExampleUser", s"$base changed", "c", t(4))
    val r5 = fake.edit("Page", "ExampleUser", s"$base changed again", "c", t(5))
    val before = fake.reads("content")
    val res = run(fake, Vector(r1, r2, r3, r4, r5))
    res shouldBe Map(
      r1 -> Carry.No,
      r2 -> Carry.Yes,
      r3 -> Carry.Yes,
      r4 -> Carry.No,
      r5 -> Carry.No
    )
    // The base, the addition, the edit beside the string (its context shows it) and the removal.
    fake.reads("content") - before shouldBe 4
  }

  it should "follow a re-addition" in {
    val fake = FakeSite(site)
    val r1 = fake.edit("Page", "ExampleUser", base, "c", t(1))
    val r2 = fake.edit("Page", Vandal, s"$base\n1 Example Street", "c", t(2))
    val r3 = fake.edit("Page", "ExampleUser", base, "c", t(3))
    val r4 = fake.edit("Page", Vandal, s"$base\n1 Example Street", "c", t(4))
    val res = run(fake, Vector(r2, r3, r4))
    Vector(r2, r3, r4).map(res) shouldBe Vector(Carry.Yes, Carry.No, Carry.Yes)
  }

  it should "resynchronise after a revision it cannot read" in {
    val fake = FakeSite(site)
    val r1 = fake.edit("Page", "ExampleUser", base, "c", t(1))
    val r2 = fake.edit("Page", Vandal, s"$base\n1 Example Street", "c", t(2))
    val r3 = fake.edit("Page", "ExampleUser", s"$base\nother", "c", t(3))
    fake.revdel(r2, Hidden(text = true, comment = false, user = false, suppressed = true))
    val res = run(fake, Vector(r1, r2, r3))
    res(r1) shouldBe Carry.No
    res(r2) shouldBe Carry.Unknown
    res(r3) shouldBe Carry.No
  }

  it should "catch a string split over lines" in {
    val fake = FakeSite(site)
    val r1 = fake.edit("Page", "ExampleUser", "a\nb", "c", t(1))
    val r2 = fake.edit("Page", Vandal, "1 Example\nStreet", "c", t(2))
    val res = run(fake, Vector(r1, r2))
    res(r1) shouldBe Carry.No
    res(r2) shouldBe Carry.Yes
  }

  it should "see a line put inside a string split over lines" in {
    val fake = FakeSite(site)
    val r1 = fake.edit("Page", Vandal, "a\n1 Example\nStreet\nb", "c", t(1))
    val r2 = fake.edit("Page", "ExampleUser", "a\n1 Example\nother\nStreet\nb", "c", t(2))
    val res = run(fake, Vector(r1, r2))
    res(r1) shouldBe Carry.Yes
    res(r2) shouldBe Carry.No
  }

  it should "see a line taken from between the parts of a string split over lines" in {
    val fake = FakeSite(site)
    val r1 = fake.edit("Page", "ExampleUser", "a\n1 Example\nother\nStreet\nb", "c", t(1))
    val r2 = fake.edit("Page", Vandal, "a\n1 Example\nStreet\nb", "c", t(2))
    val res = run(fake, Vector(r1, r2))
    res(r1) shouldBe Carry.No
    res(r2) shouldBe Carry.Yes
  }
