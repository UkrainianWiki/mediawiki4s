package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import ua.org.wikimedia.mediawiki4s.wikibase.model.TimePrecision

/** The part of Article 31 that frees an author's works, with the year its term is counted from:
  * part 2 (the death) or part 6 (a posthumous rehabilitation).
  */
enum Basis:
  case Death(year: Int)
  case Rehabilitation(year: Int)

/** Why a row needs a person. */
enum Reason:
  case NoDeathDate
  case VagueDeathDate
  case DeathDatesDisagree(years: Vector[Int])
  case RehabilitationUnsourced(year: Int)
  case RehabilitationsDisagree(years: Vector[Int])
  case RehabilitatedAfterDeathUnknown

/** What a row's reader should know; it never holds the row back. */
enum Note:
  case Films, Translations, Performer
  case RehabilitatedInLife(year: Int)

/** Where a candidate stands in the list of one year. */
enum Status:
  case Listed
  case Review(reasons: Vector[Reason])
  case OtherYear(year: Int)
  case Excluded(why: String)

/** @param free
  *   the year from whose 1 January the works are free; `None` for a row that is excluded or for
  *   review
  */
final case class Verdict(
    free: Option[Int],
    basis: Option[Basis],
    status: Status,
    notes: Vector[Note]
)

/** The term of an author's rights under Law No. 2811-IX, Article 31. */
object Term:

  /** From the year counted from to the year the works are free: 70 years counted from 1 January of
    * the year after it.
    */
  val Offset: Int = 71

  /** The verdict on `person` for the list of `year`. */
  def verdict(person: Person, decisions: Vector[Decision], year: Int): Verdict =
    val own = decisions.filter(_.about == person.item)
    own
      .collectFirst { case Decision.Exclude(_, why) =>
        Verdict(None, None, Status.Excluded(why), Vector.empty)
      }
      .getOrElse(judge(person, own, year))

  private def judge(person: Person, decisions: Vector[Decision], year: Int): Verdict =
    val included = decisions.exists {
      case _: Decision.Include => true
      case _                   => false
    }
    val death = deathYear(person, decisions)
    val rehabilitation = rehabilitationYear(person, decisions, included, death.toOption, year)
    val occupations = occupationNotes(person)
    val outcome =
      for
        died <- death
        rehabilitated <- rehabilitation
      yield (died, rehabilitated)
    outcome match
      case Right((died, rehabilitated)) =>
        val basis = rehabilitated
          .filter(_ > died)
          .fold(Basis.Death(died))(Basis.Rehabilitation(_))
        val free = from(basis) + Offset
        val status = if free == year then Status.Listed else Status.OtherYear(free)
        // One in the death year may have come after the death: the sources cannot tell.
        val inLife = rehabilitated.filter(_ < died).map(Note.RehabilitatedInLife(_))
        Verdict(Some(free), Some(basis), status, occupations ++ inLife)
      case Left(_) =>
        val reasons = Vector(death, rehabilitation).flatMap(_.left.toSeq.flatten)
        Verdict(None, None, Status.Review(reasons), occupations)

  private def from(basis: Basis): Int = basis match
    case Basis.Death(year)          => year
    case Basis.Rehabilitation(year) => year

  private def deathYear(
      person: Person,
      decisions: Vector[Decision]
  ): Either[Vector[Reason], Int] =
    val decided = decisions.collect { case Decision.Died(_, year, _) => year }
    val stated =
      person.died.filter(_.precision >= TimePrecision.Year).map(_.year) ++
        person.sources.collect { case Source.DiedCategory(year) => year }
    val years = (if decided.nonEmpty then decided else stated).distinct.sorted
    years match
      case Vector(only)                    => Right(only)
      case Vector() if person.died.isEmpty => Left(Vector(Reason.NoDeathDate))
      case Vector()                        => Left(Vector(Reason.VagueDeathDate))
      case several                         => Left(Vector(Reason.DeathDatesDisagree(several)))

  /** The year of the rehabilitation, `None` when nothing says there was one that matters. */
  private def rehabilitationYear(
      person: Person,
      decisions: Vector[Decision],
      included: Boolean,
      died: Option[Int],
      year: Int
  ): Either[Vector[Reason], Option[Int]] =
    val counted = year - Offset
    val decided = decisions.collect { case Decision.Rehabilitated(_, year, _) => year }
    val fields = person.sources.collect { case Source.WikisourceAuthor(_, year) => year }
    val wikisource = fields.flatten
    // A hint matters when it comes after the death and may free the works this year: in the
    // counted year, or any year for one whom the death would list.
    val hints = person.sources
      .collect { case Source.WikipediaHint(_, year) => year }
      .filter(hint => died.forall(hint > _))
      .filter(hint => hint == counted || died.forall(_ == counted))
      .distinct
      .sorted
    // A hint that disagrees with uk.wikisource holds the row; a decision settles it.
    val sourced =
      if decided.nonEmpty then decided
      else if wikisource.nonEmpty then wikisource ++ hints
      else if included then hints
      else Vector.empty
    // Rehabilitated in no known year, after the death (the category) or at an unknown time
    // (uk.wikisource's field without a year): it matters only to a row the death would list.
    def unknown =
      !included && died.contains(counted) &&
        (person.sources.contains(Source.PosthumouslyRehabilitated) || fields.contains(None))
    sourced.distinct.sorted match
      case Vector(only)               => Right(Some(only))
      case Vector() if hints.nonEmpty => Left(hints.map(Reason.RehabilitationUnsourced(_)))
      case Vector() if unknown        => Left(Vector(Reason.RehabilitatedAfterDeathUnknown))
      case Vector()                   => Right(None)
      case several                    => Left(Vector(Reason.RehabilitationsDisagree(several)))

  private def occupationNotes(person: Person): Vector[Note] =
    val occupations = person.occupations.map(_.item)
    Vector(
      Option.when(occupations.exists(Occupations.Film.contains))(Note.Films),
      Option.when(occupations.exists(Occupations.Translation.contains))(Note.Translations),
      Option.when(occupations.nonEmpty && occupations.forall(Occupations.Performing.contains))(
        Note.Performer
      )
    ).flatten
