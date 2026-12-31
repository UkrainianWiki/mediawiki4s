package ua.org.wikimedia.mediawiki4s.bots.oversight.find

import ua.org.wikimedia.mediawiki4s.bots.oversight.{FakeSite, Forwarding}
import ua.org.wikimedia.mediawiki4s.bots.oversight.site.{
  Change,
  Dealing,
  Finding,
  Hidden,
  ItemKey,
  ItemRef,
  Kind,
  Part,
  SiteReader
}
import ua.org.wikimedia.mediawiki4s.bots.oversight.text.{NameLevel, Sensitive}
import java.time.Instant
import java.util.concurrent.{ConcurrentLinkedQueue, CountDownLatch, TimeUnit}
import java.util.concurrent.locks.ReentrantLock
import scala.jdk.CollectionConverters.*
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.id.{AbuseLogId, PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.UserName

class FinderSpec extends AnyFlatSpec with Matchers:

  private val site = Site("example", uri"http://localhost/api.php")
  private val t0 = Instant.parse("2026-01-01T00:00:00Z")
  private def t(n: Long): Instant = t0.plusSeconds(n)
  private val Vandal = "ExampleVandal"
  private val Account = UserName(Vandal)
  private val Patroller = "ExamplePatroller"
  private val Street = "1 Example Street"
  private val sensitive = Sensitive(Seq(Street), Account, NameLevel.Metadata)
  private val defaults = FindOptions(since = None)

  /** The spec's Intent on one wiki: a vandal edit and its revert, a welcome on the talk page, a
    * noticeboard report later removed, a page that carried the string before the attack, a page
    * whose current text still carries it, and a deleted page.
    */
  private final class Scene:
    val fake = FakeSite(site)
    fake.grant("suppressrevision", "deletedtext")
    fake.edit("Article", "ExampleUser", "intro\nend", "start", t(1))
    fake.edit(
      "Project:Noticeboard",
      "ExampleUser",
      "Reports",
      "start",
      t(1),
      ns = Namespace.Project
    )
    val streetBase = fake.edit("Street article", "ExampleUser", s"About $Street", "start", t(2))
    val otherBase = fake.edit("Other article", "ExampleUser", "one\ntwo", "start", t(3))

    val vandalEdit = fake.edit("Article", Vandal, s"intro\nend\n$Street", "add", t(10))
    val revert = fake.edit("Article", Patroller, "intro\nend", s"Reverted edits by $Vandal", t(11))
    val welcome = fake.edit(
      s"User talk:$Vandal",
      "ExampleBot",
      "Welcome",
      "Welcome",
      t(12),
      ns = Namespace.UserTalk
    )
    val report = fake.edit(
      "Project:Noticeboard",
      Patroller,
      s"Reports\nSomeone added $Street to Article",
      "report",
      t(13),
      ns = Namespace.Project
    )
    val reportKept = fake.edit(
      "Project:Noticeboard",
      "ExampleUser",
      s"Reports\nSomeone added $Street to Article\nAnother report",
      "another",
      t(14),
      ns = Namespace.Project
    )
    val reportRemoved = fake.edit(
      "Project:Noticeboard",
      "ExampleAdmin",
      "Reports\nAnother report",
      "removing",
      t(15),
      ns = Namespace.Project
    )
    val laterReport = fake.edit(
      "Project:Noticeboard",
      "ExampleUser",
      "Reports\nAnother report\nThird report",
      "third",
      t(16),
      ns = Namespace.Project
    )
    val streetVandal =
      fake.edit("Street article", Vandal, s"About $Street\nsee $Street", "more", t(17))
    val otherVandal = fake.edit("Other article", Vandal, s"one\ntwo\n$Street", "x", t(18))
    val otherKept =
      fake.edit("Other article", "ExampleUser", s"one changed\ntwo\n$Street", "y", t(19))
    val deletedRev = fake.edit("Vandal page", Vandal, Street, "new", t(20))
    val deletion = fake.delete("Vandal page", "ExampleAdmin", s"Vandalism by $Vandal", t(21))

    def find(options: FindOptions = defaults): SiteFindings =
      Finder.find(fake.reader(), sensitive, options, t(100))

  private def finding[Id](f: SiteFindings, kind: Kind[Id], id: Id): Option[Finding] =
    f.findings.find(_.item.key == ItemKey(kind, id))

  private def revision(f: SiteFindings, id: RevisionId) = finding(f, Kind.Revision, id)

  "Finder" should "find the vandal's revisions, the revert summary and the report" in {
    val s = Scene()
    val f = s.find()
    revision(f, s.vandalEdit).map(_.parts) shouldBe Some(Set(Part.Text, Part.Author))
    revision(f, s.revert).map(_.parts) shouldBe Some(Set(Part.Summary))
    revision(f, s.report).map(_.parts) shouldBe Some(Set(Part.Text))
    revision(f, s.reportKept).map(_.parts) shouldBe Some(Set(Part.Text))
    revision(f, s.reportRemoved) shouldBe None
    revision(f, s.laterReport) shouldBe None
    revision(f, s.welcome) shouldBe None
    revision(f, s.vandalEdit).map(_.item) shouldBe Some(
      ItemRef(
        site,
        Kind.Revision,
        s.vandalEdit,
        Some(s.fake.pageId("Article")),
        Some(PageTitle("Article"))
      )
    )
    revision(f, s.vandalEdit).map(_.preAttack) shouldBe Some(false)
    f.windowStart shouldBe Some(t(10))
    f.startedAt shouldBe t(100)
    f.account.map(_.editCount) shouldBe Some(4L)
    f.findings.map(_.item).distinct.size shouldBe f.findings.size
  }

  it should "take the account's edits under either spelling of its name, and no address's" in {
    val fake = FakeSite(site)
    fake.grant("suppressrevision", "deletedtext")
    fake.edit("Article", "ExampleUser", "intro", "start", t(1))
    val spelled = fake.edit("Article", "Example_Vandal", s"intro\n$Street", "add", t(10))
    val address = fake.edit("Other article", "192.0.2.5", s"about\n$Street", "new", t(11))
    val spaced = Sensitive(Seq(Street), UserName("Example Vandal"), NameLevel.Metadata)
    val f = Finder.find(fake.reader(), spaced, defaults, t(100))
    revision(f, spelled).map(_.parts) shouldBe Some(Set(Part.Text, Part.Author))
    revision(f, address).exists(_.parts.contains(Part.Author)) shouldBe false
  }

  it should "find a deleted page's revisions and its deletion log comment" in {
    val s = Scene()
    val f = s.find()
    finding(f, Kind.Archive, s.deletedRev) shouldBe Some(
      Finding(
        ItemRef(site, Kind.Archive, s.deletedRev, None, Some(PageTitle("Vandal page"))),
        Set(Part.Text, Part.Author),
        current = false,
        preAttack = false
      )
    )
    finding(f, Kind.Logging, s.deletion).map(_.parts) shouldBe Some(Set(Part.Summary))
  }

  it should "list the talk page whose title carries the name" in {
    val s = Scene()
    val f = s.find()
    f.titleHits.map(_.title) shouldBe Vector(s"User talk:$Vandal")
    f.titleHits.map(_.pageId) shouldBe Vector(s.fake.pageId(s"User talk:$Vandal"))
  }

  it should "mark a page that carried the string before the attack" in {
    val s = Scene()
    val f = s.find()
    revision(f, s.streetVandal).map(_.parts) shouldBe Some(Set(Part.Text, Part.Author))
    revision(f, s.streetVandal).map(_.preAttack) shouldBe Some(true)
    revision(f, s.streetBase).map(_.preAttack) shouldBe Some(true)
    f.findings.filter(_.preAttack).map(_.item.pageId).distinct shouldBe
      Vector(Some(s.fake.pageId("Street article")))
    f.dirtyPages.map(_.page.title) should not contain "Street article"
  }

  it should "not take a page created in the window as carrying before the attack" in {
    val fake = FakeSite(site)
    val created = fake.edit("New page", Vandal, Street, "new", t(10))
    val f = Finder.find(fake.reader(), sensitive, defaults, t(100))
    revision(f, created).map(f => (f.parts, f.preAttack, f.current)) shouldBe
      Some((Set(Part.Text, Part.Author), false, true))
    f.dirtyPages.map(p => (p.page.title, p.sinceClean.map(_.revId), p.lastClean)) shouldBe
      Vector(("New page", Vector(created), None))
  }

  it should "report a page whose current text still carries the string" in {
    val s = Scene()
    val f = s.find()
    revision(f, s.otherKept).map(x => (x.parts, x.current)) shouldBe Some((Set(Part.Text), true))
    revision(f, s.otherVandal).map(_.current) shouldBe Some(false)
    f.dirtyPages.map(_.page.title) shouldBe Vector("Other article")
    val dirty = f.dirtyPages.head
    dirty.current.revId shouldBe s.otherKept
    dirty.currentText shouldBe s"one changed\ntwo\n$Street"
    dirty.sinceClean.map(_.revId) shouldBe Vector(s.otherVandal, s.otherKept)
    dirty.lastClean shouldBe Some(s.otherBase)
  }

  it should "keep a summary that was hidden only to admins" in {
    val s = Scene()
    s.fake.revdel(s.revert, Hidden(text = false, comment = true, user = false, suppressed = false))
    revision(s.find(), s.revert).map(_.parts) shouldBe Some(Set(Part.Summary))
  }

  it should "drop a part already suppressed" in {
    val s = Scene()
    s.fake.revdel(
      s.vandalEdit,
      Hidden(text = true, comment = false, user = false, suppressed = true)
    )
    s.fake.revdel(s.revert, Hidden(text = false, comment = true, user = false, suppressed = true))
    s.fake.revdelLog(
      s.deletion,
      Hidden(text = false, comment = true, user = false, suppressed = true)
    )
    val f = s.find()
    revision(f, s.vandalEdit).map(_.parts) shouldBe Some(Set(Part.Author))
    revision(f, s.revert) shouldBe None
    finding(f, Kind.Logging, s.deletion) shouldBe None
    f.unreadable shouldBe empty
  }

  it should "list a revision whose text the operator may not read as unreadable" in {
    val fake = FakeSite(site)
    fake.grant("suppressrevision")
    fake.edit("Page", "ExampleUser", "a", "c", t(1))
    val hidden = fake.edit("Page", Vandal, s"a\n$Street", "c", t(10))
    fake.edit("Page", "ExampleUser", "a\nb", "c", t(11))
    fake.revdel(hidden, Hidden(text = true, comment = false, user = false, suppressed = false))
    val f = Finder.find(fake.reader(), sensitive, defaults, t(100))
    f.unreadable.map(r => (r.kind, r.id)) shouldBe Vector((Kind.Revision, hidden))
    revision(f, hidden).map(_.parts) shouldBe Some(Set(Part.Author))
  }

  it should "find log entries about the account's pages and by the account" in {
    val fake = FakeSite(site)
    fake.edit("Page", Vandal, "a", "c", t(10))
    val block = fake.log(
      "block",
      "block",
      "ExampleAdmin",
      Some(s"User:$Vandal"),
      t(11),
      ns = Namespace.User,
      comment = Some("Vandalism")
    )
    val move =
      fake.log("move", "move", Vandal, Some("Page"), t(12), params = Vector(s"$Street page"))
    val f = Finder.find(fake.reader(), sensitive, defaults, t(100))
    finding(f, Kind.Logging, block).map(_.parts) shouldBe Some(Set(Part.Target))
    finding(f, Kind.Logging, move).map(_.parts) shouldBe Some(Set(Part.Target, Part.Author))
    finding(f, Kind.Logging, move).map(_.item) shouldBe
      Some(ItemRef(site, Kind.Logging, move, None, None))
  }

  it should "read nothing more on a wiki where the account never acted" in {
    val fake = FakeSite(site)
    fake.edit("Page", "ExampleUser", s"a $Street", "c", t(1))
    fake.abuseEntries(Vandal, 7L)
    val f = Finder.find(fake.reader(), sensitive, defaults, t(100))
    fake.reads("window") shouldBe 0
    fake.reads("history") shouldBe 0
    fake.reads("diff") shouldBe 0
    fake.reads("search") shouldBe 0
    fake.reads("backlinks") shouldBe 0
    f.findings shouldBe empty
    f.abuseLog shouldBe Vector(AbuseLogId(7))
    f.account shouldBe None
    f.windowStart shouldBe None
  }

  it should "sweep every window edit" in {
    val fake = FakeSite(site)
    (1 to 5).foreach(i => fake.edit(s"Page $i", "ExampleUser", "a", "c", t(1)))
    fake.edit("Project:One", "ExampleUser", "a", "c", t(1), ns = Namespace.Project)
    fake.edit("Project:Two", "ExampleUser", "a", "c", t(1), ns = Namespace.Project)
    (1 to 5).foreach(i => fake.edit(s"Page $i", "ExampleUser", "a\nb", "c", t(10 + i)))
    fake.edit("Project:One", "ExampleUser", "a\nb", "c", t(20), ns = Namespace.Project)
    fake.edit("Project:Two", "ExampleUser", "a\nb", "c", t(21), ns = Namespace.Project)
    val f = Finder.find(fake.reader(), sensitive, FindOptions(Some(t(10))), t(100))
    fake.reads("diff") shouldBe 7
    f.windowStart shouldBe Some(t(10))
    f.findings shouldBe empty
  }

  it should "follow a window edit only when its added or removed lines hold a whole string" in {
    val fake = FakeSite(site)
    fake.edit("Page", "ExampleUser", "a", "c", t(1))
    fake.edit("Split", "ExampleUser", "a", "c", t(1))
    fake.edit("Page", "ExampleUser", "a\nExample", "c", t(11))
    val split = fake.edit("Split", "ExampleUser", "a\n1 Example\nStreet", "c", t(12))
    val f = Finder.find(fake.reader(), sensitive, FindOptions(Some(t(10))), t(100))
    fake.reads("history") shouldBe 1
    revision(f, split).map(_.parts) shouldBe Some(Set(Part.Text))
  }

  it should "follow the window rows whose summary carries the name, and the account's pages" in {
    val fake = FakeSite(site)
    fake.edit("Page", Vandal, "a", "c", t(10))
    val summary = fake.edit("Elsewhere", Patroller, "b", s"Warning about $Vandal", t(11))
    val sub = fake.edit(s"User:$Vandal/sandbox", "ExampleBot", "t", "c", t(12), ns = Namespace.User)
    val linking = fake.edit("Links", "ExampleUser", s"see [[User talk:$Vandal]]", "c", t(13))
    val f = Finder.find(fake.reader(), sensitive, defaults, t(100))
    revision(f, summary).map(_.parts) shouldBe Some(Set(Part.Summary))
    f.titleHits.map(_.title) shouldBe Vector(s"User:$Vandal/sandbox")
    fake.reads("subpages") shouldBe 2
    fake.reads("backlinks") shouldBe 2
    revision(f, sub) shouldBe None
    revision(f, linking) shouldBe None
  }

  it should "not send the strings to search unless asked" in {
    val s = Scene()
    s.find()
    s.fake.reads("search") shouldBe 0
  }

  it should "search the strings when asked, and the name when it is not sensitive" in {
    val asked = Scene()
    asked.find(defaults.copy(searchStrings = true))
    asked.fake.reads("search") shouldBe 1

    val plain = Scene()
    val f = Finder.find(
      plain.fake.reader(),
      Sensitive(Seq(Street), Account, NameLevel.NotSensitive),
      defaults,
      t(100)
    )
    plain.fake.reads("search") shouldBe 1
    revision(f, plain.vandalEdit).map(_.parts) shouldBe Some(Set(Part.Text))
    revision(f, plain.revert) shouldBe None
    f.titleHits shouldBe empty
  }

  it should "show neither the strings nor the name in its text" in {
    val f = Scene().find()
    f.dirtyPages should not be empty
    for shown <- f.toString +: f.dirtyPages.map(_.toString) do
      shown should not include "Example Street"
      shown should not include Vandal
      shown should not include "article"
  }

  it should "read the archive of a deletion whose comment is already suppressed" in {
    val fake = FakeSite(site)
    fake.grant("suppressrevision", "deletedtext")
    fake.edit("Page", Vandal, "a", "c", t(10))
    val quoted = fake.edit("Quote page", "ExampleUser", s"Quoting $Street", "c", t(20))
    val deletion = fake.delete("Quote page", "ExampleAdmin", s"Vandalism by $Vandal", t(21))
    fake.revdelLog(deletion, Hidden(text = false, comment = true, user = false, suppressed = true))
    val suppressed = fake.edit("Other quote", "ExampleUser", s"Again $Street", "c", t(22))
    fake.delete("Other quote", "ExampleAdmin", "cleanup", t(23))
    val suppressLog = fake.log(
      "suppress",
      "delete",
      "ExampleAdmin",
      Some("Other quote"),
      t(24),
      comment = Some(s"Suppressed: $Vandal")
    )
    val f = Finder.find(fake.reader(), sensitive, defaults, t(100))
    finding(f, Kind.Logging, deletion) shouldBe None
    finding(f, Kind.Archive, quoted).map(x => (x.parts, x.preAttack, x.item.target)) shouldBe
      Some((Set(Part.Text), false, Some("Quote page")))
    finding(f, Kind.Archive, suppressed).map(_.parts) shouldBe Some(Set(Part.Text))
    finding(f, Kind.Logging, suppressLog).map(_.parts) shouldBe Some(Set(Part.Summary))
  }

  it should "read the archive of every page deleted in the window, its log carrying no string" in {
    // Someone else's copy of the string on a page an administrator then deleted without naming
    // it: nothing but the deletion log row of the window leads to it.
    val fake = FakeSite(site)
    fake.grant("suppressrevision", "deletedtext")
    fake.edit("Page", Vandal, "a", "c", t(10))
    val copied = fake.edit("Copy page", "ExampleUser", s"Copied: $Street", "c", t(20))
    fake.delete("Copy page", "ExampleAdmin", "cleanup", t(21))
    val f = Finder.find(fake.reader(), sensitive, defaults, t(100))
    finding(f, Kind.Archive, copied).map(x => (x.parts, x.item.target)) shouldBe
      Some((Set(Part.Text), Some("Copy page")))
  }

  it should "list the account's user page made before its first action, its title the name" in {
    val fake = FakeSite(site)
    fake.edit(s"User:$Vandal", "ExampleUser", "Hello", "c", t(1), ns = Namespace.User)
    fake.edit("Page", Vandal, "a", "c", t(10))
    val f = Finder.find(fake.reader(), sensitive, defaults, t(100))
    f.titleHits.map(_.title) shouldBe Vector(s"User:$Vandal")
    // Not where the name is not sensitive: its title carries nothing then.
    val plain = Sensitive(Seq(Street), Account, NameLevel.NotSensitive)
    Finder.find(fake.reader(), plain, defaults, t(100)).titleHits shouldBe empty
  }

  it should "not take a page as dirty when its current text no longer matches" in {
    // A string split over two lines, then a line put between them: a diff without its context
    // shows no word of the string, so the history still reads the page as carrying it.
    val fake = FakeSite(site)
    val split = fake.edit("Page", Vandal, "1 Example\nStreet", "c", t(10))
    val apart = fake.edit("Page", "ExampleUser", "1 Example\nother\nStreet", "c", t(11))
    val noContext = new Forwarding(fake.reader()):
      override def diff(from: RevisionId, to: RevisionId) =
        fake.reader().diff(from, to).map(_.copy(context = Vector.empty))
    val f = Finder.find(noContext, sensitive, defaults, t(100))
    revision(f, split).map(_.parts) shouldBe Some(Set(Part.Text, Part.Author))
    f.dirtyPages shouldBe empty
    // Its current text was read: it does not carry, so it is no finding.
    revision(f, apart) shouldBe None
  }

  it should "count the near misses of the texts it reads, and find nothing on them" in {
    val fake = FakeSite(site)
    fake.edit("Page", Vandal, s"a\nx$Street", "c", t(10))
    fake.edit("Other page", "ExampleUser", "a", s"${Vandal}2", t(11))
    fake.edit("Other page", "ExampleUser", s"b\n${Street}s", "c", t(12))
    val f = Finder.find(fake.reader(), sensitive, defaults, t(100))
    f.findings.filter(_.parts.contains(Part.Text)) shouldBe empty
    f.dirtyPages shouldBe empty
    f.nearMisses should be > 0
    Finder.find(FakeSite(site).reader(), sensitive, defaults, t(100)).nearMisses shouldBe 0
  }

  it should "find the same when the window comes a row at a time" in {
    val whole = Scene()
    val oneByOne = Scene()
    oneByOne.fake.windowBatch(1)
    val (a, b) = (whole.find(), oneByOne.find())
    b.findings shouldBe a.findings
    b.dirtyPages shouldBe a.dirtyPages
    b.titleHits shouldBe a.titleHits
    b.unreadable shouldBe a.unreadable
  }

  it should "read the deleted revisions of a followed page" in {
    val fake = FakeSite(site)
    fake.edit("Mixed", "ExampleUser", "x", "c", t(20))
    val carried = fake.edit("Mixed", "ExampleUser", s"x\n$Street", "c", t(21))
    val removed = fake.edit("Mixed", "ExampleUser", "x", "c", t(22))
    fake.delete("Mixed", "ExampleAdmin", "cleanup", t(23))
    fake.edit("Mixed", "ExampleUser", "y", "c", t(24))
    val vandal = fake.edit("Mixed", Vandal, "y\nz", "c", t(25))
    fake.edit("Page", Vandal, "a", "c", t(10))
    val f = Finder.find(fake.reader(), sensitive, defaults, t(100))
    finding(f, Kind.Archive, carried).map(x => (x.parts, x.preAttack)) shouldBe
      Some((Set(Part.Text), false))
    finding(f, Kind.Archive, removed) shouldBe None
    revision(f, vandal).map(_.parts) shouldBe Some(Set(Part.Author))
    fake.reads("deletedOf") shouldBe 2
  }

  it should "start the window at the account's first edit, not at its creation" in {
    val fake = FakeSite(site)
    fake.log(
      "newusers",
      "create",
      Vandal,
      Some(s"User:$Vandal"),
      t(-100000000),
      ns = Namespace.User
    )
    fake.edit("Page", Vandal, "a", "c", t(10))
    val f = Finder.find(fake.reader(), sensitive, defaults, t(100))
    f.windowStart shouldBe Some(t(10))
  }

  it should "mark a page created after the first edit with the string already in it" in {
    val fake = FakeSite(site)
    fake.edit("Page", Vandal, "a", "c", t(10))
    val legit = fake.edit("Street 2", "ExampleUser", s"About $Street", "new", t(20))
    val later = fake.edit("Street 2", Vandal, s"About $Street\nmore", "c", t(30))
    val f = Finder.find(fake.reader(), sensitive, defaults, t(100))
    f.windowStart shouldBe Some(t(10))
    revision(f, legit).map(x => (x.parts, x.preAttack)) shouldBe Some((Set(Part.Text), true))
    revision(f, later).map(x => (x.parts, x.preAttack)) shouldBe
      Some((Set(Part.Text, Part.Author), true))
    f.dirtyPages shouldBe empty
  }

  it should "find the seed logs on a wiki without a window" in {
    val fake = FakeSite(site)
    val created =
      fake.log("newusers", "autocreate", Vandal, Some(s"User:$Vandal"), t(1), ns = Namespace.User)
    val block = fake.log(
      "block",
      "block",
      "ExampleAdmin",
      Some(s"User:$Vandal"),
      t(2),
      ns = Namespace.User,
      comment = Some(s"Posted $Street")
    )
    val f = Finder.find(fake.reader(), sensitive, defaults, t(100))
    finding(f, Kind.Logging, created).map(_.parts) shouldBe Some(Set(Part.Target, Part.Author))
    finding(f, Kind.Logging, block).map(_.parts) shouldBe Some(Set(Part.Summary, Part.Target))
    f.windowStart shouldBe None
    fake.reads("window") shouldBe 0
    fake.reads("history") shouldBe 0
  }

  it should "widen the window to an earlier since" in {
    val fake = FakeSite(site)
    fake.edit("Board", "ExampleUser", "a", "c", t(1), ns = Namespace.Project)
    val early = fake.edit("Board", "ExampleUser", s"a\n$Street", "c", t(5), ns = Namespace.Project)
    fake.edit("Page", Vandal, "b", "c", t(10))
    revision(Finder.find(fake.reader(), sensitive, defaults, t(100)), early) shouldBe None
    val f = Finder.find(fake.reader(), sensitive, FindOptions(Some(t(3))), t(100))
    f.windowStart shouldBe Some(t(3))
    revision(f, early).map(_.parts) shouldBe Some(Set(Part.Text))
    Finder.find(fake.reader(), sensitive, FindOptions(Some(t(20))), t(100)).windowStart shouldBe
      Some(t(10))
  }

  it should "read the archive of a deleted redirect" in {
    val fake = FakeSite(site)
    fake.grant("suppressrevision", "deletedtext")
    fake.edit("Page", Vandal, "a", "c", t(10))
    val redirect = fake.edit("Redirect", "ExampleUser", s"#REDIRECT [[$Street]]", "c", t(20))
    fake.delete("Redirect", "ExampleAdmin", "cleanup", t(21))
    fake.log(
      "delete",
      "delete_redir",
      "ExampleAdmin",
      Some("Redirect"),
      t(22),
      comment = Some(s"Redirect by $Vandal")
    )
    val f = Finder.find(fake.reader(), sensitive, defaults, t(100))
    finding(f, Kind.Archive, redirect).map(_.parts) shouldBe Some(Set(Part.Text))
  }

  it should "list each file the account uploaded once, by its page id, no page for a deleted file" in {
    val fake = FakeSite(site)
    fake.grant("suppressrevision", "deletedtext")
    fake.edit("Article", "ExampleUser", "intro", "start", t(1))
    fake.edit("Article", Vandal, s"intro\n$Street", "add", t(10))
    val first = fake.upload("File:Example.jpg", Vandal, t(11))
    fake.upload("File:Example.jpg", Vandal, t(12))
    val gone = fake.upload("File:Gone.jpg", Vandal, t(13))
    fake.delete("File:Gone.jpg", "ExampleAdmin", "deleted", t(14))
    fake.upload("File:Other.jpg", "ExampleUser", t(15))
    val f = Finder.find(fake.reader(), sensitive, defaults, t(100))
    f.uploads shouldBe Vector(
      FileUpload(first, Some(fake.pageId("File:Example.jpg"))),
      FileUpload(gone, None)
    )
    f.toString should not include "Example.jpg"
  }

  it should "list them on a wiki where the account did nothing else" in {
    val fake = FakeSite(site)
    val upload = fake.upload("File:Example.jpg", Vandal, t(11))
    Finder.find(fake.reader(), sensitive, FindOptions(since = None), t(100)).uploads shouldBe
      Vector(FileUpload(upload, Some(fake.pageId("File:Example.jpg"))))
  }

  it should "link a moved file by its page, and no page once the file is gone" in {
    val fake = FakeSite(site)
    val upload = fake.upload("File:Example.jpg", Vandal, t(11))
    fake.move("File:Example.jpg", "File:Renamed.jpg", "ExampleAdmin", t(12))
    val f = Finder.find(fake.reader(), sensitive, FindOptions(since = None), t(100))
    f.uploads shouldBe Vector(FileUpload(upload, Some(fake.pageId("File:Renamed.jpg"))))
    fake.delete("File:Renamed.jpg", "ExampleAdmin", "deleted", t(13))
    Finder.find(fake.reader(), sensitive, FindOptions(since = None), t(100)).uploads shouldBe
      Vector(FileUpload(upload, None))
  }

  /** A page whose current text carries the string: `base`, the account's edit adding the string,
    * then `by`'s edit to `text`; read through `wrap`.
    */
  private def taggedAfter(
      by: String,
      bot: Boolean,
      text: String,
      base: String = "intro\nend",
      wrap: SiteReader => SiteReader = identity
  ): (RevisionId, PageState) =
    val fake = FakeSite(site)
    fake.grant("suppressrevision", "deletedtext")
    if bot then fake.bot(by)
    fake.edit("Article", "ExampleUser", base, "start", t(1))
    fake.edit("Article", Vandal, s"$base\n$Street", "add", t(10))
    val later = fake.edit("Article", by, text, "tagging", t(11))
    val f = Finder.find(wrap(fake.reader()), sensitive, defaults, t(100))
    (later, f.dirtyPages.find(_.page.title == PageTitle("Article")).get)

  it should "mark a bot's later edit that only added a template or a category as tagging" in {
    for added <- Vector("{{Unreferenced|date=January 2026}}", "[[Category:Example]]", "") do
      withClue(added) {
        val (later, page) = taggedAfter(
          "ExampleBot",
          bot = true,
          s"$added\nintro\nend\n$Street\n{{Stub}}"
        )
        page.taggedByBots shouldBe Set(later)
      }
  }

  it should "not mark a bot's edit that changed the text, nor a person's template" in {
    val (_, changed) =
      taggedAfter("ExampleBot", bot = true, s"{{Unreferenced}}\nintro changed\nend\n$Street")
    changed.taggedByBots shouldBe empty
    val (_, person) = taggedAfter(Patroller, bot = false, s"{{Unreferenced}}\nintro\nend\n$Street")
    person.taggedByBots shouldBe empty
  }

  it should "not mark a bot's change, removal or replacement of a template or a category line" in {
    val cases = Vector(
      // a one-line content template changed
      (
        "{{Infobox town|population=100}}\nintro",
        s"{{Infobox town|population=200}}\nintro\n$Street"
      ),
      // a template line of the clean revision removed (a restore would bring it back)
      ("{{Stub}}\nintro", s"intro\n$Street"),
      // a recategorisation
      ("[[Category:Towns]]\nintro", s"[[Category:Villages]]\nintro\n$Street")
    )
    for (base, text) <- cases do
      withClue(text.linesIterator.next()) {
        val (_, page) = taggedAfter("ExampleBot", bot = true, text, base)
        page.taggedByBots shouldBe empty
      }
  }

  it should "not mark a bot's edit whose change the reader cannot see" in {
    val (later, page) = taggedAfter(
      "ExampleBot",
      bot = true,
      s"{{Unreferenced}}\nintro\nend\n$Street",
      wrap = r => NoDiff(r)
    )
    page.taggedByBots should not contain later
  }

  it should "ask for the groups of every page's later editors in one read per wiki" in {
    val fake = FakeSite(site)
    fake.grant("suppressrevision", "deletedtext")
    fake.bot("ExampleBot")
    for page <- Vector("Article", "Other") do
      fake.edit(page, "ExampleUser", "intro", "start", t(1))
      fake.edit(page, Vandal, s"intro\n$Street", "add", t(10))
      fake.edit(page, "ExampleBot", s"{{Stub}}\nintro\n$Street", "tagging", t(11))
    val f = Finder.find(fake.reader(), sensitive, defaults, t(100))
    f.dirtyPages.map(_.taggedByBots.size) shouldBe Vector(1, 1)
    fake.reads("bots") shouldBe 1
  }

  /** `inner` whose diffs the reader may not see. */
  private final class NoDiff(inner: SiteReader) extends Forwarding(inner):
    override def diff(from: RevisionId, to: RevisionId) = None

  /** `inner` for one worker of several: every read runs under `lock`, since the fake is not safe
    * for threads; `history` first calls `entered` with the worker's index and the page, outside the
    * lock.
    */
  private final class Worker(
      inner: SiteReader,
      lock: ReentrantLock,
      index: Int,
      entered: (Int, PageId) => Unit
  ) extends SiteReader:
    private def locked[A](read: => A): A =
      lock.lock()
      try read
      finally lock.unlock()
    def site: Site = inner.site
    def operator = locked(inner.operator)
    def oversighters = locked(inner.oversighters)
    def account(name: UserName) = locked(inner.account(name))
    def contributions(name: UserName) = locked(inner.contributions(name))
    def deletedContributions(name: UserName) = locked(inner.deletedContributions(name))
    def deletedOf(ns: Namespace, title: PageTitle) = locked(inner.deletedOf(ns, title))
    def logsBy(name: UserName) = locked(inner.logsBy(name))
    def logsAbout(title: PageTitle) = locked(inner.logsAbout(title))
    // The step may read through the other workers: it runs outside the lock.
    def window[S](since: Instant, zero: S)(
        step: (S, Vector[Change]) => S
    ): S = step(zero, locked(Forwarding.rows(inner, since)))
    def history(pageId: PageId, since: Instant) =
      entered(index, pageId)
      locked(inner.history(pageId, since))
    def revisions(revIds: Seq[RevisionId]) = locked(inner.revisions(revIds))
    def content(revIds: Seq[RevisionId]) = locked(inner.content(revIds))
    def diff(from: RevisionId, to: RevisionId) = locked(inner.diff(from, to))
    def backlinks(title: PageTitle) = locked(inner.backlinks(title))
    def subpages(ns: Namespace, prefix: PageTitle) = locked(inner.subpages(ns, prefix))
    def search(query: String) = locked(inner.search(query))
    def abuseLog(name: UserName) = locked(inner.abuseLog(name))
    def bots(names: Seq[UserName]) = locked(inner.bots(names))
    def existing(pageIds: Seq[PageId]) = locked(inner.existing(pageIds))
    def pages(titles: Seq[PageTitle]) = locked(inner.pages(titles))

  "Finder over several readers" should "find what one reader finds" in {
    val scene = Scene()
    val one = scene.find()
    val fake = scene.fake
    val lock = ReentrantLock()
    val read = ConcurrentLinkedQueue[(Int, PageId)]()
    val workers =
      Vector.tabulate(3)(i => Worker(fake.reader(), lock, i, (w, p) => read.add(w -> p)))
    Finder.find(workers, sensitive, defaults, t(100)) shouldBe one
    // Each page's history is read by the worker the applier gives the page's writes to.
    read.asScala.toVector.foreach((w, page) => w shouldBe Dealing.worker(page, 3))
    read.asScala.map((w, _) => w).toSet shouldBe Set(0, 1, 2)
  }

  it should "read the pages of different workers at once" in {
    val fake = FakeSite(site)
    val pages = Vector("One", "Two", "Three")
    pages.foreach(p => fake.edit(p, Vandal, s"a\n$Street", "c", t(10)))
    pages.map(fake.pageId).map(Dealing.worker(_, 3)).toSet shouldBe Set(0, 1, 2)
    val reading = CountDownLatch(3)
    val together = ConcurrentLinkedQueue[Boolean]()
    val lock = ReentrantLock()
    val workers = Vector.tabulate(3)(i =>
      Worker(
        fake.reader(),
        lock,
        i,
        (_, _) =>
          reading.countDown()
          // Returns only once every worker is reading a page: the three ran at once.
          together.add(reading.await(30, TimeUnit.SECONDS))
      )
    )
    val f = Finder.find(workers, sensitive, defaults, t(100))
    together.asScala.toVector shouldBe Vector.fill(3)(true)
    f shouldBe Finder.find(fake.reader(), sensitive, defaults, t(100))
  }
