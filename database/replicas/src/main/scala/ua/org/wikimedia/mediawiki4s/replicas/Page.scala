package ua.org.wikimedia.mediawiki4s.replicas

import ua.org.wikimedia.mediawiki4s.dumps.RowView
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.record.PageRecord
import ua.org.wikimedia.mediawiki4s.title.{Namespace, Title, TitleText}

/** A page as it is now.
  *
  * @param length
  *   of its text, in bytes
  * @param latest
  *   its latest revision
  */
final case class Page(
    id: PageId,
    title: Title,
    redirect: Boolean,
    length: Long,
    latest: RevisionId
):

  /** The page as every source of the library gives one. A latest revision of 0, which the wiki
    * writes for none, is `None` there.
    */
  def toRecord: PageRecord = PageRecord(
    pageId = id,
    title = title,
    redirect = Some(redirect),
    latestRevId = Option.when(latest.value != 0)(latest),
    length = Some(length)
  )

object Page:

  /** What [[of]] reads, in the order of a row. */
  private enum Column(val name: String):
    case Id extends Column("page_id")
    case Namespace extends Column("page_namespace")
    case Title extends Column("page_title")
    case Redirect extends Column("page_is_redirect")
    case Length extends Column("page_len")
    case Latest extends Column("page_latest")

  /** The columns of the `page` table that a page is read from. */
  private[replicas] val Columns: Vector[String] = Column.values.toVector.map(_.name)

  /** The page whose [[Columns]] start at the column `from` of `row`. */
  private[replicas] def of(row: RowView, from: Int): Page =
    def number(column: Column): Long = row.long(from + column.ordinal)
    val text = TitleText(row.text(from + Column.Title.ordinal))
    Page(
      PageId(number(Column.Id)),
      Title(Namespace(number(Column.Namespace).toInt), text),
      number(Column.Redirect) != 0,
      number(Column.Length),
      RevisionId(number(Column.Latest))
    )
