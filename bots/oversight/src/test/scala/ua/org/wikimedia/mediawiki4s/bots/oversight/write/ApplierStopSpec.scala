package ua.org.wikimedia.mediawiki4s.bots.oversight.write

import ua.org.wikimedia.mediawiki4s.bots.oversight.{FakeSite, FakeWrite}
import ua.org.wikimedia.mediawiki4s.bots.oversight.plan.{HandOffReason, SitePlan, Stop}
import ua.org.wikimedia.mediawiki4s.bots.oversight.run.Report
import ua.org.wikimedia.mediawiki4s.bots.oversight.site.{
  CleanEdit,
  CleanKind,
  CleanResult,
  ItemOutcome,
  ItemRef,
  Kind,
  Outcome,
  Part,
  SiteWriter,
  Suppression,
  WikiSiteWriter
}
import ua.org.wikimedia.mediawiki4s.bots.oversight.text.Matcher
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.cli.StopSignal
import ua.org.wikimedia.mediawiki4s.id.{LogId, PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.user.UserName

/** The applier under a stop: a unit of writes started runs to its end, with the follow-ups that
  * cover what the bot itself just did; no other unit starts.
  */
class ApplierStopSpec extends AnyFlatSpec with Matchers:

  private val site = Site("a", uri"http://localhost/a/api.php")
  private val t0 = Instant.parse("2026-01-01T00:00:00Z")
  private val Street = "1 Example Street"
  private val matcher = Matcher(Seq(Street))
  private val texts = Texts.Default
  private val Name = "ExampleVandal"
  private val Account = UserName(Name)

  private def kinds(fake: FakeSite) =
    fake.writes.map(_.getClass.getSimpleName.takeWhile(_ != '('))

  /** A wiki with the account's string on two pages, and a plan to block, redact one and suppress
    * both revisions' text.
    */
  private final class Scene(hideEntry: Boolean = false):
    val fake = new FakeSite(site)
    fake.grant("block", "edit", "suppressrevision")
    fake.register(Name, 3)
    val rev1: RevisionId = fake.edit("Page", Name, s"a\n$Street\nb", "new", t0)
    val rev2: RevisionId = fake.edit("Other", Name, s"c\n$Street\nd", "new", t0.plusSeconds(1))
    val plan: SitePlan = SitePlan(
      site,
      1,
      Some(new Stop.LocalBlock(site, hideName = false, reblock = false, hideEntry = hideEntry)),
      Vector(
        CleanEdit(site, fake.pageId("Page"), PageTitle("Page"), rev1, CleanKind.Redact, "preview")
      ),
      Vector(Suppression(site, Kind.Revision, None, Vector(rev1, rev2), Set(Part.Text))),
      Vector.empty
    )

  /** `inner`, requesting `stop` as `at` (a port method's name) starts. */
  private final class StoppingAt(inner: SiteWriter, stop: StopSignal, at: String)
      extends SiteWriter:
    private def mark(method: String): Unit = if method == at then stop.requestStop()
    def site: Site = inner.site
    def block(n: UserName, h: Boolean, rb: Boolean, r: String): Outcome =
      mark("block")
      inner.block(n, h, rb, r)
    def blockEntry(n: UserName): Option[LogId] = inner.blockEntry(n)
    def suppress(s: Suppression[?], r: String): Vector[ItemOutcome] =
      mark("suppress")
      inner.suppress(s, r)
    def clean(e: CleanEdit, s: String, m: Matcher): CleanResult =
      mark("clean")
      inner.clean(e, s, m)

  "the applier" should "send nothing once a stop is requested before the site starts" in {
    val scene = Scene()
    val stop = StopSignal()
    stop.requestStop()
    val out = Applier.site(Vector(scene.fake.writer), Account, scene.plan, matcher, texts, stop)
    out.stop shouldBe Some(Outcome.NotSent)
    out.entry shouldBe None
    out.clean.map(_.outcome) shouldBe Vector(Outcome.NotSent)
    out.items.map(_.outcome).distinct shouldBe Vector(Outcome.NotSent)
    scene.fake.writes shouldBe empty
  }

  it should "finish a started block with its entry" in {
    val scene = Scene(hideEntry = true)
    val stop = StopSignal()
    val writer = StoppingAt(scene.fake.writer, stop, "block")
    val out = Applier.site(Vector(writer), Account, scene.plan, matcher, texts, stop)
    out.stop shouldBe Some(Outcome.Done)
    out.entry shouldBe Some(Outcome.Done)
    out.clean.map(_.outcome) shouldBe Vector(Outcome.NotSent)
    out.items.map(_.outcome).distinct shouldBe Vector(Outcome.NotSent)
    kinds(scene.fake) shouldBe Vector("Blocked", "Suppressed")
  }

  it should "keep a clean edit not sent out of the hand-offs, its base's text still listed" in {
    val scene = Scene()
    val stop = StopSignal()
    stop.requestStop()
    val out = Applier.site(Vector(scene.fake.writer), Account, scene.plan, matcher, texts, stop)
    out.handOffs shouldBe empty
    out.items.map(i => i.item.id -> i.outcome) shouldBe
      Vector(scene.rev1 -> Outcome.NotSent, scene.rev2 -> Outcome.NotSent)
  }

  /** A page the account edited twice, then another user: undoing both saves two revisions, the
    * first of which still carries the account's earlier string; and a second page to redact.
    */
  private final class UndoScene:
    val fake = new FakeSite(site)
    fake.grant("edit", "suppressrevision")
    fake.edit("Page", "ExampleUser", "one\ntwo", "x", t0)
    val rev1: RevisionId = fake.edit("Page", Name, s"one\n$Street\ntwo", "y", t0.plusSeconds(1))
    val rev2: RevisionId =
      fake.edit("Page", Name, s"one\n$Street\ntwo\nmore", "y", t0.plusSeconds(2))
    val cur: RevisionId =
      fake.edit("Page", "ExamplePatroller", s"ONE\n$Street\ntwo\nmore", "z", t0.plusSeconds(3))
    val other: RevisionId = fake.edit("Other", Name, s"c\n$Street\nd", "new", t0.plusSeconds(4))
    val page: PageId = fake.pageId("Page")
    val plan: SitePlan = SitePlan(
      site,
      1,
      None,
      Vector(
        CleanEdit(site, page, PageTitle("Page"), cur, CleanKind.Undo(Vector(rev2, rev1)), "p"),
        CleanEdit(site, fake.pageId("Other"), PageTitle("Other"), other, CleanKind.Redact, "p")
      ),
      Vector(
        Suppression(
          site,
          Kind.Revision,
          Some(PageTitle("Page")),
          Vector(rev1, rev2, cur),
          Set(Part.Text),
          Some(page)
        )
      ),
      Vector.empty
    )
    def saved: Vector[RevisionId] =
      fake.reader().history(page, t0).map(_.revId).filter(_.value > cur.value)

  it should "finish a started clean edit with all its saves" in {
    val scene = UndoScene()
    val stop = StopSignal()
    val writer = StoppingAt(scene.fake.writer, stop, "clean")
    val out = Applier.site(Vector(writer), Account, scene.plan, matcher, texts, stop)
    out.clean.map(_.outcome) shouldBe Vector(Outcome.Done, Outcome.NotSent)
    scene.saved should have size 2
  }

  it should "send carrying ids alone after a stop" in {
    val scene = UndoScene()
    val stop = StopSignal()
    val writer = StoppingAt(scene.fake.writer, stop, "clean")
    val out = Applier.site(Vector(writer), Account, scene.plan, matcher, texts, stop)
    val carrying = scene.saved.head
    out.intermediate.map(i => i.item.id -> i.outcome) shouldBe Vector(carrying -> Outcome.Done)
    out.items.map(_.outcome).distinct shouldBe Vector(Outcome.NotSent)
    scene.fake.writes.collect { case FakeWrite.Suppressed(s, _) => (s.ids, s.hide) } shouldBe
      Vector((Vector(carrying), Set(Part.Text)))
  }

  "Report.state" should "give a wiki with a write not sent the state not applied" in {
    val scene = Scene()
    val stop = StopSignal()
    stop.requestStop()
    val out = Applier.site(Vector(scene.fake.writer), Account, scene.plan, matcher, texts, stop)
    Report.state(scene.plan, Some(out), None) shouldBe Report.NotApplied
  }

  it should "read an id as not sent when its other half failed and its text half was cut" in {
    val scene = Scene()
    val stop = StopSignal()
    val plan = scene.plan.copy(
      stop = None,
      clean = Vector.empty,
      suppressions = Vector(
        Suppression(site, Kind.Revision, None, Vector(scene.rev2), Set(Part.Text, Part.Summary))
      )
    )
    // The summaries' step fails as the stop is requested; the text step is then not sent.
    val failing = new SiteWriter:
      def site: Site = scene.fake.writer.site
      def block(n: UserName, h: Boolean, rb: Boolean, r: String): Outcome = Outcome.Done
      def blockEntry(n: UserName): Option[LogId] = None
      def suppress(s: Suppression[?], r: String): Vector[ItemOutcome] =
        stop.requestStop()
        throw IllegalStateException("summaries' step")
      def clean(e: CleanEdit, s: String, m: Matcher): CleanResult = CleanResult(Outcome.Done)
    val out = Applier.site(Vector(failing), Account, plan, matcher, texts, stop)
    out.items.map(_.outcome) shouldBe Vector(Outcome.NotSent)
    out.notSent shouldBe true
    Report.state(plan, Some(out), None) shouldBe Report.NotApplied
  }

  it should "still hand off a deleted revision refused for its timestamp when its text was cut" in {
    val scene = Scene()
    val stop = StopSignal()
    val archived = RevisionId(9001)
    val plan = scene.plan.copy(
      stop = None,
      clean = Vector.empty,
      suppressions = Vector(
        Suppression(site, Kind.Archive, None, Vector(archived), Set(Part.Text, Part.Summary))
      )
    )
    // The summaries' step is refused for the shared timestamp as the stop is requested; the text
    // step is then not sent.
    val refusing = new SiteWriter:
      def site: Site = scene.fake.writer.site
      def block(n: UserName, h: Boolean, rb: Boolean, r: String): Outcome = Outcome.Done
      def blockEntry(n: UserName): Option[LogId] = None
      def suppress(s: Suppression[?], r: String): Vector[ItemOutcome] =
        stop.requestStop()
        s.ids.map(id =>
          ItemOutcome(
            ItemRef(site, s.kind, id, None, s.target),
            Outcome.Refused(WikiSiteWriter.SameTimestamp)
          )
        )
      def clean(e: CleanEdit, s: String, m: Matcher): CleanResult = CleanResult(Outcome.Done)
    val out = Applier.site(Vector(refusing), Account, plan, matcher, texts, stop)
    out.items.map(_.outcome) shouldBe Vector(Outcome.Refused(WikiSiteWriter.SameTimestamp))
    out.handOffs.map(_.reason) shouldBe Vector(HandOffReason.SameTimestamp)
  }
