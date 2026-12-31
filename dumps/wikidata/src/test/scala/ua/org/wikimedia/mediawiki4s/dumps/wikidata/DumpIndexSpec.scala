package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.{FilterOutputStream, IOException, OutputStream}
import java.nio.file.{FileAlreadyExistsException, FileSystemException, Files, Path}
import java.time.LocalDate

import scala.jdk.CollectionConverters.*
import scala.util.{Random, Using}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.{bzip2, temporary}
import ua.org.wikimedia.mediawiki4s.dumps.{DumpError, TableReader}

import IndexedDump.{About, Progress, SmallestBlock}
import MadeItems.*
import MadeTables.{madeRun, wikidata}
import ZstdTesting.zstd

class DumpIndexSpec extends AnyFlatSpec with Matchers:

  private val Day = LocalDate.of(2026, 1, 2)
  private val Name = "wikidata-20260102-all.json"
  private val Packed = s"$Name.zst"

  private def noise(seed: Int, length: Int): String =
    Random(seed).alphanumeric.take(length).mkString

  /** 600 entities in some ten blocks, in no order of their numbers, one of them far behind all. */
  private val lines: Vector[String] = Random(1)
    .shuffle((2 to 600).toVector)
    .map: number =>
      if number % 50 == 0 then
        property(s"P$number", "string", Map("en" -> s"label $number", "uk" -> "одна назва"))
      else
        val pages = Map("ukwiki" -> s"Сторінка $number") ++
          Option.when(number % 7 == 0)("crhwiki" -> s"Saife $number")
        item(s"Q$number", Map("uk" -> noise(number, 1500)), pages)
  :+ item("Q2147483647", pages = Map("enwiki" -> "Last"))

  private val text = dump(lines)

  private def write(root: Path, bytes: Array[Byte], name: String = Name): Path =
    Files.write(root.resolve(name), bytes)

  private def make(
      from: Path,
      merged: Option[TableReader] = None,
      blockSize: Int = SmallestBlock,
      told: Progress => Unit = _ => (),
      guarded: OutputStream => OutputStream = identity
  ): (Path, About) =
    val to = from.resolveSibling(Packed)
    to -> IndexedDump.make(from, to, merged, 2, told, blockSize, NameHash.of, guarded)

  private def listed(folder: Path): Set[String] =
    Using.resource(Files.list(folder))(_.iterator.asScala.map(_.getFileName.toString).toSet)

  private def codeOf(line: String): Int = EntityCode.of(id(ujson.read(line)("id").str))

  "An index" should "tell the block of every entity, and of no other" in {
    temporary: root =>
      val (file, about) = make(write(root, text))
      val index = DumpIndex.open(file)
      about.blocks should be > 8
      Using.resource(DumpBlocks(file, index.startOf)): blocks =>
        val texts = (0 until about.blocks).map(number => String(blocks.read(number)))
        texts.mkString shouldBe String(text)
        for line <- lines do
          val block = index.blockOf(codeOf(line)).get
          texts(block) should include(line)
      for other <- Vector("Q1", "Q50", "Q601", "Q65536", "P2", "P51", "Q2147483646") do
        index.blockOf(EntityCode.of(id(other))) shouldBe None
  }

  it should "find every page and label by its hash" in {
    temporary: root =>
      val (file, _) = make(write(root, text))
      val index = DumpIndex.open(file)
      index.sites shouldBe Vector("crhwiki", "enwiki", "ukwiki")
      for line <- lines do
        val names = EntityNames.read(line.getBytes)
        for (site, title) <- names.pages do
          index.titlesOf(site).get.get(NameHash.of(title)).toVector shouldBe Vector(codeOf(line))
        if codeOf(line) < 0 then
          for (language, label) <- names.labels do
            index.labels.get(NameHash.of(NameHash.labelled(language, label))).toVector should
              contain(codeOf(line))
      index.titlesOf("ukwiki").get.get(NameHash.of("Немає")).toVector shouldBe Vector.empty
      index.titlesOf("dewiki") shouldBe None
      index.labels.size shouldBe 24
  }

  it should "be the same of a dump packed in any way, in blocks of any size" in {
    val files = Vector(Name -> text, s"$Name.bz2" -> bzip2(text), s"$Name.old.zst" -> zstd(text))
    val made = files.map: (name, bytes) =>
      temporary: root =>
        val (file, about) = make(write(root, bytes, name))
        about shouldBe
          About(Day, SmallestBlock, about.blocks, about.wikis, 600, 0, isWhole = true, false)
        val index = Files.list(DumpIndex.folderOf(file)).iterator.asScala.toVector.sorted
        (Files.readAllBytes(file) +: index.map(Files.readAllBytes)).map(_.toVector)
    made.distinct should have size 1
    temporary: root =>
      val (file, about) = make(write(root, text), blockSize = 1 << 20)
      about.blocks should be < 3
      DumpIndex.open(file).blockOf(codeOf(lines.last)) shouldBe Some(about.blocks - 1)
  }

  it should "tell how far it is" in {
    temporary: root =>
      val told = Vector.newBuilder[Progress]
      val from = write(root, text)
      val (file, _) = make(from, told = told += _)
      val size = Files.size(from)
      told.result() shouldBe
        Vector(Progress.Packing(size, size, 600, Files.size(file)), Progress.Indexing)
  }

  it should "count an entity once that the dump has twice, whose first line is found" in {
    val first = item("Q2", Map("uk" -> noise(1, 70000)), Map("ukwiki" -> "Перша"))
    val second = item("Q2", Map("uk" -> noise(2, 70000)), Map("ukwiki" -> "Друга"))
    temporary: root =>
      val (file, about) = make(write(root, dump(Vector(first, second))))
      about.entities shouldBe 1
      val index = DumpIndex.open(file)
      Using.resource(DumpBlocks(file, index.startOf)): blocks =>
        String(blocks.read(index.blockOf(2).get)) should include(first)
      index.titlesOf("ukwiki").get.all.toVector shouldBe Vector(2)
  }

  it should "be of what is whole of a dump that is cut, and say so" in {
    val packed = bzip2(text)
    // In a line, before the closing bracket, after the last line without its end, in the packing
    val cuts = Vector(
      Name -> text.dropRight(3000),
      Name -> text.dropRight(2),
      Name -> text.dropRight(3),
      s"$Name.bz2" -> packed.take(packed.length / 2),
      s"$Name.old.zst" -> zstd(text).dropRight(5)
    )
    for (name, bytes) <- cuts do
      temporary: root =>
        val (file, about) = make(write(root, bytes, name))
        about.isWhole shouldBe false
        about.entities should (be > 200L and be <= 600L)
        val index = DumpIndex.open(file)
        val entities = lines.map(codeOf).count(index.blockOf(_).isDefined)
        entities.toLong shouldBe about.entities
        val read = ItemDump(file).fold(2)(0)((count, _) => count + 1, _ + _)
        read shouldBe DumpRead(entities, entities.toLong, isWhole = false)
        if name == Name then
          Using.resource(DumpBlocks(file, index.startOf)): blocks =>
            (0 until about.blocks).map(blocks.read).reduce(_ ++ _).sameElements(bytes) shouldBe true
  }

  it should "not be whole when the file is cut after the closing bracket" in {
    temporary: root =>
      val bytes = zstd(text) ++ zstd(Array.emptyByteArray).dropRight(2)
      val from = write(root, bytes, s"$Name.old.zst")
      ItemDump(from).fold(2)(0)((count, _) => count + 1, _ + _).isWhole shouldBe false
      val (_, about) = make(from)
      about.isWhole shouldBe false
      about.entities shouldBe 600
  }

  it should "be whole when the closing bracket has no line end" in {
    temporary: root =>
      val (_, about) = make(write(root, text.dropRight(1)))
      about.isWhole shouldBe true
  }

  "What is no dump" should "be refused, and nothing be left" in {
    val others = Vector(
      "nothing" -> Array.emptyByteArray,
      "a web page" -> "<!DOCTYPE html>\n<html></html>\n".getBytes,
      "a list of other things" -> "[\n1,\n2\n]\n".getBytes,
      "lines after its end" -> (text ++ "more\n".getBytes),
      "an entity after its end" -> (text ++ s"${lines.head}\n".getBytes),
      "a second end" -> (text ++ "]".getBytes),
      "one that is no JSON" ->
        dump(Vector("""{"type":"item","id":"Q2","sitelinks":{"ukwiki":oh}}"""))
    )
    for (what, bytes) <- others do
      withClue(s"$what: "):
        temporary: root =>
          val from = write(root, bytes)
          (the[DumpError.Damaged] thrownBy make(from)).getMessage should include(Name)
          listed(root) shouldBe Set(Name)
  }

  "A dump" should "not be written over, nor its index" in {
    temporary: root =>
      val from = write(root, text)
      val (file, _) = make(from)
      a[FileAlreadyExistsException] should be thrownBy make(from, told = _ => fail("it reads"))
      Files.delete(file)
      a[FileAlreadyExistsException] should be thrownBy make(from, told = _ => fail("it reads"))
      listed(root) shouldBe Set(Name, s"$Packed.index")
  }

  it should "not be written over when it came while another was made" in {
    for name <- Vector(Packed, s"$Packed.index") do
      temporary: root =>
        val other = root.resolve(name)
        val from = write(root, text)
        a[FileAlreadyExistsException] should be thrownBy make(
          from,
          told = told => if told == Progress.Indexing then Files.writeString(other, "mine"): Unit
        )
        listed(root) shouldBe Set(Name, name)
        Files.readString(other) shouldBe "mine"
  }

  it should "be NoFile when it is not there, and nothing be made" in {
    temporary: root =>
      a[DumpError.NoFile] should be thrownBy make(root.resolve(Name))
      listed(root) shouldBe Set.empty
  }

  it should "have blocks of the sizes that are allowed alone" in {
    temporary: root =>
      val from = write(root, text)
      for size <- Vector(0, SmallestBlock - 1, IndexedDump.LargestBlock + 1) do
        an[IllegalArgumentException] should be thrownBy make(from, blockSize = size)
  }

  "The disk" should "have nothing left when it is full, and the failure tell so" in {

    /** A disk of 20,000 bytes. */
    final class Full(file: OutputStream) extends FilterOutputStream(file):
      private var left = 20000 // scalafix:ok DisableSyntax.var
      override def write(bytes: Array[Byte]): Unit =
        left -= bytes.length
        if left < 0 then throw IOException("No space left on device")
        super.write(bytes)
    temporary: root =>
      val failure = the[FileSystemException] thrownBy make(write(root, text), guarded = Full(_))
      failure.getMessage should include("No space left on device")
      listed(root) shouldBe Set(Name)
  }

  it should "have nothing left after an interrupt, and no thread go on" in {
    val stages = Vector[PartialFunction[Progress, Unit]](
      { case _: Progress.Packing => () },
      { case Progress.Indexing => () }
    )
    for stage <- stages do
      temporary: root =>
        val from = write(root, text)
        an[InterruptedException] should be thrownBy
          make(
            from,
            told = told => if stage.isDefinedAt(told) then Thread.currentThread.interrupt()
          )
        Thread.interrupted(): Unit
        listed(root) shouldBe Set(Name)
        Thread.getAllStackTraces.keySet.asScala
          .filter(thread => thread.isAlive && thread.getName.startsWith("dump-items-"))
          .foreach(_.join(30000))
  }

  "An index" should "be refused when it is damaged or of another dump" in {
    temporary: root =>
      val merged = madeRun(root.resolve("tables"), "www.wikidata", "wikidatawiki", wikidata)
      val (file, _) = make(write(root, text), Some(merged))
      val folder = DumpIndex.folderOf(file)
      def failure: String = (the[DumpError.Damaged] thrownBy DumpIndex.open(file)).getMessage

      /** What `test` gives while the file `name` of the index has other bytes. */
      def changed[A](name: String, change: Array[Byte] => Array[Byte])(test: => A): A =
        val part = folder.resolve(name)
        val bytes = Files.readAllBytes(part)
        Files.write(part, change(bytes)): Unit
        try test
        finally Files.write(part, bytes): Unit

      for name <- listed(folder) do
        withClue(s"$name: "):
          changed(name, _.dropRight(1))(failure should include(name))
          changed(name, _ :+ 0.toByte)(failure should include(name))
          val part = folder.resolve(name)
          val away = Files.move(part, root.resolve("away"))
          (the[DumpError.NoFile] thrownBy DumpIndex.open(file)).getMessage should include(name)
          Files.move(away, part): Unit
          // A changed byte of the parts on the disk is found by reading all
          val length = Files.size(part).toInt
          if name != "head.bin" then
            for at <- Vector(0, length / 2, length - 1) if length > 0 do
              changed(name, flipped(_, at)):
                (the[DumpError.Damaged] thrownBy DumpIndex.open(file).check()).getMessage should
                  include(name)
      val head = Files.size(folder.resolve("head.bin")).toInt
      for at <- 0 until head do
        withClue(s"at $at of the head: "):
          changed("head.bin", flipped(_, at))(failure should include("head.bin"))
      changed("head.bin", flipped(_, 3))(failure should include("another version"))
      DumpIndex.open(file).check()

      // The same dump in other blocks, and that of another day under this name
      val whole = Files.readAllBytes(file)
      for other <- Vector(zstd(text), whole.updated(whole.length - 1, 0.toByte), whole.dropRight(1))
      do
        Files.write(file, other): Unit
        failure should include("is not the index of")
      Files.delete(file)
      a[DumpError.NoFile] should be thrownBy DumpIndex.open(file)
  }

  private def flipped(bytes: Array[Byte], at: Int): Array[Byte] =
    bytes.updated(at, (bytes(at) ^ 1).toByte)
