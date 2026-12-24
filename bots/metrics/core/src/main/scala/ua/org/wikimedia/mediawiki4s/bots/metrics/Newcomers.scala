package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.time.Instant

/** Who is new to an activity, by each value of the rule `new`, from what was collected of the
  * accounts.
  */
private[metrics] final class Newcomers(collected: Collected):
  import collected.{activity, evidence, zone}

  /** Every wiki that was asked about the activity's people. */
  val askedWikis: Vector[String] = activity.sources.map(_.wiki).filter(_.nonEmpty).distinct

  /** Whether any of the wikis asked has the account `name`. */
  def isKnown(name: String): Boolean =
    askedWikis.exists(wiki => evidence.accounts.contains((wiki, name)))

  /** Those of `names` who are new by `rule`. */
  def among(names: Set[String], rule: NewRule): Set[String] =
    names.filter(isNew(_, rule).contains(true))

  /** Whether the account is new; `None` when that needs a date or edits that are not known, or when
    * the activity has no wiki to ask. An account that the wikis do not know is not new.
    */
  def isNew(name: String, rule: NewRule): Option[Boolean] =
    if askedWikis.isEmpty then None
    else if !isKnown(name) then Some(false)
    else
      rule match
        case NewRule.Wiki(days)          => registeredSince(registrations(name), days)
        case NewRule.Global(days)        => registeredSince(Vector(registeredGlobally(name)), days)
        case NewRule.NoEditsBefore(days) => editedBefore(name, days).map(!_)

  /** The date by which `rule` finds the account new or not, in words. */
  def reason(name: String, rule: NewRule): String = rule match
    case NewRule.Wiki(_) =>
      val dates = registrations(name)
      // An unknown date decides unless a known one does, so both are said.
      val unknown = Option.when(dates.isEmpty || dates.exists(_.isEmpty))(UnknownDate)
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
    * first one. One without a date may be earlier than the others.
    */
  private def registeredSince(all: Vector[Option[Instant]], days: Int): Option[Boolean] =
    val first = Period.daysBefore(activity, days, zone)
    if all.flatten.exists(_.isBefore(first)) then Some(false)
    else Option.when(all.nonEmpty && all.forall(_.nonEmpty))(true)

  private def day(at: Instant): String = at.atZone(zone).toLocalDate.toString
