package ua.org.wikimedia.mediawiki4s.dumps

import java.io.InputStream
import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.Namespace

/** One row of a wiki's `redirect` table as its database dump has it: the redirect's page id, the
  * namespace and title it names (the title as the table keeps it, with underscores and without the
  * namespace's prefix), and its interwiki prefix and fragment, `None` when the table holds none or
  * an empty one.
  */
final case class RedirectRow(
    from: PageId,
    namespace: Namespace,
    title: String,
    interwiki: Option[String],
    fragment: Option[String]
)

/** The `redirect` table of the wikis' database dumps, through `dumps`. */
final class RedirectDump(dumps: DatabaseDumps):

  /** The dumps at [[DatabaseDumps.Root]], through `http`. */
  def this(http: Http) = this(DatabaseDumps(http))

  /** The day of the newest run whose redirect table is done; `None` for a wiki without one. */
  def latestRun(wiki: String): Option[LocalDate] = dumps.latestRun(wiki, RedirectDump.Table)

  /** Gives `use` every row of the redirect table of `wiki`'s run of `run`, and gives their count.
    */
  def rows(wiki: String, run: LocalDate)(use: RedirectRow => Unit): Int =
    dumps.rows(wiki, run, RedirectDump.Table)(values => use(RedirectDump.row(values)))

object RedirectDump:

  /** The table's name in the dumps. */
  val Table: String = "redirect"

  /** Gives `use` every row of a decompressed `redirect.sql` and gives their count. */
  def read(in: InputStream)(use: RedirectRow => Unit): Int =
    SqlDump.rows(in, Table)(values => use(row(values)))

  private def damaged(what: String) = DumpError.Damaged(s"$Table table: $what")

  /** The row of the table's five values: `rd_from`, `rd_namespace`, `rd_title`, `rd_interwiki` and
    * `rd_fragment`.
    */
  private def row(values: Vector[Option[String]]): RedirectRow = values match
    case Vector(Some(from), Some(namespace), Some(title), interwiki, fragment) =>
      try
        RedirectRow(
          PageId(from.toLong),
          Namespace(namespace.toInt),
          title,
          interwiki.filter(_.nonEmpty),
          fragment.filter(_.nonEmpty)
        )
      catch case _: NumberFormatException => throw damaged("an id or a namespace is not a number")
    case _ => throw damaged(s"a row has ${values.size.toString} values, not the five of rd_*")
