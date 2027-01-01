package ua.org.wikimedia.mediawiki4s.bots.topics.facts

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, NoSuchFileException, Path}
import java.time.LocalDate
import java.util.zip.{GZIPInputStream, GZIPOutputStream}

import scala.compiletime.testing.typeCheckErrors
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.dumps.categories.ItemId
import ua.org.wikimedia.mediawiki4s.tables.ReadError

class StatementsSpec extends AnyFlatSpec with Matchers:

  private val Date = LocalDate.of(2026, 1, 2)
  private val Header = "mediawiki4s-statements\t3\txx.wikipedia\t2026-01-02\tservice"
  private val Wiki = "xx.wikipedia"

  /** One of each scope. */
  private val Sets = Vector(
    Wanted(Property.SubclassOf, Scope.Whole),
    Wanted(Property.InstanceOf, Scope.PagesOf(Wiki)),
    Wanted(Property.InstanceOf, Scope.TopicsOf(Wiki))
  )
  private val Written = s"$Header\tP279 whole\tP31 pages\tP31 topics"

  private def q(number: Long): ItemId = ItemId(number)

  private def statements(rows: (Property, Long, Long)*): Statements =
    val builder = Statements.builder(Wiki, Date, Sets)
    rows.foreach((property, item, value) => builder.add(property, q(item), q(value)))
    builder.result()

  private val sample: Statements = statements(
    (Property.SubclassOf, 103, 101),
    (Property.SubclassOf, 102, 105),
    (Property.SubclassOf, 102, 101),
    (Property.InstanceOf, 104, 101),
    (Property.SubclassOf, 102, 101)
  )

  private def bytes(lines: String*): Array[Byte] =
    val out = ByteArrayOutputStream()
    Using.resource(GZIPOutputStream(out))(_.write(lines.map(_ + "\n").mkString.getBytes(UTF_8)))
    out.toByteArray

  private def lines(file: Path): Vector[String] =
    Using.resource(GZIPInputStream(Files.newInputStream(file))) { in =>
      String(in.readAllBytes(), UTF_8).linesIterator.toVector
    }

  /** What reading a file of `content` gives. A file read is held whole, so it may be gone after. */
  private def readBytes(content: Array[Byte]): Either[ReadError, Statements] =
    val file = Files.createTempFile("statements", ".tsv.gz")
    try Statements.read(Files.write(file, content))
    finally Files.delete(file)

  /** The error of a file with these lines: its line, its column and its message. */
  private def refused(content: String*): (Option[Long], Option[String], String) =
    readBytes(bytes(content*)) match
      case Left(error) =>
        error.file should endWith(".tsv.gz")
        (error.line, error.column, error.message)
      case Right(_) => fail("the file was read")

  "Property" should "parse a P number without a leading zero" in {
    Property.parse("P31") shouldBe Some(Property.InstanceOf)
    Property.parse("P4224").map(_.text) shouldBe Some("P4224")
    Vector("", "P", "P0", "P031", "Q31", "p31", "P-1", "P3 ", "P99999999999").foreach { text =>
      withClue(text)(Property.parse(text) shouldBe None)
    }
  }

  it should "name the six that a rule may use" in {
    Property.Rules.toVector.sorted.map(_.text) shouldBe
      Vector("P31", "P279", "P301", "P425", "P971", "P4224")
    Vector(
      Property.InstanceOf,
      Property.SubclassOf,
      Property.MainTopic,
      Property.FieldOfOccupation,
      Property.CombinesTopics,
      Property.Contains
    ).map(_.text) shouldBe Vector("P31", "P279", "P301", "P425", "P971", "P4224")
  }

  it should "not compare with a number or an item" in {
    typeCheckErrors("Property.InstanceOf == 31") should not be empty
    typeCheckErrors("Property.InstanceOf == ItemId(31)") should not be empty
  }

  "Statements" should "give the values and the subjects in ascending order, each once" in {
    sample.date shouldBe Date
    sample.values(Property.SubclassOf, q(102)).toVector shouldBe Vector(q(101), q(105))
    sample.subjects(Property.SubclassOf, q(101)).toVector shouldBe Vector(q(102), q(103))
    sample.size(Property.SubclassOf) shouldBe 3
    sample.size(Property.InstanceOf) shouldBe 1
  }

  it should "give nothing for what it does not hold" in {
    sample.values(Property.SubclassOf, q(101)).toVector shouldBe empty
    sample.subjects(Property.InstanceOf, q(104)).toVector shouldBe empty
    sample.values(Property.MainTopic, q(102)).toVector shouldBe empty
    sample.size(Property.MainTopic) shouldBe 0
  }

  it should "agree in both directions" in {
    val items = (101L to 140L).toVector
    val rows = for
      item <- items
      value <- items
      if (item * value) % 7 == 3
    yield (Property.CombinesTopics, item, value)
    val built = statements(rows.reverse ++ rows*)
    built.size(Property.CombinesTopics) shouldBe rows.size
    items.foreach { item =>
      built.values(Property.CombinesTopics, q(item)).toVector shouldBe
        rows.filter((_, subject, _) => subject == item).map((_, _, value) => q(value))
      built.subjects(Property.CombinesTopics, q(item)).toVector shouldBe
        rows.filter((_, _, value) => value == item).map((_, subject, _) => q(subject))
    }
  }

  it should "hold the largest item number that Wikibase allows, and refuse a larger one" in {
    val largest = Int.MaxValue.toLong
    val built = statements((Property.InstanceOf, largest, largest), (Property.InstanceOf, 101, 1))
    built.values(Property.InstanceOf, q(largest)).toVector shouldBe Vector(q(largest))
    built.subjects(Property.InstanceOf, q(largest)).toVector shouldBe Vector(q(largest))
    built.values(Property.InstanceOf, q(largest + 1)).toVector shouldBe empty
    an[IllegalArgumentException] should be thrownBy
      statements((Property.InstanceOf, largest + 1, 101))
    an[IllegalArgumentException] should be thrownBy
      statements((Property.InstanceOf, 101, largest + 1))
  }

  it should "refuse the item number 0, since items are numbered from 1" in {
    an[IllegalArgumentException] should be thrownBy statements((Property.InstanceOf, 0, 101))
    an[IllegalArgumentException] should be thrownBy statements((Property.InstanceOf, 101, 0))
    statements((Property.InstanceOf, 1, 1)).size(Property.InstanceOf) shouldBe 1
  }

  it should "keep a result as it was when the builder is added to afterwards" in {
    val builder = Statements.builder(Wiki, Date, Sets)
    builder.add(Property.InstanceOf, q(102), q(101))
    val first = builder.result()
    builder.add(Property.InstanceOf, q(101), q(101))
    val second = builder.result()
    first.subjects(Property.InstanceOf, q(101)).toVector shouldBe Vector(q(102))
    second.subjects(Property.InstanceOf, q(101)).toVector shouldBe Vector(q(101), q(102))
  }

  it should "keep its builder usable after a result, however many statements it was given" in {
    // Sixteen fills an array builder exactly, which then hands out its own array.
    val builder = Statements.builder(Wiki, Date, Sets)
    (101L to 116L).foreach(item => builder.add(Property.InstanceOf, q(item), q(101)))
    val first = builder.result()
    val second = builder.result()
    builder.add(Property.InstanceOf, q(117), q(101))
    val third = builder.result()
    def items(of: Statements) = of.subjects(Property.InstanceOf, q(101)).toVector.map(_.value)
    items(first) shouldBe (101L to 116L).toVector
    items(second) shouldBe (101L to 116L).toVector
    items(third) shouldBe (101L to 117L).toVector
  }

  "A statements file" should "be written sorted, with its wiki, its date, its sets and its number of rows" in {
    temporary { folder =>
      val file = folder.resolve("made").resolve("statements.tsv.gz")
      Statements.write(sample, file)
      lines(file) shouldBe Vector(
        Written,
        "P31\tQ104\tQ101",
        "P279\tQ102\tQ101",
        "P279\tQ102\tQ105",
        "P279\tQ103\tQ101",
        "end\t4"
      )
      Using.resource(Files.list(file.getParent))(_.count()) shouldBe 1
    }
  }

  it should "give back what was written, and the same bytes for the same statements" in {
    temporary { folder =>
      val file = folder.resolve("statements.tsv.gz")
      Statements.write(sample, file)
      val first = Files.readAllBytes(file)
      val read = Statements.read(file).fold(error => fail(error.text), identity)
      read.wiki shouldBe Wiki
      read.date shouldBe Date
      read.fetched shouldBe Sets
      read.values(Property.SubclassOf, q(102)).toVector shouldBe Vector(q(101), q(105))
      read.subjects(Property.InstanceOf, q(101)).toVector shouldBe Vector(q(104))
      Statements.write(read, file)
      Files.readAllBytes(file) shouldBe first
    }
  }

  it should "count the lines of a repeated statement, and hold it once" in {
    val read = readBytes(bytes(Header, "P31\tQ102\tQ101", "P31\tQ102\tQ101", "end\t2"))
    read.map(_.size(Property.InstanceOf)) shouldBe Right(1)
  }

  it should "be refused with a wrong first line, version or date" in {
    val notStatements = (Some(1L), None, "not a statements file of version 3")
    refused() shouldBe notStatements
    refused("something else", "end\t0") shouldBe notStatements
    refused(
      "mediawiki4s-statements\t4\txx.wikipedia\t2026-01-02\tservice",
      "end\t0"
    ) shouldBe notStatements
    refused("mediawiki4s-statements\t3\txx.wikipedia\t2026-01-02", "end\t0") shouldBe notStatements
    refused("mediawiki4s-statements\t2\txx.wikipedia", "end\t0") shouldBe notStatements
    refused(Header.replace("service", "elsewhere"), "end\t0") shouldBe
      ((Some(1L), None, "not a source of statements"))
    refused("mediawiki4s-statements\t2\txx.wikipedia\tJanuary", "end\t0") shouldBe
      ((Some(1L), None, "not a date"))
    refused("mediawiki4s-statements\t2\txx\t2026-01-02", "end\t0") shouldBe
      ((Some(1L), None, "not a wiki"))
    Vector("P31", "P31 all", "Q31 pages", "P31 pages topics", "").foreach { set =>
      withClue(set) {
        refused(s"$Header\t$set", "end\t0") shouldBe
          ((Some(1L), None, "not a property and its scope"))
      }
    }
  }

  it should "be refused in the first version, which does not name its wiki" in {
    refused("mediawiki4s-statements\t1\t2026-01-02", "end\t0") shouldBe
      ((Some(1L), None, "a statements file of version 1, which does not name its wiki"))
  }

  it should "be the service's in the second version, which does not tell a source" in {
    val older = "mediawiki4s-statements\t2\txx.wikipedia\t2026-01-02\tP31 pages"
    val read = readBytes(bytes(older, "P31\tQ102\tQ101", "end\t1")).toOption.get
    read.origin shouldBe StatementOrigin.Service
    read.fetched shouldBe Vector(Wanted(Property.InstanceOf, Scope.PagesOf(Wiki)))
    read.size(Property.InstanceOf) shouldBe 1
  }

  it should "tell that they are from a dump, and whether it was whole" in {
    for (word, whole) <- Vector("dump" -> true, "cut-dump" -> false) do
      val origin = StatementOrigin.Dump(whole)
      val made = Statements.builder(Wiki, Date, Vector.empty, origin).result()
      val file = Files.createTempFile("statements", ".tsv.gz")
      try
        Statements.write(made, file)
        lines(file) shouldBe Vector(Header.replace("service", word), "end\t0")
        Statements.read(file).map(_.origin) shouldBe Right(origin)
      finally Files.delete(file)
  }

  "What was fetched" should "be of the statements' wiki, and known without a row" in {
    an[IllegalArgumentException] should be thrownBy
      Statements.builder(
        Wiki,
        Date,
        Vector(Wanted(Property.InstanceOf, Scope.PagesOf("yy.wikipedia")))
      )
    val none = Statements.builder(Wiki, Date, Sets).result()
    none.isFetched(Property.InstanceOf) shouldBe true
    none.isFetched(Property.MainTopic) shouldBe false
  }

  it should "be refused with a line that is not a statement, naming the line" in {
    val first = "P31\tQ102\tQ101"
    refused(Header, first, "P31\tQ102", "end\t2") shouldBe
      ((Some(3L), None, "not three cells"))
    refused(Header, "P31\tQ102\tQ101\tQ103", "end\t1") shouldBe
      ((Some(2L), None, "not three cells"))
    refused(Header, first, "instance\tQ102\tQ101", "end\t2") shouldBe
      ((Some(3L), Some("property"), "not a property"))
    refused(Header, "P31\tP102\tQ101", "end\t1") shouldBe
      ((Some(2L), Some("item"), "not an item"))
    refused(Header, "P31\tQ102\t", "end\t1") shouldBe
      ((Some(2L), Some("value"), "not an item"))
    refused(Header, "P31\tQ102\tQ2147483648", "end\t1") shouldBe
      ((Some(2L), Some("value"), "not an item"))
  }

  it should "be refused without its last line, with a wrong one or with a line after it" in {
    val row = "P31\tQ102\tQ101"
    refused(Header, row) shouldBe ((Some(3L), None, "no end line"))
    refused(Header, row, "end\t2") shouldBe ((Some(3L), None, "the end line does not count 1 rows"))
    refused(Header, row, "end\tone") shouldBe
      ((Some(3L), None, "the end line does not count 1 rows"))
    refused(Header, row, "end") shouldBe ((Some(3L), None, "the end line does not count 1 rows"))
    refused(Header, row, "end\t1", row) shouldBe ((Some(4L), None, "a line after the end line"))
  }

  it should "be refused when its gzip is cut or corrupt" in {
    val whole = bytes((Header +: Vector.fill(1000)("P31\tQ102\tQ101") :+ "end\t1000")*)
    val corrupt = whole.clone()
    // The first byte of the trailer's checksum.
    val checksum = corrupt.length - 8
    corrupt(checksum) = (corrupt(checksum) ^ 1).toByte
    val broken = Vector(
      "cut in the data" -> whole.take(whole.length / 2),
      "cut in the trailer" -> whole.dropRight(1),
      "a wrong checksum" -> corrupt,
      "not gzip" -> Header.getBytes(UTF_8),
      "empty" -> Array.emptyByteArray
    )
    broken.foreach { (name, content) =>
      withClue(name) {
        readBytes(content).left.map(_.message) shouldBe Left("the file is cut or corrupt")
      }
    }
    // Where the reading stopped is told.
    readBytes(whole.dropRight(1)).left.map(_.line.isDefined) shouldBe Left(true)
  }

  it should "leave a file that cannot be read the IOException it is" in {
    temporary { folder =>
      a[NoSuchFileException] should be thrownBy Statements.read(folder.resolve("none.tsv.gz"))
    }
  }
