package ua.org.wikimedia.mediawiki4s.bots.oversight

import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import sttp.monad.IdentityMonad
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.bots.Site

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
    def suppress(s: Suppression, r: String): Vector[ItemOutcome] = inner.suppress(s, r)
    def clean(e: CleanEdit, s: String, m: Matcher): Outcome =
      if raise then throw new IllegalStateException(Street)
      else Outcome.Refused("undofailure")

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
      def suppress(s: Suppression, r: String): Vector[ItemOutcome] =
        throw new IllegalStateException(Street)
      def clean(e: CleanEdit, s: String, m: Matcher): Outcome = Outcome.Done
    val out = Applier.site(boom, "ExampleVandal", plan(fake, r1, r2), matcher, texts)
    out.items.map(_.outcome) shouldBe
      Vector.fill(2)(Outcome.Failed("IllegalStateException"))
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
