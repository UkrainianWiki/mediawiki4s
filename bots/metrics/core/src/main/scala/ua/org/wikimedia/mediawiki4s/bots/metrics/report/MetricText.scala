package ua.org.wikimedia.mediawiki4s.bots.metrics.report

import ua.org.wikimedia.mediawiki4s.bots.Messages
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Metric, TargetMetric}

/** What the report calls a metric. */
private[metrics] object MetricText:

  private val ProjectKey = "metrics-project-"

  /** What a target is set for. */
  def of(metric: TargetMetric, labels: Messages): String = metric match
    case TargetMetric.Counted(counted) => of(counted, labels)
    case TargetMetric.Pages(project)   => labels(Label.PagesTogether, named(project, labels))

  private def named(project: String, labels: Messages): String =
    Label.values.find(_.key == s"$ProjectKey$project").fold(project)(labels(_))

  /** The name in the language of `labels`; a measure of the register's own has its own. */
  def of(metric: Metric, labels: Messages): String =
    metric match
      case Metric.Participants            => labels(Label.Participants)
      case Metric.Editors                 => labels(Label.Editors)
      case Metric.NewEditors              => labels(Label.NewEditors)
      case Metric.ReturningEditors        => labels(Label.ReturningEditors)
      case Metric.NonEditors              => labels(Label.NonEditors)
      case Metric.Files                   => labels(Label.Files)
      case Metric.Objects                 => labels(Label.Objects)
      case Metric.ObjectsFirst            => labels(Label.ObjectsFirst)
      case Metric.Organisers              => labels(Label.Organisers)
      case Metric.Partnerships            => labels(Label.Partnerships)
      case Metric.Edits                   => labels(Label.HashtagEdits)
      case Metric.EditsWithSources        => labels(Label.EditsWithSources)
      case Metric.SourcesAdded            => labels(Label.SourcesAdded)
      case Metric.PagesCreated(project)   => labels(Label.PagesCreated, named(project, labels))
      case Metric.PagesImproved(project)  => labels(Label.PagesImproved, named(project, labels))
      case Metric.PagesValidated(project) => labels(Label.PagesValidated, named(project, labels))
      case Metric.Other(id)               => id
