package ua.org.wikimedia.mediawiki4s.dumps.pages

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}
import java.util.concurrent.{ConcurrentHashMap, CountDownLatch, Semaphore, TimeUnit}

import scala.jdk.CollectionConverters.*
import scala.util.Random

import org.scalatest.BeforeAndAfterAll
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.DumpError
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.Namespace

class PageFileSpec extends AnyFlatSpec with Matchers with BeforeAndAfterAll:

  private val TimeoutSeconds = 30L

  /** How soon no thread of a read may live. */
  private val ThreadsEndSeconds = 5L

  private val Name = "examplewiki-2026-01-01-p1p60.xml.bz2"
  private val Threads = Vector(1, 2, 8)

  private val folder = Files.createTempDirectory("page-file-spec")

  override protected def afterAll(): Unit =
    try
      folder.toFile.listFiles.foreach(file => Files.delete(file.toPath))
      Files.delete(folder)
    finally super.afterAll()

  /** Text that compresses badly, so that a block has a few pages. */
  private def madeUpText(id: Long): String =
    Random(id).alphanumeric.take(12000).mkString.grouped(60).mkString("Приклад <b> & ", "\n", "")

  private def page(id: Long): String = MadeExport.page(id, s"Example $id", madeUpText(id))

  private val several = MadeExport(Vector.tabulate(60)(i => page(i + 1L)))
  private val ids = Vector.tabulate(60)(_ + 1L)

  private def fileOf(name: String, bytes: Array[Byte]): PageFile =
    PageFile(Files.write(folder.resolve(name), bytes))

  private lazy val whole = fileOf(Name, several.bzip2)

  private def foreachIds(pages: Pages): (Long, Vector[Long]) =
    val found = Vector.newBuilder[Long]
    val count = pages.foreach(page => found += page.id.value)
    (count, found.result())

  private def folded(pages: Pages, threads: Int): Vector[PageText] =
    pages.fold(threads)(Vector.empty[PageText])(_ :+ _, _ ++ _)

  private def foldedIds(pages: Pages, threads: Int): Vector[Long] =
    folded(pages, threads).map(_.id.value)

  private def await(latch: CountDownLatch): Unit =
    if !latch.await(TimeoutSeconds, TimeUnit.SECONDS) then
      throw IllegalStateException("the test waited too long")

  /** The living threads in the group of the one that asks, but that one. */
  private def othersInGroup(): Vector[Thread] =
    val threads = new Array[Thread](1000)
    val count = Thread.currentThread.getThreadGroup.enumerate(threads)
    threads.take(count).toVector.filter(_ ne Thread.currentThread)

  /** What `read` ended with when it ran on a thread of its own, in whose group every thread that it
    * starts is, and `meanwhile` with that thread. All the others must be the module's and end.
    */
  private def ended[A](read: => A)(meanwhile: Thread => Unit): Either[Throwable, A] =
    val group = ThreadGroup("page-file-spec")
    val result = AtomicReference[Option[Either[Throwable, A]]](None)
    val left = AtomicReference(Vector.empty[Thread])
    val body: Runnable = () =>
      val outcome =
        try Right(read)
        catch case e: Throwable => Left(e)
      left.set(othersInGroup())
      result.set(Some(outcome))
    val caller = Thread(group, body, "page-file-spec-caller")
    caller.setDaemon(true)
    caller.start()
    meanwhile(caller)
    caller.join(TimeUnit.SECONDS.toMillis(TimeoutSeconds))
    left.get.foreach { thread =>
      thread.getName should startWith("dump-pages-")
      thread.join(TimeUnit.SECONDS.toMillis(ThreadsEndSeconds))
      withClue(s"${thread.getName}: ")(thread.isAlive shouldBe false)
    }
    result.get.getOrElse(fail("the read did not end"))

  private def failureOf(read: => Any): Throwable =
    ended(read)(_ => ()).left.getOrElse(fail("the read did not fail"))

  private def isEven(head: PageHead): Boolean = head.id.value % 2 == 0
  private def isThird(head: PageHead): Boolean = head.id.value % 3 == 0

  "foreach" should "give every page in the file's order, on the caller's thread, and their number" in {
    val threads = ConcurrentHashMap.newKeySet[Thread]()
    val texts = Vector.newBuilder[String]
    whole.foreach { page =>
      threads.add(Thread.currentThread): Unit
      texts += page.text
    } shouldBe 60
    texts.result() == ids.map(madeUpText) shouldBe true
    threads.asScala shouldBe Set(Thread.currentThread)
    foreachIds(whole) shouldBe (60L, ids)
  }

  it should "read a file that is not packed" in {
    val plain = fileOf("plain.xml", several.xml.getBytes(UTF_8))
    foreachIds(plain) shouldBe (60L, ids)
    foldedIds(plain, 2) shouldBe ids
  }

  "fold" should "give foreach's pages in order for any number of threads" in {
    val expected = Vector.newBuilder[PageText]
    whole.foreach(expected += _): Unit
    for threads <- Threads do
      withClue(s"$threads threads: ") {
        folded(whole, threads) == expected.result() shouldBe true
      }
  }

  it should "read the pages on its own threads, at most as many, and join on the caller's" in {
    for threads <- Threads do
      val adding = ConcurrentHashMap.newKeySet[Thread]()
      val joining = ConcurrentHashMap.newKeySet[Thread]()
      whole
        .fold(threads)(0)(
          (count, _) =>
            adding.add(Thread.currentThread)
            count + 1
          ,
          (one, two) =>
            joining.add(Thread.currentThread)
            one + two
        ) shouldBe 60
      adding.asScala.map(_.getName).foreach(_ should startWith("dump-pages-"))
      adding.size should be <= threads
      joining.asScala shouldBe Set(Thread.currentThread)
  }

  it should "read pages on two threads at once" in {
    val both = CountDownLatch(2)
    whole.fold(2)(0)(
      (count, _) =>
        both.countDown()
        await(both)
        count + 1
      ,
      _ + _
    ) shouldBe 60
  }

  it should "read on while a join is slow, holding at most two parts a thread" in {
    val threads = 2
    // Each part begins with a `zero`.
    val parts = AtomicInteger()
    whole.fold(threads) {
      parts.incrementAndGet(): Unit
      0
    }((_, _) => 0, _ + _): Unit
    parts.get should be > 2 * threads + 3

    val begun = Semaphore(0)
    val joins = AtomicInteger()
    val seen = AtomicInteger()
    whole.fold(threads) {
      begun.release()
      0
    }(
      (_, _) => 0,
      (_, _) =>
        // Those joined before, and the most that may be held, the one now joined among them.
        val expected = math.min(joins.incrementAndGet() + 2 * threads, parts.get)
        val more = expected - seen.getAndSet(expected)
        if !begun.tryAcquire(more, TimeoutSeconds, TimeUnit.SECONDS) then
          fail(s"not $expected parts were begun by the join ${joins.get}")
        // The caller is here, so no other can be begun now.
        begun.availablePermits shouldBe 0
        0
    ) shouldBe 0
    joins.get shouldBe parts.get - 1
  }

  it should "refuse fewer threads than one" in {
    an[IllegalArgumentException] should be thrownBy foldedIds(whole, 0)
    an[IllegalArgumentException] should be thrownBy foldedIds(whole.pages(isEven), -1)
  }

  "A filter" should "leave pages out, and two hold together" in {
    val even = whole.pages(isEven)
    val both = even.pages(isThird)
    foreachIds(even) shouldBe (30L, ids.filter(_ % 2 == 0))
    foreachIds(both) shouldBe (10L, ids.filter(_ % 6 == 0))
    for threads <- Threads do
      foldedIds(even, threads) shouldBe ids.filter(_ % 2 == 0)
      foldedIds(both, threads) shouldBe ids.filter(_ % 6 == 0)
    val none = whole.pages(_.namespace == Namespace.User)
    foreachIds(none) shouldBe (0L, Vector.empty)
    foldedIds(none, 2) shouldBe empty
  }

  "A file without pages" should "give 0 and zero" in {
    val empty = fileOf("empty.xml.bz2", MadeExport(Vector.empty).bzip2)
    empty.foreach(_ => fail("a page")) shouldBe 0
    empty.fold(2)("zero")((_, _) => fail("a page"), _ + _) shouldBe "zero"
  }

  "A file" should "give the same each time it is read, and its head at any time" in {
    foreachIds(whole) shouldBe foreachIds(whole)
    foldedIds(whole, 2) shouldBe foldedIds(whole, 2)
    whole.head.database shouldBe "examplewiki"
    whole.head.namespaces should have size 4
  }

  it should "be named when it is not there" in {
    val missing = PageFile(folder.resolve("missing.xml.bz2"))
    val reads = Vector[() => Any](
      () => missing.foreach(_ => ()),
      () => foldedIds(missing, 2),
      () => missing.head
    )
    for read <- reads do
      (the[DumpError.NoFile] thrownBy read()).getMessage should endWith("missing.xml.bz2")
  }

  /** `foreach` gives the pages `read` and then fails with `damage`, and so does `fold`. */
  private def assertDamaged(file: Pages, read: Vector[Long], damage: String) =
    val found = Vector.newBuilder[Long]
    failureOf(file.foreach(page => found += page.id.value)) shouldBe DumpError.Damaged(damage)
    found.result() shouldBe read
    for threads <- Threads do failureOf(foldedIds(file, threads)) shouldBe DumpError.Damaged(damage)

  "A damaged file" should "give the pages before the damage, then fail with the last whole page's id" in {
    val bytes = several.bzip2
    val cut = fileOf("cut.xml.bz2", bytes.take(bytes.length / 2))
    val pieces = PagePieces(Files.newInputStream(folder.resolve("cut.xml.bz2")), Name, 2)
    val before =
      try
        Iterator
          .continually(
            try Some(pieces.next())
            catch case _: DumpError.Damaged => None
          )
          .takeWhile(_.isDefined)
          .flatten
          .drop(1)
          .flatMap(PageXml.pages(_, Name, _ => true))
          .map(_.id.value)
          .toVector
      finally pieces.close()
    before.size should (be > 10 and be < 40)
    assertDamaged(
      cut,
      before,
      s"cut.xml.bz2: cut short or corrupt (the last whole page is ${before.last})"
    )
    // A page left out was whole too.
    assertDamaged(
      cut.pages(isEven),
      before.filter(_ % 2 == 0),
      s"cut.xml.bz2: cut short or corrupt (the last whole page is ${before.last})"
    )
  }

  it should "name the last whole page also when the XML does not read, wherever a piece begins" in {
    for bad <- Vector(1L, 2L, 7L, 8L, 9L, 10L, 11L, 12L, 13L, 14L, 15L, 60L) do
      val broken = page(bad).replace(s"<id>${bad + 7000}</id>", "<id>x</id>")
      val file =
        fileOf(s"bad.xml.bz2", several.copy(several.pages.updated(bad.toInt - 1, broken)).bzip2)
      val last = if bad == 1 then "" else s" (the last whole page is ${bad - 1})"
      withClue(s"page $bad: ") {
        assertDamaged(
          file,
          ids.takeWhile(_ < bad),
          s"bad.xml.bz2: page $bad: a <id> that does not read$last"
        )
      }
  }

  it should "have no page to name when none is whole" in {
    val top = fileOf("top.xml", MadeExport.Head.getBytes(UTF_8))
    assertDamaged(top, Vector.empty, "top.xml: cut short or corrupt")
  }

  /** The caller's own failure, also one that looks like the file's. */
  private val failures = Vector(IllegalStateException("mine"), DumpError.Damaged("mine"))

  "What the caller's functions throw" should "come out as it is, with no thread left" in {
    for failure <- failures do
      def failing(at: Long)(page: PageText): Unit = if page.id.value == at then throw failure
      val reads = Vector[(String, () => Any)](
        "use" -> (() => whole.foreach(failing(20))),
        "a filter in foreach" ->
          (() =>
            whole
              .pages(head => if head.id.value == 20 then throw failure else true)
              .foreach(_ => ())
          ),
        "a filter in fold" -> (() =>
          foldedIds(whole.pages(head => if head.id.value == 20 then throw failure else true), 2)
        ),
        "zero" -> (() => whole.fold(2)((throw failure): Int)((n, _) => n, _ + _)),
        "add" -> (() =>
          whole.fold(2)(0)(
            (n, page) =>
              failing(20)(page)
              n
            ,
            _ + _
          )
        ),
        "join" -> (() => whole.fold(2)(0)((n, _) => n, (_, _) => throw failure))
      )
      for (what, read) <- reads do
        withClue(s"$what: ")(failureOf(read()) should be theSameInstanceAs failure)
  }

  "The first failure in the file's order" should "be the one thrown" in {
    val later = CountDownLatch(1)
    val failure = failureOf(
      whole.fold(2)(0)(
        (_, page) =>
          if page.id.value == 1 then
            await(later)
            throw IllegalStateException("first")
          else if page.id.value > 10 then
            later.countDown()
            throw IllegalStateException("later")
          else 0,
        _ + _
      )
    )
    failure.getMessage shouldBe "first"
  }

  private def interrupted(started: CountDownLatch)(read: => Any): Throwable =
    ended(read) { caller =>
      await(started)
      caller.interrupt()
    }.left.getOrElse(fail("the interrupt was not seen"))

  "An interrupt" should "end foreach with an InterruptedException" in {
    val started = CountDownLatch(1)
    val pages = AtomicInteger()
    interrupted(started) {
      whole.foreach { _ =>
        pages.incrementAndGet(): Unit
        started.countDown()
        // Until the interrupt, which stays set.
        while !Thread.currentThread.isInterrupted do Thread.onSpinWait()
      }
    } shouldBe an[InterruptedException]
    pages.get shouldBe 1
  }

  it should "end fold with an InterruptedException, and what adds with it" in {
    // The second file is so small that everything is begun long before the interrupt.
    val small = fileOf("small.xml.bz2", MadeExport(Vector(page(1), page(2))).bzip2)
    for file <- Vector(whole, small) do
      val started = CountDownLatch(1)
      val stopped = CountDownLatch(1)
      interrupted(started) {
        file.fold(2)(0)(
          (_, _) =>
            started.countDown()
            try
              CountDownLatch(1).await()
              0
            catch
              case e: InterruptedException =>
                stopped.countDown()
                throw e
          ,
          _ + _
        )
      } shouldBe an[InterruptedException]
      stopped.getCount shouldBe 0
  }

  it should "be seen by fold when all is read and only the joining is left" in {
    for threads <- Threads do
      val joins = AtomicInteger()
      ended {
        whole.fold(threads)(0L)(
          (_, page) => page.id.value,
          (_, last) =>
            joins.incrementAndGet(): Unit
            if last == 60 then Thread.currentThread.interrupt()
            last
        )
      }(_ => ()).left.toOption.map(_.getClass) shouldBe Some(classOf[InterruptedException])
      joins.get should be > 0
  }

  "The threads" should "all have ended when a read has" in {
    ended(foreachIds(whole))(_ => ()) shouldBe Right((60L, ids))
    ended(foldedIds(whole, 8))(_ => ()) shouldBe Right(ids)
    ended(whole.head.siteName)(_ => ()) shouldBe Right("Приклад")
  }

  it should "be in the group in which the ones left are looked for" in {
    val during = AtomicReference(Vector.empty[String])
    ended(whole.foreach(_ => during.set(othersInGroup().map(_.getName))))(_ => ()) shouldBe
      Right(60L)
    during.get should not be empty
    during.get.foreach(_ should startWith("dump-pages-"))
  }
