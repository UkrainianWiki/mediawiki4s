package ua.org.wikimedia.mediawiki4s.bots.oversight.find

import ua.org.wikimedia.mediawiki4s.bots.oversight.FakeSite
import ua.org.wikimedia.mediawiki4s.bots.oversight.site.Hidden
import ua.org.wikimedia.mediawiki4s.bots.oversight.text.Matcher
import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.id.RevisionId

class HistorySpec extends AnyFlatSpec with Matchers:

  private val site = Site("example", uri"http://localhost/api.php")
  private val t0 = Instant.parse("2026-01-01T00:00:00Z")
  private def t(n: Long): Instant = t0.plusSeconds(n)
  private val Vandal = "ExampleVandal"
  private val matcher = Matcher(Seq("1 Example Street"))
  private val base = "intro\nmiddle\nend"

  private def run(fake: FakeSite, ids: Vector[RevisionId]) =
    val reader = fake.reader()
    val revs = reader.revisions(ids)
    History.carriers(revs, matcher, reader)

  "carriers" should "mark exactly the revisions between an addition and its removal" in {
    val fake = FakeSite(site)
    val rev1 = fake.edit("Page", "ExampleUser", base, "c", t(1))
    val rev2 = fake.edit("Page", Vandal, s"$base\n1 Example Street", "c", t(2))
    val rev3 = fake.edit("Page", "ExampleUser", s"$base changed\n1 Example Street", "c", t(3))
    val rev4 = fake.edit("Page", "ExampleUser", s"$base changed", "c", t(4))
    val rev5 = fake.edit("Page", "ExampleUser", s"$base changed again", "c", t(5))
    val before = fake.reads("content")
    val res = run(fake, Vector(rev1, rev2, rev3, rev4, rev5))
    res shouldBe Map(
      rev1 -> Carry.No,
      rev2 -> Carry.Yes,
      rev3 -> Carry.Yes,
      rev4 -> Carry.No,
      rev5 -> Carry.No
    )
    // The base, the addition, the edit beside the string (its context shows it) and the removal.
    fake.reads("content") - before shouldBe 4
  }

  it should "follow a re-addition" in {
    val fake = FakeSite(site)
    fake.edit("Page", "ExampleUser", base, "c", t(1))
    val rev2 = fake.edit("Page", Vandal, s"$base\n1 Example Street", "c", t(2))
    val rev3 = fake.edit("Page", "ExampleUser", base, "c", t(3))
    val rev4 = fake.edit("Page", Vandal, s"$base\n1 Example Street", "c", t(4))
    val res = run(fake, Vector(rev2, rev3, rev4))
    Vector(rev2, rev3, rev4).map(res) shouldBe Vector(Carry.Yes, Carry.No, Carry.Yes)
  }

  it should "resynchronise after a revision it cannot read" in {
    val fake = FakeSite(site)
    val rev1 = fake.edit("Page", "ExampleUser", base, "c", t(1))
    val rev2 = fake.edit("Page", Vandal, s"$base\n1 Example Street", "c", t(2))
    val rev3 = fake.edit("Page", "ExampleUser", s"$base\nother", "c", t(3))
    fake.revdel(rev2, Hidden(text = true, comment = false, user = false, suppressed = true))
    val res = run(fake, Vector(rev1, rev2, rev3))
    res(rev1) shouldBe Carry.No
    res(rev2) shouldBe Carry.Unknown
    res(rev3) shouldBe Carry.No
  }

  it should "catch a string split over lines" in {
    val fake = FakeSite(site)
    val rev1 = fake.edit("Page", "ExampleUser", "a\nb", "c", t(1))
    val rev2 = fake.edit("Page", Vandal, "1 Example\nStreet", "c", t(2))
    val res = run(fake, Vector(rev1, rev2))
    res(rev1) shouldBe Carry.No
    res(rev2) shouldBe Carry.Yes
  }

  it should "see a line put inside a string split over lines" in {
    val fake = FakeSite(site)
    val rev1 = fake.edit("Page", Vandal, "a\n1 Example\nStreet\nb", "c", t(1))
    val rev2 = fake.edit("Page", "ExampleUser", "a\n1 Example\nother\nStreet\nb", "c", t(2))
    val res = run(fake, Vector(rev1, rev2))
    res(rev1) shouldBe Carry.Yes
    res(rev2) shouldBe Carry.No
  }

  it should "see a line taken from between the parts of a string split over lines" in {
    val fake = FakeSite(site)
    val rev1 = fake.edit("Page", "ExampleUser", "a\n1 Example\nother\nStreet\nb", "c", t(1))
    val rev2 = fake.edit("Page", Vandal, "a\n1 Example\nStreet\nb", "c", t(2))
    val res = run(fake, Vector(rev1, rev2))
    res(rev1) shouldBe Carry.No
    res(rev2) shouldBe Carry.Yes
  }
