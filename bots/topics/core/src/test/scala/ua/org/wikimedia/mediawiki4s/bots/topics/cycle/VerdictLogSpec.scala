package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import java.time.LocalDate

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Entry, Mark, Percent}
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.title.CategoryName

class VerdictLogSpec extends AnyFlatSpec with Matchers:

  private val Run = LocalDate.of(2026, 12, 1)
  private val slide = Entry.OfMark(
    Mark.Link(Direction.Stop, CategoryName("Physics"), CategoryName("Optics"), "a slide")
  )
  private val rule = Entry.OfRule(MadeBook.stopsNamed("Light"))

  private def line(day: Int, ruling: Ruling, entry: Entry, reason: String): LogLine =
    LogLine(
      LocalDate.of(2026, 12, day),
      Run,
      "0123456789ab",
      ruling,
      VerdictLog.named(entry),
      VerdictLog.sha256(entry),
      LogNumbers(
        "0.7120 to 0.7132",
        "0.5000 to 0.5100",
        "",
        "0.4 to 0.5",
        "0.8 to 0.7",
        "0.6 to 0.7",
        "1234"
      ),
      reason
    )

  private val first = line(2, Ruling.Rejected, slide, "optics is physics")
  private val second = line(3, Ruling.Accepted, rule, "light is no topic")

  private def read(text: String): Vector[LogLine] =
    VerdictLog.read(text).fold(error => fail(error.text), identity)

  "The log" should "be read back as it was written, a line added and none changed" in {
    val one = VerdictLog.added("", first)
    one.linesIterator
      .next() shouldBe "date\trun\trulebook\tverdict\tentry\tsha256\tright\tfound\t" +
      "score\treach\toverlap\tsettled\tleft_out\treason"
    val both = VerdictLog.added(one, second)
    both should startWith(one)
    both.linesIterator should have size 3
    read(both) shouldBe Vector(first, second)
    read("") shouldBe empty
  }

  it should "end a last line that somebody left open before it adds one" in {
    val open = VerdictLog.added("", first).stripSuffix("\n")
    read(VerdictLog.added(open, second)) shouldBe Vector(first, second)
  }

  it should "hold a reason with tabs and line breaks on one line" in {
    val text = VerdictLog.added("", first.copy(reason = "one\ttwo\nthree\r\u2028four"))
    text.linesIterator should have size 2
    read(text).map(_.reason) shouldBe Vector("one two three  four")
  }

  it should "name an entry by its place in the rulebook" in {
    VerdictLog.named(rule) shouldBe "rules/Light-stop.rq"
    VerdictLog.named(slide) shouldBe "link stop Physics > Optics"
  }

  it should "name a share by its ceiling and in one order" in {
    def share(a: String, b: String, ceiling: String) =
      Entry.OfMark(
        Mark.Share(CategoryName(a), CategoryName(b), Percent.parse(ceiling).get, "close")
      )
    val one = share("Physics", "Chemistry", "15%")
    val turned = share("Chemistry", "Physics", "15%")
    VerdictLog.named(one) shouldBe "share Chemistry, Physics 15%"
    VerdictLog.named(turned) shouldBe VerdictLog.named(one)
    VerdictLog.sha256(turned) shouldBe VerdictLog.sha256(one)
    VerdictLog.sha256(share("Physics", "Chemistry", "20%")) should not be VerdictLog.sha256(one)
  }

  it should "tell a line that cannot be read" in {
    val text = VerdictLog.added("", first)
    VerdictLog.read(text.replace("rejected", "disliked")).left.map(_.text) shouldBe
      Left("log.tsv:2: disliked is not accepted or rejected")
    VerdictLog.read(text.replace("20261201", "soon")).left.map(_.text) shouldBe
      Left("log.tsv:2: soon is not a day, such as 20261201")
    VerdictLog.read("date\trun\n").isLeft shouldBe true
  }

  "An entry" should "have the same SHA-256 whatever reason a mark is given" in {
    val other = Entry.OfMark(
      Mark.Link(Direction.Stop, CategoryName("Physics"), CategoryName("Optics"), "other words")
    )
    val turned = Entry.OfMark(
      Mark.Link(Direction.Follow, CategoryName("Physics"), CategoryName("Optics"), "a slide")
    )
    VerdictLog.sha256(other) shouldBe VerdictLog.sha256(slide)
    VerdictLog.sha256(turned) should not be VerdictLog.sha256(slide)
    VerdictLog.sha256(slide) should fullyMatch regex "[0-9a-f]{64}"
    VerdictLog.sha256(rule) should not be
      VerdictLog.sha256(Entry.OfRule(MadeBook.stopsNamed("Sound")))
  }

  "An earlier rejection" should "be the last line about the entry, unless it was accepted since" in {
    val again = line(4, Ruling.Rejected, slide, "still physics")
    VerdictLog.rejection(Vector(first, second), slide) shouldBe Some(first)
    VerdictLog.rejection(Vector(first, second, again), slide) shouldBe Some(again)
    VerdictLog.rejection(Vector(first, second), rule) shouldBe None
    val accepted = line(5, Ruling.Accepted, slide, "it is a slide")
    VerdictLog.rejection(Vector(first, accepted), slide) shouldBe None
  }
