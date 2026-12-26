package ua.org.wikimedia.mediawiki4s.bots.popular

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import java.nio.file.Files
import java.time.{Duration, Instant}
import java.util.concurrent.atomic.AtomicReference

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.PageId

class CachedDirectorySpec extends AnyFlatSpec with Matchers:

  private val At = Instant.parse("2026-01-02T03:04:05Z")
  private val Wiki = "xx.wikipedia"

  /** A wiki whose redirect list is read at the instant `clock` holds, whose changes since any
    * instant are `changes`, recording what it is asked.
    */
  private final class Counting(clock: AtomicReference[Instant]) extends PageDirectory:
    val lists = AtomicReference(0)
    val titlesAsked = AtomicReference(Vector.empty[String])
    val idsAsked = AtomicReference(Vector.empty[PageId])
    val changesAsked = AtomicReference(Vector.empty[Instant])
    val changes = AtomicReference(RedirectChanges.None)
    val knows = AtomicReference(Set.empty[PageTitle])
    override def known(titles: Vector[PageTitle]): Map[PageTitle, Resolution] =
      titles.filter(knows.get.contains).map(title => title -> resolution(title.value)).toMap
    def redirectTargets(): RedirectTargets =
      lists.updateAndGet(_ + 1)
      val builder = RedirectTargets.builder(clock.get, RedirectSource.Api)
      builder.add(PageId(5), PageTitle("A"))
      builder.result()
    def resolve(titles: Vector[PageTitle]): Map[PageTitle, Resolution] =
      titlesAsked.updateAndGet(_ ++ titles.map(_.value))
      titles.map(title => title -> resolution(title.value)).toMap
    def lookup(ids: Vector[PageId]): Map[PageId, PageNow] =
      idsAsked.updateAndGet(_ ++ ids)
      ids.map(id => id -> PageNow.Gone).toMap
    def redirectsOf(ids: Vector[PageId]): Map[PageId, Vector[RedirectPage]] = Map.empty
    def redirectChangesSince(since: Instant): RedirectChanges =
      changesAsked.updateAndGet(_ :+ since)
      changes.get

  /** "C" leads nowhere; any other title through "{title} via" to the article "{title} now". */
  private def resolution(title: String): Resolution =
    Resolution(
      Option.when(title != "C")(Article(PageId(1), PageTitle(s"$title now"))),
      Vector(PageTitle(s"$title via"))
    )

  private final class Setup:
    val clock = AtomicReference(At)
    val wiki = Counting(clock)
    val store = RedirectStore(Files.createTempDirectory("cached-directory"))
    def cached(): CachedDirectory = CachedDirectory(wiki, store, Wiki, () => clock.get)

  private def listed(redirects: RedirectTargets): Vector[(PageId, String)] =
    val rows = Vector.newBuilder[(PageId, String)]
    redirects.foreach((id, target) => rows += (id -> target.value))
    rows.result()

  private val Many = 20000

  "redirectTargets" should "read the wiki once, then the store with the changes since, within a day" in {
    val setup = Setup()
    setup.cached().redirectTargets()
    setup.wiki.changesAsked.get shouldBe empty
    setup.clock.set(At.plus(Duration.ofHours(1)))
    setup.wiki.changes.set(
      RedirectChanges(
        Set.empty,
        Vector(RedirectPage(PageId(6), PageTitle("B"))),
        Set(PageTitle("B")),
        0
      )
    )
    val second = setup.cached().redirectTargets()
    listed(second) shouldBe Vector(PageId(5) -> "A", PageId(6) -> "B")
    second.readAt shouldBe At.plus(Duration.ofHours(1))
    setup.clock.set(At.plus(Duration.ofHours(2)))
    setup.wiki.changes.set(RedirectChanges(Set(PageId(5)), Vector.empty, Set(PageTitle("A")), 0))
    listed(setup.cached().redirectTargets()) shouldBe Vector(PageId(6) -> "B")
    setup.wiki.lists.get shouldBe 1
    setup.wiki.changesAsked.get shouldBe
      Vector(At, At.plus(Duration.ofHours(1))).map(_.minus(RedirectChanges.Overlap))
  }

  it should "read the wiki again after a day" in {
    val setup = Setup()
    setup.cached().redirectTargets()
    setup.clock.set(At.plus(RedirectStore.MaxAge))
    setup.cached().redirectTargets().readAt shouldBe At.plus(RedirectStore.MaxAge)
    setup.wiki.lists.get shouldBe 2
  }

  it should "read the wiki again a day after the list was read whole, however often it was brought up to date" in {
    val setup = Setup()
    setup.cached().redirectTargets()
    setup.clock.set(At.plus(Duration.ofHours(12)))
    setup.cached().redirectTargets()
    setup.clock.set(At.plus(RedirectStore.MaxAge))
    setup.cached().redirectTargets().firstReadAt shouldBe At.plus(RedirectStore.MaxAge)
    setup.wiki.lists.get shouldBe 2
  }

  it should "keep the stored list and its resolutions when a change since is hidden from the reader" in {
    val setup = Setup()
    setup.cached().resolve(Vector(PageTitle("A")))
    setup.clock.set(At.plus(Duration.ofHours(1)))
    setup.wiki.changes.set(RedirectChanges(Set.empty, Vector.empty, Set.empty, 1))
    val directory = setup.cached()
    directory.redirectTargets().readAt shouldBe At.plus(Duration.ofHours(1))
    directory.resolve(Vector(PageTitle("A")))
    setup.wiki.lists.get shouldBe 1
    setup.wiki.titlesAsked.get shouldBe Vector("A")
  }

  it should "ask the wiki once per instance however often it is called" in {
    val setup = Setup()
    val directory = setup.cached()
    directory.redirectTargets()
    directory.redirectTargets()
    setup.wiki.lists.get shouldBe 1
  }

  "resolve" should "ask the wiki only for titles not yet resolved for this redirect list" in {
    val setup = Setup()
    setup.cached().resolve(Vector(PageTitle("A"), PageTitle("B")))
    setup.clock.set(At.plus(Duration.ofHours(1)))
    setup.cached().resolve(Vector(PageTitle("A"), PageTitle("B"), PageTitle("C"))) shouldBe Map(
      "A" -> resolution("A"),
      "B" -> resolution("B"),
      "C" -> resolution("C")
    )
    setup.wiki.titlesAsked.get shouldBe Vector("A", "B", "C")
  }

  it should "ask again for a title when a change since touched it, a title it passed or its article" in {
    val setup = Setup()
    setup.cached().resolve(Vector(PageTitle("A"), PageTitle("B"), PageTitle("C"), PageTitle("D")))
    setup.clock.set(At.plus(Duration.ofHours(1)))
    setup.wiki.changes.set(
      RedirectChanges(
        Set.empty,
        Vector.empty,
        Set(PageTitle("A now"), PageTitle("B via"), PageTitle("C")),
        0
      )
    )
    setup.cached().resolve(Vector(PageTitle("A"), PageTitle("B"), PageTitle("C"), PageTitle("D")))
    setup.wiki.titlesAsked.get shouldBe Vector("A", "B", "C", "D", "A", "B", "C")
  }

  it should "never ask for a target the list came with, in this count or a later one" in {
    val setup = Setup()
    setup.wiki.knows.set(Set(PageTitle("A")))
    setup.cached().redirectTargets().size shouldBe 1
    // A later count, whose directory no longer has the dump the list came from.
    setup.wiki.knows.set(Set.empty)
    setup.clock.set(At.plus(Duration.ofHours(1)))
    setup.cached().resolve(Vector(PageTitle("A"), PageTitle("B"))) shouldBe Map(
      "A" -> resolution("A"),
      "B" -> resolution("B")
    )
    setup.wiki.titlesAsked.get shouldBe Vector("B")
  }

  it should "take no longer a title when there are many, kept and asked" in {
    val setup = Setup()
    val titles = Vector.tabulate(Many * 2)(n => PageTitle(s"T${n.toString}"))
    setup.cached().resolve(titles.take(Many))
    val began = System.nanoTime
    setup.cached().resolve(titles).size shouldBe titles.size
    // Well under a second; it took minutes while each title joined the two maps again.
    Duration.ofNanos(System.nanoTime - began) should be < Duration.ofSeconds(15)
  }

  it should "not reuse titles resolved for an older redirect list" in {
    val setup = Setup()
    setup.cached().resolve(Vector(PageTitle("A")))
    setup.clock.set(At.plus(RedirectStore.MaxAge))
    setup.cached().resolve(Vector(PageTitle("A")))
    setup.wiki.titlesAsked.get shouldBe Vector("A", "A")
    setup.wiki.lists.get shouldBe 2
  }

  "lookup" should "go to the wiki" in {
    val setup = Setup()
    setup.cached().lookup(Vector(PageId(7))) shouldBe Map(PageId(7) -> PageNow.Gone)
    setup.wiki.idsAsked.get shouldBe Vector(PageId(7))
  }
