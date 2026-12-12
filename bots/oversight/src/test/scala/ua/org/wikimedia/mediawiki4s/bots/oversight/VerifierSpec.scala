package ua.org.wikimedia.mediawiki4s.bots.oversight

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class VerifierSpec extends AnyFlatSpec with Matchers:
  import RunScene.*

  private def ids(refs: Vector[ItemRef], itemType: ItemType): Set[Long] =
    refs.filter(_.itemType == itemType).map(_.id).toSet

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
    check.newActivity shouldBe 1
    val text = Report.render(plan, None, Vector(outcome), Vector(check))
    text should include("rerun")
    text.linesIterator.find(_.contains("wiki a")).get should include("rerun")
  }

  it should "find nothing left after a complete run, the operator's own rows aside" in {
    val (scene, found, plan, outcome) = run()
    // The operator's block log about the account's user page, made after the search started.
    scene.fake.log("block", "block", "ExampleAdmin", Some(s"User:$Vandal"), t(150), ns = 2)
    val check = scene.verify(plan.sites.head, found)
    check.notHidden shouldBe empty
    check.newActivity shouldBe 0
    check.accountStopped shouldBe true
    // The page whose title is the person's name stays visible: it is handed off.
    ids(check.stillVisible, ItemType.Revision) shouldBe Set(scene.titled)
    Report.render(plan, None, Vector(outcome), Vector(check)) should not include "rerun"
  }

  it should "report a planned item left visible" in {
    val (scene, found, plan, outcome) = run(refuseSuppress = true)
    val check = scene.verify(plan.sites.head, found)
    ids(check.notHidden, ItemType.Revision) should contain allOf (scene.vandalEdit, scene.revert)
    ids(check.notHidden, ItemType.Archive) should contain(scene.deleted)
    ids(check.notHidden, ItemType.Logging) should contain allOf (scene.moveLog, scene.deletion)
    // Comments are still visible to everyone in the recent changes.
    ids(check.stillVisible, ItemType.Revision) should contain allOf (scene.vandalEdit, scene.revert)
    ids(check.stillVisible, ItemType.Logging) should contain(scene.deletion)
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
    val account = central.account(Vandal)
    def check(lockOutcome: Outcome) =
      val lock = LockResult.on(scene.site, plan.global, Some(lockOutcome), account)
      scene.verify(plan.sites.head, found, lock)
    val failed = check(Outcome.Refused("centralauth-admin-too-many-edits"))
    ids(failed.notHidden, ItemType.Revision) should contain allOf (scene.otherVandal, scene.titled)
    failed.accountStopped shouldBe false
    Report.render(plan, Some(Outcome.Refused("x")), Vector(outcome), Vector(failed)) should
      include("rerun")
    val done = check(Outcome.Done)
    done.notHidden shouldBe empty
    done.accountStopped shouldBe true
  }

  "Verification" should "show counts only" in {
    val (scene, found, plan, _) = run(refuseSuppress = true)
    val text = scene.verify(plan.sites.head, found).toString
    text should startWith("Verification(a, ")
    text should not include "Page"
    text should not include "Article"
  }
