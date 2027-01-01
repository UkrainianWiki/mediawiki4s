package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.topics.book.ResolvedNested

class ChecksSpec extends AnyFlatSpec with Matchers:

  private val looped = MadeGraph(
    Vector("A", "B", "C", "D", "E", "F", "G"),
    Vector(
      "A" -> "B",
      "B" -> "A",
      "B" -> "C",
      "C" -> "D",
      "D" -> "E",
      "E" -> "C",
      "F" -> "F",
      "A" -> "G"
    ),
    Vector.empty
  )

  "The loops" should "be each set of categories that lie below each other, the largest first" in {
    Checks.loops(looped.graph, looped.all) shouldBe Vector(
      looped.nodes("C", "D", "E"),
      looped.nodes("A", "B"),
      looped.nodes("F")
    )
  }

  it should "be over the given links only" in {
    Checks.loops(looped.graph, looped.allBut("D" -> "E", "F" -> "F")) shouldBe
      Vector(looped.nodes("A", "B"))
  }

  private val Long = 100000
  private val chain = (0 until Long).map(n => s"C${n.toString}").toVector
  private val chained =
    MadeGraph(chain, chain.zip(chain.drop(1)), MadeGraph.in(1, chain(Long - 1)))

  it should "not overflow the stack on a long chain, open or closed" in {
    Checks.loops(chained.graph, chained.all) shouldBe empty
    val closed = chained.copy(links = chained.links :+ (chain(Long - 1) -> chain(0)))
    Checks.loops(closed.graph, closed.all).map(_.size) shouldBe Vector(Long)
    val walked = Walks(chained.graph).walk(chained.node(chain(0)), chained.all)
    walked.steps(chained.node(chain(Long - 1))) shouldBe Some(Long - 1)
    walked.articles.size shouldBe 1
  }

  private val inside = MadeGraph(
    Vector("Biology", "Zoology", "Birds", "Art"),
    Vector("Biology" -> "Zoology", "Zoology" -> "Birds", "Art" -> "Birds"),
    Vector.empty
  )

  private def walked(made: MadeGraph, titles: String*): Vector[Walked] =
    val walks = Walks(made.graph)
    made.nodes(titles*).map(walks.walk(_, made.all))

  "A subject inside another" should "be each that is reached from another, unless nested so" in {
    val subjects = walked(inside, "Biology", "Birds", "Art", "Zoology")
    def pair(outer: String, inner: String) = (inside.node(outer), inside.node(inner))
    Checks.subjectInside(subjects, Vector.empty) shouldBe Vector(
      pair("Biology", "Birds"),
      pair("Biology", "Zoology"),
      pair("Art", "Birds"),
      pair("Zoology", "Birds")
    )
    val nested = Vector(ResolvedNested(inside.node("Birds"), inside.node("Biology")))
    Checks.subjectInside(subjects, nested) shouldBe Vector(
      pair("Biology", "Zoology"),
      pair("Art", "Birds"),
      pair("Zoology", "Birds")
    )
    // The other way round it is another claim.
    val turned = Vector(ResolvedNested(inside.node("Biology"), inside.node("Birds")))
    Checks.subjectInside(subjects, turned) should have size 4
  }

  it should "be no finding when nested lines lead from the one to the other" in {
    val subjects = walked(inside, "Biology", "Birds", "Zoology")
    val nested = Vector(
      ResolvedNested(inside.node("Zoology"), inside.node("Biology")),
      ResolvedNested(inside.node("Birds"), inside.node("Zoology"))
    )
    Checks.subjectInside(subjects, nested) shouldBe empty
  }

  "The steps" should "be the median and the most from the subjects to what they reach" in {
    // From Biology 1 and 2, from Art 1, from Zoology 1.
    Checks.steps(walked(inside, "Biology", "Art", "Zoology")) shouldBe Steps(1.0, 2)
    Checks.steps(walked(inside, "Biology")) shouldBe Steps(1.5, 2)
    Checks.steps(walked(inside, "Birds")) shouldBe Steps(0.0, 0)
  }

  /** A split `name` into two children, with `both` articles in both and `one` in one alone. */
  private final case class Split(name: String, both: Int, one: Int):
    private val first = s"${name}_1"
    private val second = s"${name}_2"
    def categories: Vector[String] = Vector(name, first, second)
    def links: Vector[(String, String)] = Vector(name -> first, name -> second)
    def articles: Vector[Vector[String]] =
      MadeGraph.in(both, first, second) ++ MadeGraph.in(one, first)

  private def split(splits: Split*): MadeGraph =
    MadeGraph(
      splits.toVector.flatMap(_.categories),
      splits.toVector.flatMap(_.links),
      splits.toVector.flatMap(_.articles)
    )

  private def listed(made: MadeGraph): Vector[SplitOverlap] =
    Checks.splits(made.graph, made.all, "за")

  /** `count` splits of the kind `kind` whose children share nothing. */
  private def plain(count: Int, kind: String): Vector[Split] =
    (1 to count).toVector.map(n => Split(s"Plain${n.toString}_за_$kind", 0, 100))

  "The splits" should "list those far above what is usual for their kind" in {
    val years = (1 to 5).toVector.map(n => Split(s"Події${n.toString}_за_роком", 90, 10))
    val made = split(
      (Vector(
        Split("Паровози_за_країною", 50, 50),
        Split("Міста_за_країною", 10, 90),
        Split("Річки_за_країною", 10, 90)
      ) ++ plain(2, "країною") ++ years)*
    )
    // The kind's shares are 0, 0, 0.1, 0.1 and 0.5; the years' 0.9 is usual for them.
    listed(made) shouldBe Vector(
      SplitOverlap(made.node("Паровози_за_країною"), "країною", 100, 0.5, 0.1)
    )
  }

  it should "list a share over 20% and over three times the usual only" in {
    def of(high: Int, usual: Int) =
      val others = Vector("B", "C", "D", "E").map(n => Split(s"${n}_за_x", usual, 100 - usual))
      listed(split((Split("A_за_x", high, 100 - high) +: others)*))
    of(21, 6) should have size 1
    of(20, 0) shouldBe empty
    of(30, 10) shouldBe empty
    of(31, 10) should have size 1
    // Just three times, though 3 * 0.3 is a little under 0.9 as a Double.
    of(90, 30) shouldBe empty
    of(91, 30) should have size 1
  }

  it should "take the usual of a kind as the middle of an even number's two" in {
    val made = split(
      Split("A_за_x", 90, 10),
      Split("B_за_x", 4, 96),
      Split("C_за_x", 4, 96),
      Split("D_за_x", 2, 98),
      Split("E_за_x", 0, 100),
      Split("F_за_x", 0, 100)
    )
    listed(made).map(_.usual) shouldBe Vector(0.03)
  }

  it should "take the usual of all splits for a kind of fewer than five" in {
    val four = Vector(90, 80, 80, 80).zipWithIndex.map { (both, at) =>
      Split(s"R${at.toString}_за_рідким", both, 100 - both)
    }
    // Of the nine shares, five of 0 and the four, the middle one is 0.
    listed(split((four ++ plain(5, "країною"))*)).map(s => (s.share, s.usual)) shouldBe
      Vector((0.9, 0.0), (0.8, 0.0), (0.8, 0.0), (0.8, 0.0))
    // With a fifth of its kind, 0.8 is usual for it.
    val five = four :+ Split("R5_за_рідким", 80, 20)
    listed(split((five ++ plain(5, "країною"))*)) shouldBe empty
  }

  it should "pass over a small split, one with one child, and a word that is only a part" in {
    val made = split(
      Split("A_за_x", 40, 9),
      Split("B_за_x", 0, 100),
      Split("C_за_x", 0, 100),
      Split("Заза_x", 90, 10),
      Split("за_x", 90, 10)
    )
    listed(made) shouldBe empty
    val large = split(Split("A_за_x", 41, 9), Split("B_за_x", 0, 100), Split("C_за_x", 0, 100))
    listed(large).map(_.share) shouldBe Vector(0.82)
    listed(large.copy(links = large.links.filterNot(_ == ("A_за_x" -> "A_за_x_2")))) shouldBe empty
  }

  it should "take the kind after the last word, and count children over the given links" in {
    val made = split(
      Split("Ігри_за_жанром_за_країною", 50, 50),
      Split("B_за_країною", 0, 100),
      Split("C_за_країною", 0, 100)
    )
    listed(made).map(_.kind) shouldBe Vector("країною")
    val name = "Ігри_за_жанром_за_країною"
    Checks.splits(made.graph, made.allBut(name -> s"${name}_2"), "за") shouldBe empty
  }
