package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.book.Mark
import ua.org.wikimedia.mediawiki4s.bots.topics.cycle.*
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.Decider
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.Judge
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.title.CategoryName

class FindingTextsSpec extends AnyFlatSpec with Matchers:

  private val Few = 1
  private val Many = 10

  /** Good is of the topic; Bad, below it, is not, nor is Worse, nor Rulers, which comes by both
    * Power and State.
    */
  private val made = MadeTopic(
    Vector(
      Filled("Topic", 60, 0, 0),
      Filled("Good", 60, 5, 0),
      Filled("Bad", 1, 0, 9),
      Filled("Worse", 0, 0, 20),
      Filled("Power", 1, 0, 7),
      Filled("State", 40, 0, 0),
      Filled("Rulers", 0, 0, 30)
    ),
    Vector(
      "Topic" -> "Good",
      "Good" -> "Bad",
      "Bad" -> "Worse",
      "Topic" -> "Power",
      "Topic" -> "State",
      "State" -> "Power",
      "Power" -> "Rulers"
    ),
    Vector.empty
  )

  private def names(decider: Decider) = Names(decider.facts.graph)
  private def offers(decider: Decider) = OfferText(decider.facts.graph, Map.empty)

  private def wrongs(decider: Decider, most: Int): String =
    val topic = decider.book.subjects.head
    val found = Wrongs.of(decider, made.judges, 0, most)
    WrongsText(names(decider), offers(decider), topic, found, most).mkString("\n")

  "wrongs" should "begin with the answer, and name each link with the ones below it" in {
    val text = wrongs(made.decider(), Many)
    text should startWith(
      "Topic: 66 articles of its list, the undecided ones too, are clearly wrong; stopping the " +
        "link below takes 29 (43.9%) of them away and leaves 37\n"
    )
    text should include("1. Good > Bad\n    brings 29 clearly wrong articles; stopping it loses 1 ")
    text should include("way: Topic 60/0/0 > Good 60/5/0 > [Bad 1/0/9] > Worse 0/0/20\n")
    text should include("  Bad > Worse: brings 20, stopping it loses none that belong\n")
    text should include("\nlink\tstop\tCategory:Good\tCategory:Bad\t")
  }

  it should "say what was not fetched beside no relation" in {
    wrongs(made.decider(), Many) should include regex
      "Wikidata: none found \\(.*has use, P366, not fetched\\)"
  }

  it should "list the marked links that bring nothing alone" in {
    val text = wrongs(made.decider(), Many)
    text should include(
      "1 marked link brings nothing alone with finding 1 of the first list stopped, since what lies behind comes by other ways too: the " +
        "2 places behind hold 37 clearly wrong articles of their own"
    )
    text should include("1. Topic > Power\n    2 places behind it with 37 clearly wrong articles")
    text should include("  Power > Rulers: brings 30, stopping it loses none that belong")
  }

  it should "say how many it leaves out" in {
    wrongs(made.decider(), 0) should include(
      "and 1 further link would take clearly wrong articles away, not shown: --most N gives more"
    )
  }

  it should "speak of one link and of one place as of one" in {
    // Low comes by Gate and by Middle, so Gate alone brings only its own.
    val one = MadeTopic(
      Vector(
        Filled("Topic", 60, 0, 0),
        Filled("Gate", 0, 0, 20),
        Filled("Low", 0, 0, 30),
        Filled("State", 40, 0, 0),
        Filled("Middle", 40, 0, 0),
        Filled("Twice", 0, 0, 9)
      ),
      Vector(
        "Topic" -> "Gate",
        "Gate" -> "Low",
        "Topic" -> "State",
        "State" -> "Middle",
        "Middle" -> "Low",
        "Topic" -> "Twice",
        "State" -> "Twice"
      ),
      Vector.empty
    )
    val decider = one.decider()
    val found = Wrongs.of(decider, one.judges, 0, Many)
    val topic = decider.book.subjects.head
    val text = WrongsText(names(decider), offers(decider), topic, found, Many).mkString("\n")
    text should include("the link below it on the way brings no wrong article alone")
    text should include("the place behind holds 9 clearly wrong articles of its own")
  }

  it should "say that a topic has no judge" in {
    WrongsText.unjudged("Topic").head should startWith("Topic has no judge")
  }

  private val asked = made.decider(
    // Power is undecided over State too, so what is below it stays in the list.
    Mark.Discuss(CategoryName("Topic"), CategoryName("Power"), "is it?") +:
      MadeTopic.marks(Direction.Follow, Vector("Power" -> "Rulers"))
  )

  it should "say how many it leaves out, being behind links to discuss" in {
    val text = wrongs(asked, Many)
    text should include(
      "37 further clearly wrong articles are left out, since they are behind links to discuss"
    )
    wrongs(made.decider(), Many) should not include "discuss"
  }

  "leaks" should "say that nothing is declared, not that there are none" in {
    val decider = made.decider()
    val text = LeaksText(names(decider), 0, Leaks.of(decider, Many)).mkString("\n")
    text should startWith("the rulebook declares nothing foreign")
    text should include("does not mean that there are none")
  }

  "gaps" should "give the three numbers in each finding, and say that size is no advice" in {
    val decider = made.decider()
    val gaps = Gaps.of(decider, made.judges, Few, Few)
    val text = GapsText(
      names(decider),
      offers(decider),
      gaps,
      topic => made.judges.of(Judge.Joined, decider.book.subjects.indexOf(topic)).isDefined
    ).mkString("\n")
    text should include("A large gap is no advice to follow it")
    gaps.findings should have size 1
    text should include regex """\d+ belong, \d+ differ between the wikis, \d+ clearly wrong"""
    gaps.leftOut should be > 0
    text should include(s"and ${gaps.leftOut.toString} further group")
  }

  "cuts" should "name the entry, what it keeps out and the link to open" in {
    val decider = made.decider("Topic" -> "Good")
    val cuts = Cuts.of(decider, made.judges, Many, Many)
    val text = CutsText(names(decider), offers(decider), cuts).mkString("\n")
    text should startWith("1 time an entry cuts articles off a topic they belong to")
    text should include("keeps out: 61 belong, 5 differ between the wikis, 29 clearly wrong")
    text should include("\nlink\tfollow\tCategory:Topic\tCategory:Good\t")
  }

  it should "speak of one article as of one" in {
    val decider = made.decider("Topic" -> "Good")
    val one = Cuts.of(decider, made.judges, Many, Many)
    def text(further: Int) =
      val cuts = one.copy(findings = one.findings.map(_.copy(further = further)))
      CutsText(names(decider), offers(decider), cuts).mkString("\n")
    text(1) should include("1 article that belongs comes by further links, not shown")
    text(2) should include("2 articles that belong come by further links, not shown")
  }

  "overlaps" should "say when there are none" in {
    val decider = made.decider()
    OverlapsText(names(decider), offers(decider), Overlaps.of(decider, Many, Many)) shouldBe
      Vector("no two subjects share more than they may")
  }
