package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import java.time.LocalDate

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.State
import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Entry, Mark}
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.{Trial, Verdict}
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction

class TestedSpec extends AnyFlatSpec with Matchers:

  private val Run = LocalDate.of(2026, 12, 1)
  private val Shown = 20
  private val Many = 30

  private val rays = Vector.tabulate(Many)(at => s"Ray ${at.toString}")
  private val made = MadeTopic(
    Vector(
      Filled("Physics", 60, 0, 0),
      Filled("Light", 40, 0, 0),
      Filled("Light art", 0, 0, 9)
    ) ++ rays.map(Filled(_, 1, 0, 0)),
    Vector("Physics" -> "Light", "Light" -> "Light art") ++ rays.map("Light" -> _),
    Vector.empty
  )
  private val follow = Mark.Link(Direction.Follow, "Physics", "Light", "of the topic")
  private val decider = made.decider(Vector(follow))
  private val stop = Entry.OfRule(MadeBook.stopsNamed("Light"))
  private val lock = Entry.OfMark(Mark.Lock("Light", "made up"))

  private def tested(entry: Entry): Tested = Tested.of(decider, entry, made.judges, Run, Shown)

  "An entry on trial" should "tell what it selects, decides and settles" in {
    val of = tested(stop)
    // The link of the marks wins over the rule on the first of its two links.
    (of.selects, of.decides, of.settles) shouldBe ((2, 1, 1))
    val locked = tested(lock)
    (locked.selects, locked.decides, locked.settles) shouldBe ((Many + 1, Many + 1, Many + 1))
  }

  it should "name the links entries that say otherwise" in {
    tested(stop).against shouldBe Vector(Against(follow.name, 1))
    tested(lock).against shouldBe empty
    val other = decider.withEntry(stop).withEntry(lock)
    val opposite = Entry.OfMark(Mark.Link(Direction.Follow, "Light", "Light art", "made up"))
    Tested.of(other, opposite, made.judges, Run, Shown).against shouldBe
      Vector(Against("Light-stop", 1), Against("lock Light", 1))
  }

  it should "have the trial's verdict and the blame of the same change" in {
    val of = tested(lock)
    val trial = Trial.of(decider, lock, made.judges)
    of.trial shouldBe trial
    of.blame.possible shouldBe
      Blame.of(decider, decider.withEntry(lock)).possible
  }

  it should "tell what each subject's list gains and loses" in {
    val change = tested(lock).topics.head
    (change.certain.gained, change.certain.lost) shouldBe ((0, 0))
    (change.possible.gained, change.possible.lost) shouldBe ((0, Many + 9))
    (change.possible.before, change.possible.after) shouldBe ((100 + Many + 9, 100))
  }

  it should "show the same links for the same entry and run" in {
    val shown = tested(lock).shown
    shown should have size Shown
    shown.map(_.link).distinct should have size Shown
    shown.map(_.now.state).distinct shouldBe Vector(State.Stopped)
    tested(lock).shown.map(_.link) shouldBe shown.map(_.link)
    // Another reason is no other entry.
    tested(Entry.OfMark(Mark.Lock("Light", "other words"))).shown.map(_.link) shouldBe
      shown.map(_.link)
    val later = Tested.of(decider, lock, made.judges, Run.plusMonths(1), Shown)
    later.shown.map(_.link) should not be shown.map(_.link)
    tested(stop).shown should have size 2
  }

  it should "leave a list line with nothing to select or show" in {
    val nested = tested(Entry.OfMark(Mark.Nested("Light", "Physics", "made up")))
    (nested.selects, nested.shown, nested.leading) shouldBe ((0, Vector.empty, Vector.empty))
  }

  "A link to discuss" should "tell what would come behind it, by subject" in {
    val asked = Mark.Discuss("Physics", "Light", "is it physics?")
    val of = tested(Entry.OfMark(asked))
    of.trial.verdict shouldBe Verdict.ToDiscuss
    (of.selects, of.decides) shouldBe ((1, 1))
    of.discussed.map(found => (made.name(found.link), found.mark)) shouldBe
      Some(("Physics > Light", asked))
    // Light is certain once the link is open; the rays and the art are not.
    of.discussed.toVector
      .flatMap(_.topics)
      .map(in => (in.certain, in.undecided, in.judged)) shouldBe
      Vector((40, Many + 9, Some(Judged(40 + Many + 9, 40 + Many, 0, 9))))
    of.leading.map(led => (made.name(led.cause.link), led.opened)) shouldBe
      Vector(("Physics > Light", false))
    tested(lock).discussed shouldBe None
  }

  "The links behind it" should "be those of the lists that judge its direction" in {
    val of = tested(lock)
    of.leading.take(1).map(led => (made.name(led.cause.link), led.opened)) shouldBe
      Vector(("Light > Light art", false))
  }
