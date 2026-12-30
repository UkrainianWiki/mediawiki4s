package ua.org.wikimedia.mediawiki4s.wikitext.api

import java.time.{Duration as Time, Instant}
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}
import java.util.concurrent.{ConcurrentLinkedQueue, CountDownLatch, Executors, TimeUnit}

import scala.concurrent.duration.*
import scala.jdk.CollectionConverters.*

import org.scalatest.concurrent.Eventually
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.testing.{ResponseStub, StubBody, SyncBackendStub}
import sttp.client4.{Backend, GenericRequest, Response}
import sttp.model.StatusCode
import sttp.shared.Identity

import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{TimelineAsked, TimelineFile}

class LiveTimelinesSpec extends AnyFlatSpec with Matchers with Eventually:

  import LiveTimelinesSpec.*

  "Wikimedia's uploads" should "be asked for a picture, and for areas only where links may be" in:
    val sent = ConcurrentLinkedQueue[String]()
    val timelines = asking: request =>
      sent.add(s"${request.method} ${request.uri} ${request.header("User-Agent").mkString}")
      if request.uri.toString.endsWith("/a.map") then ok("<area />")
      else if request.uri.path.last.startsWith("n") then missing
      else ok("")
    timelines(Vector(plain("p"), linked("a"), plain("n"))) shouldBe Map(
      "p" -> TimelineFile.Drawn(None),
      "a" -> TimelineFile.Drawn(Some("<area />")),
      "n" -> TimelineFile.NotDrawn
    )
    sent.asScala.toSet shouldBe
      Set("HEAD p.svg", "HEAD a.svg", "GET a.map", "HEAD n.svg").map: one =>
        s"${one.replace(" ", s" https:$Uploads/timeline/")} Example/1.0"

  they should "tell that a timeline has no areas when there is no file of them" in:
    val timelines = asking(request => if request.uri.path.last == "a.map" then missing else ok(""))
    timelines(Vector(linked("a"))) shouldBe Map("a" -> TimelineFile.Drawn(None))

  they should "tell nothing of what they refuse, and of the others all the same" in:
    val sent = AtomicInteger()
    val timelines = asking: request =>
      sent.incrementAndGet(): Unit
      request.uri.path.last match
        case "d.svg" => ResponseStub.adjust("", StatusCode.Found)
        case "e.map" => ok("a" * (LiveTimelines.MostBytes + 1))
        case _       => ok("")
    val all = Vector("d", "e", "f").map(linked)
    timelines(all) shouldBe Map("f" -> TimelineFile.Drawn(Some("")))
    timelines(all) shouldBe Map("f" -> TimelineFile.Drawn(Some("")))
    sent.get shouldBe 5

  for (what, fail) <- Vector[(String, () => Response[StubBody])](
      "fail" -> (() => throw IllegalStateException("x")),
      "are too busy" -> (() => ResponseStub.adjust("", StatusCode.ServiceUnavailable)),
      "are asked too often" -> (() => ResponseStub.adjust("", StatusCode.TooManyRequests))
    )
  do
    they should s"be left alone for a while when they $what" in:
      val sent = ConcurrentLinkedQueue[String]()
      val now = AtomicReference(LiveWikiSpec.Start)
      val timelines = asking(
        request =>
          sent.add(request.uri.path.last): Unit
          if sent.size == 1 then fail() else ok("")
        ,
        10.seconds,
        () => now.get
      )
      timelines(Vector(plain("a"))) shouldBe empty
      timelines(Vector(plain("a"), plain("b"))) shouldBe empty
      now.updateAndGet(_.plus(LiveTimelines.Pause).minusMillis(1)): Unit
      timelines(Vector(plain("b"))) shouldBe empty
      sent.asScala.toVector shouldBe Vector("a.svg")
      now.updateAndGet(_.plusMillis(1)): Unit
      timelines(Vector(plain("a"), plain("b"))) should have size 2
      sent should have size 3

  they should "be left alone when they do not answer a page in time" in:
    val never = CountDownLatch(1)
    val sent = AtomicInteger()
    val timelines = asking(
      _ =>
        sent.incrementAndGet(): Unit
        never.await()
        ok("")
      ,
      200.millis,
      () => LiveWikiSpec.Start,
      100.millis
    )
    timelines(Vector(plain("a"))) shouldBe empty
    timelines(Vector(plain("b"))) shouldBe empty
    sent.get shouldBe 1

  they should "be asked for no more than a page may need" in:
    val sent = AtomicInteger()
    val timelines = asking: _ =>
      sent.incrementAndGet(): Unit
      ok("")
    val all = Vector.tabulate(90_000)(number => plain(s"a$number"))
    timelines(all).keySet shouldBe all.take(LiveTimelines.MostOfPage).map(_.name).toSet
    sent.get shouldBe LiveTimelines.MostOfPage
    // The page made again has more of them, since those of before are known.
    timelines(all) should have size 2L * LiveTimelines.MostOfPage

  they should "be asked by two pages in turns" in:
    val (begun, other) = (CountDownLatch(3), CountDownLatch(1))
    val go = CountDownLatch(1)
    val timelines = asking: request =>
      if request.uri.path.last == "other.svg" then other.countDown()
      else
        // The first page comes no further until the second has had its turn.
        val isFirst = begun.getCount > 0
        begun.countDown()
        val held = if isFirst then go else other
        if !held.await(10, TimeUnit.SECONDS) then throw IllegalStateException("not its turn")
      ok("")
    val pages = Executors.newVirtualThreadPerTaskExecutor()
    try
      val many = pages.submit(() => timelines(Vector.tabulate(100)(n => plain(s"a$n"))))
      begun.await(10, TimeUnit.SECONDS) shouldBe true
      timelines.waiting shouldBe 0
      val one = pages.submit(() => timelines(Vector(plain("other"))))
      eventually(timelines.waiting shouldBe 1)
      go.countDown()
      one.get(10, TimeUnit.SECONDS) should have size 1
      many.get(10, TimeUnit.SECONDS) should have size 100
    finally pages.shutdownNow(): Unit

  they should "be asked for three things at a time" in:
    val now = AtomicInteger()
    val most = AtomicInteger()
    val three = CountDownLatch(3)
    val timelines = asking: _ =>
      most.accumulateAndGet(now.incrementAndGet(), _.max(_)): Unit
      three.countDown()
      three.await(10, TimeUnit.SECONDS): Unit
      now.decrementAndGet(): Unit
      ok("")
    timelines(Vector.tabulate(20)(number => linked(s"a$number"))) should have size 20
    most.get shouldBe 3

  they should "not be waited for longer than a page may take" in:
    val never = CountDownLatch(1)
    val timelines = asking(
      request =>
        if request.uri.path.last == "a.svg" then never.await()
        ok("")
      ,
      200.millis
    )
    timelines(Vector(plain("a"), plain("b"))) shouldBe Map("b" -> TimelineFile.Drawn(None))

  they should "be left when the page is not needed any more" in:
    val timelines = asking: _ =>
      CountDownLatch(1).await()
      ok("")
    Thread.currentThread().interrupt()
    try an[InterruptedException] should be thrownBy timelines(Vector(plain("a")))
    finally Thread.interrupted(): Unit

  they should "be asked once for a picture, and again later for one that was not there" in:
    val sent = AtomicInteger()
    val now = AtomicReference(LiveWikiSpec.Start)
    val timelines = asking(
      request =>
        sent.incrementAndGet(): Unit
        if request.uri.path.last == "n.svg" then missing else ok("")
      ,
      10.seconds,
      () => now.get
    )
    val both = Vector(plain("a"), plain("n"))
    timelines(both) shouldBe timelines(both)
    sent.get shouldBe 2
    now.updateAndGet(_.plus(LiveWiki.KeptFor)): Unit
    timelines(both): Unit
    sent.get shouldBe 3
    now.updateAndGet(_.plus(Time.ofDays(30))): Unit
    timelines(Vector(plain("a"))): Unit
    sent.get shouldBe 3

  "The files of another place" should "not be asked for" in:
    for place <- Vector(
        "//example.org/w/images",
        "//upload.wikimedia.org.example.org/a",
        "http://upload.wikimedia.org/a",
        "/images"
      )
    do LiveTimelines.addressOf(place) shouldBe None
    for place <- Vector(Uploads, s"https:$Uploads") do
      LiveTimelines.addressOf(place) shouldBe Some(s"https:$Uploads/timeline")

private object LiveTimelinesSpec:

  private val Uploads = "//upload.wikimedia.org/wikipedia/xx"

  private def plain(name: String) = TimelineAsked(name, mayHaveLinks = false)
  private def linked(name: String) = TimelineAsked(name, mayHaveLinks = true)

  private def ok(body: String) = ResponseStub.adjust(body)
  private def missing = ResponseStub.adjust("", StatusCode.NotFound)

  private type Answering = GenericRequest[?, ?] => Response[StubBody]

  private def asking(answer: Answering): LiveTimelines =
    asking(answer, 10.seconds, () => Instant.now())

  private def asking(
      answer: Answering,
      within: FiniteDuration
  ): LiveTimelines = asking(answer, within, () => Instant.now())

  private def asking(
      answer: Answering,
      within: FiniteDuration,
      clock: () => Instant,
      answersWithin: FiniteDuration = 10.seconds
  ): LiveTimelines =
    val backend: Backend[Identity] = SyncBackendStub.whenRequestMatchesPartial:
      case request => answer(request)
    LiveTimelines(
      s"https:$Uploads/timeline",
      backend,
      UserAgent("Example/1.0"),
      within,
      answersWithin,
      clock
    )
