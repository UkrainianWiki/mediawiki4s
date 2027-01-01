package ua.org.wikimedia.mediawiki4s.dumps.pages

import java.io.{ByteArrayInputStream, IOException, InputStream, SequenceInputStream}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}
import java.util.concurrent.{ConcurrentHashMap, CountDownLatch, TimeUnit}

import scala.jdk.CollectionConverters.*
import scala.util.{Random, Try}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.UriContext

import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.dumps.{DumpError, DumpSource}
import ua.org.wikimedia.mediawiki4s.id.PageId

class PageDumpsSpec extends AnyFlatSpec with Matchers:
  import ContentSite.{Made, Wiki, folder, listing, names, placeOf, put, sha256, sums, sumsOf}

  private val TimeoutSeconds = 30L

  private val XX = "xx.wikipedia"
  private val October = "2026-10-01"
  private val November = "2026-11-01"
  private val December = "2026-12-01"
  private val Newest = LocalDate.parse(December)

  /** Text that compresses badly, so that a file has several blocks. */
  private def madeUpText(id: Long): String =
    Random(id).alphanumeric.take(12000).mkString.grouped(60).mkString("\n")

  private def made(first: Int, last: Int): Made =
    val pages =
      Vector.range(first, last + 1).map(id => MadeExport.page(id, s"Example $id", madeUpText(id)))
    Made(s"xxwiki-$December-p${first}p$last.xml.bz2", MadeExport(pages).bzip2)

  // In the site's order, by name, the second comes first.
  private lazy val low = made(2, 30)
  private lazy val high = made(100, 130)
  private val lowIds = Vector.range(2L, 31L)
  private val ids = lowIds ++ Vector.range(100L, 131L)

  /** A file with other bytes and the same pages: a line end more, packed after its end. */
  private def otherOf(file: Made): Made =
    file.copy(bytes = file.bytes ++ MadeExport.bzip2("\n".getBytes(UTF_8)))

  private def site(files: Made*): ContentSite =
    val site = ContentSite()
    site.list(December)
    site.publish(December, files*)
    site

  private def both: ContentSite = site(high, low)

  private def fileOf(made: Made, first: Long, last: Long): ContentFile =
    ContentFile(
      made.name,
      PageId(first),
      PageId(last),
      made.bytes.length.toLong,
      sha256(made.bytes)
    )

  /** The pages given, and how the read ended. */
  private def read(pages: Pages): (Vector[Long], Either[Throwable, Long]) =
    val found = Vector.newBuilder[Long]
    val end =
      try Right(pages.foreach(page => found += page.id.value))
      catch case e: Throwable => Left(e)
    (found.result(), end)

  private def foldedIds(pages: Pages, threads: Int): Vector[Long] =
    pages.fold(threads)(Vector.empty[Long])(_ :+ _.id.value, _ ++ _)

  private def assertWhole(pages: Pages) = read(pages) shouldBe (ids, Right(60L))

  private def folderOf(root: Path): PageDumps =
    PageDumps(ContentSite().http, DumpSource.folder(root))

  private def verifying(root: Path): PageDumps =
    PageDumps(ContentSite().http, DumpSource.Folder(root, true))

  private def fill(root: Path, files: Made*): Unit =
    put(root, December, "SHA256SUMS", sumsOf(files*)): Unit
    files.foreach(file => put(root, December, file.name, file.bytes))

  private def noFile(asked: => Any): String = (the[DumpError.NoFile] thrownBy asked).path

  "PageDumps" should "give the days of a wiki's runs, the newest first" in {
    val some = ContentSite()
    some.list(October, December, "2026-13-01", "latest", November)
    some.streamed.runs(XX).map(_.toString) shouldBe Vector(December, November, October)
    some.requests shouldBe Vector(Wiki)
  }

  it should "pass over a run that is not finished for the newest, and tell it when it is asked for" in {
    val some = site(high, low)
    some.list(December, "2027-01-01")
    some.streamed.latest(XX).date shouldBe Newest
    some.requests shouldBe
      Vector(Wiki, sums("2027-01-01"), sums(December), folder(December))
    noFile(some.streamed.run(XX, LocalDate.of(2027, 1, 1))) shouldBe sums("2027-01-01")
  }

  it should "name a wiki without content files, and ask for nothing else" in {
    val place = Wiki.stripSuffix("/")
    for ask <- Vector[PageDumps => Any](_.runs(XX), _.latest(XX)) do
      val none = ContentSite()
      noFile(ask(none.streamed)) shouldBe s"$place (no content files of $XX)"
      none.requests shouldBe Vector(Wiki)
    val unfinished = ContentSite()
    unfinished.list(December)
    noFile(unfinished.streamed.latest(XX)) shouldBe s"$place (no finished content files of $XX)"
  }

  it should "give the files in the order of page ids with their sizes, before any is asked for" in {
    val some = both
    val run = some.streamed.run(XX, Newest)
    run.wiki shouldBe XX
    run.date shouldBe Newest
    run.files shouldBe Vector(fileOf(low, 2, 30), fileOf(high, 100, 130))
    some.requests shouldBe Vector(sums(December), folder(December))
  }

  /** What a run whose list is `text` fails with. */
  private def listed(text: String): String =
    val some = both
    some.answer(sums(December), text.getBytes(UTF_8))
    val failure = the[DumpError.Damaged] thrownBy some.streamed.run(XX, Newest)
    some.requests.filterNot(Set(sums(December), folder(December))) shouldBe empty
    failure.what

  it should "refuse a list with a name that is no file of the run" in {
    val sum = "0" * 64
    val others = Vector(
      s"../${low.name}",
      "..",
      s"/${low.name}",
      s"a/${low.name}",
      s"${low.name}/..",
      s"xxwiki-$December-p1p2/../../x.xml.bz2",
      s"xxwiki-$November-p1p2.xml.bz2",
      s"yywiki-$December-p1p2.xml.bz2",
      s"xxwiki-$December-p1p${"9" * 20}.xml.bz2"
    )
    for name <- others do
      withClue(s"$name: ")(
        listed(s"$sum  $name\n") should endWith(s"'$name', which is no file of the run")
      )
    listed(s"$sum\n") should endWith("a line that does not read")
    listed("\n") should endWith("lists no files")
  }

  it should "refuse a list that gives pages twice, and take one with a gap" in {
    def line(first: Long, last: Long, digit: Int = 0): String =
      s"${digit.toString * 64}  xxwiki-$December-p${first}p$last.xml.bz2\n"
    listed(line(1, 9) + line(1, 9, 1)) should include("twice")
    listed(line(10, 19) + line(1, 10)) should include("twice")
    listed(line(1, 100) + line(20, 30) + line(101, 110)) should include("twice")
    listed(line(9, 1)) should include("ends before it begins")
    // The made files have one, and a line that is there twice is one file.
    val some = both
    some.answer(sums(December), sumsOf(high, low, high))
    some.streamed.run(XX, Newest).files should have size 2
  }

  it should "refuse a file whose size the listing does not give" in {
    val some = both
    some.answer(folder(December), listing(high))
    (the[DumpError.Damaged] thrownBy some.streamed.run(XX, Newest)).what should startWith(low.name)
  }

  "A run" should "be read as one, whatever the order of its files in the list" in {
    val run = both.streamed.run(XX, Newest)
    assertWhole(run)
    for threads <- Vector(1, 2, 8) do foldedIds(run, threads) shouldBe ids
    foldedIds(run.pages(_.id.value % 2 == 0), 2) shouldBe ids.filter(_ % 2 == 0)
    run.head.database shouldBe "examplewiki"
  }

  it should "read all its files on the same threads" in {
    val names = ConcurrentHashMap.newKeySet[Thread]()
    both.streamed
      .run(XX, Newest)
      .fold(2)(0)(
        (count, _) =>
          names.add(Thread.currentThread)
          count + 1
        ,
        _ + _
      ) shouldBe 60
    names.size should be <= 2
  }

  it should "ask for a file only when the one before it was read" in {
    val some = both
    val asked = Vector.newBuilder[Int]
    some.streamed
      .run(XX, Newest)
      .foreach(page => if page.id.value == 30 then asked += some.requests.size): Unit
    asked.result() shouldBe Vector(3)
    some.requests.drop(2) shouldBe Vector(low, high).map(folder(December) + _.name)
  }

  it should "name the last whole page of the damaged file only" in {
    val cutAtStart = high.copy(bytes = high.bytes.take(1000))
    val (found, end) = read(site(low, cutAtStart).streamed.run(XX, Newest))
    found shouldBe lowIds
    end shouldBe Left(DumpError.Damaged(s"${high.name}: cut short or corrupt"))
    val cut = high.copy(bytes = high.bytes.dropRight(20))
    val (before, later) = read(site(low, cut).streamed.run(XX, Newest))
    before.last should be > 100L
    val damage = DumpError.Damaged(
      s"${high.name}: cut short or corrupt (the last whole page is ${before.last})"
    )
    later shouldBe Left(damage)
    (the[DumpError.Damaged] thrownBy
      foldedIds(site(low, cut).streamed.run(XX, Newest), 2)) shouldBe damage
  }

  "A file that streams" should "give all its pages, and then tell another checksum" in {
    val some = site(low, high)
    some.answer(folder(December) + low.name, otherOf(low).bytes)
    val run = some.streamed.run(XX, Newest)
    read(run) shouldBe (lowIds, Left(DumpError.Mismatch(low.name)))
    // The second file was not asked for.
    some.requests should have size 3
    val added = ConcurrentHashMap.newKeySet[Long]()
    the[DumpError.Mismatch] thrownBy run.fold(2)(())(
      (_, page) => added.add(page.id.value): Unit,
      (_, _) => ()
    ) shouldBe DumpError.Mismatch(low.name)
    added.asScala shouldBe lowIds.toSet
    // Its top is not all of it.
    run.head.database shouldBe "examplewiki"
  }

  it should "give the pages before a connection breaks off" in temporary { root =>
    val some = site(low)
    val half = low.bytes.take(low.bytes.length / 2)
    some.answer(
      folder(December) + low.name,
      () =>
        SequenceInputStream(
          ByteArrayInputStream(half),
          new InputStream:
            override def read(): Int = throw IOException("connection reset")
        )
    )
    val (expected, _) = read(PageFile(Files.write(root.resolve("half.xml.bz2"), half)))
    val (found, end) = read(some.streamed.run(XX, Newest))
    found should not be empty
    found shouldBe expected
    end.left.toOption.map(_.getMessage) shouldBe Some(
      s"damaged dump: ${low.name}: cut short or corrupt, " +
        s"the connection broke off with IOException (the last whole page is ${found.last})"
    )
    some.requests should have size 3
  }

  it should "pass on what the caller's function throws as it is" in {
    val run = both.streamed.run(XX, Newest)
    for failure <- Vector(
        IOException("mine"),
        DumpError.Damaged("mine"),
        IllegalStateException("mine")
      )
    do
      (the[Throwable] thrownBy run.foreach(_ => throw failure)) should be theSameInstanceAs failure
      (the[Throwable] thrownBy run.fold(2)(0)((_, _) => throw failure, _ + _)) should
        be theSameInstanceAs failure
  }

  it should "be closed however its read ends" in {
    val mine = IllegalStateException("mine")
    val cut = low.bytes.dropRight(20)
    for (what, bytes, use) <- Vector[(String, Array[Byte], PageText => Unit)](
        ("a whole read", low.bytes, _ => ()),
        ("a caller's failure", low.bytes, _ => throw mine),
        ("a damaged file", cut, _ => ())
      )
    do
      val closed = AtomicInteger()
      val some = site(low)
      some.answer(
        folder(December) + low.name,
        () =>
          new ByteArrayInputStream(bytes):
            override def close(): Unit = closed.incrementAndGet(): Unit
      )
      val end = Try(some.streamed.run(XX, Newest).foreach(use))
      withClue(s"$what, $end: ")(closed.get should be > 0)
    // By itself too, whatever the HTTP client does.
    val closed = AtomicInteger()
    val body = SummedBody(new ByteArrayInputStream(low.bytes):
      override def close(): Unit = closed.incrementAndGet(): Unit)
    body.close()
    closed.get shouldBe 1
  }

  it should "refuse another question to the site from within" in {
    val dumps = both.streamed
    val run = dumps.run(XX, Newest)
    an[IllegalStateException] should be thrownBy run.foreach(_ => dumps.runs(XX): Unit)
    // And goes on once that has ended.
    assertWhole(run)
  }

  /** What `read` ended with on a thread of its own, which is interrupted when it takes too long. */
  private def inTime[A](read: => A): Either[Throwable, A] =
    val result = AtomicReference[Option[Either[Throwable, A]]](None)
    val caller = Thread
      .ofPlatform()
      .daemon()
      .start { () =>
        val ended =
          try Right(read)
          catch case e: Throwable => Left(e)
        result.set(Some(ended))
      }
    caller.join(TimeUnit.SECONDS.toMillis(TimeoutSeconds))
    if caller.isAlive then
      caller.interrupt()
      fail("the read waits for ever")
    result.get.getOrElse(fail("the read did not end"))

  it should "refuse it from the threads of fold too, and from those of a read within" in
    temporary { root =>
      val inner = PageFile(Files.write(root.resolve("inner.xml.bz2"), low.bytes))
      val dumps = both.streamed
      val run = dumps.run(XX, Newest)
      def ask(): Int = run.head.namespaces.size
      val reads = Vector[(String, () => Any)](
        "add" -> (() => run.fold(2)(0)((n, _) => n + ask(), _ + _)),
        "zero" -> (() => run.fold(2)(ask())((n, _) => n, _ + _)),
        "a filter" -> (() => run.pages(_ => ask() > 0).fold(2)(0)((n, _) => n, _ + _)),
        "join" -> (() => run.fold(2)(0)((n, _) => n, (_, _) => ask())),
        "add of a fold within foreach" ->
          (() => run.foreach(_ => inner.fold(2)(0)((n, _) => n + ask(), _ + _): Unit)),
        "add of a fold within add" ->
          (() => run.fold(2)(0)((_, _) => inner.fold(2)(0)((n, _) => n + ask(), _ + _), _ + _))
      )
      for (what, read) <- reads do
        withClue(s"$what: ") {
          val failure = inTime(read()).left.toOption
          failure.map(_.getClass) shouldBe Some(classOf[IllegalStateException])
          failure.map(_.getMessage).getOrElse("") should include("before the read")
        }
      assertWhole(run)
    }

  it should "let another read's threads wait for their turn" in temporary { root =>
    val other = PageFile(Files.write(root.resolve("other.xml.bz2"), low.bytes))
    val dumps = both.streamed
    val run = dumps.run(XX, Newest)
    val asking = AtomicReference[Option[Thread]](None)
    val found = AtomicReference[Option[Either[Throwable, Int]]](None)
    val reader = Thread.ofPlatform().daemon().unstarted { () =>
      found.set(Some(inTime {
        other.fold(1)(0)(
          (n, page) =>
            if page.id.value == 2 then
              asking.set(Some(Thread.currentThread))
              dumps.runs(XX).size
            else n,
          _ + _
        )
      }))
    }
    def waits: Boolean = asking.get.exists(_.getState == Thread.State.WAITING)
    run.foreach { page =>
      if page.id.value == 2 then
        reader.start()
        // Until it waits for this read to end, or has failed.
        spinUntil(waits || found.get.nonEmpty)
    } shouldBe 60
    reader.join(TimeUnit.SECONDS.toMillis(TimeoutSeconds))
    found.get shouldBe Some(Right(1))
  }

  it should "let the threads of a fold wait whose join streams" in temporary { root =>
    val outer = PageFile(Files.write(root.resolve("outer.xml.bz2"), low.bytes))
    val dumps = both.streamed
    val run = dumps.run(XX, Newest)
    val asking = AtomicReference[Option[Thread]](None)
    val streams = CountDownLatch(1)
    val answered = CountDownLatch(1)
    def waits: Boolean = asking.get.exists(_.getState == Thread.State.WAITING)
    // The part of the last page asks while the parts before it are joined, which streams.
    def add(found: Int, page: PageText): Int =
      if page.id.value != 30 then found
      else
        await(streams)
        asking.set(Some(Thread.currentThread))
        try dumps.runs(XX).size
        finally answered.countDown()
    def join(before: Int, part: Int): Int =
      if streams.getCount > 0 then
        run.foreach { page =>
          if page.id.value == 2 then
            streams.countDown()
            // Until it waits for this read to end, or has failed.
            spinUntil(waits || answered.getCount == 0)
        } shouldBe 60
      before + part
    inTime(outer.fold(2)(0)(add, join)) shouldBe Right(1)
  }

  it should "be told when it is gone, or the site refuses" in {
    val some = site(low)
    val run = some.streamed.run(XX, Newest)
    some.refuse(folder(December) + low.name)
    (the[DumpError.Http] thrownBy run.head).status shouldBe 403
    val gone = ContentSite()
    gone.answer(sums(December), sumsOf(low))
    gone.answer(folder(December), listing(low))
    noFile(gone.streamed.run(XX, Newest).head) shouldBe folder(December) + low.name
  }

  "Files that are kept" should "be downloaded once, one at a time, into the site's layout" in
    temporary { root =>
      val some = both
      val run = some.keptIn(root).run(XX, Newest)
      names(root) shouldBe Set("SHA256SUMS")
      assertWhole(run)
      some.requests shouldBe
        Vector(sums(December), folder(December)) ++ Vector(low, high).map(folder(December) + _.name)
      names(root) shouldBe Set("SHA256SUMS", low.name, high.name)
      Files.readAllBytes(placeOf(root, December).resolve(low.name)) shouldBe low.bytes
      Files.readAllBytes(placeOf(root, December).resolve("SHA256SUMS")) shouldBe sumsOf(high, low)

      foldedIds(run, 2) shouldBe ids
      foldedIds(some.keptIn(root).run(XX, Newest), 2) shouldBe ids
      some.requests.drop(4) shouldBe Vector(sums(December), folder(December))
      // The folder is a source of its own.
      assertWhole(verifying(root).latest(XX))
    }

  it should "be downloaded again when the size is another" in temporary { root =>
    val some = both
    assertWhole(some.keptIn(root).run(XX, Newest))
    put(root, December, low.name, low.bytes.dropRight(1)): Unit
    assertWhole(some.keptIn(root).run(XX, Newest))
    some.requests.count(_ == folder(December) + low.name) shouldBe 2
    some.requests.count(_ == folder(December) + high.name) shouldBe 1
    Files.readAllBytes(placeOf(root, December).resolve(low.name)) shouldBe low.bytes
  }

  it should "be downloaded again when the site lists another checksum, of the same size too" in
    temporary { root =>
      // Of the same size, with another byte.
      val older = low.copy(bytes = low.bytes.updated(low.bytes.length / 2, 0.toByte))
      older.bytes should not be low.bytes
      fill(root, older, high)
      val some = both
      val run = some.keptIn(root).run(XX, Newest)
      // The old file does not lie under the new list.
      names(root) shouldBe Set("SHA256SUMS", high.name)
      assertWhole(run)
      some.requests.drop(2) shouldBe Vector(folder(December) + low.name)
    }

  it should "be taken as they are when they were put there without the list" in temporary { root =>
    put(root, December, low.name, low.bytes): Unit
    put(root, December, high.name, high.bytes.updated(high.bytes.length / 2, 0.toByte)): Unit
    val some = both
    assertWhole(some.keptIn(root).run(XX, Newest))
    some.requests.drop(2) shouldBe Vector(folder(December) + high.name)
  }

  it should "be used again also when the list cannot be written, by their own checksum" in
    temporary { root =>
      // A folder that is not empty stands where the list belongs.
      Files.createDirectories(placeOf(root, December).resolve("SHA256SUMS").resolve("in the way"))
      val some = site(low)
      for _ <- 1 to 2 do
        read(some.keptIn(root).run(XX, Newest)) shouldBe (lowIds, Right(lowIds.size.toLong))
      some.requests.count(_ == folder(December) + low.name) shouldBe 1
    }

  it should "not be read by an older list that could not be replaced" in temporary { root =>
    // Of the same size, with another byte: the file before the site made it again.
    val older = low.copy(bytes = low.bytes.updated(low.bytes.length / 2, 0.toByte))
    val day = ContentFolder("xxwiki", Newest)
    val file = fileOf(low, 2, 30)
    // A disk that is full: the list is written, but does not get its name.
    val full = ContentStore(root, () => throw IOException("no space left"), () => ())
    fill(root, older)
    val some = site(older)
    val before = some.keptIn(root).run(XX, Newest)
    some.requests should have size 2

    full.keepSums(day, sumsOf(older), Vector(fileOf(older, 2, 30)))
    // A list that says the same of every file stays.
    names(root) shouldBe Set("SHA256SUMS", low.name)

    full.keepSums(day, sumsOf(low), Vector(file))
    some.answer(folder(December) + low.name, low.bytes)
    val store = ContentStore(root)
    store.download(some.http, uri"${folder(December) + low.name}", day, file)
    store.find(day, file).map(_.path) shouldBe Some(placeOf(root, December).resolve(low.name))
    // The run that was opened before expects the older file, and does not take this one for it.
    read(before) shouldBe (Vector.empty, Left(DumpError.Mismatch(low.name)))
    names(root) shouldBe Set(low.name)
  }

  it should "not be kept when they are not the ones listed" in temporary { root =>
    val other = low.bytes.updated(low.bytes.length / 2, 0.toByte)
    for wrong <- Vector(other, low.bytes.dropRight(1), low.bytes :+ 0.toByte) do
      val some = both
      some.answer(folder(December) + low.name, wrong)
      read(some.keptIn(root).run(XX, Newest)) shouldBe
        (Vector.empty, Left(DumpError.Mismatch(low.name)))
      names(root) shouldBe Set("SHA256SUMS")
  }

  it should "not lie under a newer list that another program kept during the download" in
    temporary { root =>
      val newer = otherOf(low)
      val remade = site(newer)
      def another(): Unit = remade.keptIn(root).run(XX, Newest): Unit
      def sumsKept = Files.readAllBytes(placeOf(root, December).resolve("SHA256SUMS"))
      val some = site(low)
      some.answer(
        folder(December) + low.name,
        () =>
          another()
          ByteArrayInputStream(low.bytes)
      )
      read(some.keptIn(root).run(XX, Newest)) shouldBe
        (Vector.empty, Left(DumpError.Mismatch(low.name)))
      names(root) shouldBe Set("SHA256SUMS")
      sumsKept shouldBe sumsOf(newer)

      // Between the look at the list and the renaming.
      val day = ContentFolder("xxwiki", Newest)
      val file = fileOf(low, 2, 30)
      val address = uri"${folder(December) + low.name}"
      for alsoItsFile <- Vector(false, true) do
        val site = ContentSite()
        site.answer(folder(December) + low.name, low.bytes)
        val store = ContentStore(
          root,
          () => another(),
          () => if alsoItsFile then put(root, December, low.name, newer.bytes): Unit
        )
        ContentStore(root).keepSums(day, sumsOf(low), Vector(file))
        the[DumpError.Mismatch] thrownBy store.download(site.http, address, day, file) shouldBe
          DumpError.Mismatch(low.name)
        sumsKept shouldBe sumsOf(newer)
        // The other program's own file stays.
        names(root) shouldBe Set("SHA256SUMS") ++ Option.when(alsoItsFile)(low.name)
    }

  it should "not lie under a newer list when they were placed while that was made" in
    temporary { root =>
      val newer = otherOf(low)
      val day = ContentFolder("xxwiki", Newest)
      val file = fileOf(low, 2, 30)
      val older = ContentStore(root)
      // Another program, for which the older list is the site's; it sees no newer one.
      def another(): Unit =
        older.keepSums(day, sumsOf(low), Vector(file))
        val site = ContentSite()
        site.answer(folder(December) + low.name, low.bytes)
        older.download(site.http, uri"${folder(December) + low.name}", day, file)
      // The second time the list that is replaced last is not the one that was there first.
      for before <- Vector(low, newer) do
        Files.deleteIfExists(placeOf(root, December).resolve(low.name)): Unit
        older.keepSums(day, sumsOf(before), Vector(fileOf(before, 2, 30)))
        ContentStore(root, () => another(), () => ())
          .keepSums(day, sumsOf(newer), Vector(fileOf(newer, 2, 30)))
        names(root) shouldBe Set("SHA256SUMS")
        Files.readAllBytes(placeOf(root, December).resolve("SHA256SUMS")) shouldBe sumsOf(newer)
    }

  it should "remove no file but their own when a newer list overtakes them" in temporary { root =>
    val newer = otherOf(low)
    val day = ContentFolder("xxwiki", Newest)
    val file = fileOf(low, 2, 30)
    val place = placeOf(root, December).resolve(low.name)
    val remade = ContentStore(root)
    // What another program does to the file just before it is looked at, and what is there then.
    val another = "another program's".getBytes(UTF_8)
    def replace(): Unit =
      val made = put(root, December, "made.part", another)
      Files.move(made, place, REPLACE_EXISTING): Unit
    val doings = Vector[(() => Unit, Option[Array[Byte]])](
      (() => Files.delete(place), None),
      (() => replace(), Some(another))
    )
    for (does, left) <- doings do
      val site = ContentSite()
      site.answer(folder(December) + low.name, low.bytes)
      remade.keepSums(day, sumsOf(low), Vector(file))
      val store = ContentStore(
        root,
        () => remade.keepSums(day, sumsOf(newer), Vector(fileOf(newer, 2, 30))),
        does
      )
      (the[DumpError.Mismatch] thrownBy
        store.download(site.http, uri"${folder(December) + low.name}", day, file)) shouldBe
        DumpError.Mismatch(low.name)
      Option.when(Files.exists(place))(Files.readAllBytes(place).toVector) shouldBe
        left.map(_.toVector)
  }

  it should "be downloaded once by two threads" in temporary { root =>
    val some = both
    val dumps = some.keptIn(root)
    val run = dumps.run(XX, Newest)
    val asked = CountDownLatch(1)
    val go = CountDownLatch(1)
    some.answer(
      folder(December) + low.name,
      () =>
        asked.countDown()
        await(go)
        ByteArrayInputStream(low.bytes)
    )
    val second = AtomicReference(Vector.empty[Long])
    val first = Thread.ofPlatform().daemon().start(() => run.head: Unit)
    await(asked)
    val waiting = Thread.ofPlatform().daemon().start(() => second.set(foldedIds(run, 1)))
    // It waits for its turn, or has not come so far yet: either way it downloads nothing more.
    go.countDown()
    for thread <- Vector(first, waiting) do
      thread.join(TimeUnit.SECONDS.toMillis(TimeoutSeconds))
      thread.isAlive shouldBe false
    second.get shouldBe ids
    some.requests.count(_ == folder(December) + low.name) shouldBe 1
  }

  it should "end with an InterruptedException when a download is interrupted, and keep nothing" in
    temporary { root =>
      val some = site(low)
      some.answer(
        folder(December) + low.name,
        () =>
          new InputStream:
            override def read(): Int =
              Thread.currentThread.interrupt()
              throw IOException("closed")
      )
      for dumps <- Vector(some.keptIn(root), some.streamed) do
        val run = dumps.run(XX, Newest)
        val (_, end) = read(run)
        withClue("the flag is still set: ")(Thread.interrupted() shouldBe false)
        end.left.toOption.map(_.getClass) shouldBe Some(classOf[InterruptedException])
      names(root) shouldBe Set("SHA256SUMS")
    }

  it should "end with an InterruptedException when they are hashed, and write no list" in
    temporary { root =>
      put(root, December, low.name, low.bytes): Unit
      val some = site(low)
      // The last answer before the files are hashed.
      some.answer(
        folder(December),
        () =>
          Thread.currentThread.interrupt()
          ByteArrayInputStream(listing(low))
      )
      val dumps = some.keptIn(root)
      an[InterruptedException] should be thrownBy dumps.run(XX, Newest)
      withClue("the flag is still set: ")(Thread.interrupted() shouldBe false)
      names(root) shouldBe Set(low.name)
    }

  "A folder" should "be read where it lies" in temporary { root =>
    fill(root, high, low)
    put(root, October, "other.txt", Array.emptyByteArray): Unit
    val dumps = folderOf(root)
    dumps.runs(XX).map(_.toString) shouldBe Vector(December, October)
    val run = dumps.latest(XX)
    run.files shouldBe Vector(fileOf(low, 2, 30), fileOf(high, 100, 130))
    assertWhole(run)
    foldedIds(run, 2) shouldBe ids
    noFile(dumps.run(XX, LocalDate.parse(October))) shouldBe
      placeOf(root, October).resolve("SHA256SUMS").toString
  }

  it should "compare the checksums only when told to" in temporary { root =>
    fill(root, low, high)
    val place = put(root, December, low.name, otherOf(low).bytes)
    assertWhole(folderOf(root).latest(XX))
    read(verifying(root).latest(XX)) shouldBe
      (Vector.empty, Left(DumpError.Mismatch(place.toString)))
  }

  it should "end with an InterruptedException when a checksum is taken, and not count it as compared" in
    temporary { root =>
      fill(root, low)
      val run = verifying(root).latest(XX)
      Thread.currentThread.interrupt()
      val (found, end) = read(run)
      withClue("the flag is still set: ")(Thread.interrupted() shouldBe false)
      (found, end.left.toOption.map(_.getClass)) shouldBe
        (Vector.empty, Some(classOf[InterruptedException]))
      // Other bytes in the very same file, which only a new comparison notices.
      val place = placeOf(root, December).resolve(low.name)
      val time = Files.getLastModifiedTime(place)
      Files.write(place, low.bytes.updated(low.bytes.length / 2, 0.toByte)): Unit
      Files.setLastModifiedTime(place, time): Unit
      read(run) shouldBe (Vector.empty, Left(DumpError.Mismatch(place.toString)))
    }

  it should "compare a file again when the list has another checksum for it" in temporary { root =>
    fill(root, low)
    val dumps = verifying(root)
    read(dumps.latest(XX)) shouldBe (lowIds, Right(lowIds.size.toLong))
    put(root, December, "SHA256SUMS", sumsOf(otherOf(low))): Unit
    val place = placeOf(root, December).resolve(low.name).toString
    read(dumps.latest(XX)) shouldBe (Vector.empty, Left(DumpError.Mismatch(place)))
  }

  it should "tell a file that is not there, or another since the run was opened" in
    temporary { root =>
      fill(root, low, high)
      val run = folderOf(root).latest(XX)
      val place = put(root, December, high.name, high.bytes.dropRight(1))
      read(run) shouldBe (lowIds, Left(DumpError.Mismatch(place.toString)))
      Files.delete(place)
      read(run) shouldBe (lowIds, Left(DumpError.NoFile(place.toString)))
      noFile(folderOf(root).latest(XX)) shouldBe place.toString
    }

  it should "be told when it, its content files or the wiki are not there" in temporary { root =>
    val missing = root.resolve("missing")
    noFile(folderOf(missing).runs(XX)) shouldBe missing.toString
    noFile(folderOf(missing).run(XX, Newest)) shouldBe missing.toString
    noFile(folderOf(root).latest(XX)) shouldBe
      root.resolve("other/mediawiki_content_current").toString
    fill(root, low)
    noFile(folderOf(root).latest("yy.wikipedia")) should
      (startWith(root.toString) and include("yy.wikipedia"))
  }

  /** Until `done`, or it fails: a loop without an end would hang the spec, not fail it. */
  private def spinUntil(done: => Boolean): Unit =
    val begun = System.nanoTime
    while !done do
      if System.nanoTime - begun > TimeUnit.SECONDS.toNanos(TimeoutSeconds) then
        throw IllegalStateException("the test waited too long")
      Thread.onSpinWait()

  private def await(latch: CountDownLatch): Unit =
    if !latch.await(TimeoutSeconds, TimeUnit.SECONDS) then
      throw IllegalStateException("the test waited too long")
