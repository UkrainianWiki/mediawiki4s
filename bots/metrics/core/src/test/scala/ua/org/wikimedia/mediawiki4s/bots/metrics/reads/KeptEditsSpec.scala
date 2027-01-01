package ua.org.wikimedia.mediawiki4s.bots.metrics.reads

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.{Instant, YearMonth}
import java.util.zip.{GZIPInputStream, GZIPOutputStream}

import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.HistoryLines
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Hashtag, Period}
import ua.org.wikimedia.mediawiki4s.cache.KeptFile
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.dumps.history.{HistoryVersion, PartName, PartSpan}
import ua.org.wikimedia.mediawiki4s.id.{PageId, UserId}
import ua.org.wikimedia.mediawiki4s.title.Namespace
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

class KeptEditsSpec extends AnyFlatSpec with Matchers:
  import KeptEditsSpec.*

  private val March =
    Period(Instant.parse("2025-03-01T00:00:00Z"), Instant.parse("2025-04-01T00:00:00Z"))
  private def at(day: Int) = March.from.plusSeconds(day * 86400L)

  private val FirstWeek = Period(March.from, at(7))

  private val Listed = PageId(1)
  private val User = UserId(1001)
  private val Works = WantedWorks(WorksRead(Namespace(250), Set("A.djvu")), all = false)
  private val Asked = Vector(
    Wanted(March, Set(Listed), Set(Hashtag.of("#ExampleWeek").get), Set(User), Some(Works)),
    Wanted.editorsIn(FirstWeek)
  )

  private val scan = Seq("namespace" -> "250", "title" -> "A.djvu/1", "userId" -> "1001")
  private val hidden = Seq("userId" -> "", "hidden" -> "user")
  private val gone = Seq("pageDeleted" -> "true", "deletedWithPage" -> "true")

  /** Summaries whose `#ExampleWeek` is no hashtag: in a heading, in a link and in an address. */
  private val Untagged = Vector(
    "/* #ExampleWeek */ an example",
    "[[Example page#ExampleWeek|an example]]",
    "https://example.org/page#ExampleWeek"
  )

  private val Restoring = Vector("mw-undo", "mw-rollback", "mw-manual-revert")

  /** An index with something of all that an index keeps. */
  private def index(folder: Path): EditIndex =
    val lines = Vector(
      HistoryLines.edit(1, at(1), "userId" -> "1001"),
      HistoryLines.edit(1, at(2), "userId" -> "", "hidden" -> "user", "delta" -> ""),
      HistoryLines.edit(
        2,
        at(3),
        "userId" -> "1002",
        "summary" -> "an example #ExampleWeek",
        "parent" -> "",
        "pageBegun" -> HistoryLines.time(at(3)),
        "tags" -> "mw-reverted,mw-undo"
      ),
      HistoryLines.edit(3, at(4), (scan :+ "tags" -> "proofreadpage-quality3")*),
      HistoryLines.edit(4, at(5), (scan ++ gone)*),
      HistoryLines.edit(4, at(6), (scan ++ gone :+ "page" -> "")*),
      HistoryLines.edit(3, at(7), (scan :+ "tags" -> "proofreadpage-quality4")*),
      HistoryLines.edit(5, at(8), (scan :+ "tags" -> "proofreadpage-quality2")*),
      HistoryLines.edit(5, at(9), (scan ++ hidden :+ "tags" -> "proofreadpage-quality3")*),
      HistoryLines.edit(6, at(10), (scan ++ hidden :+ "tags" -> "proofreadpage-quality2")*)
    )
    EditIndex.read(Vector(HistoryLines.part(folder, 2025)(lines*)), Asked)

  private val File =
    PartName(HistoryVersion(YearMonth.of(2026, 11)), "ukwiki", PartSpan.OfYear(2025))
  private val Question = PickedFrom(File.version, "uk.wikipedia", Vector(File -> 7001L), Asked)

  /** `test` with the only file that keeps the index, and where it is kept. */
  private def kept(test: (KeptEdits, Path) => Any): Unit = temporary { folder =>
    val cache = folder.resolve("cache")
    val edits = KeptEdits(cache)
    edits.keep(Question, index(folder))
    val files = cache.toFile.list().toVector
    files should have size 1
    test(edits, cache.resolve(files.head)): Unit
  }

  /** The lines of the kept `file`. */
  private def lines(file: Path): Vector[String] =
    Using.resource(GZIPInputStream(Files.newInputStream(file)))(in =>
      String(in.readAllBytes(), UTF_8).linesIterator.toVector
    )

  private def packed(lines: Vector[String]): Array[Byte] =
    val bytes = ByteArrayOutputStream()
    Using.resource(GZIPOutputStream(bytes))(_.write(lines.map(_ + "\n").mkString.getBytes(UTF_8)))
    bytes.toByteArray

  /** A failure here means that the form, or what is picked, changed: give `KeptEdits.Format` a new
    * number with it, or a run takes the files of the earlier program for its own.
    */
  "The kept file" should "have the form of its number" in kept { (_, file) =>
    val read = lines(file)
    read.mkString("\n") shouldBe
      """{"format":4,"version":"2026-11","wiki":"uk.wikipedia",
      |"files":[["2026-11.ukwiki.2025.tsv.bz2","7001"]],
      |"wanted":[{"from":"2025-03-01T00:00:00Z","until":"2025-03-08T00:00:00Z","pages":[],"tags":[],
      |"accounts":[],"works":null,"editors":true},
      |{"from":"2025-03-01T00:00:00Z","until":"2025-04-01T00:00:00Z","pages":["1"],
      |"tags":["#ExampleWeek"],"accounts":["1001"],
      |"works":{"namespace":250,"titles":["A.djvu"],"all":false},"editors":false}]}
      |=
      |{"$type":"Edits","page":1,"kept":[
      |{"edit":{"user":null,"userId":null,"at":"2025-03-03T00:00:00Z","delta":null,
      |"reverted":false,"restores":false},"begun":"2024-01-02T03:04:05Z","first":false},
      |{"edit":{"user":{"$type":"Name","name":"ExampleUser"},"userId":1001,
      |"at":"2025-03-02T00:00:00Z","delta":-20,"reverted":false,"restores":false},
      |"begun":"2024-01-02T03:04:05Z","first":false}]}
      |=
      |{"$type":"Edits","page":2,"kept":[
      |{"edit":{"user":{"$type":"Name","name":"ExampleUser"},"userId":1002,
      |"at":"2025-03-04T00:00:00Z","delta":-20,"reverted":true,"restores":true},
      |"begun":"2025-03-04T00:00:00Z","first":true}]}
      |=
      |{"$type":"Tagged","tag":{"tags":["#ExampleWeek"],
      |"tag":{"page":2,"ns":0,"title":"Example page","revision":7002,
      |"edit":{"user":{"$type":"Name","name":"ExampleUser"},"userId":1002,
      |"at":"2025-03-04T00:00:00Z","delta":-20,"reverted":true,"restores":true}}}}
      |=
      |{"$type":"Pages","period":["2025-03-01T00:00:00Z","2025-04-01T00:00:00Z"],
      |"account":1001,"pages":[1,3,5]}
      |=
      |{"$type":"DeletedPages","period":["2025-03-01T00:00:00Z","2025-04-01T00:00:00Z"],
      |"account":1001,"pages":[4,null]}
      |=
      |{"$type":"Works","period":["2025-03-01T00:00:00Z","2025-04-01T00:00:00Z"],
      |"account":1001,"works":["A.djvu"]}
      |=
      |{"$type":"DeletedWorks","period":["2025-03-01T00:00:00Z","2025-04-01T00:00:00Z"],
      |"account":1001,"works":["A.djvu"]}
      |=
      |{"$type":"Raised","raise":{"at":"2025-03-05T00:00:00Z","account":1001,"work":"A.djvu",
      |"page":3,"from":null,"to":"Proofread","isUnknown":true}}
      |=
      |{"$type":"Raised","raise":{"at":"2025-03-08T00:00:00Z","account":1001,"work":"A.djvu",
      |"page":3,"from":"Proofread","to":"Validated","isUnknown":false}}
      |=
      |{"$type":"Stayed","stay":{"at":"2025-03-09T00:00:00Z","account":1001,"work":"A.djvu",
      |"page":5,"until":"2025-03-10T00:00:00Z"}}
      |=
      |{"$type":"Stayed","stay":{"at":"2025-03-11T00:00:00Z","account":null,"work":"A.djvu",
      |"page":6,"until":null}}
      |=
      |{"$type":"Editors","period":["2025-03-01T00:00:00Z","2025-03-08T00:00:00Z"],
      |"accounts":[1001,1002]}
      |=
      |end 12""".stripMargin.split("\n=\n").map(_.replace("\n", "")).mkString("\n")
  }

  it should "have the tags and the restored texts that a pass picks for its number" in {
    // As above: another outcome here needs another number for `KeptEdits.Format`.
    KeptEdits.Format shouldBe 4
    temporary { folder =>
      val tagged = Untagged.zipWithIndex.map((summary, at) =>
        HistoryLines.edit(10L + at, this.at(1), "summary" -> summary)
      ) :+ HistoryLines.edit(20, at(2), "summary" -> s"${Untagged.mkString(" ")} #exampleweek")
      val restoring = (Restoring :+ "mw-reverted" :+ "mw-replace").zipWithIndex.map((tag, day) =>
        HistoryLines.edit(1, at(3 + day), "tags" -> tag)
      )
      val lines = tagged ++ restoring
      val index = readBack(
        EditIndex.read(Vector(HistoryLines.part(folder, 2025)(lines*)), Asked),
        Asked
      )
      val tag = Hashtag.of("#ExampleWeek").get
      index.tagged(tag, March).map(_.page) shouldBe Vector(PageId(20))
      index.ofPages(Set(Listed), March)(Listed).map(_.restores) shouldBe
        Vector(true, true, true, false, false)
    }
  }

  it should "be named by the version and a digest, so that no account or title shows" in kept {
    (_, file) =>
      file.getFileName.toString should fullyMatch regex """2026-11-[0-9a-f]{64}\.jsonl\.gz"""
  }

  it should "be passed over when it is cut short, damaged or not whole, and written again" in kept {
    (edits, file) =>
      val whole = Files.readAllBytes(file)
      val content = lines(file)
      val turned = whole.updated(whole.length / 2, (whole(whole.length / 2) ^ 1).toByte)
      val spoilt = Vector(
        "empty" -> Array.empty[Byte],
        "no gzip" -> "no gzip".getBytes(UTF_8),
        "half" -> whole.take(whole.length / 2),
        "without its last byte" -> whole.dropRight(1),
        "a bit turned" -> turned,
        "nothing in it" -> packed(Vector.empty),
        "only its question" -> packed(content.take(1)),
        "without its end" -> packed(content.dropRight(1)),
        "a line lost" -> packed(content.patch(2, Nil, 1)),
        "a line more after its end" -> packed(content :+ content(1)),
        "no JSON" -> packed(content.updated(1, "{")),
        "of another format" ->
          packed(content.updated(0, content.head.replaceFirst("\"format\":\\d+", "\"format\":0"))),
        "of another question" -> packed(content.updated(0, content.head.replace("7001", "7002")))
      )
      edits.find(Question).map(_.size) shouldBe Some(3)
      for (how, bytes) <- spoilt do
        Files.write(file, bytes): Unit
        withClue(s"$how: ")(edits.find(Question) shouldBe None)
      temporary(folder => edits.keep(Question, index(folder)))
      edits.find(Question).map(_.size) shouldBe Some(3)
  }

  it should "leave nothing beside it, and the earlier file when it cannot be written" in kept {
    (edits, file) =>
      val folder = file.getParent
      folder.toFile.list().toVector shouldBe Vector(file.getFileName.toString)
      an[IllegalStateException] should be thrownBy
        KeptFile.write(file) { out =>
          out.write(1)
          throw IllegalStateException()
        }
      folder.toFile.list().toVector shouldBe Vector(file.getFileName.toString)
      edits.find(Question).map(_.size) shouldBe Some(3)
  }

  it should "have who made each edit as the files gave it, whatever the name looks like" in {
    // An old import has a name without an account, which the files mark as they do an address.
    val named = Vector(
      Seq("userId" -> "", "anonymous" -> "true", "user" -> "Example name") ->
        UserTarget.Ip("Example name"),
      Seq("userId" -> "", "anonymous" -> "true", "user" -> "192.0.2.1") ->
        UserTarget.Ip("192.0.2.1"),
      Seq("userId" -> "", "user" -> "Yy>Example") -> UserTarget.Interwiki("Yy>Example"),
      Seq("temporary" -> "true", "user" -> "~2025-1") -> UserTarget.Temp(UserName("~2025-1")),
      Seq("user" -> "#1") -> UserTarget.Name(UserName("#1"))
    )
    temporary { folder =>
      val edits = named.zipWithIndex.map { case ((by, _), day) =>
        HistoryLines.edit(1, at(day), by*)
      }
      val read = EditIndex.read(Vector(HistoryLines.part(folder, 2025)(edits*)), Asked)
      val users = named.map((_, user) => Some(user))
      read.ofPages(Set(Listed), March)(Listed).map(_.user) shouldBe users
      val back = readBack(read, Asked)
      back.ofPages(Set(Listed), March) shouldBe read.ofPages(Set(Listed), March)
    }
  }

object KeptEditsSpec:

  /** `index`, read from the files as `wanted` says, kept and read back. */
  private[metrics] def readBack(index: EditIndex, wanted: Vector[Wanted]): EditIndex =
    temporary { folder =>
      val kept = KeptEdits(folder)
      val version = HistoryVersion(YearMonth.of(2026, 11))
      val question = PickedFrom(version, "uk.wikipedia", Vector.empty, wanted)
      kept.keep(question, index)
      kept.find(question).getOrElse(throw AssertionError("what was kept is not found"))
    }
