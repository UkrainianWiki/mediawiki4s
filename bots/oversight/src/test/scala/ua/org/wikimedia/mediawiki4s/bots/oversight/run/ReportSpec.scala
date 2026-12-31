package ua.org.wikimedia.mediawiki4s.bots.oversight.run

import ua.org.wikimedia.mediawiki4s.bots.oversight.{FakeCentral, RunScene}
import ua.org.wikimedia.mediawiki4s.bots.oversight.plan.{
  HandOff,
  HandOffReason,
  Plan,
  SitePlan,
  Stop
}
import ua.org.wikimedia.mediawiki4s.bots.oversight.site.{
  CleanEdit,
  CleanKind,
  ItemRef,
  Kind,
  Outcome,
  Part,
  Suppression
}
import ua.org.wikimedia.mediawiki4s.bots.oversight.text.NameLevel
import ua.org.wikimedia.mediawiki4s.bots.oversight.write.{LockResult, SiteOutcome, Verification}
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import java.util.Locale
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.session.UserRight
import ua.org.wikimedia.mediawiki4s.id.{LogId, PageId, RevisionId}

class ReportSpec extends AnyFlatSpec with Matchers:
  import RunScene.*

  /** The three texts of one run of a scene. */
  private final case class Texts3(render: String, handOffs: String, planFile: String)

  private def texts(
      level: NameLevel,
      steward: Boolean,
      refuseSuppress: Boolean = false,
      refuseClean: Boolean = false,
      lockOutcome: Outcome = Outcome.Done,
      during: Boolean = false
  ): Texts3 =
    val scene = RunScene(level = level)
    val central = Option.when(steward) {
      val c = FakeCentral()
      c.register(Vandal, 3, attached = Vector(scene.site))
      c.grant("centralauth-lock", "centralauth-suppress")
      c
    }
    val found = scene.findings
    val plan = scene.plan(found, central)
    val writer =
      if refuseSuppress || refuseClean then Refusing(scene.fake.writer, refuseSuppress, refuseClean)
      else scene.fake.writer
    val outcome = scene.apply(plan.sites.head, writer)
    if during then scene.fake.edit("Article", Vandal, s"$Street $Person", s"$Person", t(200))
    val global = plan.global.map(_ => lockOutcome)
    val lock = LockResult.on(scene.site, plan.global, global, central.flatMap(_.account(Account)))
    val check = scene.verify(plan.sites.head, found, lock)
    Texts3(
      Report.render(plan, global, Vector(outcome), Vector(check)),
      Report.handOffs(plan, Vector(outcome)),
      Report.planFile(plan)
    )

  private val runs: Vector[Texts3] =
    for
      level <- Vector(NameLevel.Metadata, NameLevel.Everywhere)
      run <- Vector(
        texts(level, steward = false),
        texts(level, steward = false, during = true),
        texts(level, steward = false, refuseSuppress = true),
        texts(level, steward = false, refuseClean = true),
        texts(level, steward = true),
        texts(level, steward = true, lockOutcome = Outcome.Refused("x")),
        texts(level, steward = true, lockOutcome = Outcome.Failed("IllegalStateException"))
      )
    yield run

  "Report" should "never contain a string or the name" in {
    val forbidden = Vector(Street, Person, Vandal).map(_.toLowerCase(Locale.ROOT))
    for run <- runs; text <- Vector(run.render, run.handOffs, run.planFile) do
      text should not be empty
      val folded = text.toLowerCase(Locale.ROOT)
      forbidden.foreach(f => folded should not include f)
    runs.foreach(_.planFile should not include "█")
  }

  it should "list the hand-offs with ids, parts, reasons and links" in {
    val list = texts(NameLevel.Metadata, steward = false, refuseClean = true).handOffs
    list should include("Special:AbuseLog/7")
    list should include regex """index\.php\?curid=\d+&action=delete"""
    list should include("TitleCarriesString")
    list should include("HideName")
    list should include("CleanEditStopped")
    list.linesIterator.filter(_.contains("CleanEditStopped")).foreach { line =>
      line should include regex """Revision \d+"""
      line should include("Text")
    }
  }

  it should "hand off a file the account uploaded by ids, never by its title" in {
    val scene = RunScene()
    val upload = scene.fake.upload(s"File:$Person.jpg", Vandal, t(20))
    val found = scene.findings
    val plan = scene.plan(found)
    val outcome = scene.apply(plan.sites.head)
    val pageId = scene.fake.pageId(s"File:$Person.jpg")
    val list = Report.handOffs(plan, Vector(outcome))
    list should include(
      s"wiki a: Logging $upload; hide -; reason FileUploaded; " +
        s"link index.php?curid=$pageId&action=history"
    )
    Report.planFile(plan) should include(
      s"handoff a reason=FileUploaded item=Logging:$upload hide=- " +
        s"link=index.php?curid=$pageId&action=history"
    )
    val render =
      Report.render(plan, None, Vector(outcome), Vector(scene.verify(plan.sites.head, found)))
    render should include("FileUploaded 1")
    for text <- Vector(list, Report.planFile(plan), render) do text should not include Person
  }

  it should "say what was done, failed and left on each wiki" in {
    val report =
      texts(NameLevel.Metadata, steward = true, lockOutcome = Outcome.Refused("x")).render
    report should include("global lock")
    report should include("refused x")
    report should include("wiki a")
  }

  "planFile" should "write one action per line, with ids and part names only" in {
    val a = Site("a", uri"http://localhost/a/api.php")
    val b = Site("b", uri"http://localhost/b/api.php")
    val ref = ItemRef(a, Kind.Revision, RevisionId(12), Some(PageId(3)), Some(PageTitle("Title")))
    val plan = Plan(
      Some(Stop.GlobalLock(true)),
      Vector(
        SitePlan(
          a,
          2,
          Some(Stop.LocalBlock(a, hideName = false, reblock = false)),
          Vector(
            CleanEdit(
              a,
              PageId(3),
              PageTitle("Title"),
              RevisionId(12),
              CleanKind.Restore(RevisionId(11)),
              "pre █"
            ),
            CleanEdit(
              a,
              PageId(4),
              PageTitle("Title"),
              RevisionId(14),
              CleanKind.Undo(Vector(RevisionId(14), RevisionId(13))),
              "pre"
            ),
            CleanEdit(a, PageId(5), PageTitle("Title"), RevisionId(15), CleanKind.Redact, "pre")
          ),
          Vector(
            Suppression(
              a,
              Kind.Revision,
              None,
              Vector(RevisionId(10), RevisionId(12)),
              Set(Part.Summary, Part.Text)
            ),
            Suppression(
              a,
              Kind.Archive,
              Some(PageTitle("Title")),
              Vector(RevisionId(20)),
              Set(Part.Author)
            ),
            Suppression(a, Kind.Logging, None, Vector(LogId(30)), Set(Part.Target))
          ),
          Vector(
            HandOff(
              a,
              Some(ref),
              Set(Part.Text),
              HandOffReason.NoRight(UserRight.Suppressrevision),
              None
            ),
            HandOff(
              a,
              None,
              Set.empty,
              HandOffReason.AbuseLog,
              Some("Special:AbuseLog/7")
            )
          )
        ),
        SitePlan(b, 0, None, Vector.empty, Vector.empty, Vector.empty)
      )
    )
    Report.planFile(plan).linesIterator.toVector shouldBe Vector(
      "oversight-plan 1",
      "global lock hide=yes",
      "site a oversighters=2",
      "block a hide-name=no",
      "clean a page=3 base=12 kind=restore:11",
      "clean a page=4 base=14 kind=undo:14,13",
      "clean a page=5 base=15 kind=redact",
      "suppress a type=Revision ids=10,12 hide=Text,Summary",
      "suppress a type=Archive ids=20 hide=Author",
      "suppress a type=Logging ids=30 hide=Target",
      "handoff a reason=NoRight:suppressrevision item=Revision:12 hide=Text link=-",
      "handoff a reason=AbuseLog item=- hide=- link=Special:AbuseLog/7",
      "site b oversighters=0"
    )
  }

  it should "name each revision suppression's page and list the wikis not searched" in {
    val a = Site("a", uri"http://localhost/a/api.php")
    val plan = Plan(
      None,
      Vector(
        SitePlan(
          a,
          1,
          None,
          Vector.empty,
          Vector(
            Suppression(
              a,
              Kind.Revision,
              None,
              Vector(RevisionId(10), RevisionId(12)),
              Set(Part.Text),
              Some(PageId(3))
            ),
            Suppression(a, Kind.Logging, None, Vector(LogId(30)), Set(Part.Target))
          ),
          Vector.empty
        )
      )
    )
    Report
      .planFile(plan, Vector("xxwiki"), Declined.Nothing)
      .linesIterator
      .toVector shouldBe Vector(
      "oversight-plan 1",
      "site a oversighters=1",
      "suppress a type=Revision page=3 ids=10,12 hide=Text",
      "suppress a type=Logging ids=30 hide=Target",
      "unsearched xxwiki"
    )
    val stopped = SiteOutcome(
      Site("b", uri"http://localhost/b/api.php"),
      Some(Outcome.Done),
      Vector.empty,
      Vector.empty,
      Vector.empty
    )
    val report = Report.render(
      plan,
      None,
      Vector(stopped),
      Vector.empty,
      Vector(NotSearched("xxwiki", "no address"), NotSearched("b", "ApiError(badvalue)")),
      Declined.Nothing
    )
    report.linesIterator.toVector.takeRight(3) shouldBe Vector(
      "wiki xxwiki: not searched: no address",
      "wiki b: not searched: ApiError(badvalue)",
      "  stop before the search: done"
    )
  }

  it should "show the hiding of the block's own log entry, in the report and the saved plan" in {
    val a = Site("a", uri"http://localhost/a/api.php")
    val block = new Stop.LocalBlock(a, hideName = false, reblock = false, hideEntry = true)
    val plan =
      Plan(None, Vector(SitePlan(a, 1, Some(block), Vector.empty, Vector.empty, Vector.empty)))
    val out = SiteOutcome(
      a,
      Some(Outcome.Done),
      Vector.empty,
      Vector.empty,
      Vector.empty,
      Some(Outcome.Done)
    )
    Report.render(plan, None, Vector(out), Vector.empty).linesIterator.toVector should contain(
      "  stop: block (hide name no): done; its log entry hidden: done"
    )
    Report.planFile(plan).linesIterator.toVector should contain(
      "block a hide-name=no hide-entry=yes"
    )
  }

  it should "say a declined lock was not applied, in the report and the saved plan" in {
    val a = Site("a", uri"http://localhost/a/api.php")
    val plan = Plan(None, Vector(SitePlan(a, 1, None, Vector.empty, Vector.empty, Vector.empty)))
    val declined = Declined(Some(Stop.GlobalLock(true)), Map("a" -> Report.DeclinedState))
    val report = Report.render(plan, None, Vector.empty, Vector.empty, Vector.empty, declined)
    report.linesIterator.toVector.take(2) shouldBe
      Vector("global lock: declined (not applied)", "wiki a: not applied (lock declined)")
    Report.planFile(plan, Vector.empty, declined).linesIterator.toVector.take(2) shouldBe
      Vector("oversight-plan 1", "global lock hide=yes declined=yes")
  }

  it should "read check where the search saw near misses, with their count" in {
    val a = Site("a", uri"http://localhost/a/api.php")
    val sp = SitePlan(a, 1, None, Vector.empty, Vector.empty, Vector.empty, nearMisses = 3)
    val clean = Verification(a, Vector.empty, Vector.empty, 0, accountStopped = true, false)
    Report.state(sp, None, Some(clean)) shouldBe "check"
    Report.state(sp.copy(nearMisses = 0), None, Some(clean)) shouldBe "clean"
    val report = Report.render(Plan(None, Vector(sp)), None, Vector.empty, Vector(clean))
    report.linesIterator.toVector should contain(
      "  near misses: 3 (a string or the name glued to letters or digits: read by hand)"
    )
  }
