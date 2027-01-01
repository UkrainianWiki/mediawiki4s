package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Mark, TopicFile}
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.{
  Judges,
  MadeGraph,
  MadeJudgement,
  MadeJudges
}
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.title.CategoryName

class DiscussionsSpec extends AnyFlatSpec with Matchers:

  private val made = MadeGraph(
    Vector("Biology", "Organisms", "Medicine", "Genes", "Music", "Songs", "Lone"),
    Vector(
      "Biology" -> "Organisms",
      "Biology" -> "Medicine",
      "Medicine" -> "Genes",
      "Music" -> "Songs"
    ),
    MadeGraph.in(4, "Organisms") ++ MadeGraph.in(2, "Genes") ++ MadeGraph.in(3, "Songs")
  )
  private val organisms =
    Mark.Discuss(CategoryName("Biology"), CategoryName("Organisms"), "every species?")
  private val genes = Mark.Discuss(CategoryName("Medicine"), CategoryName("Genes"), "every gene?")
  private val songs = Mark.Discuss(CategoryName("Music"), CategoryName("Songs"), "every song?")

  private val judges = MadeJudges.of(
    9,
    Vector(
      made.node("Biology") -> MadeJudgement(Set(0, 1, 4), Set(2), Set(5)),
      made.node("Medicine") -> MadeJudgement(Set.empty, Set.empty, Set.empty)
    )
  )

  private def told(found: Vector[Discussed]) = found.map { of =>
    val topics = of.topics.map { in =>
      (made.graph.name(in.topic).value, in.certain, in.undecided, in.judged)
    }
    (MadeTopic.name(made, of.link), topics)
  }

  private def book(marks: Vector[Mark]): MadeBook =
    MadeBook.of(Vector("Biology", "Medicine"), marks)

  "The links to discuss" should "be told by link and subject, those with the most articles first" in {
    val decider = book(Vector(songs, genes, organisms)).decider(made)
    told(Discussions.of(decider, judges)) shouldBe Vector(
      "Biology > Organisms" -> Vector(("Biology", 4, 0, Some(Judged(4, 2, 1, 0)))),
      // Whether medicine is biology is undecided, that genes are behind the link is not.
      "Medicine > Genes" -> Vector(
        ("Medicine", 2, 0, None),
        ("Biology", 0, 2, Some(Judged(2, 1, 0, 1)))
      ),
      // No subject comes to it.
      "Music > Songs" -> Vector.empty
    )
  }

  it should "have those that only a topic's file asks about" in {
    val file = TopicFile(
      CategoryName("Music"),
      Vector.empty,
      Vector.empty,
      Vector.empty,
      Vector(songs),
      None,
      None
    )
    val decider = book(Vector.empty).copy(topics = Vector(file)).decider(made)
    told(Discussions.of(decider, Judges.of(None, None))) shouldBe
      Vector("Music > Songs" -> Vector(("Music", 3, 0, None)))
  }

  "No finding" should "name a link to discuss" in {
    val follow = MadeTopic.marks(Direction.Follow, Vector("Biology" -> "Medicine"))
    val decider = book(follow ++ Vector(organisms, genes)).decider(made)
    val many = 20
    val named = Gaps.of(decider, judges, many, many).findings.flatMap(_.links.map(_.link)) ++
      Cuts.of(decider, judges, many, many).findings.flatMap(_.links.map(_.link))
    named shouldBe empty
    val wrongs = Wrongs.of(decider, judges, 0, many)
    wrongs.toString should not include "Genes"
    Discussions.of(decider, judges) should have size 2
  }
