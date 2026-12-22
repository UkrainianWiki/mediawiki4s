package ua.org.wikimedia.mediawiki4s.bots.popular

import java.time.{Duration, Instant, LocalDate, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.pageviews.{PageviewsError, RedirectRow}

class DumpedRedirectsSpec extends AnyFlatSpec with Matchers:

  private val Run = LocalDate.of(2026, 12, 1)
  private val RunStart = Instant.parse("2026-12-01T00:00:00Z")
  private val Now = Instant.parse("2026-12-22T10:00:00Z")

  private def row(id: Long, ns: Int, title: String, interwiki: Option[String]) =
    RedirectRow(PageId(id), ns, title, interwiki, None)

  /** A dump whose newest run is `run`, of the rows `rows`, or failing to read. */
  private final class Table(
      run: Option[LocalDate],
      rows: Either[RuntimeException, Vector[RedirectRow]]
  ) extends RedirectTable:
    def latestRun(): Option[LocalDate] = run
    def rows(of: LocalDate)(use: RedirectRow => Unit): Int =
      of shouldBe Run
      rows.fold(e => throw e, all => { all.foreach(use); all.size })

  /** The wiki: its API list holds one redirect; `changed` are the changes since the dump. */
  private final class Site(changed: RedirectChanges) extends NoRedirectList:
    val asked = AtomicReference(Vector.empty[String])
    override def redirectTargets(): RedirectTargets =
      asked.updateAndGet(_ :+ "list")
      val builder = RedirectTargets.builder(Now, RedirectSource.Api)
      builder.add(PageId(1), "From the API")
      builder.result()
    override def redirectChangesSince(since: Instant): RedirectChanges =
      asked.updateAndGet(_ :+ s"changed since ${since.toString}")
      changed
    def lookup(ids: Vector[PageId]): Map[PageId, PageNow] =
      ids.map(id => id -> PageNow.Gone).toMap
    def redirectsOf(ids: Vector[PageId]): Map[PageId, Vector[RedirectPage]] = Map.empty

  private def read(table: RedirectTable, site: Site): (RedirectTargets, Vector[RedirectStep]) =
    val steps = AtomicReference(Vector.empty[RedirectStep])
    val read = DumpedRedirects(site, table, () => Now, step => steps.updateAndGet(_ :+ step): Unit)
      .redirectTargets()
    (read, steps.get)

  private def listed(redirects: RedirectTargets): Vector[(PageId, String)] =
    val rows = Vector.newBuilder[(PageId, String)]
    redirects.foreach((id, target) => rows += (id -> target))
    rows.result()

  private def changes(removed: Set[PageId], redirects: Vector[RedirectPage], hidden: Int) =
    RedirectChanges(removed, redirects, Set.empty, hidden)

  private val dumped = Table(
    Some(Run),
    Right(
      Vector(
        row(5, 0, "A_b", None),
        row(6, 4, "Rules", None),
        row(7, 0, "Elsewhere", Some("de")),
        row(8, 0, "Old_target", None),
        row(10, 0, "Deleted_since", None)
      )
    )
  )

  "redirectTargets" should "take the dump's redirects into articles, with the changes since its day" in {
    val site = Site(
      changes(
        Set(PageId(10)),
        Vector(RedirectPage(PageId(8), "Retargeted"), RedirectPage(PageId(9), "New")),
        0
      )
    )
    val (redirects, steps) = read(dumped, site)
    listed(redirects) shouldBe Vector(
      PageId(5) -> "A b",
      PageId(8) -> "Retargeted",
      PageId(9) -> "New"
    )
    redirects.source shouldBe RedirectSource.Dump(Run)
    redirects.readAt shouldBe Now
    site.asked.get shouldBe Vector(s"changed since ${RunStart.toString}")
    steps shouldBe Vector(
      RedirectStep.FromDump(Run, 5),
      RedirectStep.ChangedSince(RunStart, 1, 2)
    )
  }

  it should "read the wiki's list when a change since the dump is hidden from the reader" in {
    val site = Site(changes(Set.empty, Vector.empty, 2))
    val (redirects, steps) = read(dumped, site)
    listed(redirects) shouldBe Vector(PageId(1) -> "From the API")
    redirects.source shouldBe RedirectSource.Api
    site.asked.get shouldBe Vector(s"changed since ${RunStart.toString}", "list")
    steps shouldBe Vector(RedirectStep.FromDump(Run, 5), RedirectStep.HiddenChanges(RunStart, 2))
  }

  it should "read the wiki's list when there is no dump" in {
    val site = Site(RedirectChanges.None)
    val (redirects, steps) = read(Table(None, Right(Vector.empty)), site)
    listed(redirects) shouldBe Vector(PageId(1) -> "From the API")
    redirects.source shouldBe RedirectSource.Api
    site.asked.get shouldBe Vector("list")
    steps shouldBe Vector(RedirectStep.NoDump)
  }

  it should "read the wiki's list when the dump is older than the recent changes reach" in {
    val old = LocalDate.of(2026, 11, 22)
    val site = Site(RedirectChanges.None)
    val (redirects, steps) = read(Table(Some(old), Right(Vector.empty)), site)
    redirects.source shouldBe RedirectSource.Api
    steps shouldBe Vector(RedirectStep.DumpTooOld(old))
    Duration.between(old.atStartOfDay().toInstant(ZoneOffset.UTC), Now) should be >
      DumpedRedirects.Reach
  }

  it should "read the wiki's list when the dump cannot be read" in {
    val site = Site(RedirectChanges.None)
    val broken = Table(Some(Run), Left(PageviewsError.Damaged("redirect table: cut short")))
    val (redirects, steps) = read(broken, site)
    redirects.source shouldBe RedirectSource.Api
    steps shouldBe Vector(RedirectStep.DumpUnreadable("damaged dump: redirect table: cut short"))
  }

  "DumpedRedirects" should "leave the lookups to the wiki" in {
    DumpedRedirects(
      Site(RedirectChanges.None),
      Table(None, Right(Vector.empty)),
      () => Now,
      _ => ()
    )
      .lookup(Vector(PageId(3))) shouldBe Map(PageId(3) -> PageNow.Gone)
  }
