package ua.org.wikimedia.mediawiki4s.bots.popular

import java.nio.file.Files
import java.time.{Duration, Instant}
import java.util.concurrent.atomic.AtomicReference

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.PageId

class CachedDirectorySpec extends AnyFlatSpec with Matchers:

  private val At = Instant.parse("2026-01-02T03:04:05Z")
  private val Wiki = "xx.wikipedia"

  /** A wiki whose redirect list is read at the instant `clock` holds, recording what it is asked.
    */
  private final class Counting(clock: AtomicReference[Instant]) extends PageDirectory:
    val lists = AtomicReference(0)
    val titlesAsked = AtomicReference(Vector.empty[String])
    val idsAsked = AtomicReference(Vector.empty[PageId])
    def redirectTargets(): RedirectTargets =
      lists.updateAndGet(_ + 1)
      val builder = RedirectTargets.builder(clock.get)
      builder.add(PageId(5), "A")
      builder.result()
    def articlesAt(titles: Vector[String]): Map[String, Option[Article]] =
      titlesAsked.updateAndGet(_ ++ titles)
      titles
        .map(title => title -> Option.when(title != "C")(Article(PageId(1), s"$title now")))
        .toMap
    def lookup(ids: Vector[PageId]): Map[PageId, PageNow] =
      idsAsked.updateAndGet(_ ++ ids)
      ids.map(id => id -> PageNow.Gone).toMap
    def redirectsOf(ids: Vector[PageId]): Map[PageId, Vector[RedirectPage]] = Map.empty

  private final class Setup:
    val clock = AtomicReference(At)
    val wiki = Counting(clock)
    val store = RedirectStore(Files.createTempDirectory("cached-directory"))
    def cached(): CachedDirectory = CachedDirectory(wiki, store, Wiki, () => clock.get)

  "redirectTargets" should "read the wiki once and then the store, within a day" in {
    val setup = Setup()
    val first = setup.cached().redirectTargets()
    setup.clock.set(At.plus(Duration.ofHours(1)))
    val second = setup.cached().redirectTargets()
    setup.wiki.lists.get shouldBe 1
    second.readAt shouldBe At
    second.targetOf(PageId(5)) shouldBe first.targetOf(PageId(5))
  }

  it should "read the wiki again after a day" in {
    val setup = Setup()
    setup.cached().redirectTargets()
    setup.clock.set(At.plus(RedirectStore.MaxAge))
    setup.cached().redirectTargets().readAt shouldBe At.plus(RedirectStore.MaxAge)
    setup.wiki.lists.get shouldBe 2
  }

  it should "ask the wiki once per instance however often it is called" in {
    val setup = Setup()
    val directory = setup.cached()
    directory.redirectTargets()
    directory.redirectTargets()
    setup.wiki.lists.get shouldBe 1
  }

  "articlesAt" should "ask the wiki only for titles not yet resolved for this redirect list" in {
    val setup = Setup()
    setup.cached().articlesAt(Vector("A", "B"))
    setup.clock.set(At.plus(Duration.ofHours(1)))
    setup.cached().articlesAt(Vector("A", "B", "C")) shouldBe Map(
      "A" -> Some(Article(PageId(1), "A now")),
      "B" -> Some(Article(PageId(1), "B now")),
      "C" -> None
    )
    setup.wiki.titlesAsked.get shouldBe Vector("A", "B", "C")
  }

  it should "not reuse titles resolved for an older redirect list" in {
    val setup = Setup()
    setup.cached().articlesAt(Vector("A"))
    setup.clock.set(At.plus(RedirectStore.MaxAge))
    setup.cached().articlesAt(Vector("A"))
    setup.wiki.titlesAsked.get shouldBe Vector("A", "A")
    setup.wiki.lists.get shouldBe 2
  }

  "lookup" should "go to the wiki" in {
    val setup = Setup()
    setup.cached().lookup(Vector(PageId(7))) shouldBe Map(PageId(7) -> PageNow.Gone)
    setup.wiki.idsAsked.get shouldBe Vector(PageId(7))
  }
