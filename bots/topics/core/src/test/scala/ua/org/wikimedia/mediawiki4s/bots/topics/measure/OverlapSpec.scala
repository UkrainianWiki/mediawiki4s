package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Percent, ResolvedNested, ResolvedShare}
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.LinkSet

class OverlapSpec extends AnyFlatSpec with Matchers:

  // Physics holds 4 articles and Chemistry 6, one of them both; Birds, Biology and Animals hold the
  // same 3; Empty holds none.
  private val made = MadeGraph(
    Vector("Physics", "Chemistry", "Both", "Biology", "Birds", "Empty", "Animals"),
    Vector(
      "Physics" -> "Both",
      "Chemistry" -> "Both",
      "Biology" -> "Birds",
      "Animals" -> "Birds"
    ),
    MadeGraph.in(3, "Physics") ++ MadeGraph.in(1, "Both") ++ MadeGraph.in(5, "Chemistry") ++
      MadeGraph.in(3, "Birds")
  )
  private val walks = Walks(made.graph)

  private def subjects(titles: String*): Vector[Held] =
    made.nodes(titles*).map(node => Held(node, walks.articles(node, made.all)))

  private def node(title: String) = made.node(title)

  private def share(a: String, b: String, percent: String): ResolvedShare =
    ResolvedShare(node(a), node(b), Percent.parse(percent).get)

  "The overlap of two subjects" should "be what both hold over the smaller one's" in {
    val found = Overlap.of(subjects("Physics", "Chemistry"), Vector.empty, Vector.empty)
    val pair = PairOverlap(node("Physics"), node("Chemistry"), 1, 0.25, 0.01)
    found.pairs shouldBe Vector(pair)
    found.above shouldBe Vector(pair)
    found.meanPair shouldBe 0.25
    found.shareInTwo shouldBe 1.0 / 9
  }

  it should "be above its ceiling only past the pair's share entry, in either order" in {
    def above(percent: String) =
      Overlap.of(
        subjects("Physics", "Chemistry"),
        Vector(share("Chemistry", "Physics", percent)),
        Vector.empty
      )
    above("30%").above shouldBe empty
    above("30%").pairs.map(_.ceiling) shouldBe Vector(0.3)
    above("25%").above shouldBe empty
    above("24%").above.map(_.share) shouldBe Vector(0.25)
  }

  it should "leave a nested pair out, of the pairs and of the articles in two" in {
    val nested = Vector(ResolvedNested(node("Birds"), node("Biology")))
    val found =
      Overlap.of(subjects("Physics", "Chemistry", "Biology", "Birds"), Vector.empty, nested)
    found.pairs.map(pair => (pair.a, pair.b)) should not contain ((node("Biology"), node("Birds")))
    found.pairs should have size 5
    found.meanPair shouldBe 0.25 / 5
    found.shareInTwo shouldBe 1.0 / 12
  }

  it should "leave out a pair that two nested lines put inside each other" in {
    // Birds lie in Animals, and Animals in Biology.
    val nested = Vector(
      ResolvedNested(node("Birds"), node("Animals")),
      ResolvedNested(node("Animals"), node("Biology"))
    )
    val found = Overlap.of(subjects("Biology", "Birds", "Animals"), Vector.empty, nested)
    found.pairs shouldBe empty
    found.shareInTwo shouldBe 0.0
  }

  it should "count an article that a third subject holds beside a nested pair" in {
    val nested = Vector(ResolvedNested(node("Birds"), node("Biology")))
    val found = Overlap.of(subjects("Biology", "Birds", "Animals"), Vector.empty, nested)
    found.shareInTwo shouldBe 1.0
  }

  it should "list the pairs that share most first, and give 0 where there is nothing" in {
    val found = Overlap.of(
      subjects("Physics", "Chemistry", "Biology", "Birds", "Empty"),
      Vector.empty,
      Vector.empty
    )
    found.above.map(pair => (pair.a, pair.b, pair.shared)) shouldBe Vector(
      (node("Biology"), node("Birds"), 3),
      (node("Physics"), node("Chemistry"), 1)
    )
    found.pairs.filter(_.b == node("Empty")).map(_.share) shouldBe Vector.fill(4)(0.0)
    val none = Overlap.of(subjects("Empty"), Vector.empty, Vector.empty)
    none shouldBe OverlapResult(0.0, 0.0, 0.0, Vector.empty)
  }

  it should "count the articles in two of all too, which a cut link does not raise" in {
    def of(links: LinkSet) =
      Overlap.of(
        made.nodes("Physics", "Chemistry", "Biology").map(n => Held(n, walks.articles(n, links))),
        Vector.empty,
        Vector.empty
      )
    val whole = of(made.all)
    (whole.shareInTwo, whole.ofAll) shouldBe ((1.0 / 12, 1.0 / 12))
    // Without the birds the one shared article is one of nine held, and still one of twelve.
    val cut = of(made.allBut("Biology" -> "Birds"))
    (cut.shareInTwo, cut.ofAll) shouldBe ((1.0 / 9, 1.0 / 12))
  }
