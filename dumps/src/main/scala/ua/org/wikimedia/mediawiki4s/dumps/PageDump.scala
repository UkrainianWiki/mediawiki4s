package ua.org.wikimedia.mediawiki4s.dumps

import java.io.InputStream
import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.Namespace

/** One row of a wiki's `page` table as its database dump has it: the page's id, namespace and title
  * (as the table keeps it, with underscores and without the namespace's prefix), and whether it is
  * a redirect.
  */
final case class PageRow(id: PageId, namespace: Namespace, title: String, redirect: Boolean)

/** The `page` table of the wikis' database dumps, through `dumps`. */
final class PageDump(dumps: DatabaseDumps):

  /** The dumps at [[DatabaseDumps.Root]], through `http`. */
  def this(http: Http) = this(DatabaseDumps(http))

  /** The day of the newest run whose page table is done; `None` for a wiki without one. */
  def latestRun(wiki: String): Option[LocalDate] = dumps.latestRun(wiki, PageDump.Table)

  /** Gives `use` every row of the page table of `wiki`'s run of `run`, and gives their count. */
  def rows(wiki: String, run: LocalDate)(use: PageRow => Unit): Int =
    dumps.rows(wiki, run, PageDump.Table)(values => use(PageDump.row(values)))

object PageDump:

  /** The table's name in the dumps. */
  val Table: String = "page"

  /** The columns read, the first of the table in the schema Wikimedia's dumps are made with now
    * (https://www.mediawiki.org/wiki/Manual:Page_table): `page_id`, `page_namespace`, `page_title`
    * and `page_is_redirect`; the columns after them are not read. An older schema had
    * `page_restrictions` fourth (REL1_38 among them), so a dump made with it fails with
    * [[DumpError.Damaged]] at its first row; reading the columns by the dump's `CREATE TABLE` is a
    * follow-up with the other tables' readers.
    */
  private val Read = 4

  /** Gives `use` every row of a decompressed `page.sql` and gives their count. */
  def read(in: InputStream)(use: PageRow => Unit): Int =
    SqlDump.rows(in, Table)(values => use(row(values)))

  private def damaged(what: String) = DumpError.Damaged(s"$Table table: $what")

  private def row(values: Vector[Option[String]]): PageRow = values.take(Read) match
    case Vector(Some(id), Some(namespace), Some(title), Some(redirect)) =>
      val isRedirect = redirect match
        case "1" => true
        case "0" => false
        case _   => throw damaged("page_is_redirect is neither 0 nor 1")
      try PageRow(PageId(id.toLong), Namespace(namespace.toInt), title, isRedirect)
      catch case _: NumberFormatException => throw damaged("an id or a namespace is not a number")
    case _ =>
      throw damaged(s"a row has ${values.size.toString} values, not page_id to page_is_redirect")
