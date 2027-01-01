package ua.org.wikimedia.mediawiki4s.bots.oversight

import ua.org.wikimedia.mediawiki4s.bots.oversight.site.{
  CleanEdit,
  CleanKind,
  Diff,
  Hidden,
  Kind,
  Outcome,
  Part,
  Suppression
}
import ua.org.wikimedia.mediawiki4s.bots.oversight.text.Matcher
import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.id.RevisionId
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

class FakeSiteSpec extends AnyFlatSpec with Matchers:

  private val site = Site("example", uri"http://localhost/api.php")
  private val t0 = Instant.parse("2026-01-01T00:00:00Z")
  private def t(n: Long): Instant = t0.plusSeconds(n)
  private val Vandal = "ExampleVandal"
  private val Account = UserName(Vandal)
  private val Street = "1 Example Street"
  private val matcher = Matcher(Seq(Street))

  private def hiddenText = Hidden(text = true, comment = false, user = false, suppressed = true)

  "FakeSite.edit" should "make the new revision current and the previous one not" in {
    val fake = FakeSite(site)
    val rev1 = fake.edit("Page", "ExampleUser", "a", "first", t(1))
    val rev2 = fake.edit("Page", Vandal, "a\nb", "second", t(2))
    val revs = fake.reader().revisions(Seq(rev1, rev2))
    revs.map(r => (r.revId, r.current)) shouldBe Vector((rev1, false), (rev2, true))
    revs(1).parentId shouldBe Some(rev1)
    revs(0).parentId shouldBe None
    fake.reader().contributions(Account).map(_.revId) shouldBe Vector(rev2)
    fake.reader().account(Account).map(_.editCount) shouldBe Some(1L)
  }

  it should "append to the recent changes, oldest first" in {
    val fake = FakeSite(site)
    fake.edit("Page", "ExampleUser", "a", "first", t(1))
    fake.log("move", "move", "ExampleUser", Some("Page"), t(3))
    fake.edit("Page", Vandal, "b", "second", t(2))
    val w = Forwarding.rows(fake.reader(), t(2))
    w.map(c => (c.kind, c.timestamp)) shouldBe Vector(("edit", t(2)), ("log", t(3)))
    w.head.oldRevId should not be empty
  }

  it should "mask a hidden log target, params and comment in the window" in {
    val fake = FakeSite(site)
    val id = fake.log("move", "move", Vandal, Some(Street), t(1), params = Vector("Elsewhere"))
    fake.revdelLog(id, Hidden(text = true, comment = true, user = false, suppressed = true))
    val c = Forwarding.rows(fake.reader(anonymous = true), t(0)).head
    (c.title, c.logParams, c.comment, c.logId) shouldBe (
      PageTitle(""),
      Vector.empty,
      None,
      Some(id)
    )
  }

  it should "mask the user of a revision hidden by a block in the window" in {
    val fake = FakeSite(site)
    fake.edit("Page", Vandal, "a", "x", t(1))
    fake.writer.block(Account, hideName = true, reblock = false, "Abuse")
    // The edit's user is masked; the block's own log entry, by the operator, follows it.
    Forwarding.rows(fake.reader(anonymous = true), t(0)).map(c => (c.kind, c.user)) shouldBe
      Vector(("new", None), ("log", Some(UserTarget.Name(UserName("ExampleAdmin")))))
  }

  it should "drop a deleted page's edit rows from the window and keep the delete log" in {
    val fake = FakeSite(site)
    fake.edit("Page", Vandal, "a", "x", t(1))
    fake.edit("Page", Vandal, "b", "x", t(2))
    fake.edit("Keep", "ExampleUser", "k", "x", t(2))
    fake.delete("Page", "ExampleAdmin", "spam", t(3))
    Forwarding.rows(fake.reader(), t(0)).map(c => (c.kind, c.title)) shouldBe
      Vector(("new", "Keep"), ("log", "Page"))
  }

  "FakeSite readers" should "hide the text from an anonymous reader and show it to one with suppressrevision" in {
    val fake = FakeSite(site)
    val rev1 = fake.edit("Page", Vandal, Street, "x", t(1))
    val rev2 = fake.edit("Page", "ExampleUser", "clean", "y", t(2))
    fake.revdel(rev1, hiddenText)
    fake.grant("suppressrevision")
    fake.reader(anonymous = true).content(Seq(rev1)) shouldBe Map(rev1 -> None)
    fake.reader().content(Seq(rev1)) shouldBe Map(rev1 -> Some(Street))
    fake.reader(anonymous = true).diff(rev1, rev2) shouldBe None
    fake.reader().diff(rev1, rev2) shouldBe Some(Diff(Vector(Street), Vector("clean")))
  }

  it should "need deletedtext for text that is hidden but not suppressed" in {
    val fake = FakeSite(site)
    val rev1 = fake.edit("Page", Vandal, "secret", "x", t(1))
    fake.edit("Page", "ExampleUser", "clean", "y", t(2))
    fake.revdel(rev1, hiddenText.copy(suppressed = false))
    fake.grant("suppressrevision")
    fake.reader().content(Seq(rev1)) shouldBe Map(rev1 -> None)
    fake.grant("deletedtext")
    fake.reader().content(Seq(rev1)) shouldBe Map(rev1 -> Some("secret"))
  }

  it should "give the changed lines of a line diff, with the unchanged lines around them" in {
    val fake = FakeSite(site)
    val rev1 = fake.edit("Page", "ExampleUser", "one\ntwo\nthree", "x", t(1))
    val rev2 = fake.edit("Page", "ExampleUser", "one\n2\nthree\nfour", "y", t(2))
    fake.reader().diff(rev1, rev2) shouldBe
      Some(Diff(Vector("two"), Vector("2", "four"), Vector("one", "three")))
  }

  it should "start the history with the last revision before `since`" in {
    val fake = FakeSite(site)
    val rev1 = fake.edit("Page", "ExampleUser", "a", "x", t(1))
    val rev2 = fake.edit("Page", "ExampleUser", "b", "x", t(5))
    val rev3 = fake.edit("Page", Vandal, "c", "x", t(10))
    val rev4 = fake.edit("Page", Vandal, "d", "x", t(11))
    val pid = fake.pageId("Page")
    fake.reader().history(pid, t(8)).map(_.revId) shouldBe Vector(rev2, rev3, rev4)
    fake.reader().history(pid, t(0)).map(_.revId) shouldBe Vector(rev1, rev2, rev3, rev4)
  }

  it should "count the revision ids read by content" in {
    val fake = FakeSite(site)
    val rev1 = fake.edit("Page", "ExampleUser", "a", "x", t(1))
    val rev2 = fake.edit("Page", "ExampleUser", "b", "x", t(2))
    fake.reader().content(Seq(rev1, rev2))
    fake.reader().content(Seq(rev2))
    fake.reads("content") shouldBe 3
    fake.reads("history") shouldBe 0
  }

  it should "move deleted revisions to the archive" in {
    val fake = FakeSite(site)
    fake.edit("Page", Vandal, Street, "x", t(1))
    fake.delete("Page", "ExampleAdmin", "spam", t(2))
    fake.reader().contributions(Account) shouldBe Vector.empty
    val del = fake.reader().deletedContributions(Account)
    del.map(_.content) shouldBe Vector(Some(Street))
    fake.reader().deletedOf(Namespace.Main, PageTitle("Page")) shouldBe del
    fake.reader().logsAbout(PageTitle("Page")).map(l => (l.logType, l.action)) shouldBe
      Vector(("delete", "delete"))
  }

  "FakeSite.suppress" should "refuse the text of the current revision, per item" in {
    val fake = FakeSite(site)
    fake.grant("suppressrevision")
    val rev1 = fake.edit("Page", Vandal, Street, "x", t(1))
    val rev2 = fake.edit("Page", Vandal, Street + " again", "y", t(2))
    val s = Suppression(site, Kind.Revision, None, Vector(rev1, rev2), Set(Part.Text))
    val out = fake.writer.suppress(s, "Personal data")
    out.map(_.outcome) shouldBe Vector(Outcome.Done, Outcome.Refused("revdelete-hide-current"))
    out.map(_.item.id) shouldBe Vector(rev1, rev2)
    fake.reader(anonymous = true).content(Seq(rev1, rev2)) shouldBe
      Map(rev1 -> None, rev2 -> Some(Street + " again"))
    fake.writes shouldBe Vector(FakeWrite.Suppressed(s, "Personal data"))
  }

  it should "hide the author and summary of the current revision" in {
    val fake = FakeSite(site)
    fake.grant("suppressrevision")
    val rev1 = fake.edit("Page", Vandal, "a", "x", t(1))
    val s = Suppression(site, Kind.Revision, None, Vector(rev1), Set(Part.Author, Part.Summary))
    fake.writer.suppress(s, "Personal data").map(_.outcome) shouldBe Vector(Outcome.Done)
    val seen = fake.reader(anonymous = true).revisions(Seq(rev1)).head
    (seen.user, seen.comment) shouldBe (None, None)
    seen.hidden shouldBe Hidden(text = false, comment = true, user = true, suppressed = true)
  }

  it should "hide a log entry's action and target" in {
    val fake = FakeSite(site)
    fake.grant("suppressrevision")
    val id = fake.log("move", "move", Vandal, Some(Street), t(1))
    val s = Suppression(site, Kind.Logging, None, Vector(id), Set(Part.Text, Part.Target))
    fake.writer.suppress(s, "Personal data").map(_.outcome) shouldBe Vector(Outcome.Done)
    fake.reader(anonymous = true).logsAbout(PageTitle(Street)) shouldBe Vector.empty
    fake.reader().logsAbout(PageTitle(Street)).map(_.logId) shouldBe Vector(id)
  }

  it should "refuse everything without suppressrevision" in {
    val fake = FakeSite(site)
    val rev1 = fake.edit("Page", Vandal, "a", "x", t(1))
    fake.edit("Page", Vandal, "b", "x", t(2))
    val s = Suppression(site, Kind.Revision, None, Vector(rev1), Set(Part.Text))
    fake.writer.suppress(s, "r").map(_.outcome) shouldBe Vector(Outcome.Refused("permissiondenied"))
  }

  "FakeSite.block" should "refuse to hide the name over 1000 edits and block without hiding" in {
    val fake = FakeSite(site)
    fake.register(Vandal, 1500)
    fake.writer.block(Account, hideName = true, reblock = false, "Abuse") shouldBe Outcome.Refused(
      "ipb_hide_invalid"
    )
    fake.reader().account(Account).map(_.blocked) shouldBe Some(false)
    fake.writer.block(Account, hideName = false, reblock = false, "Abuse") shouldBe Outcome.Done
    fake.reader().account(Account).map(_.blocked) shouldBe Some(true)
    fake.writes shouldBe Vector(
      FakeWrite.Blocked(Vandal, true, false, "Abuse"),
      FakeWrite.Blocked(Vandal, false, false, "Abuse")
    )
  }

  it should "refuse a second block unless it replaces the first" in {
    val fake = FakeSite(site)
    fake.register(Vandal, 3)
    fake.blockedBefore(Vandal, stops = false)
    fake.reader().account(Account).map(a => (a.blocked, a.stopped)) shouldBe Some((true, false))
    fake.writer.block(Account, hideName = false, reblock = false, "Abuse") shouldBe
      Outcome.Refused("alreadyblocked")
    fake.writer.block(Account, hideName = false, reblock = true, "Abuse") shouldBe Outcome.Done
    fake.reader().account(Account).map(a => (a.blocked, a.stopped)) shouldBe Some((true, true))
  }

  it should "hide the name from the edits of a small account" in {
    val fake = FakeSite(site)
    val rev1 = fake.edit("Page", Vandal, "a", "x", t(1))
    fake.writer.block(Account, hideName = true, reblock = false, "Abuse") shouldBe Outcome.Done
    fake.reader(anonymous = true).revisions(Seq(rev1)).head.user shouldBe None
  }

  "FakeSite.clean" should "redact the current text in a new revision" in {
    val fake = FakeSite(site)
    fake.edit("Page", "ExampleUser", "keep\nnear " + Street + " here", "x", t(1))
    val cur = fake.edit("Page", Vandal, "keep\nnear " + Street + " here", "y", t(2))
    val pid = fake.pageId("Page")
    val e = CleanEdit(site, pid, PageTitle("Page"), cur, CleanKind.Redact, "")
    fake.writer.clean(e, "Removing personal data", matcher).outcome shouldBe Outcome.Done
    fake.text("Page") shouldBe Some("keep\nnear [removed] here")
    fake.writes shouldBe Vector(FakeWrite.Cleaned(e, "Removing personal data"))
  }

  it should "restore an earlier revision's text" in {
    val fake = FakeSite(site)
    val rev1 = fake.edit("Page", "ExampleUser", "good", "x", t(1))
    val cur = fake.edit("Page", Vandal, "bad " + Street, "y", t(2))
    val e =
      CleanEdit(site, fake.pageId("Page"), PageTitle("Page"), cur, CleanKind.Restore(rev1), "")
    fake.writer.clean(e, "s", matcher).outcome shouldBe Outcome.Done
    fake.text("Page") shouldBe Some("good")
    fake.reader().revisions(Seq(cur)).head.current shouldBe false
  }

  it should "undo a revision and keep later edits to other lines" in {
    val fake = FakeSite(site)
    fake.edit("Page", "ExampleUser", "one\ntwo\nthree", "x", t(1))
    val bad = fake.edit("Page", Vandal, "one\ntwo\n" + Street + "\nthree", "y", t(2))
    val cur = fake.edit("Page", "ExamplePatroller", "ONE\ntwo\n" + Street + "\nthree", "z", t(3))
    val e =
      CleanEdit(site, fake.pageId("Page"), PageTitle("Page"), cur, CleanKind.Undo(Vector(bad)), "")
    fake.writer.clean(e, "s", matcher).outcome shouldBe Outcome.Done
    fake.text("Page") shouldBe Some("ONE\ntwo\nthree")
  }

  it should "pass over an undo whose lines are gone, as the wiki's undofailure, and redact" in {
    val fake = FakeSite(site)
    fake.edit("Page", "ExampleUser", "one", "x", t(1))
    val bad = fake.edit("Page", Vandal, "one\n" + Street, "y", t(2))
    val cur = fake.edit("Page", "ExamplePatroller", "one\nother " + Street, "z", t(3))
    val e =
      CleanEdit(site, fake.pageId("Page"), PageTitle("Page"), cur, CleanKind.Undo(Vector(bad)), "")
    fake.writer.clean(e, "s", matcher).outcome shouldBe Outcome.Done
    fake.text("Page") shouldBe Some("one\nother [removed]")
  }

  it should "save one revision per undo, and name an earlier one that still carries the string" in {
    val fake = FakeSite(site)
    fake.edit("Page", "ExampleUser", "one\ntwo", "x", t(1))
    val rev1 = fake.edit("Page", Vandal, "one\n" + Street + "\ntwo", "y", t(2))
    val rev2 = fake.edit("Page", Vandal, "one\n" + Street + "\ntwo\nmore", "y", t(3))
    val cur = fake.edit("Page", "ExamplePatroller", "ONE\n" + Street + "\ntwo\nmore", "z", t(4))
    val e =
      CleanEdit(
        site,
        fake.pageId("Page"),
        PageTitle("Page"),
        cur,
        CleanKind.Undo(Vector(rev2, rev1)),
        ""
      )
    val result = fake.writer.clean(e, "s", matcher)
    result.outcome shouldBe Outcome.Done
    result.saved should have size 2
    // Undoing rev2 alone leaves rev1's string in the revision it saves.
    result.carrying shouldBe result.saved.take(1)
    result.saved.map(id => fake.reader().content(Seq(id))(id).exists(matcher.matches)) shouldBe
      Vector(true, false)
    fake.text("Page") shouldBe Some("ONE\ntwo")
  }

  "FakeSite pages" should "find backlinks, subpages and searches" in {
    val fake = FakeSite(site)
    fake.edit("A", "ExampleUser", "see [[Target]] and [[Other|x]]", "x", t(1))
    fake.edit("B", "ExampleUser", "plain " + Street, "x", t(2))
    fake.edit("User:ExampleVandal/sandbox", "ExampleUser", "t", "x", t(3), ns = Namespace.User)
    fake.reader().backlinks(PageTitle("Target")).map(_.title) shouldBe Vector("A")
    fake.reader().subpages(Namespace.User, PageTitle("User:ExampleVandal")).map(_.title) shouldBe
      Vector("User:ExampleVandal/sandbox")
    fake.reader().search("example street").map(_.title) shouldBe Vector("B")
  }

  "FakeSite.operator" should "carry the granted rights and the oversighter count" in {
    val fake = FakeSite(site)
    fake.grant("suppressrevision", "deletedtext")
    fake.reader().operator.rights should contain allOf ("suppressrevision", "deletedtext")
    fake.reader(anonymous = true).operator.user.account shouldBe None
    fake.reader().oversighters shouldBe 1
    fake.oversighters(3)
    fake.reader().oversighters shouldBe 3
  }

  "FakeCentral" should "refuse a hide over 1000 edits and record the calls" in {
    val central = FakeCentral()
    central.register("ExampleVandal", editCount = 1200, attached = Vector(site))
    central.lock(UserName("ExampleVandal"), hide = true, "Cross-wiki abuse") shouldBe
      Outcome.Refused("centralauth-admin-too-many-edits")
    central.account(UserName("ExampleVandal")).map(_.locked) shouldBe Some(false)
    central.lock(UserName("ExampleVandal"), hide = false, "Cross-wiki abuse") shouldBe Outcome.Done
    central.account(UserName("ExampleVandal")).map(_.locked) shouldBe Some(true)
    central.account(UserName("Nobody")) shouldBe None
    central.locks shouldBe Vector(
      FakeLock("ExampleVandal", true, "Cross-wiki abuse"),
      FakeLock("ExampleVandal", false, "Cross-wiki abuse")
    )
  }

  it should "carry its rights" in {
    val central = FakeCentral()
    central.rights shouldBe Set.empty
    central.grant("centralauth-lock")
    central.rights shouldBe Set("centralauth-lock")
  }
