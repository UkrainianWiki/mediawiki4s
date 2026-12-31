package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.{IOException, RandomAccessFile}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.{ConcurrentLinkedQueue, CountDownLatch, TimeUnit}

import scala.jdk.CollectionConverters.*
import scala.util.{Random, Try, Using}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.DumpError
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.item.{EntityAnswer, EntitySource, Summary}
import ua.org.wikimedia.mediawiki4s.title.PageTitle

import IndexedDump.{Settings, SmallestBlock}
import MadeItems.*
import MadeTables.{madeRun, wikidata}

class IndexedDumpSpec extends AnyFlatSpec with Matchers:

  private val TimeoutSeconds = 30L
  private val Name = "wikidata-20260102-all.json"
  private val Wikis = Vector("ukwiki", "crhwiki")
  private val Languages = Vector("uk", "en")

  /** A title as a dump may write it and as a page asks for it. */
  private val Hard = """Кав'ярня «"А"» \ Б"""

  private val lines = Vector(
    item("Q2", Map("uk" -> "Зразок", "de" -> "Beispiel"), Map("ukwiki" -> "Зразок")),
    item("Q3", Map("en" -> "Example"), Map("ukwiki" -> Hard, "crhwiki" -> "Зразок")),
    item("Q5", Map("uk" -> "Нічий"), Map("enwiki" -> "Nobody's")),
    item("Q6", Map("uk" -> "Ціль")),
    item("Q7", Map("uk" -> "HALF")).replace("HALF", "\\ud83d!"),
    item("Q2147483647", Map("uk" -> "Останній"), Map("enwiki" -> "Last")),
    property("P31", "wikibase-item", Map("uk" -> "це", "de" -> "ist")),
    property("P5", "string", Map("en" -> "example of"))
  )

  private def ids(texts: String*): Vector[EntityId] = texts.toVector.map(id)
  private def idOf(line: String): EntityId = id(ujson.read(line)("id").str)

  private def withDump[A](
      bytes: Array[Byte] = dump(lines),
      knowsMerged: Boolean = true,
      settings: Settings = Settings(),
      hash: String => Long = NameHash.of,
      opened: Path => RandomAccessFile = file => RandomAccessFile(file.toFile, "r")
  )(test: (IndexedDump, Path) => A): A =
    temporary: root =>
      val from = Files.write(root.resolve(Name), bytes)
      val to = root.resolve(s"$Name.zst")
      val merged = Option.when(knowsMerged)(madeRun(root, "www.wikidata", "wikidatawiki", wikidata))
      IndexedDump.make(
        from,
        to,
        merged,
        2,
        _ => (),
        SmallestBlock,
        hash,
        identity,
        Long.MaxValue
      ): Unit
      Using.resource(IndexedDump.open(to, settings, hash, () => opened(to)))(test(_, root))

  /** A store of all that the dump has. */
  private def storeOf(root: Path, knowsMerged: Boolean): ItemStore =
    val used = Map("wbc_entity_usage" -> lines.map(line => s"'${idOf(line).value}'"))
    ItemExtract(
      ItemDump(root.resolve(Name)),
      Vector(
        madeRun(root, "uk.wikipedia", "ukwiki", used),
        madeRun(root, "crh.wikipedia", "crhwiki", used)
      ),
      Wikis,
      Option.when(knowsMerged)(madeRun(root, "www.wikidata", "wikidatawiki", wikidata))
    ).write(root.resolve("store"), Languages, 2, _ => ()): Unit
    ItemStore.open(root.resolve("store"))

  "A dump" should "answer every question as a store of the same dump does" in {
    val asked = lines.map(idOf) ++ ids("Q50", "Q51", "Q52", "P6", "Q80", "P10") ++
      ids("Q60", "Q61", "Q70", "Q71", "Q79", "Q81", "Q99", "Q1", "P8", "P9", "P11", "P2147483647")
    val titles = Vector("Зразок", Hard, "зразок", "Last", "Немає", "")
    val questions = Vector[EntitySource => Any](
      _.entities(asked),
      source => asked.map(one => source.entities(Vector(one))),
      _.itemsOf(titles.map(PageTitle(_))),
      _.itemsWith("ukwiki", titles),
      _.itemsWith("crhwiki", titles),
      _.properties(Vector("це", "ist", "немає", "Зразок"), "uk"),
      _.properties(Vector("example of", "це"), "en"),
      _.entities(Vector.empty)
    )
    val dumps = Vector(
      "whole" -> dump(lines),
      "cut" -> dump(lines).dropRight(2),
      "cut in a line" -> dump(lines).dropRight(100)
    )
    for
      (what, bytes) <- dumps
      knowsMerged <- Vector(true, false)
    do
      withDump(bytes, knowsMerged): (dump, root) =>
        Using.resource(storeOf(root, knowsMerged)): store =>
          for site <- Wikis do
            val (mine, stores) = (dump.of(site), store.of(site))
            for (question, number) <- questions.zipWithIndex do
              withClue(s"$what, $knowsMerged, $site, question $number: "):
                question(mine) shouldBe question(stores)
            withClue(s"$what, $knowsMerged, $site, names: "):
              mine.summaries(asked, Languages, Wikis) shouldBe
                stores.summaries(asked, Languages, Wikis)
  }

  it should "answer what a store before it does not know" in {
    withDump(): (whole, root) =>
      val uses = Map("wbc_entity_usage" -> Vector("'Q2'"))
      ItemExtract(
        ItemDump(root.resolve(Name)),
        Vector(madeRun(root, "uk.wikipedia", "ukwiki", uses)),
        Vector("ukwiki"),
        None
      ).write(root.resolve("small"), Languages, 1, _ => ()): Unit
      Using.resource(ItemStore.open(root.resolve("small"))): store =>
        val asked = lines.map(idOf) ++ ids("Q50", "Q60", "Q99", "P8")
        val both = store.of("ukwiki").orElse(whole.of("ukwiki"))
        store.of("ukwiki").entities(asked).size should be < whole.of("ukwiki").entities(asked).size
        both.entities(asked) shouldBe whole.of("ukwiki").entities(asked)
        both.summaries(asked, Languages, Wikis).keySet shouldBe
          whole.of("ukwiki").summaries(asked, Languages, Wikis).keySet
        both.itemsWith("enwiki", Vector("Last")) shouldBe Map("Last" -> Some(id("Q2147483647")))
  }

  it should "answer for every language and every wiki that it names" in {
    withDump(): (dump, _) =>
      dump.about.wikis shouldBe Vector("crhwiki", "enwiki", "ukwiki")
      val source = dump.of("enwiki")
      source.itemsOf(Vector(PageTitle("Last"), PageTitle("Зразок"))) shouldBe
        Map(PageTitle("Last") -> Some(id("Q2147483647")), PageTitle("Зразок") -> None)
      source.summaries(ids("Q2"), Vector("de"), Vector("ukwiki")) shouldBe Map(
        id("Q2") -> Summary(
          Map("de" -> "Beispiel"),
          Map("de" -> "Beispiel, made up"),
          Map("ukwiki" -> "Зразок"),
          None,
          isThere = true
        )
      )
      // What was kept of it is asked for again with another language
      source.summaries(ids("Q2"), Vector("uk"), Vector.empty)(id("Q2")).labels shouldBe
        Map("uk" -> "Зразок")
      source.properties(Vector("ist"), "de") shouldBe Map("ist" -> Some(id("P31")))
  }

  it should "know nothing of a wiki that it does not name" in {
    withDump(): (dump, _) =>
      an[IllegalArgumentException] should be thrownBy dump.of("dewiki")
      dump.of("ukwiki").itemsWith("dewiki", Vector("Last")) shouldBe Map.empty
      dump.itemsOn("dewiki").toVector shouldBe Vector.empty
  }

  it should "tell the items of a wiki" in {
    withDump(): (dump, _) =>
      dump.itemsOn("ukwiki").toSet shouldBe ids("Q2", "Q3").toSet
      dump.itemsOn("crhwiki").toVector shouldBe ids("Q3")
  }

  it should "find pages and labels when two have one hash" in {
    withDump(hash = _.length.toLong % 2): (dump, _) =>
      val source = dump.of("ukwiki")
      source.itemsWith("ukwiki", Vector("Зразок", Hard, "Немає", "")) shouldBe
        Map("Зразок" -> Some(id("Q2")), Hard -> Some(id("Q3")), "Немає" -> None, "" -> None)
      source.properties(Vector("це", "ist", "example of"), "uk") shouldBe
        Map("це" -> Some(id("P31")), "ist" -> None, "example of" -> None)
  }

  it should "be read by any other program as the dump that it is of" in {
    withDump(): (_, root) =>
      ItemDump(root.resolve(s"$Name.zst"))
        .fold(2)(Vector.empty[String])((all, line) => all :+ String(line.json, UTF_8), _ ++ _)
        .value shouldBe lines
  }

  it should "say so when it is closed" in {
    withDump(): (dump, _) =>
      val source = dump.of("ukwiki")
      source.entities(ids("Q2")) should have size 1
      dump.close()
      dump.close()
      for question <- Vector[() => Any](
          () => source.entities(ids("Q2")),
          () => source.entities(ids("Q1")),
          () => source.summaries(ids("Q2"), Languages, Wikis),
          () => source.itemsOf(Vector(PageTitle("Зразок"))),
          () => source.properties(Vector("це"), "uk"),
          () => dump.warm(ids("Q2")),
          () => dump.itemsOn("ukwiki"),
          () => dump.check()
        )
      do an[IllegalStateException] should be thrownBy question()
  }

  /** 400 entities in some ten blocks. */
  private val many = (1 to 400).toVector.map: number =>
    val noise = Random(number).alphanumeric.take(1500).mkString
    item(s"Q$number", Map("uk" -> s"Зразок $number", "xx" -> noise), Map("ukwiki" -> s"С $number"))

  /** Remembers where it is read. */
  private final class Watched(file: Path, places: ConcurrentLinkedQueue[Long])
      extends RandomAccessFile(file.toFile, "r"):
    override def seek(place: Long): Unit =
      places.add(place): Unit
      super.seek(place)

  /** `test` gets the dump of [[many]] and what gives the places read since it was last asked. */
  private def watched[A](settings: Settings)(test: (IndexedDump, () => Vector[Long]) => A): A =
    val places = ConcurrentLinkedQueue[Long]()
    withDump(dump(many), knowsMerged = false, settings, opened = Watched(_, places)): (dump, _) =>
      test(
        dump,
        () => Iterator.continually(Option(places.poll())).takeWhile(_.isDefined).flatten.toVector
      )

  /** The last block has the closing bracket alone. */
  private def blocksWithItems(dump: IndexedDump): Long = dump.about.blocks - 1L

  private val all = (1 to 400).toVector.map(number => id(s"Q$number"))

  "Items asked for together" should "unpack each block once, in the order of the file" in {
    watched(Settings(threads = 1)): (dump, read) =>
      val asked = Random(1).shuffle(all)
      dump.of("ukwiki").entities(asked) shouldBe
        all.zip(many.map(EntityAnswer.Found(_))).toMap
      val places = read()
      places should have size blocksWithItems(dump)
      places shouldBe places.sorted
  }

  they should "end at the next block when the thread is interrupted" in {
    val reads = AtomicInteger()
    final class Interrupting(file: Path) extends RandomAccessFile(file.toFile, "r"):
      override def seek(place: Long): Unit =
        if reads.incrementAndGet() == 3 then Thread.currentThread.interrupt()
        super.seek(place)
    withDump(dump(many), settings = Settings(threads = 1), opened = Interrupting(_)): (dump, _) =>
      an[InterruptedException] should be thrownBy dump.of("ukwiki").entities(all)
      reads.get shouldBe 3
      Thread.interrupted() shouldBe false
      dump.of("ukwiki").entities(all) should have size 400
  }

  they should "be the same on several threads" in {
    watched(Settings(threads = 3)): (dump, read) =>
      dump.of("ukwiki").entities(Random(1).shuffle(all)) shouldBe
        all.zip(many.map(EntityAnswer.Found(_))).toMap
      read().sorted.distinct should have size blocksWithItems(dump)
  }

  "What was read" should "stay in memory" in {
    watched(Settings()): (dump, read) =>
      val source = dump.of("ukwiki")
      for _ <- 1 to 3 do
        source.entities(ids("Q7"))(id("Q7")) shouldBe EntityAnswer.Found(many(6))
        source.summaries(ids("Q9"), Languages, Wikis)(id("Q9")).labels shouldBe
          Map("uk" -> "Зразок 9")
      read() should have size 2
      // Names come from the whole one that is there, and the item of a page is read whole at once
      source.summaries(ids("Q7"), Languages, Wikis) should have size 1
      source.itemsOf(Vector(PageTitle("С 300"))).values.toVector shouldBe Vector(Some(id("Q300")))
      source.entities(ids("Q300")) should have size 1
      read() should have size 1
  }

  it should "have the names in every language that was asked for" in {
    watched(Settings()): (dump, read) =>
      val source = dump.of("ukwiki")
      def labels(languages: String*): Set[String] =
        source.summaries(ids("Q7"), languages.toVector, Wikis)(id("Q7")).labels.keySet
      labels("uk") shouldBe Set("uk")
      labels("xx") should contain("xx")
      read() should have size 2
      labels("uk", "xx") shouldBe Set("uk", "xx")
      labels("uk") should contain("uk")
      read() shouldBe Vector.empty
  }

  it should "not when there is no room" in {
    watched(Settings(namesKept = 0, itemsKept = 0)): (dump, read) =>
      val source = dump.of("ukwiki")
      for _ <- 1 to 3 do
        source.entities(ids("Q7"))(id("Q7")) shouldBe EntityAnswer.Found(many(6))
        source.summaries(ids("Q7"), Languages, Wikis) should have size 1
      read() should have size 6
  }

  it should "make room for what is asked later, the least lately asked first" in {
    // Room for two
    watched(Settings(itemsKept = many(6).length * 5L / 2)): (dump, read) =>
      val source = dump.of("ukwiki")
      def reads(one: String): Int =
        source.entities(ids(one)): Unit
        read().size
      Vector("Q7", "Q8", "Q7", "Q9", "Q7", "Q8").map(reads) shouldBe Vector(1, 1, 0, 1, 0, 1)
  }

  it should "make room for names in the same way" in {
    // Room for the names of two, which take 200 bytes and 120 for a label and a description
    watched(Settings(namesKept = 1200, itemsKept = 0)): (dump, read) =>
      val source = dump.of("ukwiki")
      def reads(one: String): Int =
        source.summaries(ids(one), Vector("uk"), Vector.empty): Unit
        read().size
      Vector("Q7", "Q8", "Q7", "Q9", "Q7", "Q8").map(reads) shouldBe Vector(1, 1, 0, 1, 0, 1)
  }

  it should "not go for one that there is no room for at all" in {
    val large = item("Q401", Map("uk" -> "Великий", "xx" -> many.mkString.filter(_.isLetter)))
    val room = Settings(itemsKept = many(6).length * 5L / 2)
    val places = ConcurrentLinkedQueue[Long]()
    withDump(dump(many :+ large), settings = room, opened = Watched(_, places)): (dump, _) =>
      val source = dump.of("ukwiki")
      source.entities(ids("Q7")): Unit
      source.entities(ids("Q401"))(id("Q401")) shouldBe EntityAnswer.Found(large)
      source.entities(ids("Q7"))(id("Q7")) shouldBe EntityAnswer.Found(many(6))
      places should have size 2
  }

  "Warming" should "read what pages ask for, once for all of them" in {
    watched(Settings()): (dump, read) =>
      dump.warm(all ++ ids("Q401", "P7"), Languages, Vector("ukwiki"))
      read() should have size blocksWithItems(dump)
      val source = dump.of("ukwiki")
      for (one, number) <- all.zipWithIndex do
        source.summaries(Vector(one), Languages, Vector("ukwiki"))(one).labels shouldBe
          Map("uk" -> s"Зразок ${number + 1}")
        source.entities(Vector(one)) shouldBe Map(one -> EntityAnswer.Found(many(number)))
      read() shouldBe Vector.empty
      dump.warm(all, Languages, Vector("ukwiki"))
      read() shouldBe Vector.empty
  }

  it should "keep every name when no languages are told" in {
    watched(Settings(itemsKept = 0)): (dump, read) =>
      dump.warm(all.take(10))
      read(): Unit
      dump.of("ukwiki").summaries(all.take(10), Vector("xx"), Vector("dewiki")) should have size 10
      read() shouldBe Vector.empty
  }

  it should "keep all wikis when languages alone are told, and all languages when wikis are" in {
    watched(Settings(itemsKept = 0)): (dump, read) =>
      val source = dump.of("ukwiki")
      def reads(language: String, site: String): Int =
        source.summaries(ids("Q7"), Vector(language), Vector(site)): Unit
        read().size
      dump.warm(ids("Q7"), languages = Vector("uk"))
      read() should have size 1
      reads("uk", "ukwiki") shouldBe 0
      reads("uk", "dewiki") shouldBe 0
      reads("xx", "ukwiki") shouldBe 1
    watched(Settings(itemsKept = 0)): (dump, read) =>
      val source = dump.of("ukwiki")
      def reads(language: String, site: String): Int =
        source.summaries(ids("Q7"), Vector(language), Vector(site)): Unit
        read().size
      dump.warm(ids("Q7"), wikis = Vector("ukwiki"))
      read() should have size 1
      reads("uk", "ukwiki") shouldBe 0
      reads("xx", "ukwiki") shouldBe 0
      reads("uk", "dewiki") shouldBe 1
  }

  it should "read an item and a property of one block at once" in {
    val places = ConcurrentLinkedQueue[Long]()
    withDump(opened = Watched(_, places)): (dump, _) =>
      dump.warm(ids("Q2", "P31", "P5"), Languages, Wikis)
      places should have size 1
      dump.of("ukwiki").entities(ids("Q2", "P31", "P5")) should have size 3
      places should have size 1
  }

  it should "read what a merged item leads to" in {
    val places = ConcurrentLinkedQueue[Long]()
    withDump(opened = Watched(_, places)): (dump, _) =>
      dump.warm(ids("Q50"), Languages, Wikis)
      places should have size 1
      val source = dump.of("ukwiki")
      source.summaries(ids("Q50"), Languages, Wikis)(id("Q50")).mergedInto shouldBe Some(id("Q2"))
      source.entities(ids("Q50", "Q2")) should have size 2
      places should have size 1
  }

  it should "come to its end with more than there is room for, and the answers be right" in {
    watched(Settings(namesKept = 5000, itemsKept = 5000)): (dump, _) =>
      dump.warm(all)
      val source = dump.of("ukwiki")
      source.entities(all) shouldBe all.zip(many.map(EntityAnswer.Found(_))).toMap
      source.summaries(all, Languages, Wikis).view.mapValues(_.labels("uk")).toMap shouldBe
        all.zipWithIndex.map((one, number) => one -> s"Зразок ${number + 1}").toMap
  }

  "A damaged block" should "be told, and the others be read" in {
    withDump(dump(many)): (dump, root) =>
      val file = root.resolve(s"$Name.zst")
      val bytes = Files.readAllBytes(file)
      Files.write(file, bytes.updated(1000, (bytes(1000) ^ 1).toByte)): Unit
      val source = dump.of("ukwiki")
      val outcomes = all.map(one => Try(source.entities(Vector(one))))
      outcomes.head.failed.get shouldBe a[DumpError.Damaged]
      outcomes.last.get shouldBe Map(all.last -> EntityAnswer.Found(many.last))
      a[DumpError.Damaged] should be thrownBy source.entities(all)
      source.entities(all.takeRight(3)) should have size 3
  }

  "Damage in the index" should "be told by whatever is asked, at each step" in {
    withDump(dump(many), knowsMerged = false): (_, root) =>
      val file = root.resolve(s"$Name.zst")
      val titles = DumpIndex.folderOf(file).resolve("titles.bin")
      val bytes = Files.readAllBytes(titles)
      def broken(last: Int): Unit =
        Files.write(titles, bytes.dropRight(last) ++ Array.fill(last)(0.toByte)): Unit
      broken(4)
      Using.resource(IndexedDump.open(file)): dump =>
        val items = dump.itemsOn("ukwiki")
        for _ <- 2 to 400 do items.next(): Unit
        a[DumpError.Damaged] should be thrownBy items.next()
      broken(bytes.length)
      Using.resource(IndexedDump.open(file)): dump =>
        a[DumpError.Damaged] should be thrownBy dump.itemsOn("ukwiki").toVector
  }

  private def entity(number: Int): ReadEntity =
    val bytes = many(number - 1).getBytes(UTF_8)
    ReadEntity(ItemLine.of(bytes, 0, bytes.length).get)

  /** Asks for the first item on `count` threads, whose first read is `first` once all the others
    * wait for it, and gives how often it was read and what each thread got.
    */
  private def atOnce(count: Int)(first: () => Unit): (Int, Vector[Either[Throwable, String]]) =
    val reads = AtomicInteger()
    val reading = CountDownLatch(1)
    val go = CountDownLatch(1)
    val items = KeptItems(
      1 << 20,
      1 << 20,
      (codes, use) =>
        if reads.incrementAndGet() == 1 then
          reading.countDown()
          if !go.await(TimeoutSeconds, TimeUnit.SECONDS) then fail("the test waited too long")
          first()
        codes.foreach(code => use(code, entity(code)))
    )
    val got = ConcurrentLinkedQueue[Either[Throwable, String]]()
    def start(): Thread = Thread.ofPlatform.start: () =>
      val one =
        try Right(String(items.whole(Vector(1))(1).json, UTF_8))
        catch case e: Throwable => Left(e)
      got.add(one): Unit
    val one = start()
    reading.await(TimeoutSeconds, TimeUnit.SECONDS) shouldBe true
    val others = Vector.fill(count - 1)(start())
    val until = System.nanoTime + TimeUnit.SECONDS.toNanos(TimeoutSeconds)
    // Each waits for the first, or has read by itself, which the count then tells
    while others.exists(thread => thread.isAlive && thread.getState != Thread.State.WAITING) &&
      System.nanoTime < until
    do Thread.onSpinWait()
    go.countDown()
    val threads = one +: others
    val end = System.nanoTime + TimeUnit.SECONDS.toNanos(TimeoutSeconds)
    threads.foreach(_.join(Duration.ofNanos((end - System.nanoTime).max(1))))
    // One that waits for ever would keep the tests from their end
    threads.foreach(_.interrupt())
    (reads.get, got.asScala.toVector)

  "An item" should "be read once when a hundred threads ask for it at once" in {
    val (reads, got) = atOnce(100)(() => ())
    reads shouldBe 1
    got shouldBe Vector.fill(100)(Right(many.head))
  }

  it should "be read by the others when the first of them fails" in {
    val failures = Vector(IOException("mine"), InterruptedException("mine"))
    for failure <- failures do
      val (reads, got) = atOnce(20)(() => throw failure)
      reads should be >= 2
      val (failed, read) = got.partition(_.isLeft)
      failed shouldBe Vector(Left(failure))
      read shouldBe Vector.fill(19)(Right(many.head))
  }

  "Many threads" should "get what they ask for, with little room" in {
    val opened: Path => RandomAccessFile = file => RandomAccessFile(file.toFile, "r")
    withDump(dump(many), settings = Settings(20000, 20000, 2), opened = opened): (dump, _) =>
      val source = dump.of("ukwiki")
      val failures = ConcurrentLinkedQueue[Throwable]()
      val threads = (1 to 6).map: thread =>
        Thread.ofPlatform.start: () =>
          val random = Random(thread)
          try
            for _ <- 1 to 100 do
              val asked = Vector.fill(5)(random.nextInt(400))
              source.entities(asked.map(all)) shouldBe
                asked.map(at => all(at) -> EntityAnswer.Found(many(at))).toMap
              source
                .summaries(asked.map(all), Vector("uk"), Vector.empty)
                .map((one, names) => one -> names.labels("uk")) shouldBe
                asked.map(at => all(at) -> s"Зразок ${at + 1}").toMap
          catch case e: Throwable => failures.add(e): Unit
      threads.foreach(_.join(TimeUnit.SECONDS.toMillis(TimeoutSeconds * 4)))
      val left = threads.filter(_.isAlive)
      left.foreach(_.interrupt())
      left.foreach(_.join(TimeUnit.SECONDS.toMillis(TimeoutSeconds)))
      left shouldBe empty
      failures.asScala.toVector shouldBe Vector.empty
  }
