package ua.org.wikimedia.mediawiki4s.replicas

/** The lookup of the pages that a project has rated, in the tables of the extension
  * PageAssessments. A page has one rating by a project and one item, so none comes twice.
  */
private[replicas] object AssessmentLookups:

  private val About = "the ratings of the project's pages"

  /** What is read after the page's own columns, in the order of a row. */
  private enum Column(val name: String):
    case Quality extends Column("pa_class")
    case Importance extends Column("pa_importance")
    case Item extends Column("pp_value")

    def index: Int = Page.Columns.size + ordinal

  private val Columns = Page.Columns ++ Column.values.map(_.name)

  /** From the project's one row, so that the server goes on by the index of its pages. */
  private val Select = Sql("SELECT ") ++ Sql.columns(Columns) ++ Sql(
    " FROM page_assessments_projects j" +
      " JOIN page_assessments a ON a.pa_project_id = j.pap_project_id" +
      " JOIN page p ON p.page_id = a.pa_page_id" +
      " LEFT JOIN page_props i ON i.pp_page = p.page_id AND i.pp_propname = 'wikibase_item'" +
      " WHERE j.pap_project_title = "
  )

  def ofProject(wiki: WikiReplica, project: String): Rows[AssessedPage] =
    val sql = Select ++ Sql.value(project)
    Rows(step => wiki.main(_.rows(sql, About)(row => step(of(LookupRow(row, About, Columns))))))

  private def of(row: LookupRow): AssessedPage =
    def text(column: Column): Option[String] = row.optional(column.index)(_.text(_))
    AssessedPage(Page.of(row, 0), text(Column.Quality), text(Column.Importance), text(Column.Item))
