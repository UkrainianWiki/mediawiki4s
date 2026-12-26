package ua.org.wikimedia.mediawiki4s.bots.popular

import java.io.{IOException, InputStream}
import java.nio.channels.ClosedByInterruptException
import java.nio.file.{AccessDeniedException, FileSystemException}
import java.time.{Duration, Instant, LocalDate, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import ua.org.wikimedia.mediawiki4s.dumps.{DumpError, DumpSite, Http, PageRow, RedirectRow}
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, TitleText}

class DumpedRedirectsSpec extends AnyFlatSpec with Matchers:

  private val Run = LocalDate.of(2026, 12, 1)
  private val Since = Instant.parse("2026-11-30T00:00:00Z")
  private val Now = Instant.parse("2026-12-22T10:00:00Z")
  private val ApiRead = Instant.parse("2026-12-22T09:00:00Z")
  private val MainPage = PageTitle("Головна сторінка")

  private def row(id: Long, ns: Namespace, title: String, interwiki: Option[String]) =
    RedirectRow(PageId(id), ns, TitleText(title), interwiki, None)

  private def page(id: Long, ns: Namespace, title: String, redirect: Boolean) =
    PageRow(PageId(id), ns, TitleText(title), redirect)

  /** A run's two tables, or a failure to give the run or to read a table. */
  private final class Tables(
      run: () => Option[LocalDate],
      redirectRows: Either[Exception, Vector[RedirectRow]],
      pageRows: Vector[PageRow]
  ) extends DumpTables:
    def latestRun(): Option[LocalDate] = run()
    def redirects(of: LocalDate)(use: RedirectRow => Unit): Long =
      of shouldBe Run
      redirectRows.fold(e => throw e, all => { all.foreach(use); all.size.toLong })
    def pages(of: LocalDate)(use: PageRow => Unit): Long =
      of shouldBe Run
      pageRows.foreach(use)
      pageRows.size.toLong

  /** The wiki: its API list holds one redirect; `changed` are the changes since any instant. */
  private final class Site(changed: RedirectChanges) extends NoRedirectList:
    val asked = AtomicReference(Vector.empty[String])
    override def redirectTargets(): RedirectTargets =
      asked.updateAndGet(_ :+ "list")
      val builder = RedirectTargets.builder(ApiRead, RedirectSource.Api)
      builder.add(PageId(1), PageTitle("From the API"))
      builder.result()
    override def redirectChangesSince(since: Instant): RedirectChanges =
      asked.updateAndGet(_ :+ s"changed since ${since.toString}")
      changed
    override def resolve(titles: Vector[PageTitle]): Map[PageTitle, Resolution] =
      asked.updateAndGet(_ :+ s"resolve ${titles.map(_.value).mkString(", ")}")
      titles.map(_ -> Resolution(None, Vector(PageTitle("asked")))).toMap
    def lookup(ids: Vector[PageId]): Map[PageId, PageNow] =
      ids.map(id => id -> PageNow.Gone).toMap
    def redirectsOf(ids: Vector[PageId]): Map[PageId, Vector[RedirectPage]] = Map.empty

  private final class Read(tables: DumpTables, site: Site):
    val steps = AtomicReference(Vector.empty[RedirectStep])
    val advanced = AtomicReference(Vector.empty[Progress])
    val directory =
      DumpedRedirects(
        site,
        tables,
        () => MainPage,
        () => Now,
        step => steps.updateAndGet(_ :+ step): Unit,
        progress => advanced.updateAndGet(_ :+ progress): Unit
      )
    lazy val redirects: RedirectTargets = directory.redirectTargets()

  private def listed(redirects: RedirectTargets): Vector[(PageId, String)] =
    val rows = Vector.newBuilder[(PageId, String)]
    redirects.foreach((id, target) => rows += (id -> target.value))
    rows.result()

  private def changes(removed: Set[PageId], redirects: Vector[RedirectPage], hidden: Int) =
    RedirectChanges(removed, redirects, redirects.map(_.title).toSet, hidden)

  private val redirectRows = Vector(
    row(5, Namespace.Main, "A_b", None),
    row(6, Namespace.Project, "Rules", None),
    row(7, Namespace.Main, "Elsewhere", Some("de")),
    row(8, Namespace.Main, "Old_target", None),
    row(10, Namespace.Main, "Deleted_since", None)
  )

  private val pageRows = Vector(
    page(5, Namespace.Main, "To_A_b", true),
    page(8, Namespace.Main, "To_old_target", true),
    page(10, Namespace.Main, "Deleted_since_redirect", true),
    page(11, Namespace.Main, "A_b", false),
    page(12, Namespace.Main, "Old_target", false),
    page(13, Namespace.Project, "Rules", false)
  )

  private def dumped = Tables(() => Some(Run), Right(redirectRows), pageRows)

  "redirectTargets" should "take the run's redirects into articles, with the changes since a day before it" in {
    val site = Site(
      changes(
        Set(PageId(10)),
        Vector(
          RedirectPage(PageId(8), PageTitle("Retargeted")),
          RedirectPage(PageId(9), PageTitle("New"))
        ),
        0
      )
    )
    val read = Read(dumped, site)
    listed(read.redirects) shouldBe Vector(
      PageId(5) -> "A b",
      PageId(8) -> "Retargeted",
      PageId(9) -> "New"
    )
    read.redirects.source shouldBe RedirectSource.Dump(Run)
    read.redirects.readAt shouldBe Now
    site.asked.get shouldBe Vector(s"changed since ${Since.toString}")
    read.steps.get shouldBe Vector(
      RedirectStep.FromDump(Run, 5, 6),
      RedirectStep.ChangedSince(Since, 1, 2)
    )
  }

  it should "tell how far it is by the pages' ids, up to the last redirect's" in {
    val site = DumpSite(Map("20261201" -> dumpedJobs))
    val read = Read(DumpTables(site.dumps, Wiki), Site(RedirectChanges.None))
    listed(read.redirects).size shouldBe 2
    read.advanced.get shouldBe Vector(
      Progress(Phase.Redirects, 0, None),
      Progress(Phase.Redirects, 5, Some(8)),
      Progress(Phase.Redirects, 6, Some(8)),
      Progress(Phase.Redirects, 11, Some(8))
    )
  }

  it should "keep to the dump and the visible changes when a change since is hidden from the reader" in {
    val site = Site(changes(Set(PageId(10)), Vector.empty, 2))
    val read = Read(dumped, site)
    listed(read.redirects) shouldBe Vector(PageId(5) -> "A b", PageId(8) -> "Old target")
    read.redirects.source shouldBe RedirectSource.Dump(Run)
    site.asked.get shouldBe Vector(s"changed since ${Since.toString}")
    read.steps.get shouldBe Vector(
      RedirectStep.FromDump(Run, 5, 6),
      RedirectStep.HiddenChanges(Since, 2),
      RedirectStep.ChangedSince(Since, 1, 0)
    )
  }

  it should "read the wiki's list, with the changes since its read began, when there is no dump" in {
    val site = Site(changes(Set(PageId(1)), Vector(RedirectPage(PageId(2), PageTitle("Made"))), 0))
    val read = Read(Tables(() => None, Right(Vector.empty), Vector.empty), site)
    listed(read.redirects) shouldBe Vector(PageId(2) -> "Made")
    read.redirects.source shouldBe RedirectSource.Api
    read.redirects.readAt shouldBe Now
    read.redirects.firstReadAt shouldBe ApiRead
    val since = ApiRead.minus(RedirectChanges.Overlap)
    site.asked.get shouldBe Vector("list", s"changed since ${since.toString}")
    read.steps.get shouldBe Vector(RedirectStep.NoDump, RedirectStep.ChangedSince(since, 1, 1))
  }

  it should "read the wiki's list when the dump is older than the recent changes reach" in {
    val old = LocalDate.of(2026, 11, 23)
    val read =
      Read(Tables(() => Some(old), Right(Vector.empty), Vector.empty), Site(RedirectChanges.None))
    read.redirects.source shouldBe RedirectSource.Api
    read.steps.get.head shouldBe RedirectStep.DumpTooOld(old)
    Duration.between(old.atStartOfDay().toInstant(ZoneOffset.UTC), Now) should be >
      DumpedRedirects.Reach
  }

  it should "read the wiki's list when a table cannot be read" in {
    val broken =
      Tables(() => Some(Run), Left(DumpError.Damaged("redirect table: cut short")), pageRows)
    val read = Read(broken, Site(RedirectChanges.None))
    read.redirects.source shouldBe RedirectSource.Api
    read.steps.get.head shouldBe
      RedirectStep.DumpUnreadable("damaged dump: redirect table: cut short")
  }

  it should "read the wiki's list when the dumps' site fails or cannot be reached" in {
    val busy = Tables(
      () => throw DumpError.Http(429, "https://dumps.example.org/feed"),
      Right(Vector.empty),
      Vector.empty
    )
    val unreachable = Tables(
      () =>
        throw SttpClientException.ConnectException(
          basicRequest.get(uri"https://dumps.example.org/feed"),
          IOException("refused")
        ),
      Right(Vector.empty),
      Vector.empty
    )
    Seq(busy, unreachable).foreach { tables =>
      val read = Read(tables, Site(RedirectChanges.None))
      read.redirects.source shouldBe RedirectSource.Api
      read.steps.get.head shouldBe a[RedirectStep.DumpUnreadable]
    }
  }

  it should "read the wiki's list when a folder's table or listing may not be read" in {
    val table = "/dumps/xxwiki/20261201/xxwiki-20261201-redirect.sql.gz"
    val stale = FileSystemException(table, None.orNull, "Stale file handle")
    stale.initCause(IOException("Stale file handle")): Unit
    val nameless = IOException("Input/output error")
    val denied =
      Tables(() => throw AccessDeniedException("/dumps/xxwiki"), Right(Vector.empty), Vector.empty)
    Vector(
      denied -> "/dumps/xxwiki cannot be read (AccessDeniedException)",
      Tables(() => Some(Run), Left(stale), pageRows) -> s"$table cannot be read (IOException)",
      Tables(() => Some(Run), Left(nameless), pageRows) -> "a file cannot be read (IOException)"
    ).foreach { (tables, why) =>
      val read = Read(tables, Site(RedirectChanges.None))
      listed(read.redirects) shouldBe Vector(PageId(1) -> "From the API")
      read.steps.get.head shouldBe RedirectStep.DumpUnreadable(why)
    }
  }

  it should "not take an interrupt of a folder's read for a table that cannot be read" in {
    val site = Site(RedirectChanges.None)
    def closed(): Nothing =
      Thread.currentThread.interrupt()
      throw ClosedByInterruptException()
    val read = Read(Tables(() => closed(), Right(Vector.empty), Vector.empty), site)
    try a[ClosedByInterruptException] should be thrownBy read.redirects
    finally Thread.interrupted(): Unit
    read.steps.get shouldBe empty
    site.asked.get shouldBe empty
  }

  it should "not take an interrupt for a dump that cannot be read" in {
    val interrupted = Tables(
      () =>
        throw SttpClientException.ReadException(
          basicRequest.get(uri"https://dumps.example.org/status"),
          InterruptedException()
        ),
      Right(Vector.empty),
      Vector.empty
    )
    val cutByInterrupt = new InputStream:
      override def read(): Int = throw IOException("stopped", InterruptedException())
    val inBody = DumpSite(
      Map(
        "20261201" -> Vector(
          DumpSite.Job("redirect", Some(() => cutByInterrupt)),
          DumpSite.done("page", DumpedPages)
        )
      )
    )
    Seq(interrupted, DumpTables(inBody.dumps, Wiki)).foreach { tables =>
      val site = Site(RedirectChanges.None)
      val read = Read(tables, site)
      Http.interrupted(the[Exception] thrownBy read.redirects) shouldBe true
      read.steps.get shouldBe empty
      site.asked.get shouldBe empty
    }
  }

  private val Wiki = "xx.wikipedia"

  private val DumpedPages =
    "(5,0,'To_A_b',1,0,0.5,'20261130120000',NULL,105,20,'wikitext',NULL)," +
      "(6,0,'To_C',1,0,0.5,'20261130120000',NULL,106,20,'wikitext',NULL)," +
      "(11,0,'A_b',0,0,0.5,'20261130120000',NULL,111,20,'wikitext',NULL)"

  private val DumpedTargets =
    "(5,0,'A_b','',''),(6,0,'C',NULL,NULL),(7,0,'Elsewhere','de',''),(8,4,'Rules','','')"

  private val dumpedJobs =
    Vector(DumpSite.done("page", DumpedPages), DumpSite.done("redirect", DumpedTargets))

  "DumpTables" should "read both tables of the run it found, asking for its status once" in {
    val site = DumpSite(Map("20261101" -> dumpedJobs, "20261201" -> dumpedJobs))
    val read = Read(DumpTables(site.dumps, Wiki), Site(RedirectChanges.None))
    listed(read.redirects) shouldBe Vector(PageId(5) -> "A b", PageId(6) -> "C")
    read.steps.get.head shouldBe RedirectStep.FromDump(Run, 4, 3)
    read.directory.resolve(Vector(PageTitle("To A b"))) shouldBe
      Map(
        "To A b" -> Resolution(
          Some(Article(PageId(11), PageTitle("A b"))),
          Vector(PageTitle("A b"))
        )
      )
    site.requests shouldBe Vector(
      DumpSite.Listing,
      DumpSite.status("20261201"),
      DumpSite.file("20261201", "redirect"),
      DumpSite.file("20261201", "page")
    )
  }

  it should "read a run it did not find by its day" in {
    val site = DumpSite(Map("20261101" -> dumpedJobs, "20261201" -> dumpedJobs))
    val tables = DumpTables(site.dumps, Wiki)
    tables.latestRun() shouldBe Some(Run)
    tables.pages(LocalDate.of(2026, 11, 1))(_ => ()) shouldBe 3L
    site.requests.last shouldBe DumpSite.file("20261101", "page")
  }

  it should "leave the wiki's list to be read when the newest run has no redirect table" in {
    val without = dumpedJobs.filterNot(_.table == "redirect")
    val site = DumpSite(Map("20261101" -> dumpedJobs, "20261201" -> without))
    val read = Read(DumpTables(site.dumps, Wiki), Site(RedirectChanges.None))
    listed(read.redirects) shouldBe Vector(PageId(1) -> "From the API")
    read.redirects.source shouldBe RedirectSource.Api
    read.steps.get.head shouldBe
      RedirectStep.DumpUnreadable("no table redirect in the run xxwiki 20261201")
  }

  "redirectChangesSince" should "tell the hidden entries of a kept list's changes" in {
    val read = Read(dumped, Site(changes(Set.empty, Vector.empty, 3)))
    read.directory.redirectChangesSince(Now).hidden shouldBe 3
    read.steps.get shouldBe
      Vector(RedirectStep.HiddenChanges(Now, 3), RedirectStep.ChangedSince(Now, 0, 0))
  }

  "known" should "give what the run's tables settle, asking the wiki nothing" in {
    val site = Site(changes(Set.empty, Vector(RedirectPage(PageId(8), PageTitle("Retargeted"))), 0))
    val read = Read(dumped, site)
    read.directory.known(Vector(PageTitle("A b"))) shouldBe empty
    read.redirects
    val asked = site.asked.get
    read.directory.known(Vector(PageTitle("A b"), PageTitle("Rules"))) shouldBe Map(
      "A b" -> Resolution(Some(Article(PageId(11), PageTitle("A b"))), Vector.empty)
    )
    site.asked.get shouldBe asked
  }

  "resolve" should "resolve offline what the run's tables settle, and ask the wiki for the rest" in {
    val site = Site(changes(Set.empty, Vector(RedirectPage(PageId(8), PageTitle("Retargeted"))), 0))
    val read = Read(dumped, site)
    read.redirects
    read.directory.resolve(
      Vector(PageTitle("A b"), PageTitle("Old target"), PageTitle("Retargeted"), PageTitle("Rules"))
    ) shouldBe Map(
      "A b" -> Resolution(Some(Article(PageId(11), PageTitle("A b"))), Vector.empty),
      "Old target" -> Resolution(Some(Article(PageId(12), PageTitle("Old target"))), Vector.empty),
      "Retargeted" -> Resolution(None, Vector(PageTitle("asked"))),
      "Rules" -> Resolution(None, Vector(PageTitle("asked")))
    )
    site.asked.get.last shouldBe "resolve Retargeted, Rules"
    read.steps.get.last shouldBe RedirectStep.ResolvedOffline(2, 2)
  }

  it should "ask the wiki for every title when the list did not come from the dump" in {
    val site = Site(RedirectChanges.None)
    val read = Read(dumped, site)
    read.directory.resolve(Vector(PageTitle("A b"))) shouldBe Map(
      "A b" -> Resolution(None, Vector(PageTitle("asked")))
    )
    site.asked.get shouldBe Vector("resolve A b")
  }

  "DumpedRedirects" should "leave the lookups to the wiki" in {
    Read(
      Tables(() => None, Right(Vector.empty), Vector.empty),
      Site(RedirectChanges.None)
    ).directory
      .lookup(Vector(PageId(3))) shouldBe Map(PageId(3) -> PageNow.Gone)
  }
