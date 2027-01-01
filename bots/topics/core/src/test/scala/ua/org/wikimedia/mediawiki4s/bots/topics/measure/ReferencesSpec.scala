package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import java.nio.charset.StandardCharsets
import java.nio.file.attribute.PosixFilePermissions
import java.nio.file.{Files, Path}
import java.time.LocalDate

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.VoteWikis.{main, reference, Day}
import ua.org.wikimedia.mediawiki4s.bots.topics.prepare.{Checking, Kept, PrepareError}
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.dumps.categories.{ArticleNode, CategoryNode}

class ReferencesSpec extends AnyFlatSpec with Matchers:

  private val wiki = main(101, 102)
  private val topics = Vector(wiki.node("Topic"))
  private val Wikis = Vector("de.example", "ru.example", "pl.example")

  private final class Fixture(folder: Path):
    val kept: Kept = Kept(folder)

    def keep(name: String, day: LocalDate): Unit =
      keep(reference(name, day, Vector(101), Vector(102)), Checking.Checked)

    def keep(made: FiledGraph, checking: Checking): Unit =
      kept.keep(made.graph, checking): Unit

    def vote(): (Option[Vote], Vector[String]) =
      val (vote, notes) = References.vote(wiki.graph, topics, Set.empty, Wikis, kept)
      (vote, notes.map(_.text))

    /** Makes the graph unreadable, its file's size and time as they were. */
    def spoil(name: String, day: LocalDate): Unit =
      val file = kept.graphFile(name, day)
      val modified = Files.getLastModifiedTime(file)
      Files.write(file, new Array[Byte](Files.size(file).toInt))
      Files.setLastModifiedTime(file, modified): Unit

  private def fixture(test: Fixture => Unit): Unit = temporary(folder => test(Fixture(folder)))

  private val voteFile = "vote-uk.example-20261201.bin"

  "The references" should "be the graphs of the main one's date" in fixture { fx =>
    Wikis.foreach(fx.keep(_, Day))
    fx.keep("de.example", Day.plusDays(1))
    val (vote, notes) = fx.vote()
    vote.map(_.voices) shouldBe Some(Vector(3))
    vote.map(_.belongs(0, ArticleNode(0))) shouldBe Some(true)
    vote.map(_.belongs(0, ArticleNode(1))) shouldBe Some(false)
    notes shouldBe empty
    Files.isRegularFile(fx.kept.folder.resolve(voteFile)) shouldBe true
  }

  it should "else be the nearest kept run, warning over 45 days" in fixture { fx =>
    fx.keep("de.example", Day.minusDays(45))
    fx.keep("de.example", Day.minusDays(100))
    fx.keep("ru.example", Day.plusDays(46))
    fx.keep("pl.example", Day)
    val (vote, notes) = fx.vote()
    vote.map(_.voices) shouldBe Some(Vector(3))
    notes shouldBe Vector(
      "reference de.example: the run 20261017 is used, as none of 20261201 is kept",
      "reference ru.example: the run 20270116 is used, as none of 20261201 is kept; warning: " +
        "it is 46 days from it, more than 45"
    )
  }

  it should "be told how to be made, and two are enough" in fixture { fx =>
    fx.keep("de.example", Day)
    fx.keep("ru.example", Day)
    val (vote, notes) = fx.vote()
    vote.map(_.voices) shouldBe Some(Vector(2))
    notes shouldBe Vector(
      "reference pl.example: no graph is kept; make one with: " +
        "prepare --graph-only --wiki pl.example --run 20261201"
    )
  }

  it should "give no vote when fewer than two are kept" in fixture { fx =>
    fx.keep("de.example", Day)
    val (vote, notes) = fx.vote()
    vote shouldBe None
    notes.last shouldBe "vote: there is no vote: graphs of 1 reference wikis are kept, and two " +
      "are needed"
    Files.exists(fx.kept.folder.resolve(voteFile)) shouldBe false
  }

  it should "be each counted once, though the rulebook names it twice" in fixture { fx =>
    fx.keep("de.example", Day)
    def vote(wikis: String*) =
      val (vote, notes) =
        References.vote(wiki.graph, topics, Set.empty, wikis.toVector, fx.kept)
      (vote.map(_.references.map(_.wiki)), notes.map(_.text))
    vote("de.example", "de.example") shouldBe ((
      None,
      Vector(
        "vote: there is no vote: graphs of 1 reference wikis are kept, and two are needed"
      )
    ))
    fx.keep("ru.example", Day)
    vote("ru.example", "de.example", "ru.example") shouldBe
      ((Some(Vector("ru.example", "de.example")), Vector.empty))
    val (_, missing) = References.find(Vector("fr.example", "fr.example"), Day, fx.kept)
    missing should have size 1
  }

  it should "be noted when nothing says that their files were checked" in fixture { fx =>
    fx.keep("de.example", Day)
    // Nothing can be done about a mounted copy.
    fx.keep(reference("ru.example", Day, Vector(101), Vector(102)), Checking.Mounted)
    fx.keep(reference("pl.example", Day, Vector(101), Vector(102)), Checking.Unchecked)
    val (_, notes) = fx.vote()
    notes shouldBe Vector(
      "reference pl.example: the run 20261201: its files are not known to have been checked"
    )
  }

  "A kept vote" should "be used again without the references' graphs" in fixture { fx =>
    Wikis.foreach(fx.keep(_, Day))
    val (first, _) = fx.vote()
    Wikis.foreach(fx.spoil(_, Day))
    val (again, _) = fx.vote()
    again.map(_.voices) shouldBe first.map(_.voices)
    again.map(_.judgedOf(0)) shouldBe first.map(_.judgedOf(0))
    again.map(_.belongingOf(0)) shouldBe first.map(_.belongingOf(0))
    def categories(vote: Option[Vote]) =
      vote.map(held =>
        wiki.graph.allCategories.toVector
          .map(category => (held.categoryVoices(0, category), held.categoryUnder(0, category)))
      )
    categories(first) shouldBe Some(Vector((3, 3), (3, 3), (3, 0)))
    categories(again) shouldBe categories(first)
  }

  it should "name the references that have no voice each time" in fixture { fx =>
    val wikis = Wikis :+ "fr.example"
    def items(from: Long) = (from to 110L).toVector
    Wikis.foreach(name => fx.keep(reference(name, Day, Vector(101), items(102)), Checking.Checked))
    fx.keep(reference("fr.example", Day, items(101), Vector.empty), Checking.Checked)
    def notes(local: Set[CategoryNode], voices: Int): Vector[String] =
      val (vote, found) = References.vote(wiki.graph, topics, local, wikis, fx.kept)
      vote.map(_.voices) shouldBe Some(Vector(voices))
      found.map(_.text)
    val first = notes(Set.empty, 3)
    first.map(_.contains("fr.example has no voice")) shouldBe Vector(true)
    // The kept vote is not that of the same topic as a local one.
    val local = notes(topics.toSet, 4)
    local.map(_.contains("fr.example differs much")) shouldBe Vector(true)
    wikis.foreach(fx.spoil(_, Day))
    notes(topics.toSet, 4) shouldBe local
  }

  it should "be made again for other topics, or other runs of the references" in fixture { fx =>
    Wikis.foreach(fx.keep(_, Day))
    fx.vote(): Unit
    Wikis.foreach(fx.spoil(_, Day))
    a[PrepareError.NoGraph] should be thrownBy
      References.vote(wiki.graph, Vector(wiki.node("Sub")), Set.empty, Wikis, fx.kept)
    Files.delete(fx.kept.graphFile("pl.example", Day))
    fx.keep("pl.example", Day.minusDays(1))
    a[PrepareError.NoGraph] should be thrownBy fx.vote()
  }

  it should "be made again when a reference's graph of the same day is made again" in fixture {
    fx =>
      Wikis.foreach(fx.keep(_, Day))
      def verdict(): Option[Boolean] =
        val (vote, _) = fx.vote()
        vote.map(_.belongs(0, ArticleNode(0)))
      verdict() shouldBe Some(true)
      for name <- Vector("de.example", "ru.example") do
        fx.keep(reference(name, Day, Vector.empty, Vector(101, 102, 103)), Checking.Checked)
      verdict() shouldBe Some(false)
  }

  it should "be made again when the main wiki's articles are others" in fixture { fx =>
    Wikis.foreach(fx.keep(_, Day))
    fx.vote(): Unit
    val other = main(102, 101)
    val (vote, _) =
      References.vote(other.graph, Vector(other.node("Topic")), Set.empty, Wikis, fx.kept)
    vote.map(_.belongs(0, ArticleNode(1))) shouldBe Some(true)
    vote.map(_.belongs(0, ArticleNode(0))) shouldBe Some(false)
  }

  it should "be made again when the main wiki's categories are others" in fixture { fx =>
    Wikis.foreach(fx.keep(_, Day))
    fx.vote(): Unit
    // The same articles; "Other" has the item that "Sub" had, and "Sub" none.
    val other = wiki.copy(categories =
      Vector(Filed("Topic", Some(1)), Filed("Sub", None), Filed("Other", Some(2)))
    )
    val (vote, _) =
      References.vote(other.graph, Vector(other.node("Topic")), Set.empty, Wikis, fx.kept)
    vote.map(_.categoryUnder(0, other.node("Other"))) shouldBe Some(3)
  }

  it should "be made again when its file is cut, has more in it or is of an older format" in fixture {
    fx =>
      Wikis.foreach(fx.keep(_, Day))
      def belonging(): Option[ArticleSet] =
        val (vote, _) = fx.vote()
        vote.map(_.belongingOf(0))
      val first = belonging()
      val file = fx.kept.folder.resolve(voteFile)
      val whole = Files.readAllBytes(file)
      // A byte is a character, so the bits of the sets stay as they are.
      val older = String(whole, StandardCharsets.ISO_8859_1)
        .replaceFirst("topics vote \\d+", "topics vote 6")
        .getBytes(StandardCharsets.ISO_8859_1)
      older should not be whole
      for broken <- Vector(whole.dropRight(1), whole :+ 0.toByte, Array[Byte](1), older) do
        Files.write(file, broken)
        belonging() shouldBe first
        Files.readAllBytes(file) shouldBe whole
  }

  it should "be made again when any byte of its file is another" in fixture { fx =>
    Wikis.foreach(fx.keep(_, Day))
    def said(): Option[(ArticleSet, ArticleSet, ArticleSet)] =
      val (vote, _) = fx.vote()
      vote.map(held => (held.judgedOf(0), held.belongingOf(0), held.wrongOf(0)))
    val first = said()
    val file = fx.kept.folder.resolve(voteFile)
    val whole = Files.readAllBytes(file)
    whole.indices.foreach { at =>
      Files.write(file, whole.updated(at, (whole(at) ^ 1).toByte))
      withClue(s"byte ${at.toString}: ") {
        said() shouldBe first
        Files.readAllBytes(file) shouldBe whole
      }
    }
  }

  /** The vote is made again, and kept as it was, after `harm` has been done to its file. */
  private def remade(fx: Fixture)(harm: (Path, Array[Byte]) => Unit): Unit =
    Wikis.foreach(fx.keep(_, Day))
    val (first, _) = fx.vote()
    val file = fx.kept.folder.resolve(voteFile)
    val whole = Files.readAllBytes(file)
    harm(file, whole)
    val (vote, _) = fx.vote()
    vote.map(_.belongingOf(0)) shouldBe first.map(_.belongingOf(0))
    Files.readAllBytes(file) shouldBe whole

  it should "be made again when a name in its file is no text" in fixture { fx =>
    remade(fx) { (file, whole) =>
      val name = Wikis.head.getBytes(StandardCharsets.UTF_8)
      // The first one is in the header, which is compared as it is.
      val at = whole.indexOfSlice(name, whole.indexOfSlice(name) + 1)
      at should be > 0
      Files.write(file, whole.patch(at, Array.fill(name.length)(0xff.toByte), name.length)): Unit
    }
  }

  it should "be made again when its file cannot be read" in fixture { fx =>
    remade(fx) { (file, _) =>
      Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("-w-------")): Unit
    }
  }

  "More references than a vote counts" should "be refused before a graph is read" in fixture { fx =>
    val many = Vector.tabulate(128)(at => s"w${at.toString}.example")
    many.foreach(fx.keep(_, Day))
    many.foreach(fx.spoil(_, Day))
    val refused = the[IllegalArgumentException] thrownBy
      References.vote(wiki.graph, topics, Set.empty, many, fx.kept)
    refused.getMessage should include("more than 127 references")
  }

  "A vote" should "be given though it cannot be kept" in fixture { fx =>
    Wikis.foreach(fx.keep(_, Day))
    // A folder with something in it is not replaced.
    val stuck = fx.kept.folder.resolve(voteFile)
    Files.createDirectory(stuck)
    Files.createFile(stuck.resolve("held"))
    val (vote, notes) = fx.vote()
    vote.map(_.voices) shouldBe Some(Vector(3))
    vote.map(_.belongs(0, ArticleNode(0))) shouldBe Some(true)
    notes shouldBe empty
    Files.isDirectory(stuck) shouldBe true
  }
