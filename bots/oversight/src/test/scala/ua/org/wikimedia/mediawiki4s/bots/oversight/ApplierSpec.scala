package ua.org.wikimedia.mediawiki4s.bots.oversight

import java.time.Instant
import java.util.concurrent.{ConcurrentLinkedQueue, CountDownLatch, TimeUnit}
import scala.jdk.CollectionConverters.*
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import sttp.monad.IdentityMonad
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.bots.{Parallel, Site}

class ApplierSpec extends AnyFlatSpec with Matchers:

  private given sttp.monad.MonadError[Identity] = IdentityMonad
  private val site = Site("a", uri"http://localhost/a/api.php")
  private val t0 = Instant.parse("2026-01-01T00:00:00Z")
  private val Street = "1 Example Street"
  private val matcher = Matcher(Seq(Street))
  private val texts = Texts.Default

  private def newFake(): (FakeSite, Long, Long) =
    val fake = new FakeSite(site)
    fake.grant("block", "edit", "suppressrevision")
    fake.register("ExampleVandal", 3)
    val r1 = fake.edit("Page", "ExampleVandal", s"a\n$Street\nb", "new", t0)
    val r2 = fake.edit("Other", "ExampleVandal", s"c\n$Street\nd", "new", t0.plusSeconds(1))
    (fake, r1, r2)

  private def plan(fake: FakeSite, r1: Long, r2: Long, block: Boolean = true): SitePlan =
    SitePlan(
      site,
      1,
      Option.when(block)(new Stop.LocalBlock(site, hideName = false, reblock = false)),
      Vector(
        CleanEdit(site, fake.pageId("Page"), "Page", r1, CleanKind.Redact, "preview")
      ),
      Vector(Suppression(site, ItemType.Revision, None, Vector(r1, r2), Set(Part.Text))),
      Vector.empty
    )

  "the applier" should "block, clean, then suppress, in that order" in {
    val (fake, r1, r2) = newFake()
    val out = Applier.site(fake.writer, "ExampleVandal", plan(fake, r1, r2), matcher, texts)
    fake.writes.map(_.getClass.getSimpleName.takeWhile(_ != '(')) shouldBe
      Vector("Blocked", "Cleaned", "Suppressed")
    out.stop shouldBe Some(Outcome.Done)
    out.clean.map(_._2) shouldBe Vector(Outcome.Done)
    fake.writes.collect { case FakeWrite.Blocked(_, _, _, reason) => reason } shouldBe
      Vector("Abuse")
  }

  it should "suppress the target of its own block's log entry when the name is sensitive" in {
    val (fake, r1, r2) = newFake()
    val hiding = plan(fake, r1, r2).copy(stop =
      Some(new Stop.LocalBlock(site, hideName = false, reblock = false, hideEntry = true))
    )
    val out = Applier.site(fake.writer, "ExampleVandal", hiding, matcher, texts)
    out.stop shouldBe Some(Outcome.Done)
    out.entry shouldBe Some(Outcome.Done)
    val entry = fake.reader().logsAbout("User:ExampleVandal").filter(_.logType == "block")
    entry.map(l => (l.hidden.text, l.hidden.suppressed)) shouldBe Vector((true, true))
    // Right after the block, before the clean edits.
    fake.writes.map(_.getClass.getSimpleName.takeWhile(_ != '(')) shouldBe
      Vector("Blocked", "Suppressed", "Cleaned", "Suppressed")
    fake.writes.collectFirst { case FakeWrite.Suppressed(s, _) => (s.itemType, s.hide) } shouldBe
      Some((ItemType.Logging, Set(Part.Target)))
  }

  it should "leave its block's log entry alone without hideEntry, and say when it finds none" in {
    val (fake, r1, r2) = newFake()
    val out = Applier.site(fake.writer, "ExampleVandal", plan(fake, r1, r2), matcher, texts)
    out.entry shouldBe None
    fake.writes.count(_.isInstanceOf[FakeWrite.Suppressed]) shouldBe 1

    val (other, s1, s2) = newFake()
    val noEntry = new Failing(other.writer, raise = false):
      override def blockEntry(n: String): Option[Long] = None
    val hiding = plan(other, s1, s2).copy(
      clean = Vector.empty,
      stop = Some(new Stop.LocalBlock(site, hideName = false, reblock = false, hideEntry = true))
    )
    Applier.site(noEntry, "ExampleVandal", hiding, matcher, texts).entry shouldBe
      Some(Outcome.Refused("noentry"))
  }

  it should "hand off a deleted revision that shares its timestamp with an unplanned one" in {
    val (fake, r1, r2) = newFake()
    val sharing = new Failing(fake.writer, raise = false):
      override def suppress(s: Suppression, r: String): Vector[ItemOutcome] =
        s.ids.map(id =>
          ItemOutcome(
            ItemRef(s.site, s.itemType, id, None, s.target),
            Outcome.Refused("sametimestamp")
          )
        )
    val archived = SitePlan(
      site,
      1,
      None,
      Vector.empty,
      Vector(
        Suppression(site, ItemType.Archive, Some("Gone"), Vector(204), Set(Part.Text, Part.Author))
      ),
      Vector.empty
    )
    val out = Applier.site(sharing, "ExampleVandal", archived, matcher, texts)
    out.items.map(_.outcome) shouldBe Vector(Outcome.Refused("sametimestamp"))
    out.handOffs shouldBe Vector(
      HandOff(
        site,
        Some(ItemRef(site, ItemType.Archive, 204, None, Some("Gone"))),
        Set(Part.Text, Part.Author),
        HandOffReason.SameTimestamp,
        None
      )
    )
  }

  it should "report a refused block and still suppress" in {
    val (fake, r1, r2) = newFake()
    fake.register("ExampleVandal", 5000)
    fake.grant("block")
    val hidden = plan(fake, r1, r2).copy(stop =
      Some(new Stop.LocalBlock(site, hideName = true, reblock = false))
    )
    val out2 = Applier.site(fake.writer, "ExampleVandal", hidden, matcher, texts)
    out2.stop shouldBe Some(Outcome.Refused("ipb_hide_invalid"))
    out2.items should not be empty
    fake.writes.count(_.isInstanceOf[FakeWrite.Suppressed]) shouldBe 1
  }

  private class Failing(inner: SiteWriter[Identity], raise: Boolean) extends SiteWriter[Identity]:
    def site: Site = inner.site
    def block(n: String, h: Boolean, rb: Boolean, r: String): Outcome =
      inner.block(n, h, rb, r)
    def blockEntry(n: String): Option[Long] = inner.blockEntry(n)
    def suppress(s: Suppression, r: String): Vector[ItemOutcome] = inner.suppress(s, r)
    def clean(e: CleanEdit, s: String, m: Matcher): CleanResult =
      if raise then throw new IllegalStateException(Street)
      else CleanResult(Outcome.Refused("protectedpage"))

  it should "leave the text of a stopped clean edit's revision unsuppressed and report it" in {
    for raise <- Vector(false, true) do
      val (fake, r1, r2) = newFake()
      val out = Applier.site(
        new Failing(fake.writer, raise),
        "ExampleVandal",
        plan(fake, r1, r2, block = false),
        matcher,
        texts
      )
      out.clean.map(_._2 == Outcome.Done) shouldBe Vector(false)
      out.handOffs.map(_.reason) shouldBe Vector(HandOffReason.CleanEditStopped)
      fake.writes.collect { case FakeWrite.Suppressed(s, _) => (s.ids, s.hide) } shouldBe
        Vector((Vector(r2), Set(Part.Text)))
      out.toString should not include "Page"
      if raise then out.clean.head._2 shouldBe Outcome.Failed("IllegalStateException")
  }

  it should "suppress the text of a revision its clean edit saved on the way that still carries" in {
    val fake = new FakeSite(site)
    fake.grant("edit", "suppressrevision")
    fake.edit("Page", "ExampleUser", "one\ntwo", "x", t0)
    val a1 = fake.edit("Page", "ExampleVandal", s"one\n$Street\ntwo", "y", t0.plusSeconds(1))
    val a2 =
      fake.edit("Page", "ExampleVandal", s"one\n$Street\ntwo\nmore", "y", t0.plusSeconds(2))
    val cur =
      fake.edit("Page", "ExamplePatroller", s"ONE\n$Street\ntwo\nmore", "z", t0.plusSeconds(3))
    val page = fake.pageId("Page")
    val planned = SitePlan(
      site,
      1,
      None,
      Vector(CleanEdit(site, page, "Page", cur, CleanKind.Undo(Vector(a2, a1)), "p")),
      Vector(
        Suppression(
          site,
          ItemType.Revision,
          Some("Page"),
          Vector(a1, a2, cur),
          Set(Part.Text),
          Some(page)
        )
      ),
      Vector.empty
    )
    val out = Applier.site(fake.writer, "ExampleVandal", planned, matcher, texts)
    out.clean.map(_._2) shouldBe Vector(Outcome.Done)
    val saved = fake.reader().history(page, t0).map(_.revId).filter(_ > cur)
    saved should have size 2
    // Undoing a2 alone left a1's string in the first revision saved.
    out.intermediate.map(i => (i.item.id, i.outcome)) shouldBe Vector(saved.head -> Outcome.Done)
    // In the text step, with the page's planned text suppressions: one request.
    fake.writes.collect { case FakeWrite.Suppressed(s, _) => (s.ids, s.hide) } shouldBe
      Vector((Vector(a1, a2, cur, saved.head), Set(Part.Text)))
    fake.reader().revisions(saved).map(r => (r.hidden.text, r.hidden.suppressed)) shouldBe
      Vector((true, true), (false, false))
    out.items.map(_.outcome).distinct shouldBe Vector(Outcome.Done)
  }

  it should "hand off the revision a stopped clean edit left current, its base's text suppressed" in {
    val (fake, r1, r2) = newFake()
    val left = fake.edit("Page", "ExampleAdmin", s"a\n$Street", "partly", t0.plusSeconds(5))
    val stopping = new Failing(fake.writer, raise = false):
      override def clean(e: CleanEdit, s: String, m: Matcher): CleanResult =
        CleanResult(Outcome.Refused("protectedpage"), Vector(left))
    val out =
      Applier.site(stopping, "ExampleVandal", plan(fake, r1, r2, block = false), matcher, texts)
    out.handOffs.map(h => (h.reason, h.item.map(_.id), h.parts)) shouldBe
      Vector((HandOffReason.CleanEditStopped, Some(left), Set(Part.Text)))
    // The base revision is no longer current: its text is suppressed as planned.
    fake.writes.collect { case FakeWrite.Suppressed(s, _) => (s.ids, s.hide) } shouldBe
      Vector((Vector(r1, r2), Set(Part.Text)))
  }

  it should "let a fatal error through rather than report it as an outcome" in {
    val (fake, r1, r2) = newFake()
    val interrupted = new Failing(fake.writer, raise = false):
      override def clean(e: CleanEdit, s: String, m: Matcher): CleanResult =
        throw new InterruptedException()
    an[InterruptedException] should be thrownBy
      Applier.site(interrupted, "ExampleVandal", plan(fake, r1, r2), matcher, texts)
    val suppressing = new Failing(fake.writer, raise = false):
      override def suppress(s: Suppression, r: String): Vector[ItemOutcome] =
        throw new InterruptedException()
    an[InterruptedException] should be thrownBy
      Applier.site(suppressing, "ExampleVandal", plan(fake, r1, r2), matcher, texts)
  }

  it should "keep the old revision's text suppressed when someone else cleaned the page" in {
    val (fake, r1, r2) = newFake()
    fake.edit("Page", "ExampleUser", "a\nb", "cleaned", t0.plusSeconds(2))
    val out =
      Applier.site(fake.writer, "ExampleVandal", plan(fake, r1, r2, block = false), matcher, texts)
    out.clean.map(_._2) shouldBe Vector(Outcome.Refused("nochange"))
    out.handOffs shouldBe empty
    fake.writes.collect { case FakeWrite.Suppressed(s, _) => (s.ids, s.hide) } shouldBe
      Vector((Vector(r1, r2), Set(Part.Text)))
  }

  it should "keep the old revision's text suppressed and hand off a page moved since the plan" in {
    val (fake, r1, r2) = newFake()
    val planned = plan(fake, r1, r2, block = false)
    fake.move("Page", "Moved page", "ExampleUser", t0.plusSeconds(2))
    val out =
      Applier.site(fake.writer, "ExampleVandal", planned, matcher, texts)
    out.clean.map(_._2) shouldBe Vector(Outcome.Refused("moved"))
    out.handOffs.map(_.reason) shouldBe Vector(HandOffReason.CleanEditStopped)
    fake.writes.collect { case FakeWrite.Suppressed(s, _) => (s.ids, s.hide) } shouldBe
      Vector((Vector(r1, r2), Set(Part.Text)))
  }

  it should "turn a raised error from suppress into a failure for each id" in {
    val (fake, r1, r2) = newFake()
    val boom = new SiteWriter[Identity]:
      def site: Site = fake.writer.site
      def block(n: String, h: Boolean, rb: Boolean, r: String): Outcome = Outcome.Done
      def blockEntry(n: String): Option[Long] = None
      def suppress(s: Suppression, r: String): Vector[ItemOutcome] =
        throw new IllegalStateException(Street)
      def clean(e: CleanEdit, s: String, m: Matcher): CleanResult = CleanResult(Outcome.Done)
    val out = Applier.site(boom, "ExampleVandal", plan(fake, r1, r2), matcher, texts)
    out.items.map(_.outcome) shouldBe
      Vector.fill(2)(Outcome.Failed("IllegalStateException"))
  }

  it should "hide summaries, authors and log entries before older revisions' text" in {
    val (fake, r1, r2) = newFake()
    val logId = fake.log("move", "move", "ExampleVandal", Some("Page"), t0.plusSeconds(2))
    val planned = plan(fake, r1, r2).copy(suppressions =
      Vector(
        Suppression(
          site,
          ItemType.Revision,
          Some("Page"),
          Vector(r1),
          Set(Part.Text, Part.Summary)
        ),
        Suppression(site, ItemType.Logging, None, Vector(logId), Set(Part.Summary)),
        Suppression(site, ItemType.Revision, Some("Other"), Vector(r2), Set(Part.Author))
      )
    )
    val out = Applier.site(fake.writer, "ExampleVandal", planned, matcher, texts)
    fake.writes.map {
      case FakeWrite.Blocked(_, _, _, _) => "block"
      case FakeWrite.Cleaned(_, _)       => "clean"
      case FakeWrite.Suppressed(s, _)    => s"${s.itemType} ${s.ids.mkString} ${s.hide.mkString}"
    } shouldBe Vector(
      "block",
      "clean",
      s"Revision $r1 Summary",
      s"Logging $logId Summary",
      s"Revision $r2 Author",
      s"Revision $r1 Text"
    )
    // One outcome per planned id, Done when every part was hidden.
    out.items.map(i => (i.item.itemType, i.item.id, i.outcome)) shouldBe Vector(
      (ItemType.Revision, r1, Outcome.Done),
      (ItemType.Logging, logId, Outcome.Done),
      (ItemType.Revision, r2, Outcome.Done)
    )
  }

  it should "report the refusal of either half of a suppression sent in two" in {
    val (fake, r1, r2) = newFake()
    // r2 stays the current revision of Other, whose text cannot be hidden.
    val planned = plan(fake, r1, r2, block = false).copy(suppressions =
      Vector(
        Suppression(
          site,
          ItemType.Revision,
          Some("Other"),
          Vector(r2),
          Set(Part.Text, Part.Summary)
        )
      )
    )
    val out = Applier.site(fake.writer, "ExampleVandal", planned, matcher, texts)
    out.items.map(_.outcome) shouldBe Vector(Outcome.Refused("revdelete-hide-current"))
    fake.writes.count(_.isInstanceOf[FakeWrite.Suppressed]) shouldBe 2
  }

  it should "send the summaries' halves of one page's suppressions with the same parts as one" in {
    val (fake, r1, r2) = newFake()
    val r3 = fake.edit("Page", "ExampleVandal", s"a\n$Street\nb\nc", "more", t0.plusSeconds(3))
    val page = Some(fake.pageId("Page"))
    def on(ids: Vector[Long], hide: Set[Part]) =
      Suppression(site, ItemType.Revision, Some("Page"), ids, hide, page)
    val planned = plan(fake, r1, r2, block = false).copy(
      clean = Vector(CleanEdit(site, page.get, "Page", r3, CleanKind.Redact, "preview")),
      suppressions =
        Vector(on(Vector(r3), Set(Part.Text, Part.Summary)), on(Vector(r1), Set(Part.Summary)))
    )
    val out = Applier.site(fake.writer, "ExampleVandal", planned, matcher, texts)
    fake.writes.collect { case FakeWrite.Suppressed(s, _) => (s.ids, s.hide) } shouldBe Vector(
      (Vector(r1, r3), Set(Part.Summary)),
      (Vector(r3), Set(Part.Text))
    )
    out.items.map(i => (i.item.id, i.outcome)) shouldBe
      Vector(r3 -> Outcome.Done, r1 -> Outcome.Done)
  }

  /** A writer that answers `Done` to everything and records what it was asked. */
  private final class Recording(val index: Int, log: ConcurrentLinkedQueue[(Int, String, String)])
      extends SiteWriter[Identity]:
    def site: Site = ApplierSpec.this.site
    def block(n: String, h: Boolean, rb: Boolean, r: String): Outcome =
      log.add((index, "block", ""))
      Outcome.Done
    def blockEntry(n: String): Option[Long] = None
    def suppress(s: Suppression, r: String): Vector[ItemOutcome] =
      val step = if s.itemType != ItemType.Logging && s.hide(Part.Text) then "text" else "meta"
      log.add((index, step, s.target.getOrElse(s"${s.itemType} ${s.ids.mkString(",")}")))
      s.ids.map(id => ItemOutcome(ItemRef(site, s.itemType, id, None, s.target), Outcome.Done))
    def clean(e: CleanEdit, s: String, m: Matcher): CleanResult =
      log.add((index, "clean", e.title))
      CleanResult(Outcome.Done)

  private def spreadPlan: SitePlan =
    def edit(title: String, rev: Long) = CleanEdit(site, rev, title, rev, CleanKind.Redact, "p")
    def rev(title: String, ids: Long*) =
      val page = Map("A" -> 1L, "B" -> 2L, "C" -> 3L, "D" -> 4L)(title)
      Suppression(
        site,
        ItemType.Revision,
        Some(title),
        ids.toVector,
        Set(Part.Text, Part.Summary),
        Some(page)
      )
    SitePlan(
      site,
      1,
      Some(new Stop.LocalBlock(site, hideName = false, reblock = false)),
      Vector(edit("A", 1), edit("B", 2), edit("C", 3)),
      Vector(
        rev("A", 10, 11),
        rev("B", 20),
        Suppression(site, ItemType.Logging, None, Vector(5), Set(Part.Summary)),
        rev("C", 30),
        Suppression(site, ItemType.Logging, None, Vector(6), Set(Part.Text)),
        rev("D", 40)
      ),
      Vector.empty
    )

  it should "split a site's work over its writers by page, step by step" in {
    val log = ConcurrentLinkedQueue[(Int, String, String)]()
    val writers = Vector.tabulate(2)(Recording(_, log))
    val out = Applier.site(
      writers,
      Parallel.sequential[Identity],
      "ExampleVandal",
      spreadPlan,
      matcher,
      texts
    )
    val done = log.asScala.toVector
    // The steps in the exposure order, each ended on every writer before the next.
    done.map(_._2).distinct shouldBe Vector("block", "clean", "meta", "text")
    done.map(_._2) shouldBe done.map(_._2).sortBy(Vector("block", "clean", "meta", "text").indexOf)
    done.head shouldBe (0, "block", "")
    // A page's clean edit and its suppressions stay on one writer, the one the finder reads the
    // page with (`Dealing.worker` of its page id).
    def writersOf(page: String) = done.filter(_._3 == page).map(_._1).distinct
    writersOf("A") shouldBe Vector(Dealing.worker(1, 2))
    writersOf("B") shouldBe Vector(Dealing.worker(2, 2))
    writersOf("C") shouldBe Vector(Dealing.worker(3, 2))
    writersOf("D") shouldBe Vector(Dealing.worker(4, 2))
    Set(writersOf("A"), writersOf("B")) shouldBe Set(Vector(0), Vector(1))
    done.filter(_._3 == "A").map(_._2) shouldBe Vector("clean", "meta", "text")
    // Log entries, which have no page, are dealt in turn.
    done.collect { case (w, "meta", "Logging 5") => w } shouldBe Vector(0)
    done.collect { case (w, "meta", "Logging 6") => w } shouldBe Vector(1)
    out.clean.map(_._1.title) shouldBe Vector("A", "B", "C")
    out.items.map(_.item.id) shouldBe Vector(10L, 11L, 20L, 5L, 30L, 6L, 40L)
    out.items.map(_.outcome).distinct shouldBe Vector(Outcome.Done)
  }

  it should "run the writers of a step at once and start a step only after the last one ended" in {
    val writers = 3
    val events = ConcurrentLinkedQueue[String]()
    val cleaning = CountDownLatch(writers)
    val together = ConcurrentLinkedQueue[Boolean]()
    final class Gated(index: Int) extends SiteWriter[Identity]:
      def site: Site = ApplierSpec.this.site
      def block(n: String, h: Boolean, rb: Boolean, r: String): Outcome = Outcome.Done
      def blockEntry(n: String): Option[Long] = None
      def suppress(s: Suppression, r: String): Vector[ItemOutcome] =
        events.add("suppress")
        s.ids.map(id => ItemOutcome(ItemRef(site, s.itemType, id, None, s.target), Outcome.Done))
      def clean(e: CleanEdit, s: String, m: Matcher): CleanResult =
        cleaning.countDown()
        // Returns only once every writer is cleaning: the three ran at once.
        together.add(cleaning.await(30, TimeUnit.SECONDS))
        events.add("cleaned")
        CleanResult(Outcome.Done)
    val out = Applier.site(
      Vector.tabulate(writers)(Gated(_)),
      Parallel.threads,
      "ExampleVandal",
      spreadPlan,
      matcher,
      texts
    )
    together.asScala.toVector shouldBe Vector.fill(3)(true)
    val order = events.asScala.toVector
    order.lastIndexOf("cleaned") should be < order.indexOf("suppress")
    out.clean.map(_._1.title) shouldBe Vector("A", "B", "C")
    out.items.map(_.item.id) shouldBe Vector(10L, 11L, 20L, 5L, 30L, 6L, 40L)
  }

  it should "lock globally" in {
    val central = new FakeCentral
    central.register("ExampleVandal", 3, Vector.empty, Vector.empty)
    central.grant("centralauth-lock")
    Applier.global(central, "ExampleVandal", new Stop.GlobalLock(false), texts) shouldBe
      Outcome.Done
    central.locks.map(_.reason) shouldBe Vector("Cross-wiki abuse")
  }

  "checkTexts" should "refuse a text that the matcher matches and name its field" in {
    Applier.checkTexts(texts.copy(summary = "About 1 Example Street"), matcher) shouldBe
      Left("summary")
    Applier.checkTexts(texts.copy(blockReason = Street), matcher) shouldBe Left("blockReason")
    Applier.checkTexts(texts, matcher) shouldBe Right(texts)
  }
