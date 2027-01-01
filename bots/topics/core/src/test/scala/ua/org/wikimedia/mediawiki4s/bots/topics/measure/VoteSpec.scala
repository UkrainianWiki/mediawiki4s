package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import java.lang.ref.WeakReference

import scala.annotation.tailrec
import scala.collection.mutable

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.VoteWikis.{main, reference, Day}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{ArticleNode, CategoryGraph}

class VoteSpec extends AnyFlatSpec with Matchers:

  private val Precision = 0.000001

  "The climb" should "give a category the mean chance of all its parents" in {
    // Topic -> A, Root -> B, and C in both A and B.
    val made = MadeGraph(
      Vector("Topic", "A", "Root", "B", "C"),
      Vector("Topic" -> "A", "Root" -> "B", "A" -> "C", "B" -> "C"),
      Vector.empty
    )
    val chances = Climb.chances(made.graph, made.node("Topic"))
    made.nodes("Topic", "A", "Root", "B", "C").map(n => chances(n.value)) shouldBe
      Vector(1.0, 1.0, 0.0, 0.0, 0.5)
  }

  it should "end on a loop, near the solved values" in {
    // A is in Topic and in B; B is in A and in Root: a = (1 + b) / 2 and b = a / 2.
    val made = MadeGraph(
      Vector("Topic", "A", "B", "Root"),
      Vector("Topic" -> "A", "A" -> "B", "B" -> "A", "Root" -> "B"),
      Vector.empty
    )
    val chances = Climb.chances(made.graph, made.node("Topic"))
    chances(made.node("A").value) shouldBe (2.0 / 3 +- Precision)
    chances(made.node("B").value) shouldBe (1.0 / 3 +- Precision)
  }

  it should "keep the topic's own chance when the topic is in a loop" in {
    // Topic is in A and A in Topic; A is in Root too.
    val made = MadeGraph(
      Vector("Topic", "A", "Root"),
      Vector("Topic" -> "A", "A" -> "Topic", "Root" -> "A"),
      Vector.empty
    )
    val chances = Climb.chances(made.graph, made.node("Topic"))
    made.nodes("Topic", "A", "Root").map(n => chances(n.value)) shouldBe Vector(1.0, 0.5, 0.0)
  }

  it should "count a category that is its own parent among its parents" in {
    // A is in Topic, in Root and in itself: a = (1 + 0 + a) / 3.
    val made = MadeGraph(
      Vector("Topic", "A", "Root"),
      Vector("Topic" -> "A", "A" -> "A", "Root" -> "A"),
      Vector.empty
    )
    val chances = Climb.chances(made.graph, made.node("Topic"))
    chances(made.node("A").value) shouldBe (0.5 +- Precision)
  }

  private val wiki = main(101, 102, 103, 104, 101)
  private val de = reference("de.example", Day, Vector(101, 102, 103, 104), Vector.empty)
  private val ru = reference("ru.example", Day, Vector(101, 104), Vector(102))
  private val pl = reference("pl.example", Day, Vector.empty, Vector(101))

  private def voted(references: FiledGraph*): Vote =
    val (vote, _) =
      Vote.of(wiki.graph, Vector(wiki.node("Topic")), Set.empty, references.iterator.map(_.graph))
    vote

  private def article(at: Int) = ArticleNode(at)

  "The vote" should "judge what two references have, by more than half of those" in {
    val vote = voted(de, ru, pl)
    vote.voices shouldBe Vector(3)
    // Two of three, one of two, one reference only, two of two, and the item's second article.
    Vector(0, 1, 2, 3, 4).map(at => vote.judged(0, article(at))) shouldBe
      Vector(true, true, false, true, false)
    Vector(0, 1, 2, 3, 4).map(at => vote.belongs(0, article(at))) shouldBe
      Vector(true, false, false, true, false)
    vote.judgedOf(0).size shouldBe 3
    vote.belongingOf(0).size shouldBe 2
    vote.having(0, article(0)) shouldBe Vector("de.example", "ru.example", "pl.example")
    vote.having(0, article(2)) shouldBe Vector("de.example")
  }

  it should "tell as clearly wrong what two references have and none has under the topic" in {
    val nl = reference("nl.example", Day, Vector.empty, Vector(102, 103))
    // 102 is beside the topic in both; 101, 103 and 104 are in one of them only.
    val vote = voted(ru, nl)
    Vector(0, 1, 2, 3).map(at => vote.wrongOf(0).contains(article(at))) shouldBe
      Vector(false, true, false, false)
    // One that has it under the topic is enough.
    voted(de, ru, nl).wrongOf(0).size shouldBe 0
  }

  /** A reference of ten articles, 101 to 110, the first `under` of them under the topic. */
  private def tenth(name: String, under: Int): FiledGraph =
    val items = (101L to 110L).toVector
    reference(s"$name.example", Day, items.take(under), items.drop(under))

  it should "give no voice to a reference whose topic holds over 3 times the usual share" in {
    val steady = Vector("de", "ru", "pl").map(tenth(_, 1))
    val references = steady :+ tenth("fr", 4)
    val (vote, notes) =
      Vote.of(wiki.graph, Vector(wiki.node("Topic")), Set.empty, references.iterator.map(_.graph))
    vote.voices shouldBe Vector(3)
    // The fourth has 102 under the topic; without its voice nobody has.
    vote.wrongOf(0).contains(article(1)) shouldBe true
    vote.having(0, article(1)) shouldBe Vector("de.example", "ru.example", "pl.example")
    vote.categoryVoices(0, wiki.node("Sub")) shouldBe 3
    notes.map(_.text) shouldBe Vector(
      "topic Topic: fr.example has no voice: the topic holds 40.00% of its articles, over 3 " +
        "times the median of the reference wikis, 10.00%"
    )
    val within = voted((steady :+ tenth("fr", 3))*)
    within.voices shouldBe Vector(4)
    within.wrongOf(0).contains(article(1)) shouldBe false
  }

  it should "keep every voice for a local topic, and note that the shares differ" in {
    val references = Vector("de", "ru", "pl").map(tenth(_, 1)) :+ tenth("fr", 4)
    val topic = wiki.node("Topic")
    val (vote, notes) =
      Vote.of(wiki.graph, Vector(topic), Set(topic), references.iterator.map(_.graph))
    vote.voices shouldBe Vector(4)
    vote.wrongOf(0).contains(article(1)) shouldBe false
    notes.map(_.text) shouldBe Vector(
      "topic Topic: fr.example differs much and keeps its voice, the topic being local: the topic " +
        "holds 40.00% of its articles, over 3 times the median of the reference wikis, 10.00%"
    )
  }

  it should "keep both voices when two references have the topic, whatever they hold" in {
    voted(tenth("de", 1), tenth("fr", 10)).voices shouldBe Vector(2)
  }

  it should "take the first by page id of a reference's two articles with one item" in {
    val twice = reference("fr.example", Day, Vector(101), Vector(101))
    val other = reference("pl.example", Day, Vector.empty, Vector(101))
    voted(twice, de).belongs(0, article(0)) shouldBe true
    voted(twice, other).belongs(0, article(0)) shouldBe false
    voted(twice, other).judged(0, article(0)) shouldBe true
  }

  it should "cut a reference's tree at a chance of a tenth" in {
    // "Deep" is in "Sub" and in nine or ten categories that are not of the topic.
    def filing(others: Int): FiledGraph =
      val beside = (1 to others).toVector.map(n => Filed(s"Beside_${n.toString}", None))
      FiledGraph(
        "nl.example",
        Day,
        Vector(Filed("Topic", Some(1)), Filed("Deep", None)) ++ beside,
        ("Topic" -> "Deep") +: beside.map(_.title -> "Deep"),
        Vector(FiledArticle(Some(101), Vector("Deep")))
      )
    voted(filing(9), filing(9)).belongs(0, article(0)) shouldBe true
    voted(filing(10), filing(10)).belongs(0, article(0)) shouldBe false
  }

  /** Two references alike, where "Sub", with the article 101, is in the categories `parents`; "Mid"
    * is in the topic, in two that are wholly in it and in seven beside it, so that its chance is
    * 0.3.
    */
  private def under(parents: Vector[String]): (Boolean, Int) =
    def beside(name: String, count: Int) =
      (1 to count).toVector.map(n => s"$name${n.toString}")
    val whole = Vector("A", "B")
    val others = beside("Beside_", 9) ++ beside("Mid_", 7)
    val titles = Vector("Mid") ++ whole ++ others
    val links = whole.map("Topic" -> _) ++
      (("Topic" +: whole) ++ beside("Mid_", 7)).map(_ -> "Mid") ++ parents.map(_ -> "Sub")
    val graph = FiledGraph(
      "nl.example",
      Day,
      Vector(Filed("Topic", Some(1)), Filed("Sub", Some(2))) ++ titles.map(Filed(_, None)),
      links,
      Vector(FiledArticle(Some(101), Vector("Sub")))
    )
    val vote = voted(graph, graph)
    (vote.belongs(0, article(0)), vote.categoryUnder(0, wiki.node("Sub")))

  it should "cut at a tenth though the climb ends a little under it" in {
    val beside = (1 to 9).toVector.map(n => s"Beside_${n.toString}")
    under("Topic" +: beside) shouldBe ((true, 2))
    // In itself too: p = (1 + p) / 11, a tenth again, to which the rounds only come near.
    under(Vector("Topic", "Sub") ++ beside) shouldBe ((true, 2))
    // A third of 0.3, which a Double has a little under 0.1.
    under("Mid" +: beside.take(2)) shouldBe ((true, 2))
    under("Mid" +: beside.take(3)) shouldBe ((false, 0))
    under(Vector("Topic", "Sub", "Mid_1") ++ beside) shouldBe ((false, 0))
  }

  it should "give a voice to a reference whose topic holds just 3 times the usual share" in {
    // 3 * 0.3 is a little under 0.9 as a Double.
    val steady = Vector("de", "ru", "pl").map(tenth(_, 3))
    voted((steady :+ tenth("fr", 9))*).voices shouldBe Vector(4)
    voted((steady :+ tenth("fr", 10))*).voices shouldBe Vector(3)
  }

  it should "count as many references as a byte holds, and refuse more" in {
    def vote(count: Int) =
      val (found, _) = Vote.of(
        wiki.graph,
        Vector(wiki.node("Topic")),
        Set.empty,
        Iterator.tabulate(count)(at =>
          reference(s"w${at.toString}.example", Day, Vector(101), Vector.empty).graph
        )
      )
      found
    val most = vote(127)
    (most.categoryVoices(0, wiki.node("Sub")), most.categoryUnder(0, wiki.node("Sub"))) shouldBe
      ((127, 127))
    val refused = the[IllegalArgumentException] thrownBy vote(128)
    refused.getMessage should include("more than 127 references")
  }

  it should "give a reference without the topic no voice for it" in {
    val without = FiledGraph(
      "fr.example",
      Day,
      Vector(Filed("Other", Some(3))),
      Vector.empty,
      Vector(FiledArticle(Some(102), Vector("Other")), FiledArticle(Some(103), Vector("Other")))
    )
    val vote = voted(de, ru, without)
    vote.voices shouldBe Vector(2)
    vote.judged(0, article(2)) shouldBe false
    vote.belongs(0, article(0)) shouldBe true
  }

  it should "count the references that have each category, and those with it under the topic" in {
    val categories = Vector(
      Filed("Topic", Some(1)),
      Filed("Sub", Some(2)),
      Filed("Other", Some(3)),
      Filed("No_item", None),
      Filed("Sub_again", Some(2))
    )
    val home = FiledGraph("uk.example", Day, categories, Vector.empty, Vector.empty)
    // "Sub" is beside the topic here, and "Other" is lacking.
    val apart = FiledGraph(
      "fr.example",
      Day,
      Vector(Filed("Topic", Some(1)), Filed("Sub", Some(2))),
      Vector.empty,
      Vector.empty
    )
    val without =
      FiledGraph("nl.example", Day, Vector(Filed("Sub", Some(2))), Vector.empty, Vector.empty)
    val (vote, _) = Vote.of(
      home.graph,
      Vector(home.node("Topic")),
      Set.empty,
      Iterator(de.graph, ru.graph, apart.graph, without.graph)
    )
    val names = Vector("Topic", "Sub", "Other", "No_item", "Sub_again")
    names.map(name => vote.categoryVoices(0, home.node(name))) shouldBe Vector(3, 3, 2, 0, 0)
    names.map(name => vote.categoryUnder(0, home.node(name))) shouldBe Vector(3, 2, 0, 0, 0)
  }

  it should "note a topic without an item and one with fewer than two voices" in {
    val topics = FiledGraph(
      "uk.example",
      Day,
      Vector(Filed("No_item", None), Filed("Rare_one", Some(9)), Filed("Topic", Some(1))),
      Vector.empty,
      Vector(FiledArticle(Some(101), Vector("Topic")))
    )
    val rare = FiledGraph(
      "de.example",
      Day,
      Vector(Filed("Topic", Some(1)), Filed("Selten", Some(9))),
      Vector.empty,
      Vector(FiledArticle(Some(101), Vector("Selten")))
    )
    val nodes = Vector("No_item", "Rare_one", "Topic").map(topics.node)
    val (vote, notes) = Vote.of(topics.graph, nodes, Set.empty, Iterator(rare.graph, ru.graph))
    vote.voices shouldBe Vector(0, 1, 2)
    Vector(0, 1).map(vote.judgedOf(_).size) shouldBe Vector(0, 0)
    vote.judgedOf(2).size shouldBe 1
    notes.map(_.text) shouldBe Vector(
      "topic No item: no vote: the category has no Wikidata item",
      "topic Rare one: no vote: 1 of the reference wikis has a category of its item, " +
        "and two are needed"
    )
  }

  it should "ask for each reference after the last was used, keeping none" in {
    val references = 3

    /** Whether nothing holds what `held` held any more. */
    @tailrec def gone(held: WeakReference[CategoryGraph], tries: Int): Boolean =
      System.gc()
      if held.refersTo(null) then true // scalafix:ok DisableSyntax.null
      else if tries == 0 then false
      else gone(held, tries - 1)

    val made = mutable.ArrayBuffer.empty[WeakReference[CategoryGraph]]
    val graphs = Iterator.tabulate(references) { at =>
      made.foreach(earlier => gone(earlier, 20) shouldBe true)
      val graph = reference(s"w${at.toString}.example", Day, Vector(101), Vector.empty).graph
      made += WeakReference(graph)
      graph
    }
    val (vote, _) = Vote.of(wiki.graph, Vector(wiki.node("Topic")), Set.empty, graphs)
    vote.voices shouldBe Vector(references)
    made should have size references.toLong
  }
