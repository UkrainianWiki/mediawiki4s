package ua.org.wikimedia.mediawiki4s.dumps

import java.nio.charset.StandardCharsets.UTF_8

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.dumps.tables.{
  CategoryLinksTable,
  LinkTargetTable,
  PagePropsTable
}
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.Namespace

/** Reads the [[CategoryGraph]] of a run from its tables. */
private[dumps] object CategoryGraphRun:

  private val ItemProperty = "wikibase_item"
  private val HiddenProperty = "hiddencat"

  /** The column by which today's `categorylinks` names a category. A run that lacks it is older,
    * and names the category by its title.
    */
  private val TargetColumn = "cl_target_id"
  private val FromColumn = "cl_from"
  private val TitleColumn = "cl_to"
  private val TypeColumn = "cl_type"

  def apply(run: DumpRun): CategoryGraph =
    val builder = CategoryGraph.Builder(run.wiki, run.date)
    pages(run, builder)
    properties(run, builder)
    memberships(run, builder)
    builder.result()

  private def pages(run: DumpRun, builder: CategoryGraph.Builder): Unit =
    PageIndex.pages(run) { page =>
      if page.namespace == Namespace.Category then builder.category(page.id, page.title)
      else if page.namespace == Namespace.Main && !page.redirect then
        builder.article(page.id, page.title)
    }: Unit

  private def properties(run: DumpRun, builder: CategoryGraph.Builder): Unit =
    import PagePropsTable.*
    run.foreach(PagePropsTable)(page ++ name ++ value) { row =>
      row.name match
        case ItemProperty =>
          ItemId.parse(String(row.value, UTF_8)).foreach(builder.item(row.page, _))
        case HiddenProperty => builder.hidden(row.page)
        case _              => ()
    }: Unit

  private def memberships(run: DumpRun, builder: CategoryGraph.Builder): Unit =
    val withoutTargets = DumpError.NoColumn(CategoryLinksTable.tableName, TargetColumn)
    // The column is missed before the first row, so nothing was told to the builder yet.
    try byTargetId(run, builder)
    catch case missing: DumpError.NoColumn if missing == withoutTargets => byTitle(run, builder)

  private def byTargetId(run: DumpRun, builder: CategoryGraph.Builder): Unit =
    import CategoryLinksTable.*
    // Read at the first membership, so that an older run is never asked for it.
    lazy val categories = categoryTargets(run)
    run.foreach(CategoryLinksTable)(from ++ targetId ++ `type`) { row =>
      if row.`type` != Type.File then
        categories.get(row.targetId.value).foreach(builder.member(row.from, _))
    }: Unit

  /** The titles of the link targets in the category namespace, by the target's id. */
  private def categoryTargets(run: DumpRun): collection.Map[Long, String] =
    import LinkTargetTable.*
    val titles = mutable.LongMap.empty[String]
    run.foreach(LinkTargetTable)(id ++ namespace ++ title) { row =>
      if row.namespace == Namespace.Category then titles.update(row.id.value, row.title)
    }: Unit
    titles

  private def byTitle(run: DumpRun, builder: CategoryGraph.Builder): Unit =
    run.raw(CategoryLinksTable.tableName) { row =>
      val kind = CategoryLinksTable.Type.of(required(row, TypeColumn))
      if kind != CategoryLinksTable.Type.File then
        val from = required(row, FromColumn).toLongOption.getOrElse(unreadable(FromColumn))
        builder.member(PageId(from), required(row, TitleColumn))
    }: Unit

  private def required(row: RawRow, column: String): String =
    row.text(column).getOrElse(unreadable(column))

  private def unreadable(column: String): Nothing =
    throw DumpError.Damaged(
      s"${CategoryLinksTable.tableName}: a value of the column $column does not read"
    )
