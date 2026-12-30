package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.{FilterOutputStream, IOException, OutputStream, RandomAccessFile}
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{FileAlreadyExistsException, FileSystemException, Files, Path}
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.{Callable, CountDownLatch, CyclicBarrier, Executors, TimeUnit}

import scala.jdk.CollectionConverters.*
import scala.util.{Random, Using}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.DumpError
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.item.{EntityAnswer, EntitySource, Summary}
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.wikidata.EntityTexts

import MadeItems.*

class ItemStoreSpec extends AnyFlatSpec with Matchers:

  private val TimeoutSeconds = 30L
  private val Day = LocalDate.of(2026, 1, 2)
  private val Wikis = Vector("ukwiki", "crhwiki")
  private val Languages = Vector("uk", "en")

  /** A title as a dump may write it and as a page asks for it. */
  private val Hard = """Кав'ярня «"А"» \ Б"""

  private val taken = Vector(
    item("Q2", Map("uk" -> "Зразок", "de" -> "Beispiel"), Map("ukwiki" -> "Зразок")),
    item("Q3", Map("en" -> "Example"), Map("ukwiki" -> Hard, "crhwiki" -> "Зразок")),
    item("Q2147483647", Map("uk" -> "Останній"), Map("enwiki" -> "Last")),
    property("P31", "wikibase-item", Map("uk" -> "це", "de" -> "ist")),
    property("P5", "string", Map("en" -> "example of"))
  )

  /** In the dump and not in the store. */
  private val passedOver = Vector("Q100", "Q101").map(id)

  private val merged = Map("Q50" -> "Q2", "Q51" -> "Q50", "Q52" -> "Q100", "Q53" -> "Q9")

  /** What a made-up dump and its tables tell beside the items. */
  private final case class Told(
      isWhole: Boolean = true,
      knowsMerged: Boolean = true,
      merged: Map[String, String] = merged,
      unsettled: Vector[String] = Vector("Q60")
  )

  private def write(
      folder: Path,
      told: Told = Told(),
      items: Vector[String] = taken,
      hash: String => Long = NameHash.of
  ): ItemStore.About =
    Using.resource(ItemStoreWriter(folder, Day, Wikis, Languages, hash)): writer =>
      items.foreach(text => writer.add(idOf(text), text.getBytes(UTF_8)))
      val numbers = EntityNumbers()
      (items.map(idOf) ++ passedOver).foreach(numbers.add(_): Unit)
      writer.finish(
        ItemStoreWriter.Told(
          entities = items.size.toLong + passedOver.size,
          isWhole = told.isWhole,
          knowsMerged = told.knowsMerged,
          numbers = numbers,
          merged = EntityPairs.of(told.merged.toVector.map((from, to) => id(from) -> id(to))),
          last = LastNumbers(200, 40),
          unsettled = told.unsettled.map(text => EntityCode.of(id(text))).toArray
        )
      )

  private def idOf(text: String): EntityId = id(ujson.read(text)("id").str)

  private def withStore[A](
      told: Told = Told(),
      items: Vector[String] = taken,
      hash: String => Long = NameHash.of
  )(test: ItemStore => A): A =
    temporary: root =>
      val folder = root.resolve("store")
      write(folder, told, items, hash): Unit
      Using.resource(ItemStore.open(folder, hash))(test)

  private def ids(texts: String*): Vector[EntityId] = texts.toVector.map(id)

  "A store" should "answer as a map of the same entities does" in {
    val redirects = merged.map((from, to) => s"""{"id":"$from","redirect":"$to"}""")
    withStore(): store =>
      for site <- Wikis do
        val all = EntityTexts.of(taken ++ redirects, site)
        val kept = store.of(site)
        val titles = Vector("Зразок", Hard, "зразок", "Last", "Немає")
        val questions = Vector[EntitySource => Any](
          _.entities(ids("Q2", "Q3", "Q2147483647", "P31", "P5")),
          _.entities(ids("Q50", "Q51", "Q52", "Q9", "P9")),
          _.itemsOf(titles.map(PageTitle(_))),
          _.itemsWith("ukwiki", titles),
          _.itemsWith("crhwiki", titles),
          _.properties(Vector("це", "ist", "немає", "Зразок"), "uk"),
          _.properties(Vector("це", "ist"), "de"),
          _.properties(Vector("example of", "це"), "en")
        )
        for (question, number) <- questions.zipWithIndex do
          withClue(s"$site, question $number: "):
            question(kept) shouldBe question(all)
  }

  it should "tell what it is of" in {
    withStore()(_.about shouldBe ItemStore.About(Day, Wikis, Languages, 7, 5, 1, true, true))
    withStore(Told(isWhole = false, knowsMerged = false, unsettled = Vector.empty)):
      _.about shouldBe ItemStore.About(Day, Wikis, Languages, 7, 5, 0, false, false)
  }

  it should "leave out what the dump has and it has not, and what nothing tells" in {
    withStore(): store =>
      val source = store.of("ukwiki")
      source.entities(ids("Q100", "Q60", "Q9")) shouldBe Map(id("Q9") -> EntityAnswer.Missing)
      source.summaries(ids("Q100", "Q60", "Q9"), Languages, Wikis) shouldBe
        Map(id("Q9") -> Summary.Missing)
  }

  it should "leave out what may be newer than Wikidata's tables" in {
    withStore(): store =>
      val source = store.of("ukwiki")
      source.entities(ids("Q200", "Q201", "P40", "P41")) shouldBe
        ids("Q200", "P40").map(_ -> EntityAnswer.Missing).toMap
      source.summaries(ids("Q200", "Q201", "P40", "P41"), Languages, Wikis) shouldBe
        ids("Q200", "P40").map(_ -> Summary.Missing).toMap
  }

  it should "leave out every number that it lacks when it is of a part, or knows no merged ones" in {
    val merging = Map(id("Q50") -> EntityAnswer.Redirect(id("Q2")))
    withStore(Told(isWhole = false)): store =>
      val source = store.of("ukwiki")
      source.entities(ids("Q9", "Q50")) shouldBe merging
      source.summaries(ids("Q9"), Languages, Wikis) shouldBe Map.empty
      source.itemsOf(Vector(PageTitle("Немає"), PageTitle("Зразок"))) shouldBe
        Map(PageTitle("Зразок") -> Some(id("Q2")))
      source.itemsWith("crhwiki", Vector("Немає")) shouldBe Map.empty
      source.properties(Vector("немає", "це"), "uk") shouldBe Map("це" -> Some(id("P31")))
    withStore(Told(knowsMerged = false, merged = Map.empty)): store =>
      val source = store.of("ukwiki")
      source.entities(ids("Q9", "Q50")) shouldBe Map.empty
      // Every page and property of the dump is known all the same
      source.itemsOf(Vector(PageTitle("Немає"))) shouldBe Map(PageTitle("Немає") -> None)
      source.properties(Vector("немає"), "uk") shouldBe Map("немає" -> None)
  }

  it should "take the dump's word before that of the tables" in {
    withStore(Told(merged = Map("Q3" -> "Q2", "Q100" -> "Q2"))): store =>
      val source = store.of("ukwiki")
      source.entities(ids("Q3", "Q100")) shouldBe Map(id("Q3") -> EntityAnswer.Found(taken(1)))
      source.summaries(ids("Q3"), Languages, Wikis)(id("Q3")).mergedInto shouldBe None
  }

  private val second = Summary(
    Map("uk" -> "Зразок"),
    Map("uk" -> "Зразок, made up"),
    Map("ukwiki" -> "Зразок"),
    None,
    isThere = true
  )

  "Its summaries" should "have the chosen languages and the store's wikis" in {
    withStore(): store =>
      store
        .of("crhwiki")
        .summaries(ids("Q2", "Q2147483647", "P5"), Vector("en"), Vector.empty) shouldBe
        Map(
          id("Q2") -> second,
          id("Q2147483647") -> Summary(
            Map("uk" -> "Останній"),
            Map("uk" -> "Останній, made up"),
            Map.empty,
            None,
            isThere = true
          ),
          id("P5") -> Summary(
            Map("en" -> "example of"),
            Map("en" -> "example of, made up"),
            Map.empty,
            None,
            isThere = true
          )
        )
  }

  it should "be of what a merged item leads to" in {
    withStore(): store =>
      store.of("ukwiki").summaries(ids("Q50", "Q51", "Q52", "Q53"), Languages, Wikis) shouldBe Map(
        id("Q50") -> second.copy(mergedInto = Some(id("Q2"))),
        id("Q51") -> Summary.Missing.copy(mergedInto = Some(id("Q50"))),
        // Q52 leads to one that is not in the store
        id("Q53") -> Summary.Missing.copy(mergedInto = Some(id("Q9")))
      )
  }

  it should "be left out for another language or wiki, so that the item is read whole" in {
    withStore(): store =>
      val source = store.of("ukwiki")
      source.summaries(ids("Q2"), Vector("uk", "de"), Vector.empty) shouldBe Map.empty
      source.summaries(ids("Q2"), Vector("uk"), Vector("enwiki")) shouldBe Map.empty
  }

  "Its pages" should "be found when two titles have one hash" in {
    withStore(hash = _.length % 2): store =>
      val source = store.of("ukwiki")
      source.itemsWith("ukwiki", Vector("Зразок", Hard, "Немає", "")) shouldBe
        Map("Зразок" -> Some(id("Q2")), Hard -> Some(id("Q3")), "Немає" -> None, "" -> None)
      source.properties(Vector("це", "ist", "example of"), "uk") shouldBe
        Map("це" -> Some(id("P31")), "ist" -> None, "example of" -> None)
  }

  it should "be left out for a wiki that the store is not for" in {
    withStore(): store =>
      store.of("ukwiki").itemsWith("enwiki", Vector("Last")) shouldBe Map.empty
      an[IllegalArgumentException] should be thrownBy store.of("enwiki")
  }

  "An item" should "stay whole however long it is, and be kept once" in {
    val long = item("Q7", Map("en" -> Random(1).alphanumeric.take(5000000).mkString))
    withStore(items = Vector(long, taken.head, long)): store =>
      store.of("ukwiki").entities(ids("Q7", "Q2")) shouldBe Map(
        id("Q7") -> EntityAnswer.Found(long),
        id("Q2") -> EntityAnswer.Found(taken.head)
      )
      store.about.kept shouldBe 2
  }

  it should "keep half of a character in its names" in {
    // As it stands in the dump, where it is written with a code
    val half = item("Q2", Map("uk" -> "HALF")).replace("HALF", "\\ud83d!")
    withStore(items = Vector(half)): store =>
      val source = store.of("ukwiki")
      source.entities(ids("Q2")) shouldBe Map(id("Q2") -> EntityAnswer.Found(half))
      source.summaries(ids("Q2"), Languages, Wikis)(id("Q2")).labels shouldBe
        Map("uk" -> "\ud83d!")
  }

  "Many threads" should "write and read one store" in {
    val many = (1 to 2000).toVector.map: number =>
      item(s"Q$number", Map("uk" -> s"Зразок $number"), Map("ukwiki" -> s"Сторінка $number"))
    temporary: root =>
      val folder = root.resolve("store")
      Using.resource(ItemStoreWriter(folder, Day, Wikis, Languages)): writer =>
        val numbers = EntityNumbers()
        onThreads: thread =>
          for text <- many.indices.filter(_ % Threads == thread).map(many) do
            writer.add(idOf(text), text.getBytes(UTF_8))
            numbers.add(idOf(text)): Unit
        writer.finish(
          ItemStoreWriter.Told(
            2000,
            true,
            true,
            numbers,
            EntityPairs.Empty,
            LastNumbers.None,
            Array.empty[Int]
          )
        )
      Using.resource(ItemStore.open(folder)): store =>
        val source = store.of("ukwiki")
        onThreads: thread =>
          for number <- (1 to 2000).map(at => (at * 7 + thread * 251) % 2000 + 1) do
            val one = id(s"Q$number")
            source.entities(Vector(one)) shouldBe
              Map(one -> EntityAnswer.Found(many(number - 1)))
            source.itemsWith("ukwiki", Vector(s"Сторінка $number")).values.toVector shouldBe
              Vector(Some(one))
  }

  it should "not wait for one another: all are inside the reading of an item at once" in {
    withStore(): store =>
      val barrier = CyclicBarrier(Threads)
      onThreads: _ =>
        store.reading(id("Q2")): bytes =>
          barrier.await(TimeoutSeconds, TimeUnit.SECONDS): Unit
          String(bytes, UTF_8) shouldBe taken.head
  }

  it should "go on when one of them is interrupted" in {
    withStore(): store =>
      val source = store.of("ukwiki")
      val thread = Thread.ofPlatform.start: () =>
        Thread.currentThread.interrupt()
        source.entities(ids("Q2")): Unit
      thread.join(TimeUnit.SECONDS.toMillis(TimeoutSeconds))
      source.entities(ids("Q2")) shouldBe Map(id("Q2") -> EntityAnswer.Found(taken.head))
  }

  private val Threads = 8

  /** Runs `work` on eight threads and fails with the first that failed. */
  private def onThreads(work: Int => Unit): Unit =
    Using.resource(Executors.newFixedThreadPool(Threads)): pool =>
      val all = (0 until Threads).map(number => (() => work(number)): Callable[Unit])
      pool.invokeAll(all.asJava).asScala.foreach(_.get())

  "A folder" should "be left as it was when the writing does not come to its end" in {
    temporary: root =>
      val folder = root.resolve("deep").resolve("store")
      Using.resource(ItemStoreWriter(folder, Day, Wikis, Languages)): writer =>
        writer.add(id("Q2"), taken.head.getBytes(UTF_8))
      listed(folder.getParent) shouldBe Vector.empty
      a[DumpError.NoFile] should be thrownBy ItemStore.open(folder)
  }

  it should "have the rights of any other" in {
    temporary: root =>
      val folder = root.resolve("store")
      write(folder): Unit
      val other = Files.createDirectory(root.resolve("other"))
      assume(Files.getFileStore(root).supportsFileAttributeView("posix"))
      Files.getPosixFilePermissions(folder) shouldBe Files.getPosixFilePermissions(other)
  }

  it should "not be written over" in {
    temporary: root =>
      val folder = root.resolve("store")
      write(folder): Unit
      a[FileAlreadyExistsException] should be thrownBy write(folder, items = Vector.empty)
      Using.resource(ItemStore.open(folder))(_.about.kept shouldBe 5)
      listed(root) shouldBe Vector("store")
  }

  it should "not be there when the disk is full, and the file be told" in {

    /** A disk of 20,000 bytes. */
    final class Full(file: OutputStream) extends FilterOutputStream(file):
      private val left = AtomicLong(20000)
      override def write(bytes: Array[Byte], from: Int, length: Int): Unit =
        if left.addAndGet(-length) < 0 then throw IOException("No space left on device")
        super.write(bytes, from, length)
    val long = item("Q7", Map("en" -> Random(1).alphanumeric.take(3000000).mkString))
    temporary: root =>
      val folder = root.resolve("store")
      val failure = the[FileSystemException] thrownBy:
        Using.resource(
          ItemStoreWriter(folder, Day, Wikis, Languages, NameHash.of, Full(_))
        ): writer =>
          writer.add(id("Q7"), long.getBytes(UTF_8))
          writer.finish(
            ItemStoreWriter.Told(
              1,
              true,
              true,
              EntityNumbers(),
              EntityPairs.Empty,
              LastNumbers.None,
              Array.empty[Int]
            )
          )
      failure.getMessage should include("items.bin")
      failure.getMessage should include("No space left on device")
      listed(root) shouldBe Vector.empty
  }

  private def listed(folder: Path): Vector[String] =
    Using.resource(Files.list(folder))(_.iterator.asScala.map(_.getFileName.toString).toVector)

  "A damaged store" should "be told by the name of its file" in {
    temporary: root =>
      val whole = root.resolve("store")
      write(whole): Unit
      val index = Files.readAllBytes(whole.resolve("index.bin"))
      val items = Files.readAllBytes(whole.resolve("items.bin"))
      def copy(index: Array[Byte], items: Array[Byte]): Path =
        val folder = Files.createTempDirectory(root, "copy")
        Files.write(folder.resolve("index.bin"), index): Unit
        Files.write(folder.resolve("items.bin"), items): Unit
        folder
      def failure(folder: Path): String =
        (the[DumpError.Damaged] thrownBy ItemStore.open(folder)).getMessage

      for cut <- Vector(0, 3, 4, 40, index.length / 2, index.length - 1) do
        withClue(s"the index cut at $cut: "):
          failure(copy(index.take(cut), items)) should include("index.bin")
      for at <- (0 until 100) ++ (100 until index.length by 7) do
        withClue(s"a flipped bit at $at: "):
          failure(copy(flipped(index, at), items)) should include("index.bin")
      failure(copy(index :+ 0.toByte, items)) should include("index.bin")
      failure(copy(flipped(index, 3), items)) should include("another version")
      failure(copy(index, items.dropRight(1))) should include("items.bin")
      failure(copy(index, items :+ 0.toByte)) should include("items.bin")

      // Whatever byte of an item is another one, nobody gets another item
      val every = taken.map(idOf)
      val told = items.indices.count: at =>
        Using.resource(ItemStore.open(copy(index, flipped(items, at)))): store =>
          val source = store.of("ukwiki")
          val failed = every.count: one =>
            try
              source.entities(Vector(one)) shouldBe
                Map(one -> EntityAnswer.Found(taken(every.indexOf(one))))
              source.summaries(Vector(one), Languages, Wikis) should have size 1
              false
            catch
              case e: DumpError.Damaged =>
                e.getMessage should include("items.bin")
                true
          withClue(s"at $at: ")(failed should be <= 1)
          failed == 1
      // Some bits mean nothing: they fill up the last byte of what is packed
      told should be > items.length * 9 / 10

      for name <- Vector("index.bin", "items.bin") do
        val folder = copy(index, items)
        Files.delete(folder.resolve(name))
        (the[DumpError.NoFile] thrownBy ItemStore.open(folder)).getMessage should include(name)
  }

  it should "be told by lengths that cannot be, and take no memory for them" in {
    temporary: root =>
      val folder = root.resolve("store")
      write(folder, items = taken.take(1)): Unit
      val file = folder.resolve("items.bin")
      val items = Files.readAllBytes(file)
      val most = Int.MaxValue
      for (names, json) <- Vector((most, most), (100, most), (most, 100), (-1, 100), (100, -1)) do
        val other = items.clone()
        ByteBuffer.wrap(other).putInt(Integer.BYTES, names).putInt(2 * Integer.BYTES, json): Unit
        Files.write(file, other): Unit
        Using.resource(ItemStore.open(folder)): store =>
          val source = store.of("ukwiki")
          withClue(s"$names and $json: "):
            a[DumpError.Damaged] should be thrownBy source.entities(ids("Q2"))
            a[DumpError.Damaged] should be thrownBy
              source.summaries(ids("Q2"), Languages, Wikis)
  }

  private def flipped(bytes: Array[Byte], at: Int): Array[Byte] =
    bytes.updated(at, (bytes(at) ^ 1).toByte)

  "A file" should "be closed after a read during which the store was closed" in {
    temporary: root =>
      val folder = root.resolve("store")
      write(folder): Unit
      val file = folder.resolve("items.bin")
      val reading = CountDownLatch(1)
      val go = CountDownLatch(1)

      /** Waits in its first read. */
      final class Slow extends RandomAccessFile(file.toFile, "r"):
        override def read(bytes: Array[Byte], from: Int, length: Int): Int =
          reading.countDown()
          go.await(TimeoutSeconds, TimeUnit.SECONDS): Unit
          super.read(bytes, from, length)
      Using.resource(Slow()): slow =>
        val items = ItemsFile(file, () => slow)
        val reader = Thread.ofPlatform.start(() => items.json(0, 2): Unit)
        reading.await(TimeoutSeconds, TimeUnit.SECONDS) shouldBe true
        items.close()
        slow.getChannel.isOpen shouldBe true
        go.countDown()
        reader.join(TimeUnit.SECONDS.toMillis(TimeoutSeconds))
        slow.getChannel.isOpen shouldBe false
  }

  "A closed store" should "say so" in {
    temporary: root =>
      val folder = root.resolve("store")
      write(folder): Unit
      val store = ItemStore.open(folder)
      store.close()
      store.close()
      an[IllegalStateException] should be thrownBy store.of("ukwiki").entities(ids("Q2"))
  }
