package ua.org.wikimedia.mediawiki4s.bots.topics.decide

import java.util.concurrent.{ConcurrentLinkedQueue, CountDownLatch, TimeUnit}

import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.duration.*
import scala.concurrent.{Await, Future}
import scala.jdk.CollectionConverters.*

import org.scalatest.concurrent.Eventually
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.book.*
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{LinkSet, Once}
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.{
  Direction,
  Rule,
  RuleEngine,
  RuleParser,
  Selections,
  Specificity
}
import ua.org.wikimedia.mediawiki4s.bots.topics.{SmallCategory, SmallLink, SmallWiki}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryNode, LinkId}
import ua.org.wikimedia.mediawiki4s.title.CategoryName

class DecisionsSpec extends AnyFlatSpec with Matchers with Eventually:

  given PatienceConfig = PatienceConfig(10.seconds, 5.millis)

  private val categories = Vector(
    "Root",
    "Science_by_field",
    "Old_physics",
    "Physics",
    "Optics",
    "Vague",
    "Structure",
    "Thing",
    "Chemistry"
  ).map(title => SmallCategory(CategoryName(title), None, 0))

  private val wikiLinks = Vector(
    "Root" -> "Science_by_field",
    "Science_by_field" -> "Physics",
    "Science_by_field" -> "Old_physics",
    "Physics" -> "Optics",
    "Physics" -> "Vague",
    "Vague" -> "Structure",
    "Vague" -> "Thing",
    "Physics" -> "Chemistry"
  )

  private val wiki = SmallWiki(
    categories,
    wikiLinks.map((parent, child) => SmallLink(index(parent), index(child))),
    Vector.empty
  )

  private def index(title: String): Int = categories.indexWhere(_.name == CategoryName(title))

  private val facts = wiki.facts

  private def node(title: String): CategoryNode = wiki.node(title)

  private def link(parent: String, child: String): LinkId =
    val graph = facts.graph
    graph.linksFrom(node(parent)).map(LinkId(_)).find(graph.child(_) == node(child)).get

  private def rule(name: String, direction: String, where: String*): Rule =
    val text = (Vector(s"# $direction", "# reason: made up") ++ where).mkString("", "\n", "\n")
    RuleParser.parse(name, text).fold(error => fail(error.message), identity)

  private val Link = "?child mediawiki:isInCategory ?parent ."
  private val ParentName = "?parent rdfs:label ?p ."
  private val ChildName = "?child rdfs:label ?c ."
  private val Split = """FILTER(CONTAINS(?p, "by"))"""
  private val Old = """FILTER(CONTAINS(?c, "Old"))"""

  private val split = rule("split-follow", "follow", Link, ParentName, Split)
  private val old = rule("old-stop", "stop", Link, ChildName, Old)

  private val Lock = Mark.Lock(CategoryName("Vague"), "made up")

  private def book(rules: Vector[Rule], marks: Vector[Mark], topics: Vector[TopicFile]): Rulebook =
    Rulebook(
      WikiFile("en.example", "Category", CategoryName("Root"), Vector.empty, None),
      rules,
      marks,
      topics,
      Vector.empty,
      Vector.empty,
      Vector.empty,
      Vector.empty,
      Set.empty,
      None,
      "version",
      Map.empty
    )

  private def topicFile(
      topic: String,
      except: Vector[Excepted],
      marks: Vector[Mark]
  ): TopicFile =
    TopicFile(
      CategoryName(topic),
      except.map(Except(_, "made up")),
      Vector.empty,
      Vector.empty,
      marks,
      None,
      None
    )

  private def linkMark(direction: Direction, parent: String, child: String): Mark =
    Mark.Link(direction, CategoryName(parent), CategoryName(child), "made up")

  private def decider(
      rules: Vector[Rule],
      marks: Vector[Mark],
      topics: Vector[TopicFile]
  ): Decider = Decider(facts, book(rules, marks, topics))

  private val OfScience = "Science_by_field"

  "A link" should "be decided by its mark, not by a lock or a rule" in {
    val marks = Vector(
      Lock,
      linkMark(Direction.Follow, "Vague", "Structure"),
      linkMark(Direction.Stop, OfScience, "Physics")
    )
    val decisions = decider(Vector(split), marks, Vector.empty).wiki
    decisions.state(link("Vague", "Structure")) shouldBe State.Followed
    decisions.by(link("Vague", "Structure")) shouldBe
      Some(By("link follow Vague > Structure", false))
    decisions.state(link(OfScience, "Physics")) shouldBe State.Stopped
    decisions.by(link(OfScience, "Physics")) shouldBe
      Some(By("link stop Science by field > Physics", false))
    decisions.contested.size shouldBe 0
  }

  it should "be stopped below a locked category, whatever the rules say" in {
    val follow = rule("thing-follow", "follow", Link, ChildName, """FILTER(?c = "Thing")""")
    val decisions = decider(Vector(follow), Vector(Lock), Vector.empty).wiki
    decisions.state(link("Vague", "Thing")) shouldBe State.Stopped
    decisions.by(link("Vague", "Thing")) shouldBe Some(By("lock Vague", false))
    // The links above the locked category still count.
    decisions.state(link("Physics", "Vague")) shouldBe State.Undecided
  }

  private def discuss(parent: String, child: String): Mark.Discuss =
    Mark.Discuss(CategoryName(parent), CategoryName(child), "a question")

  it should "be stopped while it is to be discussed, whatever the rules and locks say" in {
    val marks = Vector(Lock, discuss(OfScience, "Physics"), discuss("Vague", "Thing"))
    val decisions = decider(Vector(split), marks, Vector.empty).wiki
    val physics = link(OfScience, "Physics")
    decisions.state(physics) shouldBe State.Stopped
    decisions.by(physics) shouldBe Some(By("link discuss Science by field > Physics", false))
    decisions.by(link("Vague", "Thing")) shouldBe Some(By("link discuss Vague > Thing", false))
    decisions.contested.size shouldBe 0
    decisions.discussed shouldBe
      Map(physics -> marks(1), link("Vague", "Thing") -> marks(2))
  }

  it should "be decided by the topic's own link, not by the wiki's one to discuss" in {
    val physics = link(OfScience, "Physics")
    val follow = linkMark(Direction.Follow, OfScience, "Physics")
    val own = topicFile(OfScience, Vector.empty, Vector(follow))
    val asking =
      decider(Vector.empty, Vector(discuss(OfScience, "Physics")), Vector(own))
    asking.topic(node(OfScience)).state(physics) shouldBe State.Followed
    asking.topic(node(OfScience)).discussed shouldBe empty
    asking.wiki.discussed.keySet shouldBe Set(physics)
    // The other way round too.
    val question = topicFile(OfScience, Vector.empty, Vector(discuss(OfScience, "Physics")))
    val turned = decider(Vector.empty, Vector(follow), Vector(question))
    turned.topic(node(OfScience)).state(physics) shouldBe State.Stopped
    turned.topic(node(OfScience)).discussed.keySet shouldBe Set(physics)
    turned.wiki.state(physics) shouldBe State.Followed
  }

  "The decisions past what is to be discussed" should "follow those links, and change no other" in {
    val marks = Vector(
      discuss(OfScience, "Physics"),
      linkMark(Direction.Stop, "Physics", "Optics")
    )
    val decisions = decider(Vector(split), marks, Vector.empty).wiki
    val past = decisions.pastDiscussed
    val physics = link(OfScience, "Physics")
    past.state(physics) shouldBe State.Followed
    past.by(physics) shouldBe Some(By("link discuss Science by field > Physics", false))
    past.discussed shouldBe empty
    past.stopped shouldBe decisions.stopped - LinkSet.of(facts.graph.links, Vector(physics))
    past.followed.size shouldBe decisions.followed.size + 1
  }

  "A link" should "not be held by a lock on the topic itself" in {
    val decisions = decider(Vector.empty, Vector(Lock), Vector.empty).topic(node("Vague"))
    decisions.state(link("Vague", "Thing")) shouldBe State.Undecided
  }

  it should "be decided by the rule that has all the other's conditions and more" in {
    val narrow = rule("old-split-stop", "stop", Link, ParentName, ChildName, Split, Old)
    val decisions = decider(Vector(split, narrow), Vector.empty, Vector.empty).wiki
    decisions.state(link(OfScience, "Old_physics")) shouldBe State.Stopped
    decisions.by(link(OfScience, "Old_physics")) shouldBe Some(By("old-split-stop", false))
    decisions.state(link(OfScience, "Physics")) shouldBe State.Followed
    decisions.by(link(OfScience, "Physics")) shouldBe Some(By("split-follow", false))
    decisions.contested.size shouldBe 0
  }

  it should "find the more specific rule whatever its variables and the order of its clauses" in {
    val renamed = rule(
      "renamed-stop",
      "stop",
      Link,
      "?child rdfs:label ?other .",
      "?parent rdfs:label ?name .",
      """FILTER(CONTAINS(?other, "Old"))""",
      """FILTER(CONTAINS(?name, "by"))"""
    )
    val decisions = decider(Vector(split, renamed), Vector.empty, Vector.empty).wiki
    decisions.by(link(OfScience, "Old_physics")) shouldBe Some(By("renamed-stop", false))
  }

  it should "let two variables of the other rule be one" in {
    val two = rule(
      "two-follow",
      "follow",
      Link,
      ParentName,
      "?child rdfs:label ?c .",
      """FILTER(CONTAINS(?c, ?p))"""
    )
    val one = rule(
      "one-stop",
      "stop",
      Link,
      "?parent rdfs:label ?x .",
      "?child rdfs:label ?x .",
      """FILTER(CONTAINS(?x, ?x))"""
    )
    Specificity.stricter(one, two) shouldBe true
    Specificity.stricter(two, one) shouldBe false
  }

  it should "compare what is in EXISTS as a part of its filter" in {
    val plain = rule("plain-follow", "follow", Link)
    val exists = rule(
      "exists-stop",
      "stop",
      Link,
      "?child schema:about ?i .",
      "FILTER NOT EXISTS { ?i wdt:P31 ?a . ?i wdt:P279 ?b }"
    )
    val swapped = rule(
      "swapped-follow",
      "follow",
      Link,
      "?child schema:about ?j .",
      "FILTER NOT EXISTS { ?j wdt:P279 ?y . ?j wdt:P31 ?x }"
    )
    val fewer = rule(
      "fewer-follow",
      "follow",
      Link,
      "?child schema:about ?j .",
      "FILTER NOT EXISTS { ?j wdt:P31 ?x }"
    )
    Specificity.stricter(exists, plain) shouldBe true
    Specificity.stricter(exists, swapped) shouldBe false
    Specificity.stricter(swapped, exists) shouldBe false
    // A NOT EXISTS over more is a weaker condition, so neither is the other's.
    Specificity.stricter(exists, fewer) shouldBe false
    Specificity.stricter(fewer, exists) shouldBe false
    // Nor do two variables of an EXISTS become one: that asks for more, so for less outside it.
    val one = rule(
      "one-stop",
      "stop",
      Link,
      "?child schema:about ?i .",
      "FILTER NOT EXISTS { ?i wdt:P31 ?a . ?i wdt:P279 ?a }"
    )
    Specificity.stricter(one, exists) shouldBe false
    Specificity.stricter(exists, one) shouldBe false
  }

  it should "not count as more what is only written otherwise" in {
    def named(filters: String*): Rule =
      rule("a-rule", "follow", (Vector(Link, ParentName, ChildName) ++ filters)*)
    val joined = named("""FILTER(CONTAINS(?p, "by") && CONTAINS(?c, "Old"))""")
    val apart = named(Split, Old)
    Specificity.stricter(joined, apart) shouldBe false
    Specificity.stricter(apart, joined) shouldBe false
    Specificity.stricter(joined, named(Split)) shouldBe false
    val equal = named("FILTER(?c = ?p)")
    val swapped = named("FILTER(?p = ?c)", Old)
    Specificity.stricter(swapped, equal) shouldBe false
    val any = rule("a-rule", "follow", Link, "?child schema:about ?i .")
    val certain = rule("a-rule", "follow", Link, "?child schema:about wd:Q5 .")
    Specificity.stricter(certain, any) shouldBe false
  }

  it should "be told at once from a rule that lacks one of many conditions" in {
    // Each of the first could be any of the other rule's.
    val alike = Vector.tabulate(14)(at => s"?child mediawiki:isInCategory ?x${at.toString} .")
    val general = rule("general", "follow", ((Link +: alike) :+ "?child mediawiki:pages 1 .")*)
    val specific = rule("specific", "stop", ((Link +: alike) :+ "?child mediawiki:pages 2 .")*)
    val told = CountDownLatch(1)
    val found = ConcurrentLinkedQueue[Boolean]()
    val asking = Thread.ofPlatform().daemon().start { () =>
      found.add(Specificity.stricter(specific, general)): Unit
      told.countDown()
    }
    told.await(10, TimeUnit.SECONDS) shouldBe true
    asking.join()
    found.asScala.toVector shouldBe Vector(false)
  }

  it should "be told in a bounded time that rules of many alike conditions cannot be compared" in {
    // Each condition alone could be one of the other rule's, but not all of them together.
    val alike = Vector.tabulate(14)(at => s"?child mediawiki:isInCategory ?x${at.toString} .")
    val general = rule(
      "general",
      "follow",
      ((Link +: alike) ++
        Vector("?child mediawiki:pages ?n .", "?child mediawiki:subcategories ?n ."))*
    )
    val specific = rule(
      "specific",
      "stop",
      ((Link +: alike) ++
        Vector("?child mediawiki:pages ?n .", "?child mediawiki:subcategories ?m ."))*
    )
    val told = CountDownLatch(1)
    val found = ConcurrentLinkedQueue[Boolean]()
    val asking = Thread.ofPlatform().daemon().start { () =>
      found.add(Specificity.stricter(specific, general)): Unit
      // This way round it is the second search, for what the first rule lacks, that takes for ever.
      found.add(Specificity.stricter(general, specific)): Unit
      told.countDown()
    }
    told.await(10, TimeUnit.SECONDS) shouldBe true
    asking.join()
    found.asScala.toVector shouldBe Vector(false, false)
  }

  it should "be told at once when two filters ask for other variables" in {
    def asking(name: String, direction: String, second: String): Rule =
      val alike = Vector.tabulate(14)(at => s"?child mediawiki:isInCategory ?x${at.toString} .")
      val filters = Vector("FILTER(?x0 = ?parent)", s"FILTER($second = ?child)")
      rule(name, direction, ((Link +: alike) ++ filters)*)
    val general = asking("general", "follow", "?x0")
    val specific = asking("specific", "stop", "?x1")
    val asked = Future {
      Specificity.stricter(specific, general) || Specificity.stricter(general, specific)
    }
    Await.result(asked, 10.seconds) shouldBe false
  }

  private val narrowStop = rule("old-split-stop", "stop", Link, ParentName, ChildName, Split, Old)
  private val narrowest = rule(
    "old-science-follow",
    "follow",
    Link,
    ParentName,
    ChildName,
    Split,
    Old,
    """FILTER(STRSTARTS(?p, "Science"))"""
  )

  it should "be decided by the last of three rules, each with more than the one before" in {
    val decisions = decider(Vector(split, narrowStop, narrowest), Vector.empty, Vector.empty).wiki
    decisions.state(link(OfScience, "Old_physics")) shouldBe State.Followed
    decisions.by(link(OfScience, "Old_physics")) shouldBe Some(By("old-science-follow", false))
    decisions.by(link(OfScience, "Physics")) shouldBe Some(By("split-follow", false))
    decisions.contested.size shouldBe 0
  }

  it should "be left to the broader rule when the topic excepts the narrower one" in {
    val except = Vector(Excepted.OfRule("old-split-stop"))
    val excepting = decider(
      Vector(split, narrowStop),
      Vector.empty,
      Vector(topicFile("Physics", except, Vector.empty))
    )
    val both = link(OfScience, "Old_physics")
    excepting.wiki.by(both) shouldBe Some(By("old-split-stop", false))
    excepting.topic(node("Physics")).by(both) shouldBe Some(By("split-follow", false))
    excepting.topic(node("Optics")).by(both) shouldBe Some(By("old-split-stop", false))
  }

  it should "be stopped and contested when two rules disagree" in {
    val decisions = decider(Vector(split, old), Vector.empty, Vector.empty).wiki
    val both = link(OfScience, "Old_physics")
    decisions.state(both) shouldBe State.Stopped
    decisions.by(both) shouldBe Some(By("old-stop", true))
    decisions.contested.size shouldBe 1
    decisions.contested.contains(both) shouldBe true
  }

  it should "be contested by opposite rules with the very same conditions" in {
    val same = rule("same-stop", "stop", Link, ParentName, Split)
    val decisions = decider(Vector(split, same), Vector.empty, Vector.empty).wiki
    decisions.by(link(OfScience, "Physics")) shouldBe Some(By("same-stop", true))
  }

  it should "name the most specific of the winning rules, then the first by name" in {
    val narrow = rule("z-narrow-follow", "follow", Link, ParentName, ChildName, Split, Old)
    val other = rule("a-follow", "follow", Link, ParentName, Split)
    val decisions = decider(Vector(split, narrow, other), Vector.empty, Vector.empty).wiki
    decisions.by(link(OfScience, "Old_physics")) shouldBe Some(By("z-narrow-follow", false))
    decisions.by(link(OfScience, "Physics")) shouldBe Some(By("a-follow", false))
  }

  it should "be left to the next entry, or undecided, when the topic excepts one" in {
    val marks = Vector(Lock)
    val follow = rule("thing-follow", "follow", Link, ChildName, """FILTER(?c = "Thing")""")
    val except =
      Vector(
        Excepted.OfRule("old-stop"),
        Excepted.OfLock(CategoryName("Vague")),
        Excepted.OfRule("split-follow")
      )
    val some = Vector(Excepted.OfRule("old-stop"), Excepted.OfLock(CategoryName("Vague")))
    val excepting = decider(
      Vector(split, old, follow),
      marks,
      Vector(topicFile("Physics", some, Vector.empty), topicFile("Optics", except, Vector.empty))
    )
    val physics = excepting.topic(node("Physics"))
    physics.by(link(OfScience, "Old_physics")) shouldBe Some(By("split-follow", false))
    physics.by(link("Vague", "Thing")) shouldBe Some(By("thing-follow", false))
    physics.state(link("Vague", "Structure")) shouldBe State.Undecided
    physics.by(link("Vague", "Structure")) shouldBe None
    excepting.topic(node("Optics")).state(link(OfScience, "Old_physics")) shouldBe State.Undecided
  }

  it should "be decided by the topic's own link before the wiki's" in {
    val marks = Vector(linkMark(Direction.Stop, OfScience, "Physics"))
    val own = Vector(linkMark(Direction.Follow, OfScience, "Physics"))
    val both = decider(Vector.empty, marks, Vector(topicFile("Optics", Vector.empty, own)))
    both.topic(node("Optics")).state(link(OfScience, "Physics")) shouldBe State.Followed
    both.topic(node("Physics")).state(link(OfScience, "Physics")) shouldBe State.Stopped
    // Without a topic no topic's file applies.
    both.wiki.state(link(OfScience, "Physics")) shouldBe State.Stopped
  }

  /** What is decided of every link, and by what. */
  private def all(decisions: Decisions): Vector[(State, Option[By])] =
    Vector
      .range(0, facts.graph.links)
      .map(at => (decisions.state(LinkId(at)), decisions.by(LinkId(at))))

  it should "be decided the same whatever the order of the lines" in {
    val narrow = rule("old-split-stop", "stop", Link, ParentName, ChildName, Split, Old)
    val swapped = rule("old-split-stop", "stop", ChildName, ParentName, Old, Split, Link)
    val marks = Vector(Lock, linkMark(Direction.Follow, "Vague", "Structure"))
    val one = decider(Vector(split, old, narrow), marks, Vector.empty).wiki
    val other = decider(Vector(swapped, old, split), marks.reverse, Vector.empty).wiki
    all(other) shouldBe all(one)
  }

  "A rulebook" should "take an entry and give it back" in {
    val whole = book(Vector(split), Vector(Lock), Vector.empty)
    whole.withEntry(Entry.OfRule(split)) shouldBe whole
    whole.withEntry(Entry.OfMark(Lock)) shouldBe whole
    whole.without(Entry.OfRule(old)) shouldBe whole
    whole.without(Entry.OfMark(Lock)).marks shouldBe Vector.empty
    whole.withEntry(Entry.OfRule(old)).without(Entry.OfRule(old)) shouldBe whole
    val again = rule("split-follow", "stop", Link, ParentName, Split)
    whole.withEntry(Entry.OfRule(again)).rules shouldBe Vector(again)
    // A rule is known by its name, whatever its file says by now.
    whole.without(Entry.OfRule(again)).rules shouldBe Vector.empty
    val stop = linkMark(Direction.Stop, OfScience, "Physics")
    val follow = linkMark(Direction.Follow, OfScience, "Physics")
    whole.withEntry(Entry.OfMark(stop)).withEntry(Entry.OfMark(follow)).marks shouldBe
      Vector(Lock, follow)
  }

  "A decider" should "note what the graph lacks" in {
    val gone = Mark.Lock(CategoryName("Gone"), "made up")
    val notes = decider(Vector.empty, Vector(gone), Vector.empty).notes
    notes.map(_.message) should contain("no category Gone")
  }

  private val Topical = "FILTER NOT EXISTS { ?topic schema:about ?t }"

  private final class Runs:
    val made = ConcurrentLinkedQueue[(String, Option[CategoryNode])]()
    private val engine = RuleEngine(facts)

    def run(rule: Rule, topic: Option[CategoryNode]): LinkSet =
      made.add(rule.name -> topic): Unit
      engine.run(rule, topic)

    /** What runs rules by `run`, a topic's part judged by the engine. */
    def by(run: (Rule, Option[CategoryNode]) => LinkSet): Selections =
      Selections(facts, run, engine.holds)

    def all: Vector[(String, Option[CategoryNode])] = made.asScala.toVector

  it should "run each rule once, once for each topic when the topic is joined to the link" in {
    val joined = rule("joined-stop", "stop", Link, "FILTER(?topic = ?child)")
    val topical = rule("topical-stop", "stop", Link, ChildName, Old, Topical)
    val runs = Runs()
    val rules = Vector(split, topical, joined)
    val decider =
      Decider(facts, book(rules, Vector.empty, Vector.empty), runs.by(runs.run))
    val physics = node("Physics")
    decider.wiki: Unit
    decider.topic(physics): Unit
    decider.topic(physics): Unit
    decider.withEntry(Entry.OfMark(Lock)).topic(physics): Unit
    decider.without(Entry.OfRule(split)).wiki: Unit
    // The same conditions, whatever the name and the direction.
    val twin = rule("twin-stop", "stop", Link, ParentName, Split)
    decider.withEntry(Entry.OfRule(twin)).wiki: Unit
    runs.all shouldBe Vector(
      "split-follow" -> None,
      "topical-stop" -> None,
      "joined-stop" -> None,
      "joined-stop" -> Some(physics)
    )
  }

  it should "decide with an entry more or less as one made of that rulebook" in {
    val mark = linkMark(Direction.Follow, "Vague", "Structure")
    val topics =
      Vector(topicFile("Physics", Vector(Excepted.OfLock(CategoryName("Vague"))), Vector.empty))
    val rules = Vector(split, narrowStop)
    val made = decider(rules, Vector(Lock), topics)
    made.wiki: Unit
    def same(changed: Decider, fresh: Decider): Unit =
      Vector(None, Some(node("Physics")), Some(node("Vague"))).foreach { topic =>
        val one = topic.fold(changed.wiki)(changed.topic)
        val other = topic.fold(fresh.wiki)(fresh.topic)
        all(one) shouldBe all(other)
        (one.followed, one.stopped, one.contested) shouldBe
          (other.followed, other.stopped, other.contested)
      }
    same(
      made.withEntry(Entry.OfRule(narrowest)),
      decider(rules :+ narrowest, Vector(Lock), topics)
    )
    same(made.withEntry(Entry.OfMark(mark)), decider(rules, Vector(Lock, mark), topics))
    same(made.without(Entry.OfRule(narrowStop)), decider(Vector(split), Vector(Lock), topics))
    same(made.without(Entry.OfMark(Lock)), decider(rules, Vector.empty, topics))
    same(made.withEntry(Entry.OfRule(old)).without(Entry.OfRule(old)), made)
  }

  "A value made once" should "be made again after a making that failed, also for who waited" in {
    val once = Once[String, Int]()
    an[IllegalStateException] shouldBe thrownBy(once("a")(throw IllegalStateException("no")))
    once.size shouldBe 0
    val started = CountDownLatch(1)
    val finish = CountDownLatch(1)
    val results = ConcurrentLinkedQueue[Int]()
    val first = Thread.ofPlatform().start { () =>
      try
        once("a") {
          started.countDown()
          finish.await(10, TimeUnit.SECONDS): Unit
          throw IllegalStateException("no")
        }: Unit
      catch case _: IllegalStateException => results.add(-1): Unit
    }
    started.await(10, TimeUnit.SECONDS) shouldBe true
    val second = Thread.ofPlatform().start(() => results.add(once("a")(2)): Unit)
    eventually(second.getState shouldBe Thread.State.WAITING)
    finish.countDown()
    first.join()
    second.join()
    results.asScala.toSet shouldBe Set(-1, 2)
    once("a")(3) shouldBe 2
    once.size shouldBe 1
  }

  "A decider" should "not keep a run that failed" in {
    val runs = Runs()
    val failures = ConcurrentLinkedQueue[String]()
    val decider = Decider(
      facts,
      book(Vector(split), Vector.empty, Vector.empty),
      runs.by { (rule, topic) =>
        if failures.add(rule.name) && failures.size == 1 then throw IllegalStateException("once")
        else runs.run(rule, topic)
      }
    )
    an[IllegalStateException] shouldBe thrownBy(decider.wiki)
    decider.wiki.followed.size shouldBe 2
  }

  it should "have a second thread wait for a run that the first makes" in {
    val runs = Runs()
    val started = CountDownLatch(1)
    val finish = CountDownLatch(1)
    val decider = Decider(
      facts,
      book(Vector(split), Vector.empty, Vector.empty),
      runs.by { (rule, topic) =>
        started.countDown()
        finish.await(10, TimeUnit.SECONDS) shouldBe true
        runs.run(rule, topic)
      }
    )
    val results = ConcurrentLinkedQueue[Int]()
    def ask(): Thread =
      Thread.ofPlatform().start(() => results.add(decider.wiki.followed.size): Unit)
    val first = ask()
    started.await(10, TimeUnit.SECONDS) shouldBe true
    val second = ask()
    eventually(second.getState shouldBe Thread.State.WAITING)
    finish.countDown()
    first.join()
    second.join()
    results.asScala.toVector shouldBe Vector(2, 2)
    runs.all should have size 1
  }
