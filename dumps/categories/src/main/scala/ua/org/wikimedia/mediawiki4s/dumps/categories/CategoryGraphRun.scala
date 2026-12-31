package ua.org.wikimedia.mediawiki4s.dumps.categories

import java.nio.charset.StandardCharsets.UTF_8

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.dumps.tables.{
  CategoryLinksTable,
  LinkTargetTable,
  PagePropsTable
}
import ua.org.wikimedia.mediawiki4s.dumps.{DumpError, DumpRun, PageIndex, RawRow}
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.{CategoryName, Namespace}

/** Reads the [[CategoryGraph]] of a run from its tables. */
private[dumps] object CategoryGraphRun:

  private val ItemProperty = "wikibase_item"
  private val HiddenProperty = "hiddencat"

  /** The columns of `categorylinks` read by name: `cl_to`, the parent's title, is in the older form
    * and in the schema's migration, `cl_target_id`, its link target's id, in the migration and in
    * today's form.
    */
  private val TitleColumn = "cl_to"
  private val TargetColumn = "cl_target_id"
  private val FromColumn = "cl_from"
  private val TypeColumn = "cl_type"

  def apply(run: DumpRun): CategoryGraph =
    val builder = CategoryGraph.Builder(run.wiki, run.date)
    pages(run, builder)
    properties(run, builder)
    memberships(run)(builder.member)
    builder.result()

  private def pages(run: DumpRun, builder: CategoryGraph.Builder): Unit =
    PageIndex.pages(run) { page =>
      if page.namespace == Namespace.Category then
        builder.category(page.id, CategoryName(page.title.value))
      else if page.namespace == Namespace.Main && !page.redirect then
        builder.article(page.id, page.title.inMain)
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

  /** Gives `use` each page that is no file, with each category that it is in. */
  def memberships(run: DumpRun)(use: (PageId, CategoryName) => Unit): Unit =
    if run.columns(CategoryLinksTable.tableName).contains(TitleColumn) then byTitle(run, use)
    else byTargetId(run, use)

  private def byTargetId(run: DumpRun, use: (PageId, CategoryName) => Unit): Unit =
    import CategoryLinksTable.*
    // Read at the first membership, so that an older run is never asked for it.
    lazy val categories = categoryTargets(run)
    run.foreach(CategoryLinksTable)(from ++ targetId ++ `type`) { row =>
      if row.`type` != Type.File then categories.get(row.targetId.value).foreach(use(row.from, _))
    }: Unit

  /** The categories that are link targets, by the target's id. */
  private def categoryTargets(run: DumpRun): collection.Map[Long, CategoryName] =
    import LinkTargetTable.*
    val names = mutable.LongMap.empty[CategoryName]
    run.foreach(LinkTargetTable)(id ++ namespace ++ title) { row =>
      if row.namespace == Namespace.Category then
        names.update(row.id.value, CategoryName(row.title.value))
    }: Unit
    names

  /** By the parent's title, and by its target's id where the title is empty. */
  private def byTitle(run: DumpRun, use: (PageId, CategoryName) => Unit): Unit =
    // Read at the first membership without a title: a run whose titles are all there needs none.
    lazy val categories = categoryTargets(run)
    run.raw(CategoryLinksTable.tableName) { row =>
      val kind = CategoryLinksTable.Type.of(required(row, TypeColumn))
      if kind != CategoryLinksTable.Type.File then
        val from = PageId(whole(required(row, FromColumn), FromColumn))
        val title = required(row, TitleColumn)
        if title.nonEmpty then use(from, CategoryName(title))
        else targetOf(row).flatMap(categories.get).foreach(use(from, _))
    }: Unit

  /** The link target of a membership, when the table has the column and the row a value in it. */
  private def targetOf(row: RawRow): Option[Long] =
    if row.columns.contains(TargetColumn) then row.text(TargetColumn).map(whole(_, TargetColumn))
    else None

  private def required(row: RawRow, column: String): String =
    row.text(column).getOrElse(unreadable(column))

  private def whole(value: String, column: String): Long =
    value.toLongOption.getOrElse(unreadable(column))

  private def unreadable(column: String): Nothing =
    throw DumpError.Damaged(
      s"${CategoryLinksTable.tableName}: a value of the column $column does not read"
    )
