package ua.org.wikimedia.mediawiki4s.bots.metrics.input

/** What a target is set for: a metric, or the pages of a project created and improved in one
  * number, which is a thing of targets alone: nothing counts it and no register can type it.
  */
enum TargetMetric:
  case Counted(metric: Metric)
  case Pages(project: String)

  def id: String = this match
    case Counted(metric) => metric.id
    case Pages(project)  => s"${TargetMetric.PagesName}:$project"

  /** The metrics whose figures, added, are what was reached. */
  def metrics: Set[Metric] = this match
    case Counted(metric) => Set(metric)
    case Pages(project)  => Set(Metric.PagesCreated(project), Metric.PagesImproved(project))

object TargetMetric:

  private[metrics] val PagesName = "pages"

  private val PagesId = s"$PagesName:([a-z][a-z0-9_]*)".r

  /** What an id names, or why it names nothing. */
  def of(id: String): Either[String, TargetMetric] = id match
    case PagesName        => Left(s"$PagesName needs a project, as in $PagesName:wikipedia")
    case PagesId(project) => Right(Pages(project))
    case _ if id.startsWith(s"$PagesName:") => Left(s"not a metric's id: $id")
    case _                                  => Metric.of(id).map(Counted(_))
