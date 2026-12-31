package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.time.{Instant, LocalDate, ZoneId}

import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{
  Activity,
  Decision,
  Period,
  Reading,
  RuleName,
  Source,
  Verdict
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.{
  AccountFacts,
  Actor,
  ArticleFacts,
  Edit,
  FileFacts,
  PageFacts,
  PageText
}
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}

/** The made-up activity that the specs of the counting share: held on 10 to 20 March 2025, in a
  * zone two hours ahead of UTC.
  */
object Example:

  val Commons: String = "commons.wikimedia"
  val Wikipedia: String = "xx.wikipedia"
  val Quotes: String = "xx.wikiquote"

  val Zone: ZoneId = ZoneId.of("+02:00")

  /** The first instant of the activity, the first after it, and one inside. */
  val First: Instant = Instant.parse("2025-03-09T22:00:00Z")
  val After: Instant = Instant.parse("2025-03-20T22:00:00Z")
  val Inside: Instant = Instant.parse("2025-03-15T12:00:00Z")
  val Before: Instant = Instant.parse("2024-06-01T12:00:00Z")

  val Dates: Period = Period(First, After)

  /** An activity of one row for each reading, on lines 2, 3 and so on. */
  def activity(readings: (String, Reading)*): Activity =
    val sources = readings.toVector.zipWithIndex.map { case ((wiki, reading), at) =>
      Source(at + 2L, wiki, reading)
    }
    Activity(
      "contest",
      "Example contest",
      "contests",
      LocalDate.of(2025, 3, 10),
      LocalDate.of(2025, 3, 20),
      cohort = false,
      None,
      sources
    )

  def facts(id: Int, title: String, creator: String, created: Instant): ArticleFacts =
    val page = PageFacts(PageId(id), Namespace.Main, PageTitle(title), redirect = false)
    ArticleFacts(page, created, Some(Actor.Account(creator)))

  /** An account whose id goes with its name. */
  def account(name: String, registered: Option[Instant], bot: Boolean = false): AccountFacts =
    AccountFacts(UserId(name.hashCode.abs), name, registered, bot)

  def edit(
      by: String,
      delta: Long,
      at: Instant = Inside,
      reverted: Boolean = false,
      restores: Boolean = false
  ): Edit =
    Edit(Actor.Account(by), at, delta, reverted, restores)

  def file(
      title: String,
      uploader: String,
      author: Option[String] = None,
      at: Instant = Inside
  ): FileFacts =
    FileFacts(PageTitle(s"File:$title.jpg"), Actor.Account(uploader), Some(at), author)

  def decision(rule: RuleName, account: String, verdict: Verdict): Decision =
    Decision("contest", rule, account, Some(verdict), "")

  /** A contest's page as wlx writes it, saved `at`, with the objects and those pictured first of
    * each of `years`, the newest first: it has the latter for the newest year only.
    */
  def contestPage(id: Long, at: Instant, years: (Int, Long, Long)*): PageText =
    val names = years.zipWithIndex.flatMap { case ((year, _, _), n) =>
      Vector(s"$year Objects", s"$year Pictures") ++ Option.when(n == 0)(s"$year newly pictured")
    }
    val totals = years.zipWithIndex.flatMap { case ((_, objects, first), n) =>
      Vector(objects, objects + 1) ++ Option.when(n == 0)(first)
    }
    val text = s"""{| class='wikitable sortable'
                  ||+ Objects pictured
                  |! Region !! Objects in lists !! ${names.mkString(" !! ")}
                  ||-
                  || [[Commons:Example|North (01)]] || 900 || ${names.map(_ => 1).mkString(" || ")}
                  ||-
                  || Total || 1000 || ${totals.mkString(" || ")}
                  ||}
                  |""".stripMargin
    PageText(PageId(id), RevisionId(7000 + id), at, text)
