package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.Decider
import ua.org.wikimedia.mediawiki4s.bots.topics.cycle.*
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.Judge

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

  private def wrongs(decider: Decider, most: Int): String =
    val topic = decider.book.subjects.head
    val found = Wrongs.of(decider, made.judges, 0, most)
    WrongsText(names(decider), topic, found, most).mkString("\n")

  "wrongs" should "begin with the answer, and name each link with the ones below it" in {
    val text = wrongs(made.decider(), Many)
    text should startWith(
      "Topic: 66 articles of its list, the undecided ones too, are clearly wrong; stopping the " +
        "link below takes 29 (43.9%) of them away and leaves 37\n"
    )
    text should include("1. Good > Bad\n    brings 29 clearly wrong articles; stopping it loses 1 ")
    text should include("way: Topic 60/0/0 > Good 60/5/0 > [Bad 1/0/9] > Worse 0/0/20\n")
    text should include("  Bad > Worse: brings 20, stopping it loses none that belong\n")
    text should include("'link | stop | Category:Good | Category:Bad | ")
  }

  it should "say what was not fetched beside no relation" in {
    wrongs(made.decider(), Many) should include regex
      "Wikidata: none found \\(.*has use, P366, not fetched\\)"
  }

  it should "list the marked links that bring nothing alone" in {
    val text = wrongs(made.decider(), Many)
    text should include(
      "1 marked link brings nothing alone, since what lies behind comes by other ways too: the " +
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

  it should "say that a topic has no judge" in {
    WrongsText.unjudged("Topic").head should startWith("Topic has no judge")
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
    val text = CutsText(names(decider), cuts).mkString("\n")
    text should startWith("1 time an entry cuts articles off a topic they belong to")
    text should include("keeps out: 61 belong, 5 differ between the wikis, 29 clearly wrong")
    text should include("'link | follow | Category:Topic | Category:Good | ")
  }

  "overlaps" should "say when there are none" in {
    val decider = made.decider()
    OverlapsText(names(decider), Overlaps.of(decider, Many, Many)) shouldBe
      Vector("no two subjects share more than they may")
  }
