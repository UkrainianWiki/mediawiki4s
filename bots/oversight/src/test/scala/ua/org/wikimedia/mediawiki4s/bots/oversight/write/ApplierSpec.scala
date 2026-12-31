package ua.org.wikimedia.mediawiki4s.bots.oversight.write

import ua.org.wikimedia.mediawiki4s.bots.oversight.{FakeCentral, FakeSite, FakeWrite}
import ua.org.wikimedia.mediawiki4s.bots.oversight.plan.{HandOff, HandOffReason, SitePlan, Stop}
import ua.org.wikimedia.mediawiki4s.bots.oversight.site.{
  CleanEdit,
  CleanKind,
  CleanResult,
  Dealing,
  ItemOutcome,
  ItemRef,
  Kind,
  Outcome,
  Part,
  SiteWriter,
  Suppression
}
import ua.org.wikimedia.mediawiki4s.bots.oversight.text.Matcher
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import java.time.Instant
import java.util.concurrent.{ConcurrentLinkedQueue, CountDownLatch, TimeUnit}
import scala.jdk.CollectionConverters.*
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.id.{LogId, PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.user.UserName

class ApplierSpec extends AnyFlatSpec with Matchers:

  private val site = Site("a", uri"http://localhost/a/api.php")
  private val t0 = Instant.parse("2026-01-01T00:00:00Z")
  private val Street = "1 Example Street"
  private val matcher = Matcher(Seq(Street))
  private val texts = Texts.Default

  private def newFake(): (FakeSite, RevisionId, RevisionId) =
    val fake = new FakeSite(site)
    fake.grant("block", "edit", "suppressrevision")
    fake.register("ExampleVandal", 3)
    val rev1 = fake.edit("Page", "ExampleVandal", s"a\n$Street\nb", "new", t0)
    val rev2 = fake.edit("Other", "ExampleVandal", s"c\n$Street\nd", "new", t0.plusSeconds(1))
    (fake, rev1, rev2)

  private def plan(
      fake: FakeSite,
      rev1: RevisionId,
      rev2: RevisionId,
      block: Boolean = true
  ): SitePlan =
    SitePlan(
      site,
      1,
      Option.when(block)(new Stop.LocalBlock(site, hideName = false, reblock = false)),
      Vector(
        CleanEdit(site, fake.pageId("Page"), PageTitle("Page"), rev1, CleanKind.Redact, "preview")
      ),
      Vector(Suppression(site, Kind.Revision, None, Vector(rev1, rev2), Set(Part.Text))),
      Vector.empty
    )

  "the applier" should "block, clean, then suppress, in that order" in {
    val (fake, rev1, rev2) = newFake()
    val out =
      Applier.site(fake.writer, UserName("ExampleVandal"), plan(fake, rev1, rev2), matcher, texts)
    fake.writes.map(_.getClass.getSimpleName.takeWhile(_ != '(')) shouldBe
      Vector("Blocked", "Cleaned", "Suppressed")
    out.stop shouldBe Some(Outcome.Done)
    out.clean.map(_.outcome) shouldBe Vector(Outcome.Done)
    fake.writes.collect { case FakeWrite.Blocked(_, _, _, reason) => reason } shouldBe
      Vector("Abuse")
  }

  it should "suppress the target of its own block's log entry when the name is sensitive" in {
    val (fake, rev1, rev2) = newFake()
    val hiding = plan(fake, rev1, rev2).copy(stop =
      Some(new Stop.LocalBlock(site, hideName = false, reblock = false, hideEntry = true))
    )
    val out = Applier.site(fake.writer, UserName("ExampleVandal"), hiding, matcher, texts)
    out.stop shouldBe Some(Outcome.Done)
    out.entry shouldBe Some(Outcome.Done)
    val entry =
      fake.reader().logsAbout(PageTitle("User:ExampleVandal")).filter(_.logType == "block")
    entry.map(l => (l.hidden.text, l.hidden.suppressed)) shouldBe Vector((true, true))
    // Right after the block, before the clean edits.
    fake.writes.map(_.getClass.getSimpleName.takeWhile(_ != '(')) shouldBe
      Vector("Blocked", "Suppressed", "Cleaned", "Suppressed")
    fake.writes.collectFirst { case FakeWrite.Suppressed(s, _) => (s.kind, s.hide) } shouldBe
      Some((Kind.Logging, Set(Part.Target)))
  }

  it should "leave its block's log entry alone without hideEntry, and say when it finds none" in {
    val (fake, rev1, rev2) = newFake()
    val out =
      Applier.site(fake.writer, UserName("ExampleVandal"), plan(fake, rev1, rev2), matcher, texts)
    out.entry shouldBe None
    fake.writes.count(_.isInstanceOf[FakeWrite.Suppressed]) shouldBe 1

    val (other, s1, s2) = newFake()
    val noEntry = new Failing(other.writer, raise = false):
      override def blockEntry(n: UserName): Option[LogId] = None
    val hiding = plan(other, s1, s2).copy(
      clean = Vector.empty,
      stop = Some(new Stop.LocalBlock(site, hideName = false, reblock = false, hideEntry = true))
    )
    Applier.site(noEntry, UserName("ExampleVandal"), hiding, matcher, texts).entry shouldBe
      Some(Outcome.Refused("noentry"))
  }

  it should "hand off a deleted revision that shares its timestamp with an unplanned one" in {
    val (fake, _, _) = newFake()
    val sharing = new Failing(fake.writer, raise = false):
      override def suppress(s: Suppression[?], r: String): Vector[ItemOutcome] =
        s.ids.map(id =>
          ItemOutcome(
            ItemRef(s.site, s.kind, id, None, s.target),
            Outcome.Refused("sametimestamp")
          )
        )
    val archived = SitePlan(
      site,
      1,
      None,
      Vector.empty,
      Vector(
        Suppression(
          site,
          Kind.Archive,
          Some(PageTitle("Gone")),
          Vector(RevisionId(204)),
          Set(Part.Text, Part.Author)
        )
      ),
      Vector.empty
    )
    val out = Applier.site(sharing, UserName("ExampleVandal"), archived, matcher, texts)
    out.items.map(_.outcome) shouldBe Vector(Outcome.Refused("sametimestamp"))
    out.handOffs shouldBe Vector(
      HandOff(
        site,
        Some(ItemRef(site, Kind.Archive, RevisionId(204), None, Some(PageTitle("Gone")))),
        Set(Part.Text, Part.Author),
        HandOffReason.SameTimestamp,
        None
      )
    )
  }

  it should "report a refused block and still suppress" in {
    val (fake, rev1, rev2) = newFake()
    fake.register("ExampleVandal", 5000)
    fake.grant("block")
    val hidden = plan(fake, rev1, rev2).copy(stop =
      Some(new Stop.LocalBlock(site, hideName = true, reblock = false))
    )
    val out2 = Applier.site(fake.writer, UserName("ExampleVandal"), hidden, matcher, texts)
    out2.stop shouldBe Some(Outcome.Refused("ipb_hide_invalid"))
    out2.items should not be empty
    fake.writes.count(_.isInstanceOf[FakeWrite.Suppressed]) shouldBe 1
  }

  private class Failing(inner: SiteWriter, raise: Boolean) extends SiteWriter:
    def site: Site = inner.site
    def block(n: UserName, h: Boolean, rb: Boolean, r: String): Outcome =
      inner.block(n, h, rb, r)
    def blockEntry(n: UserName): Option[LogId] = inner.blockEntry(n)
    def suppress(s: Suppression[?], r: String): Vector[ItemOutcome] = inner.suppress(s, r)
    def clean(e: CleanEdit, s: String, m: Matcher): CleanResult =
      if raise then throw new IllegalStateException(Street)
      else CleanResult(Outcome.Refused("protectedpage"))

  it should "leave the text of a stopped clean edit's revision unsuppressed and report it" in {
    for raise <- Vector(false, true) do
      val (fake, rev1, rev2) = newFake()
      val out = Applier.site(
        new Failing(fake.writer, raise),
        UserName("ExampleVandal"),
        plan(fake, rev1, rev2, block = false),
        matcher,
        texts
      )
      out.clean.map(_.outcome == Outcome.Done) shouldBe Vector(false)
      out.handOffs.map(_.reason) shouldBe Vector(HandOffReason.CleanEditStopped)
      fake.writes.collect { case FakeWrite.Suppressed(s, _) => (s.ids, s.hide) } shouldBe
        Vector((Vector(rev2), Set(Part.Text)))
      out.toString should not include "Page"
      if raise then out.clean.head.outcome shouldBe Outcome.Failed("IllegalStateException")
  }

  it should "suppress the text of a revision its clean edit saved on the way that still carries" in {
    val fake = new FakeSite(site)
    fake.grant("edit", "suppressrevision")
    fake.edit("Page", "ExampleUser", "one\ntwo", "x", t0)
    val rev1 = fake.edit("Page", "ExampleVandal", s"one\n$Street\ntwo", "y", t0.plusSeconds(1))
    val rev2 =
      fake.edit("Page", "ExampleVandal", s"one\n$Street\ntwo\nmore", "y", t0.plusSeconds(2))
    val cur =
      fake.edit("Page", "ExamplePatroller", s"ONE\n$Street\ntwo\nmore", "z", t0.plusSeconds(3))
    val page = fake.pageId("Page")
    val planned = SitePlan(
      site,
      1,
      None,
      Vector(
        CleanEdit(site, page, PageTitle("Page"), cur, CleanKind.Undo(Vector(rev2, rev1)), "p")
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
    val out = Applier.site(fake.writer, UserName("ExampleVandal"), planned, matcher, texts)
    out.clean.map(_.outcome) shouldBe Vector(Outcome.Done)
    val saved = fake.reader().history(page, t0).map(_.revId).filter(_.value > cur.value)
    saved should have size 2
    // Undoing rev2 alone left rev1's string in the first revision saved.
    out.intermediate.map(i => (i.item.id, i.outcome)) shouldBe Vector(saved.head -> Outcome.Done)
    // In the text step, with the page's planned text suppressions: one request.
    fake.writes.collect { case FakeWrite.Suppressed(s, _) => (s.ids, s.hide) } shouldBe
      Vector((Vector(rev1, rev2, cur, saved.head), Set(Part.Text)))
    fake.reader().revisions(saved).map(r => (r.hidden.text, r.hidden.suppressed)) shouldBe
      Vector((true, true), (false, false))
    out.items.map(_.outcome).distinct shouldBe Vector(Outcome.Done)
  }

  it should "hand off the revision a stopped clean edit left current, its base's text suppressed" in {
    val (fake, rev1, rev2) = newFake()
    val left = fake.edit("Page", "ExampleAdmin", s"a\n$Street", "partly", t0.plusSeconds(5))
    val stopping = new Failing(fake.writer, raise = false):
      override def clean(e: CleanEdit, s: String, m: Matcher): CleanResult =
        CleanResult(Outcome.Refused("protectedpage"), Vector(left))
    val out =
      Applier.site(
        stopping,
        UserName("ExampleVandal"),
        plan(fake, rev1, rev2, block = false),
        matcher,
        texts
      )
    out.handOffs.map(h => (h.reason, h.item.map(_.id), h.parts)) shouldBe
      Vector((HandOffReason.CleanEditStopped, Some(left), Set(Part.Text)))
    // The base revision is no longer current: its text is suppressed as planned.
    fake.writes.collect { case FakeWrite.Suppressed(s, _) => (s.ids, s.hide) } shouldBe
      Vector((Vector(rev1, rev2), Set(Part.Text)))
  }

  it should "let a fatal error through rather than report it as an outcome" in {
    val (fake, rev1, rev2) = newFake()
    val interrupted = new Failing(fake.writer, raise = false):
      override def clean(e: CleanEdit, s: String, m: Matcher): CleanResult =
        throw new InterruptedException()
    an[InterruptedException] should be thrownBy
      Applier.site(interrupted, UserName("ExampleVandal"), plan(fake, rev1, rev2), matcher, texts)
    val suppressing = new Failing(fake.writer, raise = false):
      override def suppress(s: Suppression[?], r: String): Vector[ItemOutcome] =
        throw new InterruptedException()
    an[InterruptedException] should be thrownBy
      Applier.site(suppressing, UserName("ExampleVandal"), plan(fake, rev1, rev2), matcher, texts)
  }

  it should "keep the old revision's text suppressed when someone else cleaned the page" in {
    val (fake, rev1, rev2) = newFake()
    fake.edit("Page", "ExampleUser", "a\nb", "cleaned", t0.plusSeconds(2))
    val out =
      Applier.site(
        fake.writer,
        UserName("ExampleVandal"),
        plan(fake, rev1, rev2, block = false),
        matcher,
        texts
      )
    out.clean.map(_.outcome) shouldBe Vector(Outcome.Refused("nochange"))
    out.handOffs shouldBe empty
    fake.writes.collect { case FakeWrite.Suppressed(s, _) => (s.ids, s.hide) } shouldBe
      Vector((Vector(rev1, rev2), Set(Part.Text)))
  }

  it should "keep the old revision's text suppressed and hand off a page moved since the plan" in {
    val (fake, rev1, rev2) = newFake()
    val planned = plan(fake, rev1, rev2, block = false)
    fake.move("Page", "Moved page", "ExampleUser", t0.plusSeconds(2))
    val out =
      Applier.site(fake.writer, UserName("ExampleVandal"), planned, matcher, texts)
    out.clean.map(_.outcome) shouldBe Vector(Outcome.Refused("moved"))
    out.handOffs.map(_.reason) shouldBe Vector(HandOffReason.CleanEditStopped)
    fake.writes.collect { case FakeWrite.Suppressed(s, _) => (s.ids, s.hide) } shouldBe
      Vector((Vector(rev1, rev2), Set(Part.Text)))
  }

  it should "turn a raised error from suppress into a failure for each id" in {
    val (fake, rev1, rev2) = newFake()
    val boom = new SiteWriter:
      def site: Site = fake.writer.site
      def block(n: UserName, h: Boolean, rb: Boolean, r: String): Outcome = Outcome.Done
      def blockEntry(n: UserName): Option[LogId] = None
      def suppress(s: Suppression[?], r: String): Vector[ItemOutcome] =
        throw new IllegalStateException(Street)
      def clean(e: CleanEdit, s: String, m: Matcher): CleanResult = CleanResult(Outcome.Done)
    val out = Applier.site(boom, UserName("ExampleVandal"), plan(fake, rev1, rev2), matcher, texts)
    out.items.map(_.outcome) shouldBe
      Vector.fill(2)(Outcome.Failed("IllegalStateException"))
  }

  it should "hide summaries, authors and log entries before older revisions' text" in {
    val (fake, rev1, rev2) = newFake()
    val logId = fake.log("move", "move", "ExampleVandal", Some("Page"), t0.plusSeconds(2))
    val planned = plan(fake, rev1, rev2).copy(suppressions =
      Vector(
        Suppression(
          site,
          Kind.Revision,
          Some(PageTitle("Page")),
          Vector(rev1),
          Set(Part.Text, Part.Summary)
        ),
        Suppression(site, Kind.Logging, None, Vector(logId), Set(Part.Summary)),
        Suppression(site, Kind.Revision, Some(PageTitle("Other")), Vector(rev2), Set(Part.Author))
      )
    )
    val out = Applier.site(fake.writer, UserName("ExampleVandal"), planned, matcher, texts)
    fake.writes.map {
      case FakeWrite.Blocked(_, _, _, _) => "block"
      case FakeWrite.Cleaned(_, _)       => "clean"
      case FakeWrite.Suppressed(s, _)    => s"${s.kind} ${s.ids.mkString} ${s.hide.mkString}"
    } shouldBe Vector(
      "block",
      "clean",
      s"Revision $rev1 Summary",
      s"Logging $logId Summary",
      s"Revision $rev2 Author",
      s"Revision $rev1 Text"
    )
    // One outcome per planned id, Done when every part was hidden.
    out.items.map(i => (i.item.kind, i.item.id, i.outcome)) shouldBe Vector(
      (Kind.Revision, rev1, Outcome.Done),
      (Kind.Logging, logId, Outcome.Done),
      (Kind.Revision, rev2, Outcome.Done)
    )
  }

  it should "report the refusal of either half of a suppression sent in two" in {
    val (fake, rev1, rev2) = newFake()
    // rev2 stays the current revision of Other, whose text cannot be hidden.
    val planned = plan(fake, rev1, rev2, block = false).copy(suppressions =
      Vector(
        Suppression(
          site,
          Kind.Revision,
          Some(PageTitle("Other")),
          Vector(rev2),
          Set(Part.Text, Part.Summary)
        )
      )
    )
    val out = Applier.site(fake.writer, UserName("ExampleVandal"), planned, matcher, texts)
    out.items.map(_.outcome) shouldBe Vector(Outcome.Refused("revdelete-hide-current"))
    fake.writes.count(_.isInstanceOf[FakeWrite.Suppressed]) shouldBe 2
  }

  it should "send the summaries' halves of one page's suppressions with the same parts as one" in {
    val (fake, rev1, rev2) = newFake()
    val rev3 = fake.edit("Page", "ExampleVandal", s"a\n$Street\nb\nc", "more", t0.plusSeconds(3))
    val page = Some(fake.pageId("Page"))
    def on(ids: Vector[RevisionId], hide: Set[Part]) =
      Suppression(site, Kind.Revision, Some(PageTitle("Page")), ids, hide, page)
    val planned = plan(fake, rev1, rev2, block = false).copy(
      clean =
        Vector(CleanEdit(site, page.get, PageTitle("Page"), rev3, CleanKind.Redact, "preview")),
      suppressions =
        Vector(on(Vector(rev3), Set(Part.Text, Part.Summary)), on(Vector(rev1), Set(Part.Summary)))
    )
    val out = Applier.site(fake.writer, UserName("ExampleVandal"), planned, matcher, texts)
    fake.writes.collect { case FakeWrite.Suppressed(s, _) => (s.ids, s.hide) } shouldBe Vector(
      (Vector(rev1, rev3), Set(Part.Summary)),
      (Vector(rev3), Set(Part.Text))
    )
    out.items.map(i => (i.item.id, i.outcome)) shouldBe
      Vector(rev3 -> Outcome.Done, rev1 -> Outcome.Done)
  }

  /** A writer that answers `Done` to everything and records what it was asked. */
  private final class Recording(val index: Int, log: ConcurrentLinkedQueue[(Int, String, String)])
      extends SiteWriter:
    def site: Site = ApplierSpec.this.site
    def block(n: UserName, h: Boolean, rb: Boolean, r: String): Outcome =
      log.add((index, "block", ""))
      Outcome.Done
    def blockEntry(n: UserName): Option[LogId] = None
    def suppress(s: Suppression[?], r: String): Vector[ItemOutcome] =
      val step = if s.kind != Kind.Logging && s.hide(Part.Text) then "text" else "meta"
      log.add((index, step, s.target.fold(s"${s.kind} ${s.ids.mkString(",")}")(_.value)))
      s.ids.map(id => ItemOutcome(ItemRef(site, s.kind, id, None, s.target), Outcome.Done))
    def clean(e: CleanEdit, s: String, m: Matcher): CleanResult =
      log.add((index, "clean", e.title.value))
      CleanResult(Outcome.Done)

  private def spreadPlan: SitePlan =
    val pages = Map("A" -> PageId(1), "B" -> PageId(2), "C" -> PageId(3), "D" -> PageId(4))
    def edit(title: String, rev: Long) =
      CleanEdit(site, pages(title), PageTitle(title), RevisionId(rev), CleanKind.Redact, "p")
    def rev(title: String, ids: Long*) =
      Suppression(
        site,
        Kind.Revision,
        Some(PageTitle(title)),
        ids.toVector.map(RevisionId(_)),
        Set(Part.Text, Part.Summary),
        Some(pages(title))
      )
    SitePlan(
      site,
      1,
      Some(new Stop.LocalBlock(site, hideName = false, reblock = false)),
      Vector(edit("A", 1), edit("B", 2), edit("C", 3)),
      Vector(
        rev("A", 10, 11),
        rev("B", 20),
        Suppression(site, Kind.Logging, None, Vector(LogId(5)), Set(Part.Summary)),
        rev("C", 30),
        Suppression(site, Kind.Logging, None, Vector(LogId(6)), Set(Part.Text)),
        rev("D", 40)
      ),
      Vector.empty
    )

  it should "split a site's work over its writers by page, step by step" in {
    val log = ConcurrentLinkedQueue[(Int, String, String)]()
    val writers = Vector.tabulate(2)(Recording(_, log))
    val out = Applier.site(
      writers,
      UserName("ExampleVandal"),
      spreadPlan,
      matcher,
      texts
    )
    val done = log.asScala.toVector
    // The steps in the exposure order, each ended on every writer before the next.
    val steps = done.map((_, step, _) => step)
    steps.distinct shouldBe Vector("block", "clean", "meta", "text")
    steps shouldBe steps.sortBy(Vector("block", "clean", "meta", "text").indexOf)
    done.head shouldBe (0, "block", "")
    // A page's clean edit and its suppressions stay on one writer, the one the finder reads the
    // page with (`Dealing.worker` of its page id).
    def writersOf(page: String) = done.collect { case (w, _, `page`) => w }.distinct
    writersOf("A") shouldBe Vector(Dealing.worker(PageId(1), 2))
    writersOf("B") shouldBe Vector(Dealing.worker(PageId(2), 2))
    writersOf("C") shouldBe Vector(Dealing.worker(PageId(3), 2))
    writersOf("D") shouldBe Vector(Dealing.worker(PageId(4), 2))
    Set(writersOf("A"), writersOf("B")) shouldBe Set(Vector(0), Vector(1))
    done.collect { case (_, step, "A") => step } shouldBe Vector("clean", "meta", "text")
    // Log entries, which have no page, are dealt in turn.
    done.collect { case (w, "meta", "Logging 5") => w } shouldBe Vector(0)
    done.collect { case (w, "meta", "Logging 6") => w } shouldBe Vector(1)
    out.clean.map(_.edit.title) shouldBe Vector("A", "B", "C")
    out.items.map(_.item.id) shouldBe Vector(10L, 11L, 20L, 5L, 30L, 6L, 40L)
    out.items.map(_.outcome).distinct shouldBe Vector(Outcome.Done)
  }

  it should "run the writers of a step at once and start a step only after the last one ended" in {
    val writers = 3
    val events = ConcurrentLinkedQueue[String]()
    val cleaning = CountDownLatch(writers)
    val together = ConcurrentLinkedQueue[Boolean]()
    final class Gated extends SiteWriter:
      def site: Site = ApplierSpec.this.site
      def block(n: UserName, h: Boolean, rb: Boolean, r: String): Outcome = Outcome.Done
      def blockEntry(n: UserName): Option[LogId] = None
      def suppress(s: Suppression[?], r: String): Vector[ItemOutcome] =
        events.add("suppress")
        s.ids.map(id => ItemOutcome(ItemRef(site, s.kind, id, None, s.target), Outcome.Done))
      def clean(e: CleanEdit, s: String, m: Matcher): CleanResult =
        cleaning.countDown()
        // Returns only once every writer is cleaning: the three ran at once.
        together.add(cleaning.await(30, TimeUnit.SECONDS))
        events.add("cleaned")
        CleanResult(Outcome.Done)
    val out = Applier.site(
      Vector.fill(writers)(Gated()),
      UserName("ExampleVandal"),
      spreadPlan,
      matcher,
      texts
    )
    together.asScala.toVector shouldBe Vector.fill(3)(true)
    val order = events.asScala.toVector
    order.lastIndexOf("cleaned") should be < order.indexOf("suppress")
    out.clean.map(_.edit.title) shouldBe Vector("A", "B", "C")
    out.items.map(_.item.id) shouldBe Vector(10L, 11L, 20L, 5L, 30L, 6L, 40L)
  }

  it should "lock globally" in {
    val central = new FakeCentral
    central.register("ExampleVandal", 3, Vector.empty, Vector.empty)
    central.grant("centralauth-lock")
    Applier.global(central, UserName("ExampleVandal"), new Stop.GlobalLock(false), texts) shouldBe
      Outcome.Done
    central.locks.map(_.reason) shouldBe Vector("Cross-wiki abuse")
  }

  "checkTexts" should "refuse a text that the matcher matches and name its field" in {
    Applier.checkTexts(texts.copy(summary = "About 1 Example Street"), matcher) shouldBe
      Left("summary")
    Applier.checkTexts(texts.copy(blockReason = Street), matcher) shouldBe Left("blockReason")
    Applier.checkTexts(texts, matcher) shouldBe Right(texts)
  }
