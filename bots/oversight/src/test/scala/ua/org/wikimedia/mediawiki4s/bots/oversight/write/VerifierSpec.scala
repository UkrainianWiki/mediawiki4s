package ua.org.wikimedia.mediawiki4s.bots.oversight.write

import ua.org.wikimedia.mediawiki4s.bots.oversight.{FakeCentral, FakeWrite, RunScene}
import ua.org.wikimedia.mediawiki4s.bots.oversight.find.SiteFindings
import ua.org.wikimedia.mediawiki4s.bots.oversight.plan.{Plan, Stop}
import ua.org.wikimedia.mediawiki4s.bots.oversight.run.Report
import ua.org.wikimedia.mediawiki4s.bots.oversight.site.{Hidden, ItemRef, Kind, Outcome, Part}
import ua.org.wikimedia.mediawiki4s.bots.oversight.text.NameLevel
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.RevisionId
import ua.org.wikimedia.mediawiki4s.title.Namespace

class VerifierSpec extends AnyFlatSpec with Matchers:
  import RunScene.*

  private def ids[Id](refs: Vector[ItemRef[?]], kind: Kind[Id]): Set[Id] =
    refs.flatMap(Kind.refine(kind, _)).map(_.id).toSet

  /** Finds, plans and applies; returns the scene, findings, plan and outcome. */
  private def run(
      refuseSuppress: Boolean = false,
      refuseClean: Boolean = false
  ): (RunScene, SiteFindings, Plan, SiteOutcome) =
    val scene = RunScene()
    val found = scene.findings
    val plan = scene.plan(found)
    val w =
      if refuseSuppress || refuseClean then Refusing(scene.fake.writer, refuseSuppress, refuseClean)
      else scene.fake.writer
    (scene, found, plan, scene.apply(plan.sites.head, w))

  "Verifier" should "report an edit made during the run" in {
    val (scene, found, plan, outcome) = run()
    scene.fake.edit("Article", Vandal, s"intro\nend\n$Street", "again", t(200))
    val check = scene.verify(plan.sites.head, found)
    check.notHidden shouldBe empty
    // Both readers' windows and the account's contributions show it: counted once.
    check.newActivity shouldBe 1
    val text = Report.render(plan, None, Vector(outcome), Vector(check))
    text should include("rerun")
    text.linesIterator.find(_.contains("wiki a")).get should include("rerun")
  }

  it should "report the operator's own revision since the search that still carries the string" in {
    val (scene, found, plan, _) = run()
    val other = scene.fake.pageId("Other")
    plan.sites.head.clean.map(_.pageId) should contain(other)
    // As a clean edit of several steps leaves it: a revision of the operator's that carries the
    // string, then the clean current one.
    val between = scene.fake.edit("Other", "ExampleAdmin", s"one\ntwo\n$Street\nx", "s", t(200))
    scene.fake.edit("Other", "ExampleAdmin", "one\ntwo\nx", "s", t(201))
    val check = scene.verify(plan.sites.head, found)
    check.stillVisible.map(_.id) should contain(between)
    check.newActivity shouldBe 0
    Report.state(plan.sites.head, None, Some(check)) shouldBe "check"
    // Once its text is suppressed, it no longer counts.
    scene.fake.revdel(between, Hidden(true, false, false, true))
    scene.verify(plan.sites.head, found).stillVisible.map(_.id) should not contain between
  }

  it should "verify the same when the window comes a row at a time" in {
    val (scene, found, plan, _) = run()
    scene.fake.edit("Article", Vandal, s"intro\nend\n$Street", "again", t(200))
    val whole = scene.verify(plan.sites.head, found)
    scene.fake.windowBatch(1)
    scene.verify(plan.sites.head, found) shouldBe whole
  }

  it should "count someone else's edit during the run whose summary matches" in {
    val (scene, found, plan, _) = run()
    scene.fake.edit("Article", Patroller, "intro\nend\nmore", s"about $Person", t(200))
    scene.verify(plan.sites.head, found).newActivity shouldBe 1
  }

  it should "count the account's edits and logs that the recent changes no longer show" in {
    val (scene, found, plan, _) = run()
    scene.fake.edit("Article", Vandal, "intro\nend\nnew", "again", t(200))
    scene.fake.log("move", "move", Vandal, Some("Other"), t(201))
    def hiding(anonymous: Boolean) =
      WindowDropping(scene.fake.reader(anonymous), c => !c.timestamp.isBefore(startedAt))
    scene.verifyWith(hiding(false), hiding(true), plan.sites.head, found).newActivity shouldBe 2
  }

  it should "expect a covering lock to stop the account, also with no local block planned" in {
    val scene = RunScene(
      level = NameLevel.NotSensitive,
      rights = Seq("edit", "suppressrevision", "deletedtext")
    )
    val central = FakeCentral()
    central.register(Vandal, 3, attached = Vector(scene.site))
    central.grant("centralauth-lock")
    val found = scene.findings
    val plan = scene.plan(found, Some(central))
    plan.global shouldBe Some(Stop.GlobalLock(false))
    plan.sites.head.stop shouldBe None
    val outcome = scene.apply(plan.sites.head)
    val refused = Some(Outcome.Refused("x"))
    val lock = LockResult.on(scene.site, plan.global, refused, central.account(Account))
    val check = scene.verify(plan.sites.head, found, lock)
    check.notHidden shouldBe empty
    check.stopExpected shouldBe true
    check.accountStopped shouldBe false
    // Even with nothing visible and no hand-off left, the wiki does not read clean.
    val bare = check.copy(stillVisible = Vector.empty)
    val bareOutcome = outcome.copy(handOffs = Vector.empty)
    val barePlan = plan.copy(sites = plan.sites.map(_.copy(handOffs = Vector.empty)))
    def state(c: Verification) = Report
      .render(barePlan, refused, Vector(bareOutcome), Vector(c))
      .linesIterator
      .find(_.startsWith("wiki a"))
      .get
    state(bare) shouldBe "wiki a: check"
    state(bare.copy(stopExpected = false)) shouldBe "wiki a: clean"
  }

  it should "find nothing left after a complete run, the operator's own rows aside" in {
    val (scene, found, plan, outcome) = run()
    // The operator's block log about the account's user page, made after the search started.
    scene.fake.log(
      "block",
      "block",
      "ExampleAdmin",
      Some(s"User:$Vandal"),
      t(150),
      ns = Namespace.User
    )
    val check = scene.verify(plan.sites.head, found)
    check.notHidden shouldBe empty
    check.newActivity shouldBe 0
    check.accountStopped shouldBe true
    // The page whose title is the person's name stays visible: it is handed off.
    ids(check.stillVisible, Kind.Revision) shouldBe Set(scene.titled)
    Report.render(plan, None, Vector(outcome), Vector(check)) should not include "rerun"
  }

  it should "report a planned item left visible" in {
    val (scene, found, plan, outcome) = run(refuseSuppress = true)
    val check = scene.verify(plan.sites.head, found)
    ids(check.notHidden, Kind.Revision) should contain allOf (scene.vandalEdit, scene.revert)
    ids(check.notHidden, Kind.Archive) should contain(scene.deleted)
    ids(check.notHidden, Kind.Logging) should contain allOf (scene.moveLog, scene.deletion)
    // Comments are still visible to everyone in the recent changes.
    ids(check.stillVisible, Kind.Revision) should contain allOf (scene.vandalEdit, scene.revert)
    ids(check.stillVisible, Kind.Logging) should contain(scene.deletion)
    Report.render(plan, None, Vector(outcome), Vector(check)) should include("rerun")
  }

  it should "report a cleaned page whose current text still matches" in {
    val (scene, found, plan, _) = run(refuseClean = true)
    val check = scene.verify(plan.sites.head, found)
    check.stillVisible.filter(_.pageId.contains(scene.fake.pageId("Other"))) should have size 1
    val (cleanScene, cleanFound, cleanPlan, _) = run()
    cleanScene
      .verify(cleanPlan.sites.head, cleanFound)
      .stillVisible
      .filter(_.pageId.contains(cleanScene.fake.pageId("Other"))) shouldBe empty
  }

  it should "count the authorship as not hidden where a planned global hide was not done" in {
    val scene = RunScene()
    val central = FakeCentral()
    central.register(Vandal, 3, attached = Vector(scene.site))
    central.grant("centralauth-lock", "centralauth-suppress")
    val found = scene.findings
    val plan = scene.plan(found, Some(central))
    plan.global shouldBe Some(Stop.GlobalLock(true))
    val outcome = scene.apply(plan.sites.head)
    val account = central.account(Account)
    def check(lockOutcome: Outcome) =
      val lock = LockResult.on(scene.site, plan.global, Some(lockOutcome), account)
      scene.verify(plan.sites.head, found, lock)
    val failed = check(Outcome.Refused("centralauth-admin-too-many-edits"))
    ids(failed.notHidden, Kind.Revision) should contain allOf (scene.otherVandal, scene.titled)
    failed.accountStopped shouldBe false
    Report.render(plan, Some(Outcome.Refused("x")), Vector(outcome), Vector(failed)) should
      include("rerun")
    scene.fake.globalHide(Vandal) shouldBe true
    val done = check(Outcome.Done)
    done.notHidden shouldBe empty
    done.accountStopped shouldBe true
  }

  it should "read the authorship where a block placed after the search kept a done global hide off" in {
    val scene = RunScene()
    val central = FakeCentral()
    central.register(Vandal, 3, attached = Vector(scene.site))
    central.grant("centralauth-lock", "centralauth-suppress")
    val found = scene.findings
    val plan = scene.plan(found, Some(central))
    plan.global shouldBe Some(Stop.GlobalLock(true))
    val sp = plan.sites.head
    // The plan relies on the global hide here: no block, no Author suppressed.
    sp.stop shouldBe None
    sp.suppressions.filter(_.hide(Part.Author)) shouldBe empty
    // Someone else blocks the account (partial or finite) between the search and the hide, so
    // CentralAuth's local suppression fails here although the lock answers Done.
    scene.fake.blockedBefore(Vandal, stops = false)
    val outcome = scene.apply(sp)
    scene.fake.globalHide(Vandal) shouldBe false
    val account = central.account(Account)
    val lock = LockResult.on(scene.site, plan.global, Some(Outcome.Done), account)
    val check = scene.verify(sp, found, lock)
    ids(check.notHidden, Kind.Revision) should contain allOf (scene.otherVandal, scene.titled)
    Report.render(plan, Some(Outcome.Done), Vector(outcome), Vector(check)) should
      include("rerun")
  }

  it should "check the authors where a block that does not stop the account kept the name visible" in {
    val scene = RunScene()
    scene.fake.blockedBefore(Vandal, stops = false)
    val central = FakeCentral()
    central.register(Vandal, 3, attached = Vector(scene.site))
    central.grant("centralauth-lock", "centralauth-suppress")
    val found = scene.findings
    val plan = scene.plan(found, Some(central))
    plan.global shouldBe Some(Stop.GlobalLock(true))
    val sp = plan.sites.head
    sp.stop shouldBe Some(Stop.LocalBlock(scene.site, false, true, true))
    sp.suppressions.filter(_.hide(Part.Author)) should not be empty
    val outcome = scene.apply(sp, Refusing(scene.fake.writer, refuseSuppress = true))
    outcome.stop shouldBe Some(Outcome.Done)
    scene.fake.writes.collect { case FakeWrite.Blocked(_, _, reblock, _) => reblock } shouldBe
      Vector(true)
    val lock = LockResult.on(scene.site, plan.global, Some(Outcome.Done), central.account(Account))
    val check = scene.verify(sp, found, lock)
    ids(check.notHidden, Kind.Revision) should contain(scene.titled)
    check.accountStopped shouldBe true
  }

  it should "take an infinite sitewide block as the stop, with no block planned" in {
    val scene = RunScene()
    scene.fake.blockedBefore(Vandal, stops = true)
    val found = scene.findings
    val plan = scene.plan(found)
    plan.sites.head.stop shouldBe None
    val check = scene.verify(plan.sites.head, found)
    check.accountStopped shouldBe true
  }

  it should "not take a block that does not stop the account as the stop" in {
    val scene = RunScene()
    scene.fake.blockedBefore(Vandal, stops = false)
    val found = scene.findings
    val plan = scene.plan(found)
    scene.verify(plan.sites.head, found).accountStopped shouldBe false
  }

  "Verification" should "show counts only" in {
    val (scene, found, plan, _) = run(refuseSuppress = true)
    val text = scene.verify(plan.sites.head, found).toString
    text should startWith("Verification(a, ")
    text should not include "Page"
    text should not include "Article"
  }
