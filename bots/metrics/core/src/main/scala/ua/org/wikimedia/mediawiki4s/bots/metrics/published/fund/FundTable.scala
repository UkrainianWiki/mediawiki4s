package ua.org.wikimedia.mediawiki4s.bots.metrics.published.fund

import ua.org.wikimedia.mediawiki4s.bots.metrics.input.Metric
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.Part

/** The tables of a [[FundReport]]: `place` as a person is told of one, `names` the column that
  * names its rows, by which it is found, and the `columns` of its figures.
  */
private[published] enum FundTable(
    val place: String,
    val names: String,
    val columns: Vector[FundColumn]
):
  case People
      extends FundTable(
        "Participants, editors, organizers",
        "wikimedia metrics",
        Vector(FundColumn.Target, FundColumn.Result)
      )
  case Projects
      extends FundTable(
        "Contributions to Wikimedia Projects",
        "wikimedia project",
        Vector(
          FundColumn.TargetCreated,
          FundColumn.TargetImproved,
          FundColumn.ResultCreated,
          FundColumn.ResultImproved
        )
      )
  case Others
      extends FundTable(
        "Other Metrics",
        "other metrics",
        Vector(FundColumn.Target, FundColumn.Result)
      )

  /** What the bot calls the figures of the row `name` in `column`, `None` for what it does not
    * count.
    */
  def metric(name: String, column: FundColumn): Option[Metric] = this match
    case People   => FundTable.OfPeople.get(name)
    case Projects => FundTable.ProjectOf.get(name).map(column.ofPages)
    case Others   => FundTable.OfOthers.get(name)

  /** Whether the row `name` is one of the form, though the bot does not count its figures. */
  def isNotCounted(name: String): Boolean = this == People && name == FundTable.NewOrganisers

private[published] object FundTable:

  private val OfPeople: Map[String, Metric] = Map(
    "number of all participants" -> Metric.Participants,
    "number of all editors" -> Metric.Editors,
    "number of new editors" -> Metric.NewEditors,
    "number of retained editors" -> Metric.ReturningEditors,
    "number of all organizers" -> Metric.Organisers
  )

  private val NewOrganisers = "number of new organizers"

  private val OfOthers: Map[String, Metric] = Map("partnerships" -> Metric.Partnerships)

  val Commons: String = "commons"

  /** The projects as metrics name them. */
  private[published] val ProjectOf: Map[String, String] = Map(
    "wikipedia" -> "wikipedia",
    "wikimedia commons" -> Commons,
    "wikidata" -> "wikidata",
    "wiktionary" -> "wiktionary",
    "wikisource" -> "wikisource",
    "wikimedia incubator" -> "incubator",
    "translatewiki" -> "translatewiki",
    "mediawiki" -> "mediawiki",
    "wikiquote" -> "wikiquote",
    "wikivoyage" -> "wikivoyage",
    "wikibooks" -> "wikibooks",
    "wikiversity" -> "wikiversity",
    "wikinews" -> "wikinews",
    "wikispecies" -> "species",
    "wikifunctions or abstract wikipedia" -> "wikifunctions"
  )

/** A column of figures. `isExactly` is its name, and `mayBe` any name that could mean it too. */
private[published] enum FundColumn(
    val part: Part,
    val title: String,
    exactly: String,
    like: String
):
  case Target extends FundColumn(Part.Target, "Target", "targets?", """targets?\b.*""")
  case Result extends FundColumn(Part.Result, "Results", "results?", """results?\b.*""")
  case TargetCreated
      extends FundColumn(
        Part.Target,
        "Target - Number of created pages",
        "targets? ?[-–—:] ?number of created pages",
        """targets?\b.*\bcreated\b.*"""
      )
  case TargetImproved
      extends FundColumn(
        Part.Target,
        "Target - Number of improved pages",
        "targets? ?[-–—:] ?number of improved pages",
        """targets?\b.*\bimproved\b.*"""
      )
  case ResultCreated
      extends FundColumn(
        Part.Result,
        "Result - Number of created pages",
        "results? ?[-–—:] ?number of created pages",
        """results?\b.*\bcreated\b.*"""
      )
  case ResultImproved
      extends FundColumn(
        Part.Result,
        "Result - Number of improved pages",
        "results? ?[-–—:] ?number of improved pages",
        """results?\b.*\bimproved\b.*"""
      )

  def isExactly(heading: String): Boolean = heading.matches(exactly)
  def mayBe(heading: String): Boolean = heading.matches(like)

  /** The pages of `project` that are created or improved; Commons' new pages are its files. */
  def ofPages(project: String): Metric = this match
    case TargetImproved | ResultImproved   => Metric.PagesImproved(project)
    case _ if project == FundTable.Commons => Metric.Files
    case _                                 => Metric.PagesCreated(project)
