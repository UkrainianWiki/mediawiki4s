package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import java.nio.file.attribute.FileTime
import java.nio.file.{Files, Path}
import java.time.{Instant, LocalDate}
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

import scala.collection.mutable.ArrayBuffer
import scala.jdk.CollectionConverters.*
import scala.util.{Random, Using}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Rulebook, WikiFile}
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.Decider
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{Facts, Statements}
import ua.org.wikimedia.mediawiki4s.bots.topics.prepare.{
  Checking,
  Kept,
  Preparation,
  Prepared,
  Preparing
}
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.*
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, CategoryNode}
import ua.org.wikimedia.mediawiki4s.title.CategoryName

class KeptSelectionsSpec extends AnyFlatSpec with Matchers with ComparedWithJena:

  private val Wiki = "en.example"
  private val Day = LocalDate.of(2026, 1, 1)

  private val texts = Vector(
    "?child schema:about/wdt:P31 wd:Q5 .",
    "?child rdfs:label ?c . FILTER(STRLEN(?c) > 5)",
    "FILTER NOT EXISTS { ?topic schema:about/wdt:P31 wd:Q5 }",
    "FILTER(?topic != ?parent)",
    "?parent schema:about ?i . FILTER NOT EXISTS { ?topic schema:about ?i }"
  )
  private val rules = texts.zipWithIndex.map((line, at) => rule(s"rule-${at.toString}", line))

  private def rule(name: String, line: String): Rule =
    val text = s"# stop\n# reason: a test\n?child mediawiki:isInCategory ?parent .\n$line\n"
    RuleParser.parse(name, text).fold(error => fail(error.toString), identity)

  /** A rulebook of the rules alone. */
  private val book = Rulebook(
    WikiFile(Wiki, "Category", CategoryName("Root"), Vector.empty, None),
    rules,
    Vector.empty,
    Vector.empty,
    Vector.empty,
    Vector.empty,
    Vector.empty,
    Vector.empty,
    Set.empty,
    None,
    "version",
    Map.empty
  )

  /** The files of a wiki made from `seed` in a folder. */
  private final class Fixture(folder: Path, seed: Long):
    val kept: Kept = Kept(folder)
    val facts: Facts = made(Random(seed), Vector.empty).facts
    val topics: Vector[Option[CategoryNode]] =
      None +: Vector(0, 1, 2).map(at => Some(CategoryNode(at)))
    kept.keep(facts.graph, Checking.Checked): Unit
    val statements: Path = kept.statementsFile(Wiki, Day)
    Statements.write(facts.statements, statements)
    // A file system's clock may stand still for some milliseconds: what a test writes is newer.
    Vector(kept.graphFile(Wiki, Day), statements)
      .foreach(Files.setLastModifiedTime(_, FileTime.from(Instant.parse("2026-01-02T00:00:00Z"))))

    /** The selections beside the files as they are now. */
    def now: Option[KeptSelections] = during(())
    def during(read: => Unit): Option[KeptSelections] =
      def sources = for
        graph <- kept.graphs(Wiki).headOption
        day <- kept.statements(Wiki).headOption
      yield KeptSelections.Sources(kept.graphFile(Wiki, graph), kept.statementsFile(Wiki, day))
      val (_, found) = KeptSelections.beside(folder, Wiki, sources)(read)
      found

    /** How many of the rules, each for each topic, are run and not read; what they select is what a
      * fresh engine gives.
      */
    def runs(selections: KeptSelections, rules: Vector[Rule]): Int =
      val fresh = RuleEngine(facts)
      val asked = for
        rule <- rules
        topic <- topics
      yield
        val links = fresh.run(rule, topic)
        val ran = AtomicInteger()
        val found = selections(rule, topic.map(facts.graph.name(_).value), facts.graph.links) {
          ran.incrementAndGet(): Unit
          links
        }
        found shouldBe links
        ran.get
      asked.sum

    def names: Vector[String] =
      Using
        .resource(Files.list(folder))(_.iterator.asScala.map(_.getFileName.toString).toVector)
        .filter(_.startsWith("selection-"))
        .sorted

    val all: Int = rules.size * topics.size

  private def fixture(seed: Long)(test: Fixture => Unit): Unit =
    temporary(folder => test(Fixture(folder, seed)))

  "Kept selections" should "be what a fresh run gives, on wikis made at random" in {
    (1L to 25L).foreach { seed =>
      fixture(seed) { fx =>
        fx.runs(fx.now.get, rules) shouldBe fx.all
        fx.runs(fx.now.get, rules) shouldBe 0
        val plain = Decider(fx.facts, book)
        val prepared = Prepared.open(Wiki, None, None, None, fx.kept)
        val quick = prepared.decider(book)
        fx.topics.foreach { topic =>
          val (one, other) = topic.fold((plain.wiki, quick.wiki)) { node =>
            (plain.topic(node), quick.topic(node))
          }
          one.followed shouldBe other.followed
          one.stopped shouldBe other.stopped
        }
      }
    }
  }

  it should "not be found by another text, topic, graph or statements" in fixture(1) { fx =>
    fx.runs(fx.now.get, rules) shouldBe fx.all
    // Another reason is another text; another name is not.
    val first = rules.head
    fx.runs(fx.now.get, Vector(first.copy(name = "other"))) shouldBe 0
    fx.runs(fx.now.get, Vector(first.copy(text = s"${first.text} "))) shouldBe fx.topics.size
    val before = fx.names.size
    val later = FileTime.from(Instant.parse("2026-02-01T00:00:00.000000001Z"))
    Vector(fx.statements, fx.kept.graphFile(Wiki, Day)).foreach { file =>
      Files.setLastModifiedTime(file, later)
      fx.runs(fx.now.get, rules) shouldBe fx.all
      fx.runs(fx.now.get, rules) shouldBe 0
    }
    fx.names should have size (before + 2L * fx.all)
    val copy = fx.kept.statementsFile(Wiki, Day.plusDays(1))
    Files.copy(fx.statements, copy)
    Files.setLastModifiedTime(copy, later)
    fx.runs(fx.now.get, rules) shouldBe fx.all
  }

  it should "be made again when a file is cut, changed by a byte or of another name" in fixture(2) {
    fx =>
      fx.runs(fx.now.get, rules.take(1)) shouldBe fx.topics.size
      val file = fx.kept.folder.resolve(fx.names.head)
      val whole = Files.readAllBytes(file)
      val other = Files.readAllBytes(fx.kept.folder.resolve(fx.names.last))
      val changed = whole.indices.map(at => whole.updated(at, (whole(at) ^ 1).toByte))
      val wrong = changed ++ Vector(0, 1, whole.length - 1).map(whole.take) :+ other :+
        (whole :+ 0.toByte) :+ Array.fill[Byte](whole.length)(0)
      wrong.foreach { bytes =>
        Files.write(file, bytes)
        fx.runs(fx.now.get, rules.take(1)) shouldBe 1
        Files.readAllBytes(file) shouldBe whole
      }
  }

  it should "be none when a file is replaced while it is read, or is not there" in fixture(3) {
    fx =>
      fx.during(()) should not be empty
      fx.during(fx.kept.keep(fx.facts.graph, Checking.Checked): Unit) shouldBe empty
      fx.during(Statements.write(fx.facts.statements, fx.statements)) shouldBe empty
      val next = fx.kept.statementsFile(Wiki, Day.plusDays(1))
      fx.during(Files.copy(fx.statements, next): Unit) shouldBe empty
      Files.delete(fx.kept.graphFile(Wiki, Day))
      fx.now shouldBe empty
  }

  it should "be done without when they cannot be written" in fixture(4) { fx =>
    val selections = fx.now.get
    val away = fx.kept.folder.resolveSibling(s"${fx.kept.folder.getFileName.toString}-away")
    Files.move(fx.kept.folder, away)
    try fx.runs(selections, rules) shouldBe fx.all
    finally Files.move(away, fx.kept.folder): Unit
    fx.names shouldBe empty
  }

  it should "never be read half written by others that write the same" in fixture(5) { fx =>
    val selections = fx.now.get
    Using.resource(Executors.newFixedThreadPool(4)) { pool =>
      val runs = Vector.fill(8)(pool.submit(() => fx.runs(selections, rules)))
      runs.foreach(_.get)
    }
    fx.names should have size fx.all.toLong
    fx.runs(selections, rules) shouldBe 0
  }

  "prepare" should "remove those whose graph or statements are gone, and no others" in fixture(6) {
    fx =>
      val told = ArrayBuffer.empty[Preparing]
      val preparation = Preparation(fx.kept, step => told += step)
      fx.runs(fx.now.get, rules): Unit
      val old = fx.names
      preparation.selections(Wiki)
      told shouldBe empty
      fx.names shouldBe old
      val newer = fx.kept.statementsFile(Wiki, Day.plusDays(1))
      Files.copy(fx.statements, newer)
      fx.runs(fx.now.get, rules): Unit
      val both = KeptSelections.size(fx.kept.folder, Wiki)
      both.files shouldBe 2 * fx.all
      preparation.selections(Wiki)
      told shouldBe empty
      Files.delete(fx.statements)
      preparation.selections("en.other")
      preparation.selections(Wiki)
      told.toVector shouldBe
        Vector(Preparing.SelectionsRemoved(KeptSelections.Size(fx.all, both.bytes / 2)))
      fx.names.intersect(old) shouldBe empty
      fx.runs(fx.now.get, rules) shouldBe 0
      fx.kept.keep(CategoryGraph.load(fx.kept.graphFile(Wiki, Day)).get, Checking.Checked): Unit
      preparation.selections(Wiki)
      fx.names shouldBe empty
  }

  it should "go on when one cannot be removed, and tell it" in fixture(7) { fx =>
    val told = ArrayBuffer.empty[Preparing]
    val preparation = Preparation(fx.kept, step => told += step)
    fx.runs(fx.now.get, rules): Unit
    // A folder that is not empty cannot be removed as a file is.
    val stuck = fx.kept.folder.resolve(fx.names.head)
    Files.delete(stuck)
    Files.createDirectory(stuck)
    Files.writeString(stuck.resolve("inside"), "a test")
    Files.delete(fx.statements)
    preparation.selections(Wiki)
    fx.names shouldBe Vector(stuck.getFileName.toString)
    told.map {
      case Preparing.SelectionsRemoved(size)  => s"removed ${size.files.toString}"
      case Preparing.SelectionsLeft(count, _) => s"left ${count.toString}"
      case other                              => other.toString
    } shouldBe Vector(s"removed ${(fx.all - 1).toString}", "left 1")
  }
