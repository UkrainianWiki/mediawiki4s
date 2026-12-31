package ua.org.wikimedia.mediawiki4s.bots.oversight

import ua.org.wikimedia.mediawiki4s.bots.oversight.find.{FindOptions, Finder, SiteFindings}
import ua.org.wikimedia.mediawiki4s.bots.oversight.plan.{
  Plan,
  PlanOptions,
  Planner,
  SiteInput,
  SitePlan
}
import ua.org.wikimedia.mediawiki4s.bots.oversight.site.{
  Change,
  CleanEdit,
  CleanResult,
  ItemOutcome,
  ItemRef,
  Outcome,
  SiteReader,
  SiteWriter,
  Suppression
}
import ua.org.wikimedia.mediawiki4s.bots.oversight.text.{Matcher, NameLevel, Sensitive}
import ua.org.wikimedia.mediawiki4s.bots.oversight.write.{
  Applier,
  LockResult,
  SiteOutcome,
  Texts,
  Verification,
  Verifier
}
import java.time.Instant
import sttp.client4.*
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.id.LogId
import ua.org.wikimedia.mediawiki4s.user.UserName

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

  val sensitive: Sensitive = Sensitive(Seq(Street, Person), Account, level)

  def findings: SiteFindings =
    Finder.find(fake.reader(), sensitive, FindOptions(since = None), startedAt)

  /** The plan of this wiki alone, or with a steward's lock when `central` is given. */
  def plan(found: SiteFindings, central: Option[FakeCentral] = None): Plan =
    val op = fake.reader()
    Planner.plan(
      level,
      Account,
      central.flatMap(_.account(Account)),
      central.fold(Set.empty[String])(_.rights),
      Vector(SiteInput(found, op.operator, op.oversighters)),
      sensitive.textMatcher,
      PlanOptions()
    )

  def apply(plan: SitePlan, writer: SiteWriter = fake.writer): SiteOutcome =
    Applier.site(writer, Account, plan, sensitive.textMatcher, Texts.Default)

  def verify(plan: SitePlan, found: SiteFindings, lock: Option[LockResult] = None): Verification =
    verifyWith(fake.reader(), fake.reader(anonymous = true), plan, found, lock)

  def verifyWith(
      operator: SiteReader,
      anonymous: SiteReader,
      plan: SitePlan,
      found: SiteFindings,
      lock: Option[LockResult] = None
  ): Verification =
    Verifier.verify(operator, anonymous, Account, plan, found, sensitive, lock)

object RunScene:
  val Vandal = "ExampleVandal"
  val Account = UserName(Vandal)
  val Patroller = "ExamplePatroller"
  val Street = "1 Example Street"
  val Person = "Example Person"
  val t0: Instant = Instant.parse("2026-01-01T00:00:00Z")
  def t(n: Long): Instant = t0.plusSeconds(n)
  val startedAt: Instant = t(100)

  /** A writer that passes everything to `inner` but refuses suppressions or clean edits. */
  final class Refusing(
      inner: SiteWriter,
      refuseSuppress: Boolean = false,
      refuseClean: Boolean = false
  ) extends SiteWriter:
    def site: Site = inner.site
    def block(n: UserName, h: Boolean, rb: Boolean, r: String): Outcome =
      inner.block(n, h, rb, r)
    def blockEntry(n: UserName): Option[LogId] = inner.blockEntry(n)
    def suppress(s: Suppression[?], r: String): Vector[ItemOutcome] =
      if refuseSuppress then
        s.ids.map(id =>
          ItemOutcome(
            ItemRef(s.site, s.kind, id, None, None),
            Outcome.Refused("permissiondenied")
          )
        )
      else inner.suppress(s, r)
    def clean(e: CleanEdit, s: String, m: Matcher): CleanResult =
      if refuseClean then CleanResult(Outcome.Refused("protectedpage")) else inner.clean(e, s, m)

  /** `inner` whose recent changes leave out the rows `drop` selects (as a global hide does). */
  final class WindowDropping(inner: SiteReader, drop: Change => Boolean) extends Forwarding(inner):
    override def window[S](since: Instant, zero: S)(step: (S, Vector[Change]) => S): S =
      inner.window(since, zero)((s, batch) => step(s, batch.filterNot(drop)))
