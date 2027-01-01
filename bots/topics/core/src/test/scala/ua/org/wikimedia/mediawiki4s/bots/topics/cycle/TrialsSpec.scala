package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger

import scala.annotation.tailrec

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.book.*
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.*
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.*
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.*
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryNode, LinkId}
import ua.org.wikimedia.mediawiki4s.title.CategoryName

class TrialsSpec extends AnyFlatSpec with Matchers:

  private val Run = LocalDate.of(2026, 12, 1)
  private val Shown = 5
  private val Seeds = 1 to 150

  /** A wiki made at random with loops, its rulebook, and entries to try on it: those it has, some
    * that it lacks, and some that take the place of one.
    */
  private final class Made(seed: Int):
    private val random = MadeAtRandom(seed)
    private val plain = random.graph()
    private val titles = plain.categories
    val graph: FiledGraph = MadeLines.graph(
      titles,
      plain.links,
      plain.articles.zipWithIndex.map((in, at) => FiledArticle(Some(1L + at % 5), in))
    )
    private def question(mark: Mark): Mark = mark match
      case Mark.Link(_, parent, child, why) if random.below(4) == 0 =>
        Mark.Discuss(parent, child, why)
      case other => other
    private val marks = random.marks(plain).map(question) ++ random.locks(plain)
    private val rules = Vector.fill(2)(random.rule()).distinctBy(_.name)
    private val excepts =
      rules.take(random.below(2)).map(rule => Except(Excepted.OfRule(rule.name), "made up")) ++
        marks.collect {
          case Mark.Lock(category, _) if random.below(2) == 0 =>
            Except(Excepted.OfLock(category), "made up")
        }
    private val filed = MadeLines
      .file(titles.head)
      .copy(except = excepts, marks = random.marks(plain).take(2).map(question))
    val book: MadeBook = MadeBook
      .of(titles.take(3), marks)
      .copy(
        rules = rules,
        topics = Vector(filed),
        foreign = Vector(ForeignPair(CategoryName(titles.head), CategoryName(titles.last)))
      )
    val facts: Facts = MadeLines.facts(graph)
    def decider: Decider = book.decider(facts)
    val judges: Judges = MadeJudges.of(
      plain.articles.size,
      titles.take(3).map(title => plain.node(title) -> random.judgement(plain.articles.size, 4))
    )
    val entries: Vector[Entry] =
      val fresh = random.marks(plain).take(3).map(question) ++ random.locks(plain).take(1)
      val nested = Mark.Nested(CategoryName(titles.head), CategoryName(titles(1)), "made up")
      (rules :+ random.rule()).distinctBy(_.name).map(Entry.OfRule(_)) ++
        (marks.take(4) ++ fresh :+ nested).map(Entry.OfMark(_))

  /** What the entry changes when each side is worked out from nothing, sharing nothing. */
  private def apart(made: Made, entry: Entry): (Trial, Blame, Vector[SubjectChange]) =
    val before = Subjects(made.decider.without(entry))
    val after = Subjects(made.decider.withEntry(entry))
    (
      Trial.of(before, after, entry, made.judges),
      Blame.of(before, after),
      before.all.zip(after.all).map(SubjectChange.of)
    )

  "Trials" should "find for each entry what two rulebooks that share nothing give" in {
    Seeds.foreach { seed =>
      val made = Made(seed)
      val trials = Trials(made.decider, made.judges, Run, Shown)
      made.entries.foreach { entry =>
        withClue(s"seed ${seed.toString}, ${entry.name}: ") {
          val of = trials(entry)
          (of.trial, of.blame, of.topics) shouldBe apart(made, entry)
        }
      }
    }
  }

  it should "say of an entry the same alone, among others, and however many are tried at once" in {
    Seeds.take(40).foreach { seed =>
      val made = Made(seed)
      val alone = made.entries.map(Tested.of(made.decider, _, made.judges, Run, Shown))
      Vector(1, 2, 12).foreach { most =>
        val trials = Trials(made.decider, made.judges, Run, Shown)
        withClue(s"seed ${seed.toString}, ${most.toString} at once: ") {
          trials.all(made.entries, most)(identity) shouldBe alone
        }
      }
      Trials(made.decider, made.judges, Run, Shown).all(made.entries)(identity) shouldBe alone
    }
  }

  it should "ask for the judges once" in {
    val made = Made(1)
    val asked = AtomicInteger()
    def judges: Judges =
      asked.incrementAndGet(): Unit
      made.judges
    Trials(made.decider, judges, Run, Shown).all(made.entries, 3)(_.selects): Unit
    asked.get shouldBe 1
  }

  it should "be as many at once as there is room for, and never none" in {
    val categories = 425493
    val topics = 24
    def room(megabytes: Long): Int =
      Trials.room(megabytes * 1000000, categories, topics, 12)
    Vector(0L, 900L, 1000L, 3000L, 6000L, 60000L).map(room) shouldBe Vector(1, 1, 1, 3, 6, 12)
    Trials.room(0, 0, 0, 12) shouldBe 1
  }

  /** The categories that steps from link to link reach, the plain way. */
  private def reached(made: Made, from: CategoryNode, open: LinkSet): Set[CategoryNode] =
    val graph = made.graph.graph
    val links = open.toVector
    @tailrec
    def grown(nodes: Set[CategoryNode]): Set[CategoryNode] =
      val next = nodes ++ links.filter(link => nodes(graph.parent(link))).map(graph.child(_))
      if next == nodes then nodes else grown(next)
    grown(Set(from))

  /** Compares the walks of `list` with others, and tells which of them are those of `was`. */
  private def alike(made: Made, list: SubjectList, was: SubjectList): Vector[Boolean] =
    val graph = made.graph.graph
    val open = LinkSet.all(graph.links) - list.decisions.stopped
    Vector(list.certainWalk -> list.decisions.followed, list.possibleWalk -> open).foreach {
      (walk, over) =>
        val fresh = Walks(graph).walk(list.topic, over)
        val found = graph.allCategories.filter(walk.reaches).toSet
        found shouldBe reached(made, list.topic, over)
        found.foreach { node =>
          walk.way(node) shouldBe fresh.way(node)
          walk.steps(node) shouldBe fresh.steps(node)
        }
    }
    Vector(list.certainWalk eq was.certainWalk, list.possibleWalk eq was.possibleWalk)

  "Lists that share with others" should "reach what plain walks reach, and share some" in {
    val shared = for
      seed <- Seeds
      made = Made(seed)
      today = Subjects(made.decider)
      entry <- made.entries
      without = made.decider.without(entry)
      other <- Vector(without, without.withEntry(entry))
      (list, was) <- today.by(other).all.zip(today.all)
      same <- withClue(s"seed ${seed.toString}, ${entry.name}: ")(alike(made, list, was))
    yield same
    shared.count(identity) should be > 100
    shared.count(!_) should be > 100
  }
