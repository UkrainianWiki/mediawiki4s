package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import java.time.LocalDate

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Entry, Mark}
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.State
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.{
  MadeJudges,
  MadeTrial,
  Measured,
  Scores,
  Verdict
}
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.title.CategoryName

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
  private val follow =
    Mark.Link(Direction.Follow, CategoryName("Physics"), CategoryName("Light"), "of the topic")
  private val decider = made.decider(Vector(follow))
  private val stop = Entry.OfRule(MadeBook.stopsNamed("Light"))
  private val lock = Entry.OfMark(Mark.Lock(CategoryName("Light"), "made up"))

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
    val opposite = Entry.OfMark(
      Mark.Link(Direction.Follow, CategoryName("Light"), CategoryName("Light art"), "made up")
    )
    Tested.of(other, opposite, made.judges, Run, Shown).against shouldBe
      Vector(Against("Light-stop", 1), Against("lock Light", 1))
  }

  it should "have the trial's verdict and the blame of the same change" in {
    val of = tested(lock)
    val trial = MadeTrial.of(decider, lock, made.judges)
    of.trial shouldBe trial
    of.blame.possible shouldBe
      MadeBlame.of(decider, decider.withEntry(lock)).possible
  }

  it should "have the judges' numbers of the general topics and their changes" in {
    val trial = tested(lock).trial
    val numbers = trial.numbers
    val scores = Vector(trial.before, trial.after)
      .flatMap(MadeTrial.general)
    numbers.score.map(_.now) shouldBe scores.lastOption.map(_.score)
    numbers.found.map(_.change) shouldBe Some(scores.last.found - scores.head.found)
    Measured(0.86698, 0.8671, 0.00012).text shouldBe "0.867 (+0.0001)"
    Measured(0.86711, 0.8671, -0.00001).text shouldBe "0.867 (0.0000)"
    Vector(numbers.right, numbers.score).flatten.foreach { of =>
      trial.verdict.numbers.mkString should include(of.text.dropRight(1))
    }
  }

  it should "have the same numbers in the log, a topic without a judged certain article left out" in {
    val trial = tested(lock).trial
    def unjudged(scores: Scores): Scores =
      val topic = scores.perTopic.head
      val none = topic.copy(judged = 0, voted = topic.voted.map(_.copy(right = 0.0)))
      scores.copy(perTopic = scores.perTopic :+ none)
    val more = trial.copy(before = unjudged(trial.before), after = unjudged(trial.after))
    val right = more.numbers.right.get
    LogNumbers.of(more).right should endWith(f" to ${right.now}%.4f".replace(',', '.'))
    LogNumbers.of(more).right shouldBe LogNumbers.of(trial).right
  }

  it should "tell what each subject's list gains and loses" in {
    val change = tested(lock).topics.head
    (change.certain.gained, change.certain.lost) shouldBe ((0, 0))
    (change.possible.gained, change.possible.lost) shouldBe ((0, Many + 9))
    (change.possible.before, change.possible.after) shouldBe ((100 + Many + 9, 100))
  }

  it should "tell what the judges say of the articles that come or go" in {
    val none = Moves(Judged.none, Judged.none)
    tested(lock).weighed shouldBe
      Some(Weighed(none, Moves(Judged.none, Judged(Many + 9, Many, 0, 9))))
    Tested
      .of(made.decider(Vector.empty[Mark]), Entry.OfMark(follow), made.judges, Run, Shown)
      .weighed shouldBe Some(Weighed(Moves(Judged(40, 40, 0, 0), Judged.none), none))
    // Without a judge nothing is said of any of them.
    val silent = MadeJudges.of(decider.facts.graph.articles, Vector.empty)
    Tested.of(decider, lock, silent, Run, Shown).weighed.map(_.possible.both) shouldBe
      Some(Judged(Many + 9, 0, 0, 0))
  }

  it should "tell of what a stop makes undecided, though no list with the undecided loses it" in {
    val followed = songs.decider(MadeTopic.marks(Direction.Follow, Vector("Topic" -> "Songs")))
    val mark = Mark.Link(Direction.Stop, CategoryName("Topic"), CategoryName("Songs"), "made up")
    Tested.of(followed, Entry.OfMark(mark), songs.judges, Run, Shown).weighed shouldBe Some(
      Weighed(
        Moves(Judged.none, Judged(9, 0, 0, 9)),
        Moves(Judged.none, Judged.none)
      )
    )
  }

  it should "tell no such thing of an entry that no number judges" in {
    val nested = Mark.Nested(CategoryName("Light"), CategoryName("Physics"), "made up")
    val asked = Mark.Discuss(CategoryName("Physics"), CategoryName("Light"), "is it physics?")
    Vector[Mark](nested, asked).map(mark => tested(Entry.OfMark(mark)).weighed) shouldBe
      Vector(None, None)
  }

  it should "show the same links for the same entry and run" in {
    val shown = tested(lock).shown
    shown should have size Shown
    shown.map(_.link).distinct should have size Shown
    shown.map(_.now.state).distinct shouldBe Vector(State.Stopped)
    tested(lock).shown.map(_.link) shouldBe shown.map(_.link)
    // Another reason is no other entry.
    tested(Entry.OfMark(Mark.Lock(CategoryName("Light"), "other words"))).shown.map(_.link) shouldBe
      shown.map(_.link)
    val later = Tested.of(decider, lock, made.judges, Run.plusMonths(1), Shown)
    later.shown.map(_.link) should not be shown.map(_.link)
    tested(stop).shown should have size 2
  }

  it should "leave a list line with nothing to select or show" in {
    val nested =
      tested(Entry.OfMark(Mark.Nested(CategoryName("Light"), CategoryName("Physics"), "made up")))
    (nested.selects, nested.shown, nested.leading) shouldBe ((0, Vector.empty, Vector.empty))
  }

  "A link to discuss" should "tell what would come behind it, by subject" in {
    val asked = Mark.Discuss(CategoryName("Physics"), CategoryName("Light"), "is it physics?")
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

  // The songs are certain over a link to discuss, and undecided over Verse too.
  private val songs = MadeTopic(
    Vector(Filled("Topic", 60, 0, 0), Filled("Songs", 0, 0, 9), Filled("Verse", 5, 0, 0)),
    Vector("Topic" -> "Songs", "Topic" -> "Verse", "Verse" -> "Songs"),
    Vector.empty
  )
  private val question = Mark.Discuss(CategoryName("Topic"), CategoryName("Songs"), "every song?")

  "An entry that opens another way to what is to be discussed" should "carry a warning" in {
    val asked = songs.decider(
      Vector[Mark](question) ++
        MadeTopic.marks(Direction.Follow, Vector("Verse" -> "Songs"))
    )
    def tried(direction: Direction) =
      val mark = Mark.Link(direction, CategoryName("Topic"), CategoryName("Verse"), "made up")
      Tested.of(asked, Entry.OfMark(mark), songs.judges, Run, Shown)
    // The songs become certain with it, or leave the undecided part.
    Vector(Direction.Follow, Direction.Stop).foreach { direction =>
      val of = tried(direction)
      of.topics.map(_.toDiscuss) shouldBe Vector(9)
      of.trial.unjudged shouldBe 9
      of.weighed.map(of => of.certain.both + of.possible.both).map(_.silent) shouldBe Some(9)
      of.trial.verdict.note.get should startWith(
        "warning: 9 of the articles that come or go are behind links to discuss, so nobody judges " +
          "them here"
      )
    }
    // Without a link to discuss there is none, nor for the question itself.
    val plain = songs.decider(Vector.empty[Mark])
    val mark = Entry.OfMark(
      Mark.Link(Direction.Follow, CategoryName("Topic"), CategoryName("Verse"), "made up")
    )
    Tested.of(plain, mark, songs.judges, Run, Shown).trial.unjudged shouldBe 0
    val own = Tested.of(plain, Entry.OfMark(question), songs.judges, Run, Shown)
    (own.trial.unjudged, own.trial.verdict) shouldBe ((0, Verdict.ToDiscuss))
  }

  "The links behind it" should "be those of the lists that judge its direction" in {
    val of = tested(lock)
    of.leading.take(1).map(led => (made.name(led.cause.link), led.opened)) shouldBe
      Vector(("Light > Light art", false))
  }
