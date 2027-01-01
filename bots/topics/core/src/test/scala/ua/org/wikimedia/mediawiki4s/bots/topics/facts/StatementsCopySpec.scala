package ua.org.wikimedia.mediawiki4s.bots.topics.facts

import java.io.{ByteArrayOutputStream, DataOutputStream}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.attribute.PosixFilePermissions
import java.nio.file.{Files, NoSuchFileException, Path}
import java.time.LocalDate
import java.util.zip.{CRC32C, GZIPOutputStream}

import scala.util.{Random, Using}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.dumps.categories.ItemId

class StatementsCopySpec extends AnyFlatSpec with Matchers:

  private val Wiki = "xx.wikipedia"
  private val Sets = Vector(
    Wanted(Property.SubclassOf, Scope.Whole),
    Wanted(Property.InstanceOf, Scope.PagesOf(Wiki)),
    Wanted(Property.InstanceOf, Scope.TopicsOf(Wiki)),
    Wanted(Property.Sport, Scope.Whole)
  )
  private val Items = 200

  /** Statements at random, none of them of [[Property.Sport]]. */
  private def made(seed: Long): Statements =
    val random = Random(seed)
    val builder = Statements.builder(Wiki, LocalDate.of(2026, 12, 24), Sets)
    def any() = ItemId(random.nextInt(Items) + 1L)
    (0 until 5000).foreach { at =>
      val property = if at % 3 == 0 then Property.SubclassOf else Property.InstanceOf
      builder.add(property, any(), any())
    }
    builder.add(Property.InstanceOf, ItemId(Statements.MaxItem), ItemId(Statements.MaxItem))
    builder.result()

  /** All that statements can be asked. */
  private def told(of: Statements) =
    val asked = (1 to Items).map(at => ItemId(at.toLong)) :+ ItemId(Statements.MaxItem)
    val found = Sets.map(_.property).distinct.map { property =>
      val values = asked.map(of.values(property, _).toVector)
      (of.size(property), values, asked.map(of.subjects(property, _).toVector))
    }
    (of.wiki, of.date, of.fetched, of.rows.toVector, found)

  private def read(text: Path): Statements =
    StatementsCopy.read(text).fold(error => fail(error.text), identity)

  private def written(folder: Path, statements: Statements): Path =
    val text = folder.resolve("statements.tsv.gz")
    Statements.write(statements, text)
    text

  /** Puts `bytes` in the place of the text, which cannot be told from it by its size and time. */
  private def spoiled(text: Path): Unit =
    val time = Files.getLastModifiedTime(text)
    Files.write(text, new Array[Byte](Files.size(text).toInt))
    Files.setLastModifiedTime(text, time): Unit

  "A copy of statements" should "give what the text gives, and be made by the first reading" in
    temporary { folder =>
      val text = written(folder, made(1))
      val direct = told(Statements.read(text).fold(error => fail(error.text), identity))
      told(read(text)) shouldBe direct
      Files.exists(StatementsCopy.of(text)) shouldBe true
      // Only the copy can be read now.
      spoiled(text)
      Statements.read(text).isLeft shouldBe true
      told(read(text)) shouldBe direct
    }

  it should "tell where the statements are from, a cut dump among the sources" in temporary {
    folder =>
      Vector(
        StatementOrigin.Service,
        StatementOrigin.Dump(isWhole = true),
        StatementOrigin.Dump(isWhole = false)
      ).foreach { origin =>
        val builder = Statements.builder(Wiki, LocalDate.of(2026, 12, 24), Sets, origin)
        builder.add(Property.InstanceOf, ItemId(1), ItemId(2))
        val text = written(folder, builder.result())
        read(text).origin shouldBe origin
        // From the copy alone.
        spoiled(text)
        read(text).origin shouldBe origin
      }
  }

  it should "be made of a text of the second version, as the service's" in temporary { folder =>
    val lines = Vector(
      "mediawiki4s-statements\t2\txx.wikipedia\t2026-01-02\tP31 pages",
      "P31\tQ102\tQ101",
      "end\t1"
    )
    val text = folder.resolve("statements.tsv.gz")
    Using.resource(GZIPOutputStream(Files.newOutputStream(text))) { out =>
      out.write(lines.map(_ + "\n").mkString.getBytes(UTF_8))
    }
    read(text)
    spoiled(text)
    val copied = read(text)
    copied.origin shouldBe StatementOrigin.Service
    copied.fetched shouldBe Vector(Wanted(Property.InstanceOf, Scope.PagesOf(Wiki)))
    copied.values(Property.InstanceOf, ItemId(102)).toVector shouldBe Vector(ItemId(101))
  }

  it should "be made again when it is of the format that told no origin" in temporary { folder =>
    val text = written(folder, made(1))
    read(text)
    val copy = StatementsCopy.of(text)
    val whole = Files.readAllBytes(copy)
    Files.write(copy, secondFormat(text))
    told(read(text)) shouldBe told(made(1))
    Files.readAllBytes(copy) shouldBe whole
  }

  /** A whole copy of `text` in the second format, whose header has no origin; it says that one
    * statement, Q1 P31 Q2, is all there is.
    */
  private def secondFormat(text: Path): Array[Byte] =
    val time = Files.getLastModifiedTime(text).toInstant
    def bytes(write: DataOutputStream => Unit): Array[Byte] =
      val held = ByteArrayOutputStream()
      write(DataOutputStream(held))
      held.toByteArray
    val header = bytes { out =>
      out.writeUTF("mediawiki4s topics statements copy 2")
      out.writeLong(Files.size(text))
      out.writeLong(time.getEpochSecond)
      out.writeInt(time.getNano)
      out.writeUTF(Wiki)
      out.writeLong(LocalDate.of(2026, 12, 24).toEpochDay)
      out.writeInt(1)
      out.writeUTF("P31 pages")
      out.writeInt(1)
      out.writeUTF("P31")
      out.writeInt(1)
    }
    val held = bytes { out =>
      out.writeInt(header.length)
      out.write(header)
      out.writeLong((1L << Integer.SIZE) | 2L)
    }
    val sum = CRC32C()
    sum.update(held)
    held ++ bytes { out =>
      out.writeLong(sum.getValue)
      out.writeLong(0x6d77347353746d74L)
    }

  it should "be made with the text" in temporary { folder =>
    val text = folder.resolve("statements.tsv.gz")
    StatementsCopy.keep(made(1), text)
    spoiled(text)
    told(read(text)) shouldBe told(made(1))
  }

  it should "never be of the text that another one put there meanwhile" in temporary { folder =>
    val text = folder.resolve("statements.tsv.gz")
    StatementsCopy.keep(made(1), text, () => Statements.write(made(2), text))
    told(read(text)) shouldBe told(made(2))
  }

  it should "be made again when the text is another one" in temporary { folder =>
    val text = written(folder, made(1))
    read(text)
    Statements.write(made(2), text)
    told(read(text)) shouldBe told(made(2))
    spoiled(text)
    told(read(text)) shouldBe told(made(2))
  }

  it should "not be trusted when it is cut or is something else" in temporary { folder =>
    val text = written(folder, made(1))
    read(text)
    val copy = StatementsCopy.of(text)
    val whole = Files.readAllBytes(copy)
    val broken = Vector(
      whole.dropRight(1),
      whole.take(whole.length / 2),
      whole.take(20),
      whole.take(2),
      Array.emptyByteArray,
      whole :+ 0.toByte,
      whole.dropRight(1) :+ 0.toByte,
      Array.fill(whole.length)(0x7f.toByte),
      "something else".getBytes(UTF_8)
    )
    broken.foreach { bytes =>
      Files.write(copy, bytes)
      told(read(text)) shouldBe told(made(1))
      Files.readAllBytes(copy) shouldBe whole
    }
  }

  it should "not be trusted when one of its bytes is another" in temporary { folder =>
    val text = written(folder, made(1))
    read(text)
    val copy = StatementsCopy.of(text)
    val whole = Files.readAllBytes(copy)
    whole.indices.by(101).foreach { at =>
      Files.write(copy, whole.updated(at, (whole(at) ^ 1).toByte))
      withClue(s"byte ${at.toString}: ")(told(read(text)) shouldBe told(made(1)))
      Files.readAllBytes(copy) shouldBe whole
    }
  }

  it should "be done without where it cannot be written" in temporary { folder =>
    val text = written(folder, made(1))
    Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("r-xr-xr-x"))
    try
      assume(!Files.isWritable(folder), "this account writes anywhere")
      told(read(text)) shouldBe told(made(1))
      Files.exists(StatementsCopy.of(text)) shouldBe false
    finally
      Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwx------")): Unit
  }

  it should "leave the text's errors as they are" in temporary { folder =>
    val text = Files.writeString(folder.resolve("statements.tsv.gz"), "no gzip")
    StatementsCopy.read(text).left.map(_.message) shouldBe Left("the file is cut or corrupt")
    Files.exists(StatementsCopy.of(text)) shouldBe false
    // A copy does not stand for a text that is gone.
    StatementsCopy.keep(made(1), text)
    Files.delete(text)
    a[NoSuchFileException] should be thrownBy StatementsCopy.read(text)
  }
