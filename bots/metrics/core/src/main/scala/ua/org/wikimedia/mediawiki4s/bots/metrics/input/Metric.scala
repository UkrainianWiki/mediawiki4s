package ua.org.wikimedia.mediawiki4s.bots.metrics.input

/** A metric the report counts or a register types, named by its [[id]]. Pages are counted for each
  * project of their own (`pages_created:wikipedia`).
  */
enum Metric:
  case Participants, Editors, NewEditors, ReturningEditors, NonEditors, Files, Objects,
    ObjectsFirst,
    Organisers, Partnerships

  /** The edits with a hashtag, shown for their activity and never added up. */
  case Edits

  /** Those of the edits with a hashtag that added a source to an article that was there before, and
    * how many new sources they added; shown for their activity and never added up.
    */
  case EditsWithSources, SourcesAdded
  case PagesCreated(project: String)
  case PagesImproved(project: String)

  /** The pages of a Wikisource validated, shown for their activity and never added up. */
  case PagesValidated(project: String)

  /** A metric of the register's own, shown for its activity and never added up. */
  case Other(name: String)

  def id: String = this match
    case Participants            => "participants"
    case Editors                 => "editors"
    case NewEditors              => "new_editors"
    case ReturningEditors        => "returning_editors"
    case NonEditors              => "non_editors"
    case Files                   => "files"
    case Objects                 => "objects"
    case ObjectsFirst            => "objects_first"
    case Organisers              => "organisers"
    case Partnerships            => "partnerships"
    case Edits                   => "edits"
    case EditsWithSources        => "edits_with_sources"
    case SourcesAdded            => "sources_added"
    case PagesCreated(project)   => s"${Metric.PagesCreatedName}:$project"
    case PagesImproved(project)  => s"${Metric.PagesImprovedName}:$project"
    case PagesValidated(project) => s"${Metric.PagesValidatedName}:$project"
    case Other(name)             => name

  /** Whether a register may type a value for it: not for a sum of other metrics, nor for the edits
    * and their sources, which only a hashtag gives, nor for the pages validated, which only a
    * `proofread` row does.
    */
  def mayBeTyped: Boolean = this match
    case Participants | ReturningEditors | Edits | EditsWithSources | SourcesAdded |
        PagesValidated(_) =>
      false
    case _ => true

object Metric:

  private val OfPeople =
    Vector(
      Participants,
      Editors,
      NewEditors,
      ReturningEditors,
      NonEditors,
      Organisers,
      Partnerships
    )

  private val OfFiles = Vector(Files, Objects, ObjectsFirst, Edits, EditsWithSources, SourcesAdded)

  /** The metrics as a reader looks for them: people, pages, files, edits, then those of a
    * register's own.
    */
  def inOrder(metrics: Set[Metric]): Vector[Metric] =
    val byId = metrics.toVector.sortBy(_.id)
    OfPeople.filter(metrics) ++
      byId.collect { case created: PagesCreated => created } ++
      byId.collect { case improved: PagesImproved => improved } ++
      byId.collect { case validated: PagesValidated => validated } ++
      OfFiles.filter(metrics) ++
      byId.collect { case other: Other => other }

  private val PagesCreatedName = "pages_created"
  private val PagesImprovedName = "pages_improved"
  private[metrics] val PagesValidatedName = "pages_validated"

  /** A name, then for pages a colon and the project. */
  private val Id = "([a-z][a-z0-9_]*)(?::([a-z][a-z0-9_]*))?".r

  private val OfOneName: Map[String, Metric] = Vector(
    Participants,
    Editors,
    NewEditors,
    ReturningEditors,
    NonEditors,
    Files,
    Objects,
    ObjectsFirst,
    Organisers,
    Partnerships,
    Edits,
    EditsWithSources,
    SourcesAdded
  ).map(metric => metric.id -> metric).toMap

  private val OfProject: Map[String, String => Metric] =
    Map(
      PagesCreatedName -> PagesCreated.apply,
      PagesImprovedName -> PagesImproved.apply,
      PagesValidatedName -> PagesValidated.apply
    )

  /** Whether `id` is the bot's name of a metric of pages, without the project it needs. */
  def lacksProject(id: String): Boolean = OfProject.contains(id)

  /** The metric an id names, or why it names none. A name that is not known here is [[Other]]. */
  def of(id: String): Either[String, Metric] = id match
    case Id(name, project) =>
      (OfProject.get(name), Option(project)) match
        case (Some(pages), Some(of)) => Right(pages(of))
        case (Some(_), None)         => Left(s"$name needs a project, as in $name:wikipedia")
        case (None, Some(_))         => Left(s"$name takes no project")
        case (None, None)            => Right(OfOneName.getOrElse(name, Other(name)))
    case _ => Left(s"not a metric's id: $id")
