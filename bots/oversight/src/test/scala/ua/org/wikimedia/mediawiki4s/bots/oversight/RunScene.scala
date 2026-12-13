package ua.org.wikimedia.mediawiki4s.bots.oversight

import java.time.Instant
import sttp.client4.*
import sttp.monad.IdentityMonad
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.bots.Site

/** One wiki of an attack, run through the real finder, planner and applier on a [[FakeSite]]:
  *
  *   - `vandalEdit` adds the street to `Article` with a summary naming the person; a patroller
  *     reverts it, naming the account;
  *   - `otherVandal` adds the street to `Other`, whose current text then carries it (a clean edit);
  *   - the account creates a page whose title is the person's name (a title hand-off);
  *   - the account creates `Vandal page` with the street, which an admin deletes naming the
  *     account;
  *   - the account's log entry with a comment naming the person, and an AbuseLog entry.
  *
  * The search starts at `startedAt`.
  */
final class RunScene(
    val site: Site = Site("a", uri"http://localhost/a/api.php"),
    val level: NameLevel = NameLevel.Metadata,
    rights: Seq[String] = Seq("block", "edit", "suppressrevision", "deletedtext")
):
  import RunScene.*
  given sttp.monad.MonadError[Identity] = IdentityMonad

  val fake = FakeSite(site)
  fake.grant(rights*)
  fake.register(Vandal, 3)
  fake.abuseEntries(Vandal, 7)
  fake.edit("Article", "ExampleUser", "intro\nend", "start", t(1))
  fake.edit("Other", "ExampleUser", "one\ntwo", "start", t(2))
  val vandalEdit = fake.edit("Article", Vandal, s"intro\nend\n$Street", s"for $Person", t(10))
  val revert = fake.edit("Article", Patroller, "intro\nend", s"Reverted edits by $Vandal", t(11))
  val otherVandal = fake.edit("Other", Vandal, s"one\ntwo\n$Street", "x", t(12))
  val moveLog =
    fake.log("move", "move", Vandal, Some("Article"), t(13), comment = Some(s"see $Person"))
  val titled = fake.edit(Person, Vandal, "x", "new", t(14))
  val deleted = fake.edit("Vandal page", Vandal, Street, "new", t(15))
  val deletion = fake.delete("Vandal page", "ExampleAdmin", s"Vandalism by $Vandal", t(16))

  val sensitive: Sensitive = Sensitive(Seq(Street, Person), Vandal, level)

  def findings: SiteFindings =
    Finder.find(fake.reader(), sensitive, FindOptions(since = None), startedAt)

  /** The plan of this wiki alone, or with a steward's lock when `central` is given. */
  def plan(found: SiteFindings, central: Option[FakeCentral] = None): Plan =
    val op = fake.reader()
    Planner.plan(
      level,
      Vandal,
      central.flatMap(_.account(Vandal)),
      central.fold(Set.empty[String])(_.rights),
      Vector(SiteInput(found, op.operator, op.oversighters)),
      sensitive.textMatcher,
      PlanOptions()
    )

  def apply(plan: SitePlan, writer: SiteWriter[Identity] = fake.writer): SiteOutcome =
    Applier.site(writer, Vandal, plan, sensitive.textMatcher, Texts.Default)

  def verify(plan: SitePlan, found: SiteFindings, lock: Option[LockResult] = None): Verification =
    verifyWith(fake.reader(), fake.reader(anonymous = true), plan, found, lock)

  def verifyWith(
      operator: SiteReader[Identity],
      anonymous: SiteReader[Identity],
      plan: SitePlan,
      found: SiteFindings,
      lock: Option[LockResult] = None
  ): Verification =
    Verifier.verify(operator, anonymous, Vandal, plan, found, sensitive, lock)

object RunScene:
  val Vandal = "ExampleVandal"
  val Patroller = "ExamplePatroller"
  val Street = "1 Example Street"
  val Person = "Example Person"
  val t0: Instant = Instant.parse("2026-01-01T00:00:00Z")
  def t(n: Long): Instant = t0.plusSeconds(n)
  val startedAt: Instant = t(100)

  /** A writer that passes everything to `inner` but refuses suppressions or clean edits. */
  final class Refusing(
      inner: SiteWriter[Identity],
      refuseSuppress: Boolean = false,
      refuseClean: Boolean = false
  ) extends SiteWriter[Identity]:
    def site: Site = inner.site
    def block(n: String, h: Boolean, rb: Boolean, r: String): Outcome =
      inner.block(n, h, rb, r)
    def blockEntry(n: String): Option[Long] = inner.blockEntry(n)
    def suppress(s: Suppression, r: String): Vector[ItemOutcome] =
      if refuseSuppress then
        s.ids.map(id =>
          ItemOutcome(
            ItemRef(s.site, s.itemType, id, None, None),
            Outcome.Refused("permissiondenied")
          )
        )
      else inner.suppress(s, r)
    def clean(e: CleanEdit, s: String, m: Matcher): CleanResult =
      if refuseClean then CleanResult(Outcome.Refused("protectedpage")) else inner.clean(e, s, m)

  /** `inner` whose recent changes leave out the rows `drop` selects (as a global hide does). */
  final class WindowDropping(inner: SiteReader[Identity], drop: Change => Boolean)
      extends SiteReader[Identity]:
    def site: Site = inner.site
    def operator = inner.operator
    def oversighters = inner.oversighters
    def account(name: String) = inner.account(name)
    def contributions(name: String) = inner.contributions(name)
    def deletedContributions(name: String) = inner.deletedContributions(name)
    def deletedOf(ns: Int, title: String) = inner.deletedOf(ns, title)
    def logsBy(name: String) = inner.logsBy(name)
    def logsAbout(title: String) = inner.logsAbout(title)
    def window(since: Instant) = inner.window(since).filterNot(drop)
    def history(pageId: Long, since: Instant) = inner.history(pageId, since)
    def revisions(revIds: Seq[Long]) = inner.revisions(revIds)
    def content(revIds: Seq[Long]) = inner.content(revIds)
    def diff(from: Long, to: Long) = inner.diff(from, to)
    def backlinks(title: String) = inner.backlinks(title)
    def subpages(ns: Int, prefix: String) = inner.subpages(ns, prefix)
    def search(query: String) = inner.search(query)
    def abuseLog(name: String) = inner.abuseLog(name)
    def bots(names: Seq[String]) = inner.bots(names)
    def existing(pageIds: Seq[Long]) = inner.existing(pageIds)
