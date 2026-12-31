package ua.org.wikimedia.mediawiki4s.bots.metrics.count

import java.time.{Instant, LocalDate}

import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{NewRule, Period}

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

  /** The date by which `rule` finds the account new or not. */
  def reason(name: String, rule: NewRule): Finding = rule match
    case NewRule.Wiki(_) =>
      val dates = registrations(name)
      Finding.Registered(dates.flatten.minOption.map(day), dates.exists(_.isEmpty))
    case NewRule.Global(_)           => Finding.Unified(registeredGlobally(name).map(day))
    case NewRule.NoEditsBefore(days) =>
      Finding.Edited(day(Period.daysBefore(activity, days, zone)), editedBefore(name, days))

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

  private def day(at: Instant): LocalDate = at.atZone(zone).toLocalDate
