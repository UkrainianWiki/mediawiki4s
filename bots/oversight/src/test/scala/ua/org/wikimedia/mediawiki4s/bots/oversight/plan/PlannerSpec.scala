package ua.org.wikimedia.mediawiki4s.bots.oversight.plan

import ua.org.wikimedia.mediawiki4s.bots.oversight.find.{FileUpload, PageState, SiteFindings}
import ua.org.wikimedia.mediawiki4s.bots.oversight.site.{
  CleanKind,
  Finding,
  GlobalAccount,
  Hidden,
  ItemRef,
  Kind,
  LocalAccount,
  PageRef,
  Part,
  Rev
}
import ua.org.wikimedia.mediawiki4s.bots.oversight.text.{Matcher, NameLevel}
import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.cli.Masking
import ua.org.wikimedia.mediawiki4s.session.{UserInfo, UserRight}
import ua.org.wikimedia.mediawiki4s.id.{AbuseLogId, LogId, PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

class PlannerSpec extends AnyFlatSpec with Matchers:

  private val siteA = Site("a", uri"http://localhost/a/api.php")
  private val siteB = Site("b", uri"http://localhost/b/api.php")
  private val t0 = Instant.parse("2026-01-01T00:00:00Z")
  private val Vandal = "ExampleVandal"
  private val Account = UserName(Vandal)
  private val Patroller = "ExamplePatroller"
  private val Street = "1 Example Street"
  private val matcher = Matcher(Seq(Street))
  private val Steward = Set("centralauth-lock", "centralauth-suppress")
  private val LinkForm = """^(index\.php\?curid=\d+&action=delete|Special:AbuseLog/\d+)$""".r

  private def operator(rights: String*): UserInfo =
    UserInfo(
      Some(UserId(1)),
      UserTarget.Name(UserName("ExampleAdmin")),
      Set.empty,
      rights.toSet,
      Map.empty
    )
  private val oversighter = operator("block", "edit", "suppressrevision")

  private def rev(page: Long, id: Long, user: String, current: Boolean = false): Rev =
    Rev(
      PageId(page),
      Namespace.Main,
      PageTitle(s"Page $page"),
      RevisionId(id),
      Some(RevisionId(id - 1)),
      t0.plusSeconds(id),
      UserTarget.Actor.parse(user),
      None,
      Hidden.Visible,
      current
    )

  private def ref(site: Site, r: Rev): ItemRef[?] =
    ItemRef(site, Kind.Revision, r.revId, Some(r.pageId), Some(r.title))

  private def finding(site: Site, r: Rev, parts: Part*): Finding =
    Finding(ref(site, r), parts.toSet, r.current, preAttack = false)

  private def logFinding(site: Site, id: LogId, parts: Part*): Finding =
    Finding(ItemRef(site, Kind.Logging, id, None, None), parts.toSet, false, false)

  private def dirty(current: Rev, since: Vector[Rev], lastClean: Option[Long]): PageState =
    PageState(
      PageRef(current.pageId, Namespace.Main, current.title),
      current,
      s"text\n$Street\nmore",
      since,
      lastClean.map(RevisionId(_))
    )

  private def found(
      site: Site,
      account: Option[LocalAccount],
      findings: Vector[Finding],
      dirtyPages: Vector[PageState] = Vector.empty,
      titleHits: Vector[PageRef] = Vector.empty,
      abuseLog: Vector[AbuseLogId] = Vector.empty,
      unreadable: Vector[ItemRef[?]] = Vector.empty
  ): SiteFindings =
    SiteFindings(
      site,
      account,
      findings,
      dirtyPages,
      titleHits,
      abuseLog,
      unreadable,
      windowStart = Some(t0),
      startedAt = t0.plusSeconds(1000)
    )

  /** One wiki of the attack: an old vandal edit (reverted), a current vandal edit, a vandal's log
    * entry whose comment carries the string.
    */
  private final class Scene(
      site: Site,
      editCount: Long = 10,
      blocked: Boolean = false,
      stopped: Boolean = false
  ):
    val old = rev(1, 10, Vandal)
    val revert = rev(1, 11, Patroller)
    val current = rev(2, 21, Vandal, current = true)
    val findings = Vector(
      finding(site, old, Part.Text, Part.Author),
      finding(site, current, Part.Text, Part.Author),
      logFinding(site, LogId(30), Part.Summary, Part.Author)
    )
    val page = dirty(current, Vector(current), Some(20))
    val account = Some(LocalAccount(UserId(7), editCount, blocked, stopped))
    def input(op: UserInfo = oversighter): SiteInput =
      SiteInput(found(site, account, findings, Vector(page)), op, oversighters = 2)

  private def global(editCount: Long, sites: Site*): Option[GlobalAccount] =
    Some(GlobalAccount(locked = false, editCount, sites.toVector, Vector.empty, Vector.empty))

  /** The plans of the two sites; any other count fails the spec. */
  private def two[A](sites: Vector[A]): (A, A) = sites match
    case Vector(a, b) => (a, b)
    case other        => fail(s"not two sites: $other")

  private def plan(
      central: Set[String],
      account: Option[GlobalAccount],
      sites: Vector[SiteInput],
      level: NameLevel = NameLevel.Metadata,
      options: PlanOptions = PlanOptions()
  ): Plan = Planner.plan(level, Account, account, central, sites, matcher, options)

  private def hideOf(sp: SitePlan, id: Long): Set[Part] =
    sp.suppressions.find(_.ids.contains(id)).fold(Set.empty[Part])(_.hide)

  it should "replace a block that does not stop the account, the name not taken as hidden" in {
    // A partial or a finite block: CentralAuth's local suppression cannot place its block, so the
    // global hide leaves the name visible here.
    val a = Scene(siteA, blocked = true, stopped = false)
    val p = plan(Steward, global(10, siteA), Vector(a.input()))
    p.global shouldBe Some(Stop.GlobalLock(true))
    val pa = p.sites.head
    pa.stop shouldBe Some(Stop.LocalBlock(siteA, false, true, true))
    pa.handOffs shouldBe Vector(
      HandOff(siteA, None, Set(Part.Author), HandOffReason.HideName, None)
    )
    hideOf(pa, 10) shouldBe Set(Part.Text, Part.Author)
    hideOf(pa, 30) shouldBe Set(Part.Summary, Part.Author)
  }

  it should "not rely on the global hide for an account that is already hidden" in {
    // A hide made earlier whose local suppression did not land (a block placed by someone else,
    // a failed job, a job still queued): hiding again changes nothing, so the author is
    // suppressed item by item and the account blocked here.
    val a = Scene(siteA)
    val hidden = global(10, siteA).map(_.copy(locked = true, hidden = true))
    val p = plan(Steward, hidden, Vector(a.input()))
    p.global shouldBe Some(Stop.GlobalLock(true))
    val pa = p.sites.head
    pa.stop shouldBe Some(Stop.LocalBlock(siteA, false, false, true))
    hideOf(pa, 10) shouldBe Set(Part.Text, Part.Author)
    hideOf(pa, 30) shouldBe Set(Part.Summary, Part.Author)
    pa.handOffs.map(_.reason) shouldBe Vector(HandOffReason.HideName)
  }

  it should "plan no block for an account an infinite sitewide block stops" in {
    val p = plan(Set.empty, None, Vector(Scene(siteA, blocked = true, stopped = true).input()))
    p.sites.head.stop shouldBe None
  }

  "Planner" should "lock and hide globally for a steward" in {
    val a = Scene(siteA)
    val b = Scene(siteB, blocked = true, stopped = true)
    val p = plan(Steward, global(10, siteA, siteB), Vector(a.input(), b.input()))
    p.global shouldBe Some(Stop.GlobalLock(true))
    val (pa, pb) = two(p.sites)
    pa.stop shouldBe None
    pa.handOffs shouldBe empty
    // b was already blocked: no second block (R14), the name is hidden by hand.
    pb.stop shouldBe None
    pb.handOffs shouldBe Vector(
      HandOff(siteB, None, Set(Part.Author), HandOffReason.HideName, None)
    )
    // The global hide covers a: the author is not suppressed revision by revision there.
    hideOf(pa, 10) shouldBe Set(Part.Text)
    hideOf(pa, 30) shouldBe Set(Part.Summary)
    hideOf(pa, 21) shouldBe Set(Part.Text)
    // b was already blocked, so CentralAuth skips it and the author stays.
    hideOf(pb, 10) shouldBe Set(Part.Text, Part.Author)
    hideOf(pb, 30) shouldBe Set(Part.Summary, Part.Author)
    pa.clean.map(_.kind) shouldBe Vector(CleanKind.Restore(RevisionId(20)))
    val shown = p.toString + p.sites.flatMap(_.handOffs).mkString
    shown should not include Street
    shown should not include Vandal
    shown should not include "Page"
  }

  it should "block locally for a local oversighter and hand off the other wikis" in {
    val a = Scene(siteA)
    val b = Scene(siteB)
    val p = plan(Set.empty, global(10, siteA, siteB), Vector(a.input(), b.input(operator())))
    p.global shouldBe None
    val (pa, pb) = two(p.sites)
    pa.stop shouldBe Some(Stop.LocalBlock(siteA, false, false, true))
    pa.handOffs shouldBe Vector(
      HandOff(siteA, None, Set(Part.Author), HandOffReason.HideName, None)
    )
    hideOf(pa, 10) shouldBe Set(Part.Text, Part.Author)
    hideOf(pa, 21) shouldBe Set(Part.Text, Part.Author)
    hideOf(pa, 30) shouldBe Set(Part.Summary, Part.Author)
    pb.stop shouldBe None
    pb.clean shouldBe empty
    pb.suppressions shouldBe empty
    val noSuppress =
      pb.handOffs.filter(_.reason == HandOffReason.NoRight(UserRight.Suppressrevision))
    noSuppress.flatMap(_.item).map(_.id) shouldBe Vector(10, 21, 30)
    // Without `edit` the current text is not cleaned, and a current revision cannot be hidden.
    noSuppress.find(_.item.exists(_.id == 21)).map(_.parts) shouldBe Some(Set(Part.Author))
    pb.handOffs
      .filter(_.reason == HandOffReason.NoRight(UserRight.Edit))
      .map(h => (h.item.map(_.id), h.parts)) shouldBe Vector((Some(21L), Set(Part.Text)))
    pb.handOffs.filter(_.reason == HandOffReason.NoRight(UserRight.Block)).map(_.parts) shouldBe
      Vector(Set(Part.Author))
  }

  it should "not hide over the edit limit" in {
    val a = Scene(siteA, editCount = 1500)
    val b = Scene(siteB, editCount = 1500)
    val p = plan(Steward, global(1500, siteA, siteB), Vector(a.input(), b.input()))
    p.global shouldBe Some(Stop.GlobalLock(false))
    val (pa, pb) = two(p.sites)
    val limit = HandOff(siteA, None, Set(Part.Author), HandOffReason.HideLimit, None)
    pa.handOffs should contain(limit)
    pa.handOffs.count(_ == limit) shouldBe 1
    pa.handOffs.map(_.reason).toSet shouldBe Set(HandOffReason.HideLimit)
    pb.handOffs.map(_.reason) shouldBe Vector(HandOffReason.HideLimit)
    pa.stop shouldBe Some(Stop.LocalBlock(siteA, false, false, true))
    hideOf(pa, 10) shouldBe Set(Part.Text, Part.Author)
    hideOf(pb, 30) shouldBe Set(Part.Summary, Part.Author)
  }

  it should "lock without a hide when the name is not sensitive" in {
    val a = Scene(siteA)
    val nameless = SiteInput(
      a.input()
        .findings
        .copy(findings = a.findings.map(f => f.copy(parts = f.parts - Part.Author))),
      oversighter,
      2
    )
    val p = plan(Steward, global(10, siteA), Vector(nameless), level = NameLevel.NotSensitive)
    p.global shouldBe Some(Stop.GlobalLock(false))
    p.sites.head.stop shouldBe Some(Stop.LocalBlock(siteA, false, false, hideEntry = false))
    p.sites.head.handOffs shouldBe empty
  }

  it should "choose the clean edit" in {
    // Only the vandal since the last clean revision.
    val p1 = rev(1, 11, Vandal, current = true)
    // The vandal added the string, an unaware user edited elsewhere afterwards.
    val p2v = rev(2, 21, Vandal)
    val p2u = rev(2, 22, "ExampleUser", current = true)
    // 31 vandal, 32 revert, 33 someone else restores the vandal's text (Review Focus 3).
    val p3v = rev(3, 31, Vandal)
    val p3 = rev(3, 33, "ExampleUser", current = true)
    // A report by the patroller quoting the string.
    val p4 = rev(4, 41, Patroller, current = true)
    // The vandal twice, someone else in between.
    val p5a = rev(5, 51, Vandal)
    val p5b = rev(5, 52, "ExampleUser")
    val p5c = rev(5, 53, Vandal, current = true)
    // An account revision with nothing left to hide (no finding), then someone else.
    val p6a = rev(6, 61, Vandal)
    val p6b = rev(6, 62, "ExampleUser", current = true)
    val findings = Vector(
      finding(siteA, p1, Part.Text, Part.Author),
      finding(siteA, p2v, Part.Text, Part.Author),
      finding(siteA, p2u, Part.Text),
      finding(siteA, p3v, Part.Text, Part.Author),
      finding(siteA, p3, Part.Text),
      finding(siteA, p4, Part.Text),
      finding(siteA, p5a, Part.Text, Part.Author),
      finding(siteA, p5b, Part.Text),
      finding(siteA, p5c, Part.Text, Part.Author),
      finding(siteA, p6b, Part.Text)
    )
    val pages = Vector(
      dirty(p1, Vector(p1), Some(10)),
      dirty(p2u, Vector(p2v, p2u), Some(20)),
      dirty(p3, Vector(p3), Some(32)),
      dirty(p4, Vector(p4), Some(40)),
      dirty(p5c, Vector(p5a, p5b, p5c), Some(50)),
      dirty(p6b, Vector(p6a, p6b), Some(60))
    )
    // The account is known by its name at every level (R13), whatever the findings say.
    for level <- Vector(NameLevel.Metadata, NameLevel.NotSensitive) do
      val shown =
        if level == NameLevel.NotSensitive then
          findings.map(f => f.copy(parts = f.parts - Part.Author))
        else findings
      val input =
        SiteInput(
          found(siteA, Some(LocalAccount(UserId(7), 10, false, false)), shown, pages),
          oversighter,
          0
        )
      val sp = plan(Set.empty, None, Vector(input), level = level).sites.head
      val clean = sp.clean
      withClue(level) {
        clean.map(_.kind) shouldBe Vector(
          CleanKind.Restore(RevisionId(10)),
          CleanKind.Undo(Vector(RevisionId(21))),
          CleanKind.Redact,
          CleanKind.Redact,
          CleanKind.Undo(Vector(RevisionId(53), RevisionId(51))),
          CleanKind.Undo(Vector(RevisionId(61)))
        )
        clean.map(_.baseRevId) shouldBe Vector(11, 22, 33, 41, 53, 62)
        clean.map(_.pageId) shouldBe Vector(1, 2, 3, 4, 5, 6)
        all(clean.map(_.preview)) should not include Street
        all(clean.map(_.preview)) should include(Masking.Block.toString)
        // Every current text is cleaned first, so each keeps Text in its suppression.
        hideOf(sp, 41) shouldBe Set(Part.Text)
      }
  }

  it should "put the global hide limit on the first wiki that is not excluded" in {
    val inputs = Vector(Scene(siteA, editCount = 1500).input(), Scene(siteB).input())
    val limit = HandOff(siteB, None, Set(Part.Author), HandOffReason.HideLimit, None)
    val p =
      plan(Steward, global(1500, siteA, siteB), inputs, options = PlanOptions(excluded = Set("a")))
    p.sites(0).handOffs.map(_.reason) should not contain HandOffReason.HideLimit
    p.sites(1).handOffs should contain(limit)
    // Every wiki excluded: the first one still carries it, so it is not lost.
    val everyOne = PlanOptions(excluded = Set("a", "b"))
    plan(Steward, global(1500, siteA, siteB), inputs, options = everyOne).sites(0).handOffs should
      contain(limit.copy(site = siteA))
  }

  it should "block an unattached wiki under a global hide and keep its author" in {
    val p = plan(Steward, global(10, siteA), Vector(Scene(siteA).input(), Scene(siteB).input()))
    p.global shouldBe Some(Stop.GlobalLock(true))
    val pb = p.sites(1)
    pb.stop shouldBe Some(Stop.LocalBlock(siteB, false, false, true))
    pb.handOffs shouldBe Vector(
      HandOff(siteB, None, Set(Part.Author), HandOffReason.HideName, None)
    )
    hideOf(pb, 10) shouldBe Set(Part.Text, Part.Author)
    hideOf(pb, 30) shouldBe Set(Part.Summary, Part.Author)
  }

  it should "plan no stop on a wiki without a local account" in {
    val s = Scene(siteA)
    val input = s.input().copy(findings = s.input().findings.copy(account = None))
    val sp = plan(Set.empty, None, Vector(input)).sites.head
    sp.stop shouldBe None
    sp.handOffs shouldBe empty
    hideOf(sp, 10) shouldBe Set(Part.Text, Part.Author)
  }

  it should "hand off pre-attack pages, titles and AbuseLog entries with links made of ids" in {
    val old = rev(6, 60, "ExampleUser")
    val preAttack = finding(siteA, old, Part.Text).copy(preAttack = true)
    val archived = ItemRef(siteA, Kind.Archive, RevisionId(70), None, Some(PageTitle("Gone")))
    val input = SiteInput(
      found(
        siteA,
        Some(LocalAccount(UserId(7), 10, false, false)),
        Vector(preAttack, logFinding(siteA, LogId(30), Part.Summary)),
        titleHits = Vector(PageRef(PageId(8), Namespace.Main, PageTitle(Street))),
        abuseLog = Vector(AbuseLogId(5), AbuseLogId(6)),
        unreadable = Vector(archived)
      ),
      oversighter,
      0
    )
    val sp = plan(Set.empty, None, Vector(input)).sites.head
    val links = sp.handOffs.flatMap(_.link)
    links shouldBe Vector(
      "index.php?curid=8&action=delete",
      "Special:AbuseLog/5",
      "Special:AbuseLog/6"
    )
    all(links) should fullyMatch regex LinkForm
    sp.handOffs.filter(_.reason == HandOffReason.PreAttack).flatMap(_.item) shouldBe
      Vector(preAttack.item)
    sp.suppressions.flatMap(_.ids) shouldBe Vector(30)
    sp.handOffs.filter(_.reason == HandOffReason.Unreadable).flatMap(_.item) shouldBe
      Vector(archived)
    sp.handOffs.filter(_.reason == HandOffReason.TitleCarriesString).map(_.item) shouldBe
      Vector(None)
    sp.toString should not include Street
  }

  it should "hand off each file the account uploaded, by the page id of the file's history" in {
    val input = SiteInput(
      found(siteA, Some(LocalAccount(UserId(7), 10, false, false)), Vector.empty)
        .copy(uploads =
          Vector(FileUpload(LogId(40), Some(PageId(9))), FileUpload(LogId(41), None))
        ),
      oversighter,
      0
    )
    val files = plan(Set.empty, None, Vector(input)).sites.head.handOffs
      .filter(_.reason == HandOffReason.FileUploaded)
    files shouldBe Vector(
      HandOff(
        siteA,
        Some(ItemRef(siteA, Kind.Logging, LogId(40), Some(PageId(9)), None)),
        Set.empty,
        HandOffReason.FileUploaded,
        Some("index.php?curid=9&action=history")
      ),
      HandOff(
        siteA,
        Some(ItemRef(siteA, Kind.Logging, LogId(41), None, None)),
        Set.empty,
        HandOffReason.FileUploaded,
        None
      )
    )
  }

  it should "restore over a bot's edit that only tagged the page, and undo over one that did more" in {
    val vandal = rev(1, 11, Vandal)
    val bot = rev(1, 12, "ExampleBot", current = true)
    val findings =
      Vector(finding(siteA, vandal, Part.Text, Part.Author), finding(siteA, bot, Part.Text))
    def kind(tagged: Set[Long]) =
      val page =
        dirty(bot, Vector(vandal, bot), Some(10)).copy(taggedByBots = tagged.map(RevisionId(_)))
      val input =
        SiteInput(
          found(siteA, Some(LocalAccount(UserId(7), 10, false, false)), findings, Vector(page)),
          oversighter,
          0
        )
      plan(Set.empty, None, Vector(input)).sites.head.clean.map(_.kind)
    kind(Set(12)) shouldBe Vector(CleanKind.Restore(RevisionId(10)))
    kind(Set.empty) shouldBe Vector(CleanKind.Undo(Vector(RevisionId(11))))
  }

  it should "not restore when only tagging bots edited after the last clean revision" in {
    val bot = rev(1, 12, "ExampleBot", current = true)
    val page = dirty(bot, Vector(bot), Some(10)).copy(taggedByBots = Set(RevisionId(12)))
    val input = SiteInput(
      found(
        siteA,
        Some(LocalAccount(UserId(7), 10, false, false)),
        Vector(finding(siteA, bot, Part.Text)),
        Vector(page)
      ),
      oversighter,
      0
    )
    plan(Set.empty, None, Vector(input)).sites.head.clean.map(_.kind) shouldBe
      Vector(CleanKind.Redact)
  }

  it should "chunk by the operator's limit" in {
    val revs = (1L to 120L).map(i => rev(9, 100 + i, "ExampleUser")).toVector
    def input(op: UserInfo) =
      SiteInput(found(siteA, None, revs.map(finding(siteA, _, Part.Text))), op, 0)
    val low = plan(Set.empty, None, Vector(input(oversighter))).sites.head.suppressions
    low.map(_.ids.size) shouldBe Vector(50, 50, 20)
    low.flatMap(_.ids) shouldBe revs.map(_.revId)
    all(low.map(_.target)) shouldBe Some("Page 9")
    val high = operator("suppressrevision", "apihighlimits")
    plan(Set.empty, None, Vector(input(high))).sites.head.suppressions.map(_.ids.size) shouldBe
      Vector(120)
  }

  it should "leave an excluded wiki to its oversighters" in {
    val a = Scene(siteA)
    val b = Scene(siteB)
    val bInput = b.input()
    val withTitle =
      bInput.copy(findings =
        bInput.findings.copy(titleHits =
          Vector(PageRef(PageId(8), Namespace.Main, PageTitle("Title")))
        )
      )
    val p = plan(
      Set.empty,
      global(10, siteA, siteB),
      Vector(a.input(), withTitle),
      options = PlanOptions(excluded = Set("b"))
    )
    val (pa, pb) = two(p.sites)
    pa.stop shouldBe Some(Stop.LocalBlock(siteA, false, false, true))
    pa.suppressions should not be empty
    pb.stop shouldBe None
    pb.clean shouldBe empty
    pb.suppressions shouldBe empty
    pb.oversighters shouldBe 2
    pb.handOffs.map(h => (h.item.map(_.id), h.parts, h.reason)) shouldBe Vector(
      (Some(10L), Set(Part.Text, Part.Author), HandOffReason.Excluded),
      (Some(21L), Set(Part.Text, Part.Author), HandOffReason.Excluded),
      (Some(30L), Set(Part.Summary, Part.Author), HandOffReason.Excluded),
      (None, Set.empty[Part], HandOffReason.TitleCarriesString)
    )
  }

  it should "plan no stop when the operator stops nothing" in {
    val a = Scene(siteA)
    val p = plan(Steward, global(10, siteA), Vector(a.input()), options = PlanOptions(stop = false))
    p.global shouldBe None
    p.sites.head.stop shouldBe None
    p.sites.head.handOffs shouldBe empty
    hideOf(p.sites.head, 10) shouldBe Set(Part.Text, Part.Author)
  }

  it should "give a revision suppression its finding's page, and none to an archive or log one" in {
    val a = Scene(siteA)
    val archived = Finding(
      ItemRef(siteA, Kind.Archive, RevisionId(70), None, Some(PageTitle("Gone"))),
      Set(Part.Text),
      false,
      false
    )
    val input = SiteInput(
      found(siteA, a.account, a.findings :+ archived, Vector(a.page)),
      oversighter,
      2
    )
    val sp = plan(Set.empty, None, Vector(input)).sites.head
    val byType = sp.suppressions.groupBy(_.kind)
    byType(Kind.Revision).foreach { s =>
      val pages = s.ids.map(id => a.findings.find(_.item.id == id).get.item.pageId)
      pages.distinct shouldBe Vector(s.pageId)
      s.pageId should not be empty
    }
    byType(Kind.Revision).flatMap(_.pageId).toSet shouldBe Set(PageId(1), PageId(2))
    byType(Kind.Archive).map(_.pageId) shouldBe Vector(None)
    byType(Kind.Logging).map(_.pageId) shouldBe Vector(None)
  }

  it should "carry the wiki's near misses into its plan" in {
    val a = Scene(siteA)
    val in = a.input()
    val p = plan(Set.empty, None, Vector(in.copy(findings = in.findings.copy(nearMisses = 2))))
    p.sites.head.nearMisses shouldBe 2
  }
