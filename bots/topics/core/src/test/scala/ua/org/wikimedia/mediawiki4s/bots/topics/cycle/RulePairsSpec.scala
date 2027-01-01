package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.rule.{Rule, RuleParser}
import ua.org.wikimedia.mediawiki4s.bots.topics.{SmallCategory, SmallLink, SmallWiki}
import ua.org.wikimedia.mediawiki4s.dumps.categories.LinkId
import ua.org.wikimedia.mediawiki4s.title.CategoryName

class RulePairsSpec extends AnyFlatSpec with Matchers:

  private def rule(name: String, direction: String, pattern: String): Rule =
    RuleParser
      .parse(
        name,
        s"# $direction\n# reason: made up\n?child mediawiki:isInCategory ?parent .\n$pattern"
      )
      .fold(error => fail(error.message), identity)

  private def named(word: String): String =
    s"?child rdfs:label ?c . FILTER(CONTAINS(?c, \"$word\"))"

  // Under Root: Red_lamp, Red_door, Blue_lamp, Hill.
  private val facts = SmallWiki(
    Vector("Root", "Red_lamp", "Red_door", "Blue_lamp", "Hill")
      .map(title => SmallCategory(CategoryName(title), None, 0)),
    Vector(1, 2, 3, 4).map(SmallLink(0, _)),
    Vector.empty
  ).facts

  private def of(subjects: Vector[String], rules: Rule*): RulePairs =
    val made =
      MadeBook(subjects, Set.empty, Vector.empty, Vector.empty, Vector.empty, rules.toVector)
    RulePairs.of(made.decider(facts))

  private def pairs(of: RulePairs): Vector[(String, String, Int, Boolean)] =
    of.pairs.map(pair => (pair.one.name, pair.other.name, pair.both, pair.agree))

  private def needs(of: RulePairs): Vector[(String, Int, Int)] =
    of.needs.map(need => (need.rule.name, need.alone, need.inTopics))

  private def contested(of: RulePairs): Vector[(String, Int)] =
    of.needs.map(need => need.rule.name -> need.contested)

  "The pairs of rules" should "tell how many links both select and whether they agree" in {
    val found = of(
      Vector.empty,
      rule("red", "follow", named("Red")),
      rule("lamp", "stop", named("lamp")),
      rule("d", "follow", named("d")),
      rule("hill", "stop", named("Hill"))
    )
    // "d" is in Red lamp and Red door.
    pairs(found) shouldBe Vector(
      ("d", "red", 2, true),
      ("d", "lamp", 1, false),
      ("lamp", "red", 1, false)
    )
    found.apart shouldBe 3
  }

  it should "find the rules without which every link is as it is, and as contested" in {
    val red = rule("red", "follow", named("Red"))
    val door = rule("door", "follow", named("door"))
    val lamp = rule("lamp", "stop", named("lamp"))
    val found = of(Vector.empty, red, door, lamp)
    // Red lamp is stopped, for the two disagree, whether red is there or not.
    needs(found) shouldBe Vector(("door", 0, 0), ("lamp", 2, 0), ("red", 0, 0))
    // Without red nothing would say that Red lamp is contested; the door is followed by both.
    contested(found) shouldBe Vector("door" -> 0, "lamp" -> 0, "red" -> 1)
    found.needs.filter(_.isIdle).map(_.rule.name) shouldBe Vector("door")
    needs(of(Vector.empty, red, lamp)) shouldBe Vector(("lamp", 2, 0), ("red", 1, 0))
  }

  it should "keep a rule that only shows that another is disputed" in {
    val hill = rule("hill", "follow", named("Hill"))
    val stop = rule("stop", "stop", named("Hil"))
    val found = of(Vector.empty, hill, stop)
    // Hill is stopped with and without the rule that would follow it, but nobody would be told.
    needs(found) shouldBe Vector(("hill", 0, 0), ("stop", 1, 0))
    contested(found) shouldBe Vector("hill" -> 1, "stop" -> 0)
    found.needs.filter(_.isIdle) shouldBe empty
    val ofTopic = rule("topic", "follow", s"${named("Hill")}\n?topic rdfs:label ?t .")
    contested(of(Vector("Root"), ofTopic, stop)) shouldBe Vector("stop" -> 0, "topic" -> 1)
  }

  it should "count a rule that speaks for a topic only as needed there" in {
    val ofTopic = rule("topic", "follow", s"${named("Hill")}\n?topic rdfs:label ?t .")
    needs(of(Vector.empty, ofTopic)) shouldBe Vector(("topic", 0, 0))
    val found = of(Vector("Root"), ofTopic)
    needs(found) shouldBe Vector(("topic", 0, 1))
    found.needs.filter(_.isIdle) shouldBe empty
  }

  it should "say what counting link by link says, on wikis made at random" in {
    (1 to 60).foreach { seed =>
      val random = MadeAtRandom(seed)
      val plain = random.graph()
      val graph = MadeLines.graph(plain.categories, plain.links, Vector.empty)
      val rules = Vector.fill(3)(random.rule()).distinctBy(_.name)
      val marks = random.marks(plain) ++ random.locks(plain)
      val book = MadeBook.of(plain.categories.take(2), marks).copy(rules = rules)
      val decider = book.decider(MadeLines.facts(graph))
      val links = (0 until decider.facts.graph.links).map(LinkId(_))
      val found = RulePairs.of(decider)
      found.pairs.size + found.apart shouldBe rules.size * (rules.size - 1) / 2
      found.pairs.foreach { pair =>
        val both = Vector(pair.one, pair.other).flatMap(of => rules.find(_.name == of.name))
        pair.both shouldBe links.count(link => both.forall(decider.selects(_).contains(link)))
      }
      found.needs.foreach { need =>
        val rest = book.copy(rules = rules.filter(_.name != need.rule.name))
        val without = rest.decider(decider.facts)
        need.alone shouldBe
          links.count(link => without.wiki.state(link) != decider.wiki.state(link))
        val topics = book.book.subjects.flatMap(decider.facts.graph.category).distinct
        val both = (without.wiki, decider.wiki) +:
          topics.map(topic => (without.topic(topic), decider.topic(topic)))
        need.contested shouldBe links.count { link =>
          both.exists { (one, other) =>
            one.state(link) == other.state(link) &&
            one.contested.contains(link) != other.contested.contains(link)
          } && both.forall((one, other) => one.state(link) == other.state(link))
        }
      }
    }
  }
