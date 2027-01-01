package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import java.time.LocalDate

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Entry, Mark}
import ua.org.wikimedia.mediawiki4s.bots.topics.cycle.{Filled, MadeBlame, MadeTopic, Tested}
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.title.CategoryName

class TestTextSpec extends AnyFlatSpec with Matchers:

  "The links behind a change" should "say what each is counted after, and what moves by two" in {
    // Glass is reached by Optics before, and by Light after.
    val made = MadeTopic(
      Vector(Filled("Physics", 10, 0, 0), Filled("Optics", 2, 0, 0), Filled("Light", 3, 0, 0)) :+
        Filled("Glass", 5, 0, 0),
      Vector("Physics" -> "Optics", "Physics" -> "Light", "Optics" -> "Glass", "Light" -> "Glass"),
      Vector.empty
    )
    val inside = Vector("Optics" -> "Glass", "Light" -> "Glass")
    def over(child: String) =
      made.decider(MadeTopic.marks(Direction.Follow, ("Physics" -> child) +: inside))
    val before = over("Optics")
    val lines = BlameText(Names(before.facts.graph), MadeBlame.of(before, over("Light")))
    lines should contain inOrder (
      "certain articles: 3 come and 2 go",
      "  5 more go by one link and come by another, so the lists keep them",
      "  links by opening bring 8, each counted with those above it done:"
    )
  }

  /** What the log has of a lock on a category from which `children` links lead. */
  private def logged(children: Int): String =
    val below = Vector.tabulate(children)(at => s"Ray ${at.toString}")
    val rays = below.zipWithIndex.map((ray, at) => Filled(ray, children - at, 0, 0))
    val made = MadeTopic(
      Vector(Filled("Physics", 10, 0, 0), Filled("Light", 1, 0, 0)) ++ rays,
      ("Physics" -> "Light") +: below.map("Light" -> _),
      Vector.empty
    )
    val decider = made.decider(Vector.empty[Mark])
    val lock = Entry.OfMark(Mark.Lock(CategoryName("Light"), "made up"))
    val tested = Tested.of(decider, lock, made.judges, LocalDate.of(2026, 12, 1), 1)
    TestText.logged(Names(decider.facts.graph), tested, None, Vector("my words"))

  "The log" should "say of how many links decided otherwise it names three" in {
    logged(5) should endWith(
      " | 3 of the 5 links decided otherwise: Light > Ray 0 -5; Light > Ray 1 -4; Light > Ray 2 -3"
    )
  }

  it should "say nothing of others when it names them all" in {
    logged(2) should endWith(" | links: Light > Ray 0 -2; Light > Ray 1 -1")
  }
