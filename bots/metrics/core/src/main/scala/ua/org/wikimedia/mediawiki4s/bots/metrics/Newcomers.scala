package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.time.Instant

/** Who is new to an activity, by each value of the rule `new`, from what was collected of the
  * accounts.
  */
private[metrics] final class Newcomers(collected: Collected):
  import collected.{activity, evidence, zone}

  /** Every wiki that was asked about the activity's people. */
  val askedWikis: Vector[String] = activity.peopleWikis

  /** Whether any of the wikis asked has the account `name`. */
  def isKnown(name: String): Boolean =
    askedWikis.exists(wiki => evidence.accounts.contains((wiki, name)))

  /** Those of `names` who are new by `rule`. */
  def among(names: Set[String], rule: NewRule): Set[String] =
    names.filter(isNew(_, rule).contains(true))

  /** Whether the account is new; `None` when that needs a date or edits that are not known, or when
    * the activity has no wiki to ask. An account that the wikis do not know is not new. Nor is one
    * that a wiki has without a date: MediaWiki keeps them since its version 1.6 of 2006, and may
    * have none for an older account
    * (https://www.mediawiki.org/wiki/Manual:User_table#user_registration).
    */
  def isNew(name: String, rule: NewRule): Option[Boolean] =
    if askedWikis.isEmpty then None
    else if !isKnown(name) then Some(false)
    else
      rule match
        case NewRule.Wiki(days)          => registeredSince(registrations(name), days)
        case NewRule.Global(days)        => registeredGlobally(name).map(isSince(_, days))
        case NewRule.NoEditsBefore(days) => editedBefore(name, days).map(!_)

  /** The date by which `rule` finds the account new or not, in words. */
  def reason(name: String, rule: NewRule): String = rule match
    case NewRule.Wiki(_) =>
      val dates = registrations(name)
      // Either may be what decides, so both are said.
      val unknown = Option.when(dates.isEmpty)(UnknownDate) ++
        Option.when(dates.exists(_.isEmpty))(s"$UnknownDate, so long ago")
      s"registered ${(dates.flatten.minOption.map(day) ++ unknown).mkString(", ")}"
    case NewRule.Global(_) =>
      s"unified account registered ${registeredGlobally(name).fold(UnknownDate)(day)}"
    case NewRule.NoEditsBefore(days) =>
      val edited = editedBefore(name, days) match
        case Some(true)  => "edited"
        case Some(false) => "no edit"
        case None        => "not known whether edited"
      s"$edited before ${day(Period.daysBefore(activity, days, zone))}"

  private val UnknownDate = "on an unknown date"

  /** When each of the activity's wikis that knows the account registered it. */
  private def registrations(name: String): Vector[Option[Instant]] =
    activity.wikis.flatMap(wiki => evidence.accounts.get((wiki, name))).map(_.registered)

  private def registeredGlobally(name: String): Option[Instant] =
    evidence.global.get(name).flatten

  /** `None` also for what was not asked, so that nobody is new by a gap. */
  private def editedBefore(name: String, days: Int): Option[Boolean] =
    evidence.editedBefore.get((name, days)).flatten

  /** Whether the earliest of the registrations is on or after the day `days` before the activity's
    * first one. One without a date is of an old account.
    */
  private def registeredSince(all: Vector[Option[Instant]], days: Int): Option[Boolean] =
    Option.when(all.nonEmpty)(all.forall(_.exists(isSince(_, days))))

  private def isSince(at: Instant, days: Int): Boolean =
    !at.isBefore(Period.daysBefore(activity, days, zone))

  private def day(at: Instant): String = at.atZone(zone).toLocalDate.toString
