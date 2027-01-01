package ua.org.wikimedia.mediawiki4s.bots.oversight

import ua.org.wikimedia.mediawiki4s.bots.oversight.run.{
  ConsoleOperator,
  ExitCode,
  Options,
  Run,
  RunResult,
  RunSpec
}
import ua.org.wikimedia.mediawiki4s.bots.oversight.site.{WikiSiteReader, WikiSiteWriter}
import java.nio.file.Path

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import scala.jdk.CollectionConverters.*
import scala.util.control.NonFatal
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.{Backend, DefaultSyncBackend}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.{ApiError, Container, Wiki}
import ua.org.wikimedia.mediawiki4s.id.RevisionId
import ua.org.wikimedia.mediawiki4s.bots.{BotConfig, OpenSite, Site, Sites}
import ua.org.wikimedia.mediawiki4s.cli.StopSignal
import ua.org.wikimedia.mediawiki4s.model.{EditResult, RevisionDeleteResult}
import ua.org.wikimedia.mediawiki4s.modules.*
import ua.org.wikimedia.mediawiki4s.modules.RevisionDeleteParams.{Hide, Items, Suppress}
import ua.org.wikimedia.mediawiki4s.query.PageResult
import ua.org.wikimedia.mediawiki4s.testkit.TestWiki
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageRef, PageTitle, TitleText}
import ua.org.wikimedia.mediawiki4s.user.UserName

/** The bot end to end on the three container wikis (`MEDIAWIKI4S_CONTAINER_WIKIS=3`): an attack is
  * staged with the vandal's, the patroller's and the oversighter's sessions, then [[Run]] runs as
  * [[Main]] wires it (one logged-in `Wiki` per writer, the shares on ox's `par`) with a scripted
  * terminal answering `yes`, and every wiki is read again, anonymously where a reader can see it.
  *
  *   - wiki 1: the vandal adds the string to page A, the patroller reverts it naming the vandal,
  *     creates `User talk:ExampleVandal`, reports on the noticeboard quoting the string, and a
  *     later edit removes the report;
  *   - wiki 2: the vandal adds the string to page B, the patroller edits another section of it (so
  *     B's current text carries the string), and the oversighter hides the vandal's revision's text
  *     without suppression;
  *   - wiki 3: the vandal creates page C with the string, and the patroller deletes it with the
  *     default reason, which quotes the content.
  */
class OversightContainerSpec extends AnyFlatSpec with Matchers:
  import OversightContainerSpec.*

  "The oversight bot" should "clean, hide and hand off one attack on three wikis" taggedAs Container in {
    assume(
      ContainerSites.started,
      "needs the three wikis: MEDIAWIKI4S_CONTAINER_WIKIS=3 scripts/mediawiki-container.sh up"
    )
    val backend = DefaultSyncBackend()
    try endToEnd(backend)
    finally backend.close()
  }

  private def endToEnd(backend: Backend[Identity]): Unit =
    val sites = ContainerSites.all
    sites.foreach(_.requireSiteName(backend))
    val start = Instant.now().truncatedTo(ChronoUnit.SECONDS).minusSeconds(1)
    val admins = sites.map(s => s.loggedIn(s.bot, backend))
    admins.foreach(unblockVandal)
    val vandals = sites.map(s => s.loggedIn(s.vandal, backend))
    val patrollers = sites.map(s => s.loggedIn(s.patroller, backend))
    try stageRunAndRead(sites, start, admins, vandals, patrollers, backend)
    finally (admins ++ vandals ++ patrollers).foreach(logOut)

  private def stageRunAndRead(
      sites: Vector[ContainerSite],
      start: Instant,
      admins: Vector[Wiki[Identity]],
      vandals: Vector[Wiki[Identity]],
      patrollers: Vector[Wiki[Identity]],
      backend: Backend[Identity]
  ): Unit =
    val (w1, w2, w3) = sites match
      case Vector(w1, w2, w3) => (w1, w2, w3)
      case other              => fail(s"not three sites: $other")
    val stamp = System.nanoTime

    // Wiki 1.
    val a = PageTitle(s"Oversight A $stamp")
    saved(patrollers(0).pages.save(a, IntroA, "new page"))
    val vandalA = saved(vandals(0).pages.save(a, s"$IntroA\n$Street", "update"))
    val revert = saved(patrollers(0).pages.save(a, IntroA, s"Reverted edits by $Vandal"))
    val talk = saved(
      patrollers(0).pages.save(PageTitle(s"User talk:$Vandal"), s"Please stop. ($stamp)", "warning")
    )
    val report = saved(
      patrollers(0).pages
        .save(Board, s"$BoardHead\n\n== $a ==\n$Vandal added $Street to the page.", "report")
    )
    val removal = saved(patrollers(0).pages.save(Board, BoardHead, "report handled"))

    // Wiki 2.
    val b = PageTitle(s"Oversight B $stamp")
    saved(patrollers(1).pages.save(b, s"$SectionOne\n\n$SectionTwo", "new page"))
    val vandalB =
      saved(vandals(1).pages.save(b, s"$SectionOne\n$Street\n\n$SectionTwo", "update"))
    val sectionEdit = saved(
      patrollers(1).call(
        Edit(EditParams(PageRef.page(b)).section("2").text(Expanded).summary("expand"))
      )
    )
    admins(1).call(
      RevisionDelete(
        RevisionDeleteParams(Items.Revisions(Seq(vandalB.newRevId), Some(b)))
          .hide(Hide.Content)
          .suppress(Suppress.No)
          .reason("Vandalism")
      )
    ) should matchPattern { case RevisionDeleteResult.Done(Vector(item)) if item.ok => }

    // Wiki 3.
    val c = PageTitle(s"Oversight C $stamp")
    val vandalC = saved(vandals(2).pages.save(c, Street, "new page"))
    patrollers(2).call(Delete(DeleteParams(PageRef.page(c))))
    val deletion = deletionLog(admins(2), c)
    withClue("the default deletion reason quotes the content: ") {
      deletion.comment.exists(_.contains(Street)) shouldBe true
    }

    // The run, as Main wires it.
    val terminal = RunSpec.ScriptedTerminal(Vector(Street), _ => "yes")
    val planOut = Files.createTempFile("oversight-plan", ".txt")
    val exit = run(sites, start, planOut, terminal, backend)
    val planned =
      try Files.readString(planOut, UTF_8)
      finally Files.deleteIfExists(planOut)
    val output = terminal.text
    // The bot's own output, masked: wiki ids, numeric ids, counts, codes and verdicts.
    info(terminal.lines.mkString("\n"))

    withClue(s"terminal output:\n${terminal.lines.mkString("\n")}\n") {
      ExitCode.of(exit) shouldBe ExitCode.SomethingLeft
      sites.foreach(s =>
        terminal.lines should contain(s"wiki ${s.site.id}: logged in, 2 writer(s)")
      )
      forbiddenPrefixes(output) shouldBe empty
      forbiddenPrefixes(planned) shouldBe empty
      terminal.lines.exists(l =>
        l.startsWith(s"wiki ${w1.site.id}: ") && l.contains("reason TitleCarriesString") &&
          l.contains(s"link index.php?curid=${talk.pageId}&action=delete")
      ) shouldBe true

      // The verdicts. w1 keeps the talk page, whose title names the account (handed off by
      // curid), visible to every reader; on w2 and w3 only hand-offs remain. Every block's own
      // log entry is hidden, and w3's deleted revision is suppressed by its timestamp.
      val anon1 = w1.anonymous(backend)
      verdict(terminal.lines, w1.site.id) shouldBe "check"
      verdict(terminal.lines, w2.site.id) shouldBe "handed off"
      verdict(terminal.lines, w3.site.id) shouldBe "handed off"
      sites.foreach { s =>
        val lines = verdictLines(terminal.lines, s.site.id)
        lines should contain("stop: block (hide name no): done; its log entry hidden: done")
        lines.filter(_.startsWith("not hidden: ")) shouldBe Vector("not hidden: 0")
        lines.filter(_.startsWith("suppressed items: ")).foreach { l =>
          val counts = "[0-9]+".r.findAllIn(l).toVector
          (l.contains(";"), counts(0) == counts(1)) shouldBe (false, true)
        }
      }
      val talkRevisions = anon1
        .pager(Revisions.history(PageTitle(s"User talk:$Vandal"), Revisions.ids))
        .all
        .map(r => s"Revision ${r.revid}")
        .toSet
      val stillVisible = verdictLines(terminal.lines, w1.site.id)
        .collectFirst { case l if l.startsWith("still visible: ") => l }
        .getOrElse(fail("no still-visible line on w1"))
      val listed = "Revision [0-9]+".r.findAllIn(stillVisible).toSet
      listed should not be empty
      listed.subsetOf(talkRevisions) shouldBe true
      stillVisible should not include "Logging"
      verdictLines(terminal.lines, w3.site.id).find(_.startsWith("suppressed items: ")).get should
        not include "Archive"
      val anon2 = w2.anonymous(backend)
      val anon3 = w3.anonymous(backend)

      // Every revision that carried the string has its text hidden.
      val one = revisions(anon1, Seq(vandalA.newRevId, revert.newRevId, report.newRevId))
      one(vandalA.newRevId).texthidden shouldBe true
      one(report.newRevId).texthidden shouldBe true
      val two = revisions(anon2, Seq(vandalB.newRevId, sectionEdit.newRevId))
      two(vandalB.newRevId).texthidden shouldBe true
      two(sectionEdit.newRevId).texthidden shouldBe true

      // The revert's summary names the vandal.
      one(revert.newRevId).commenthidden shouldBe true

      // The noticeboard from the removal on is as it was.
      val board =
        anon1
          .pager(Revisions.history(Board, Flags))
          .all
          .filter(_.revid.value >= removal.newRevId.value)
      board.map(_.revid) should contain(removal.newRevId)
      board.foreach { r =>
        (r.texthidden, r.commenthidden, r.userhidden) shouldBe (false, false, false)
      }

      // B's current text: the string gone, the patroller's section edit kept.
      val current = anon2.pages.text(b).map(_.content).getOrElse(fail("page B is missing"))
      current should not include Street
      current should include(ExpandedLine)

      // The vandal's revisions.
      one(vandalA.newRevId).userhidden shouldBe true
      two(vandalB.newRevId).userhidden shouldBe true

      // C: its deleted revision (only an operator reads deleted revisions) and its deletion log.
      val archived = admins(2)
        .pager(
          AllDeletedRevisions(
            Revisions.ids ++ Revisions.texthidden ++ Revisions.userhidden ++ Revisions.suppressed,
            AllDeletedRevisionsParams()
              .namespace(Namespace.Main)
              .from(TitleText(c.value))
              .to(TitleText(c.value))
          )
        )
        .all
        .flatMap(_.revisions)
      archived.map(r => (r.revid, r.texthidden, r.userhidden, r.suppressed)) shouldBe
        Vector((vandalC.newRevId, true, true, true))
      val anonymousLog = deletionLog(anon3, c)
      (anonymousLog.logid, anonymousLog.commenthidden, anonymousLog.comment) shouldBe
        (deletion.logid, true, None)
      val operatorLog = deletionLog(admins(2), c)
      (operatorLog.commenthidden, operatorLog.suppressed) shouldBe (true, true)
    }

  /** [[Run]] over the three wikis, wired as [[Main]] wires it, the sessions it opened logged out at
    * the end.
    */
  private def run(
      sites: Vector[ContainerSite],
      start: Instant,
      planOut: Path,
      terminal: RunSpec.ScriptedTerminal,
      backend: Backend[Identity]
  ): RunResult =
    val args = Seq(
      "--account",
      Vandal,
      "--name-level",
      "metadata",
      "--since",
      start.toString,
      "--writers",
      "2",
      "--plan-out",
      planOut.toString
    ) ++ sites.flatMap(s => Seq("--site", s"${s.site.id}=${s.endpoint}"))
    val options = Options.parse(args).fold(e => fail(e), identity)
    val byId = sites.map(s => s.site.id -> s).toMap
    def config(site: Site) = BotConfig.forSite(site, TestWiki.userAgent, terminal.println)
    val opened = ConcurrentLinkedQueue[OpenSite]()
    try
      Run(
        options,
        ConsoleOperator(terminal),
        site =>
          val container = byId(site.id)
          container.requireSiteName(backend)
          val o = Sites.open(site, container.bot, config(site), backend, options.writers)
          opened.add(o)
          o
        ,
        site => WikiSiteReader(site, Sites.anonymous(config(site), backend)),
        None,
        o =>
          o.writers.indices.toVector
            .map(i => WikiSiteReader(o.site, if i == 0 then o.wiki else o.writers(i))),
        o => o.writers.map(WikiSiteWriter(o.site, _)),
        StopSignal(),
        () => Instant.now()
      )
    finally opened.asScala.foreach(o => (o.wiki +: o.writers).distinct.foreach(logOut))

object OversightContainerSpec:
  val Vandal = "ExampleVandal"
  val Street = "1 Example Street"
  val IntroA = "Intro of page A."
  val Board = PageTitle("Project:Noticeboard")
  val BoardHead = "Reports go here."
  val SectionOne = "== One ==\nFirst section."
  val SectionTwo = "== Two ==\nSecond section."
  val ExpandedLine = "Second section, expanded by the patroller."
  val Expanded = s"== Two ==\n$ExpandedLine"

  /** A revision's id and hidden flags. */
  val Flags = Revisions.ids ++ Revisions.texthidden ++ Revisions.commenthidden ++
    Revisions.userhidden

  private val States = Set("check", "rerun", "handed off", "clean", "not verified")

  /** The state the run report gives the wiki `id` (its line `wiki {id}: {state}`). */
  def verdict(lines: Vector[String], id: String): String =
    lines
      .collectFirst {
        case l if States.exists(st => l == s"wiki $id: $st") => l.drop(s"wiki $id: ".length)
      }
      .getOrElse(throw IllegalStateException(s"no verdict for $id"))

  /** The report's lines under the wiki `id`'s verdict, without their indent. */
  def verdictLines(lines: Vector[String], id: String): Vector[String] =
    val start = lines.indexWhere(l => States.exists(st => l == s"wiki $id: $st"))
    if start < 0 then Vector.empty
    else lines.drop(start + 1).takeWhile(_.startsWith("  ")).map(_.drop(2))

  /** The texts the terminal and the saved plan must not show, at any length of 4 or more. */
  def forbiddenPrefixes(text: String): Vector[String] =
    val folded = text.toLowerCase(Locale.ROOT)
    Vector(Street, Vandal)
      .flatMap(s => (4 to s.length).map(s.take))
      .filter(p => folded.contains(p.toLowerCase(Locale.ROOT)))

  def saved(result: EditResult): EditResult.Saved = result match
    case s: EditResult.Saved => s
    case other               => throw IllegalStateException(s"not saved: $other")

  /** The revisions by id, as `wiki` reads them. */
  def revisions(wiki: Wiki[Identity], ids: Seq[RevisionId]) =
    wiki.query
      .revIds(ids)
      .prop(Revisions(Flags))
      .pages
      .all
      .flatMap {
        case PageResult.Found(_, _, _, props, _) => props.revisions
        case _                                   => Vector.empty
      }
      .map(r => r.revid -> r)
      .toMap

  /** The one deletion log entry of `title`, as `wiki` reads it. */
  def deletionLog(wiki: Wiki[Identity], title: PageTitle) =
    val rows = wiki
      .pager(
        LogEvents(
          LogEvents.default,
          LogEventsParams()
            .page(LogEventsParams.Page.Title(title))
            .`type`(LogEventsParams.Type.Delete)
        )
      )
      .all
    rows match
      case Vector(row) => row
      case other       => throw IllegalStateException(s"${other.size} deletion log entries")

  /** Lifts any block on `ExampleVandal` (an earlier run's), whatever state it was left in. */
  def unblockVandal(wiki: Wiki[Identity]): Unit =
    try
      wiki.request(
        generated
          .UnblockParams(generated.UnblockParams.Target.User(UserName(Vandal)))
          .reason("test")
          .toRequest
      )
    catch case _: ApiError => () // not blocked

  def logOut(wiki: Wiki[Identity]): Unit =
    try wiki.session.logout
    catch case NonFatal(_) => ()
