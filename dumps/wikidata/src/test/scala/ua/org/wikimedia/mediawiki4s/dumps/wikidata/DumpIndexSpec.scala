package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.{FilterOutputStream, IOException, OutputStream}
import java.nio.file.{FileAlreadyExistsException, FileSystemException, Files, Path}
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger

import scala.jdk.CollectionConverters.*
import scala.util.{Random, Using}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.{bzip2, temporary}
import ua.org.wikimedia.mediawiki4s.dumps.{DumpError, TableReader}

import IndexedDump.{About, Progress, SmallestBlock}
import MadeItems.*
import MadeTables.{madeRun, wikidata}
import ZstdTesting.{zstd, zstdStream}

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
    to -> IndexedDump.make(
      from,
      to,
      merged,
      2,
      told,
      blockSize,
      NameHash.of,
      guarded,
      Long.MaxValue
    )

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
      index.titlesOf("ukwiki").get.size shouldBe 1
  }

  it should "do so for one that a block has twice" in {
    val first = item("Q2", pages = Map("ukwiki" -> "Перша"))
    val second = item("Q2", pages = Map("ukwiki" -> "Друга", "enwiki" -> "Second"))
    val labels = Vector("one", "two").map(label => property("P3", "string", Map("en" -> label)))
    temporary: root =>
      val (file, about) = make(write(root, dump(Vector(first, second) ++ labels)))
      about.blocks shouldBe 1
      about.entities shouldBe 2
      about.wikis shouldBe Vector("ukwiki")
      val index = DumpIndex.open(file)
      index.titlesOf("ukwiki").get.get(NameHash.of("Перша")).toVector shouldBe Vector(2)
      index.titlesOf("ukwiki").get.size shouldBe 1
      index.labels.size shouldBe 1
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

  it should "be whole when the file is cut after the closing bracket, also when made again" in {
    temporary: root =>
      val bytes = zstd(text) ++ zstd(Array.emptyByteArray).dropRight(2)
      val from = write(root, bytes, s"$Name.old.zst")
      ItemDump(from).fold(2)(0)((count, _) => count + 1, _ + _).isWhole shouldBe false
      val (file, about) = make(from)
      about.isWhole shouldBe true
      about.entities shouldBe 600
      val index = indexOf(file)
      again(file) shouldBe about
      indexOf(file) shouldBe index
      ItemDump(file).fold(2)(0)((count, _) => count + 1, _ + _).isWhole shouldBe true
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

  it should "have nothing left when the file cannot be opened" in {
    temporary: root =>
      val from = write(root, text)
      an[IOException] should be thrownBy make(from, guarded = _ => throw IOException("no file"))
      listed(root) shouldBe Set(Name)
  }

  it should "have nothing left after an interrupt at any block" in {
    // More pages of a wiki than wait in memory
    val many = dump((1 to 5000).toVector.map(n => item(s"Q$n", pages = Map("ukwiki" -> s"С $n"))))

    /** Interrupts its thread when it has written, or is about to write, the block `at`. */
    final class Interrupting(file: OutputStream, at: Int, before: Boolean)
        extends FilterOutputStream(file):
      private var written = 0 // scalafix:ok DisableSyntax.var
      override def write(bytes: Array[Byte]): Unit =
        written += 1
        if before && written == at then Thread.currentThread.interrupt()
        file.write(bytes)
        if !before && written == at then Thread.currentThread.interrupt()
    val blocks = temporary(root => DumpIndex.open(make(write(root, many)).head).about.blocks)
    blocks should be > 5
    for
      at <- 1 to blocks
      before <- Vector(true, false)
    do
      withClue(s"block $at, $before: "):
        temporary: root =>
          val from = write(root, many)
          an[InterruptedException] should be thrownBy
            make(from, guarded = Interrupting(_, at, before))
          Thread.interrupted() shouldBe false
          listed(root) shouldBe Set(Name)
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

  /** What the index of `file` has, by the names of its files. */
  private def indexOf(file: Path): Map[String, Vector[Byte]] =
    val folder = DumpIndex.folderOf(file)
    listed(folder).map(name => name -> Files.readAllBytes(folder.resolve(name)).toVector).toMap

  private def again(
      file: Path,
      merged: Option[TableReader] = None,
      told: Progress => Unit = _ => ()
  ): About = IndexedDump.index(file, merged, 2, told)

  "An index made again" should "be the one that was made with the dump" in {
    val long = item("Q700", Map("uk" -> noise(7, 200000)))
    val texts = Vector(
      "whole" -> text,
      "without the last line end" -> text.dropRight(1),
      "with long lines" -> dump(lines.take(50) ++ Vector(long) ++ lines.drop(50) :+ long),
      "cut in a line" -> text.dropRight(3000),
      "cut before its end" -> text.dropRight(2),
      "without entities" -> "[\n]\n".getBytes
    )
    for
      (what, bytes) <- texts
      blockSize <- Vector(SmallestBlock, 1 << 18, 1 << 20)
      knowsMerged <- Vector(true, false)
      if what != "without entities" || blockSize == SmallestBlock
    do
      withClue(s"$what, $blockSize, $knowsMerged: "):
        temporary: root =>
          val merged = Option.when(knowsMerged):
            madeRun(root.resolve("tables"), "www.wikidata", "wikidatawiki", wikidata)
          val (file, about) = make(write(root, bytes), merged, blockSize)
          val index = indexOf(file)
          val dumps = Files.readAllBytes(file).toVector
          // One block that is not full tells less of the size that was asked for
          val isTold = about.blocks > 2
          for lost <- Vector(true, false) do
            if lost then
              listed(DumpIndex.folderOf(file)).foreach: name =>
                Files.delete(DumpIndex.folderOf(file).resolve(name))
              Files.delete(DumpIndex.folderOf(file))
            val other = again(file, merged)
            other.copy(blockSize = blockSize) shouldBe about
            if isTold then indexOf(file) shouldBe index
            else indexOf(file) - "head.bin" shouldBe index - "head.bin"
            Files.readAllBytes(file).toVector shouldBe dumps
            listed(root) - "tables" shouldBe Set(Name, Packed, s"$Packed.index")
            DumpIndex.open(file).check()
  }

  it should "tell how large its blocks are, about, when that is no power of two" in {
    temporary: root =>
      val (file, _) = make(write(root, text), blockSize = 100000)
      again(file).blockSize should (be >= 100000 and be < 100000 + lines.map(_.length).max)
  }

  it should "take the place of one that is damaged or of another version, which says so" in {
    temporary: root =>
      val (file, about) = make(write(root, text))
      val folder = DumpIndex.folderOf(file)
      val index = indexOf(file)
      val damages = Vector[(String, () => Any)](
        "another version" -> (() =>
          Files.write(folder.resolve("head.bin"), flipped(index("head.bin").toArray, 3))
        ),
        "a cut head" -> (() =>
          Files.write(folder.resolve("head.bin"), index("head.bin").toArray.dropRight(1))
        ),
        "a cut part" -> (() => Files.write(folder.resolve("titles.bin"), Array[Byte](1))),
        "one of another dump" -> (() =>
          val other = Files.createDirectory(root.resolve("other"))
          val (theirs, _) = make(write(other, dump(lines.take(3))))
          indexOf(theirs).foreach: (name, bytes) =>
            Files.write(folder.resolve(name), bytes.toArray): Unit
        )
      )
      for (what, damage) <- damages do
        withClue(s"$what: "):
          damage(): Unit
          (the[DumpError.Damaged] thrownBy IndexedDump.open(file)).getMessage should
            (include("make the index again") or include("make it again"))
          again(file) shouldBe about
          indexOf(file) shouldBe index
      Files.delete(folder.resolve("head.bin"))
      Files.delete(folder.resolve("merged.bin"))
      a[DumpError.NoFile] should be thrownBy IndexedDump.open(file)
      again(file) shouldBe about
      indexOf(file) shouldBe index
  }

  it should "learn of the merged entities" in {
    temporary: root =>
      val merged = madeRun(root.resolve("tables"), "www.wikidata", "wikidatawiki", wikidata)
      val (file, about) = make(write(root, text))
      about.knowsMerged shouldBe false
      again(file, Some(merged)).knowsMerged shouldBe true
      a[DumpError] should be thrownBy
        DumpIndex.open(file.resolveSibling(Name)).check()
  }

  it should "tell how far it is" in {
    temporary: root =>
      val (file, _) = make(write(root, text))
      val told = Vector.newBuilder[Progress]
      again(file, told = told += _): Unit
      val size = Files.size(file)
      told.result() shouldBe Vector(Progress.Reading(size, size, 600), Progress.Indexing)
  }

  it should "leave what is open as it was" in {
    temporary: root =>
      val (file, _) = make(write(root, text))
      Using.resource(IndexedDump.open(file)): dump =>
        again(file): Unit
        dump.of("ukwiki").itemsWith("ukwiki", Vector("Сторінка 7")) shouldBe
          Map("Сторінка 7" -> Some(id("Q7")))
        dump.itemsOn("crhwiki").size shouldBe 84
        dump.check()
  }

  it should "not be made of a file that has no such blocks, and the old one stay" in {
    val halves = text.splitAt(text.length / 2)
    temporary: root =>
      val (file, _) = make(write(root, text))
      val index = indexOf(file)
      val packed = Files.readAllBytes(file)
      val lineBlocks = "[\n".getBytes.length + lines.head.length + 2
      val others = Vector(
        "frames that end in a line" -> (zstd(halves(0)) ++ zstd(halves(1))) -> "not blocks",
        "a frame that does not tell its length" -> zstdStream(text) -> "not blocks",
        "a frame to be passed over" ->
          (Array[Byte](0x50, 0x2a, 0x4d, 0x18, 1, 0, 0, 0, 7) ++ packed) -> "not blocks",
        "bzip2" -> bzip2(text) -> "not blocks",
        "no packing" -> text -> "not blocks",
        "nothing" -> Array.emptyByteArray -> "not a dump",
        "something after it" -> (packed ++ "more".getBytes) -> "",
        "another block after it" -> (packed ++ zstd(
          dump(lines.take(1)).drop(2)
        )) -> s"after the end of the dump, line ${text.count(_ == '\n') + 1}",
        "a cut block" -> packed.dropRight(5) -> "",
        "a changed byte" -> flipped(packed, 1000) -> "",
        "something else" -> zstd("one\ntwo\n".getBytes) -> "not a dump",
        "no first block" -> (zstd(text.drop(lineBlocks))) -> "not a dump"
      )
      for ((what, bytes), told) <- others do
        withClue(s"$what: "):
          Files.write(file, bytes): Unit
          val message = (the[DumpError.Damaged] thrownBy again(file)).getMessage
          message should include(Packed)
          message should include(told)
          indexOf(file) shouldBe index
          listed(root) shouldBe Set(Name, Packed, s"$Packed.index")
      Files.delete(file)
      a[DumpError.NoFile] should be thrownBy again(file)
      listed(root) shouldBe Set(Name, s"$Packed.index")
  }

  "Too little memory" should "be told before the dump is read" in {
    temporary: root =>
      val merged = madeRun(root.resolve("tables"), "www.wikidata", "wikidatawiki", wikidata)
      val from = write(root, text)
      val to = root.resolve(Packed)
      val told = Vector.newBuilder[Progress]
      // The tables have items and properties, all of low numbers: a page of numbers for each
      val least = 2 * (65536L * 4) * 5 / 4
      def made(heap: Long): About = IndexedDump.make(
        from,
        to,
        Some(merged),
        2,
        told += _,
        SmallestBlock,
        NameHash.of,
        identity,
        heap
      )
      val refused = the[IllegalStateException] thrownBy made(least - 1)
      refused.getMessage should include("-Xmx")
      told.result().collect { case step: Progress.Packing => step } shouldBe empty
      listed(root) shouldBe Set(Name, "tables")
      made(least).isWhole shouldBe true
      an[IllegalStateException] should be thrownBy
        IndexedDump.index(to, Some(merged), 2, _ => (), NameHash.of, least - 1)
      IndexedDump.index(to, Some(merged), 2, _ => (), NameHash.of, least).isWhole shouldBe true
  }

  "The titles that wait in a file" should "leave none when they are closed" in {
    temporary: root =>
      val titles = TitlesOfWikis(root.resolve("titles.raw"))
      listed(root) shouldBe Set("titles.raw")
      titles.close()
      titles.close()
      listed(root) shouldBe empty
  }

  "An index made again" should "not take the place of what is no index" in {
    temporary: root =>
      val (file, _) = make(write(root, text))
      val folder = DumpIndex.folderOf(file)
      Files.writeString(folder.resolve("mine.txt"), "mine"): Unit
      a[FileAlreadyExistsException] should be thrownBy again(file, told = _ => fail("it reads"))
      Files.readString(folder.resolve("mine.txt")) shouldBe "mine"
      Files.move(folder, root.resolve("away")): Unit
      Files.writeString(folder, "1\n2\n"): Unit
      a[FileAlreadyExistsException] should be thrownBy again(file, told = _ => fail("it reads"))
      Files.readString(folder) shouldBe "1\n2\n"
      listed(root) shouldBe Set(Name, Packed, s"$Packed.index", "away")
  }

  it should "not take the place of folders and links with the names of its files" in {
    temporary: root =>
      val (file, _) = make(write(root, text))
      val folder = DumpIndex.folderOf(file)
      val mine = Files.createDirectory(root.resolve("mine"))
      Files.writeString(mine.resolve("mine.txt"), "mine"): Unit
      val part = folder.resolve("labels.bin")
      val others = Vector[(String, () => Any)](
        "a folder" -> (() =>
          Files.createDirectory(part)
          Files.writeString(part.resolve("mine.txt"), "mine")
        ),
        "a link to a folder" -> (() => Files.createSymbolicLink(part, mine)),
        "a link to a file" -> (() => Files.createSymbolicLink(part, mine.resolve("mine.txt"))),
        "a link to nothing" -> (() => Files.createSymbolicLink(part, root.resolve("none")))
      )
      for (what, put) <- others do
        withClue(s"$what: "):
          Files.delete(part)
          put(): Unit
          a[FileAlreadyExistsException] should be thrownBy again(file)
          Files.exists(part, NOFOLLOW_LINKS) shouldBe true
          Files.readString(mine.resolve("mine.txt")) shouldBe "mine"
          if Files.isDirectory(part, NOFOLLOW_LINKS) then Files.delete(part.resolve("mine.txt"))
      Files.move(folder, root.resolve("away")): Unit
      Files.createSymbolicLink(folder, root.resolve("away")): Unit
      a[FileAlreadyExistsException] should be thrownBy again(file)
      Files.isSymbolicLink(folder) shouldBe true
      listed(root.resolve("away")) should have size 6
  }

  it should "not take the place of what came there while the dump was read" in {
    temporary: root =>
      val (file, _) = make(write(root, text))
      val folder = DumpIndex.folderOf(file)
      a[FileAlreadyExistsException] should be thrownBy again(
        file,
        told = told =>
          if told == Progress.Indexing then
            Files.writeString(folder.resolve("mine.txt"), "mine"): Unit
      )
      Files.readString(folder.resolve("mine.txt")) shouldBe "mine"
      listed(folder) should have size 7
      listed(root) shouldBe Set(Name, Packed, s"$Packed.index")
  }

  it should "be opened whole when it comes while the old one is opened" in {
    temporary: root =>
      val merged = madeRun(root.resolve("tables"), "www.wikidata", "wikidatawiki", wikidata)
      val (file, _) = make(write(root, text), Some(merged))
      val times = AtomicInteger()
      val index = DumpIndex.open(
        file,
        () => if times.incrementAndGet() == 1 then again(file): Unit
      )
      times.get shouldBe 2
      index.about.knowsMerged shouldBe false
      index.check()
  }

  "What a folder is made in" should "be removed without what its links lead to" in {
    temporary: root =>
      val mine = Files.createDirectory(root.resolve("mine"))
      Files.writeString(mine.resolve("mine.txt"), "mine"): Unit
      val partial = PartialFolder(root.resolve("target"))
      Files.createDirectory(partial.path.resolve("index")): Unit
      Files.createSymbolicLink(partial.path.resolve("index").resolve("link"), mine): Unit
      partial.close()
      listed(root) shouldBe Set("mine")
      Files.readString(mine.resolve("mine.txt")) shouldBe "mine"
  }

  "A packed dump" should "not get the name of one that another has made meanwhile" in {
    temporary: root =>
      val mine = Files.writeString(root.resolve("mine"), "mine")
      val target = Files.writeString(root.resolve("target"), "theirs")
      a[FileAlreadyExistsException] should be thrownBy PartialFolder.place(mine, target)
      Files.readString(target) shouldBe "theirs"
      Files.delete(target)
      PartialFolder.place(mine, target)
      Files.readString(target) shouldBe "mine"
  }

  "An index made again" should "leave the old one when it is interrupted" in {
    val stages = Vector[Progress => Boolean](_ == Progress.Indexing, _ != Progress.Indexing)
    for stage <- stages do
      temporary: root =>
        val (file, _) = make(write(root, text))
        val index = indexOf(file)
        an[InterruptedException] should be thrownBy
          again(file, told = told => if stage(told) then Thread.currentThread.interrupt())
        Thread.interrupted() shouldBe false
        indexOf(file) shouldBe index
        listed(root) shouldBe Set(Name, Packed, s"$Packed.index")
  }

  private def flipped(bytes: Array[Byte], at: Int): Array[Byte] =
    bytes.updated(at, (bytes(at) ^ 1).toByte)
