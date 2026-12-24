package ua.org.wikimedia.mediawiki4s.dumps.history

import java.lang.Byte.toUnsignedInt
import java.nio.charset.StandardCharsets.UTF_8
import java.time.format.{DateTimeFormatter, ResolverStyle}
import java.time.{Instant, LocalDateTime, ZoneOffset}

import scala.annotation.tailrec
import scala.util.Try

import ua.org.wikimedia.mediawiki4s.dumps.DumpError
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.title.Namespace
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** Reads one line of an edit history file. The files have no header, so a line is checked against
  * the layout of
  * https://wikitech.wikimedia.org/wiki/Data_Platform/Data_Lake/Edits/MediaWiki_history_dumps: the
  * number of its columns, the wiki in the first, and every value that is used. One that does not
  * read is a [[DumpError.Damaged]] with the file, the row's number and the column, never the value.
  */
private[history] object RowReader:

  /** What a line holds. */
  enum Line:
    case Revision(row: RevisionRow)

    /** A revision of a deleted page, or one deleted with its page. */
    case Deleted

    /** An event of a page or of a user. */
    case Other

  /** Reads the first `length` bytes of `line`, a row without its line end; `number` is the row's in
    * the file `name`.
    */
  def read(line: Array[Byte], length: Int, number: Long, name: PartName): Line =
    val row = Row(line, columnEnds(line, length, number, name), number, name)
    if !row.holds(Column.Wiki, name.database) then
      throw row.damaged(Column.Wiki, "is not the file's wiki")
    else if !row.holds(Column.Entity, RevisionEntity) then Line.Other
    else if row.flag(Column.PageDeleted) || row.flag(Column.DeletedWithPage) then Line.Deleted
    else Line.Revision(revision(row))

  private val ColumnCount = 78

  private val RevisionEntity = "revision"
  private val RevertedTag = "mw-reverted"
  private val HiddenUser = "user"
  private val HiddenSummary = "comment"
  private val ListSeparator = ','

  /** What the name of an imported edit's author has, and no account's or address does. */
  private val ImportMark = '>'

  private val Time =
    DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss.S").withResolverStyle(ResolverStyle.STRICT)

  /** The columns that are used: where each is, counted from 0, and its name in the documentation.
    */
  private enum Column(val index: Int, val title: String):
    case Wiki extends Column(0, "wiki_db")
    case Entity extends Column(2, "event_entity")
    case At extends Column(4, "event_timestamp")
    case Summary extends Column(5, "event_comment")
    case User extends Column(6, "event_user_id")
    case UserText extends Column(9, "event_user_text")
    case Anonymous extends Column(19, "event_user_is_anonymous")
    case Temporary extends Column(20, "event_user_is_temporary")
    case Page extends Column(28, "page_id")
    case Title extends Column(30, "page_title")
    case PageNamespace extends Column(33, "page_namespace")
    case PageDeleted extends Column(36, "page_is_deleted")
    case PageBegun extends Column(38, "page_first_edit_timestamp")
    case Revision extends Column(60, "revision_id")
    case Parent extends Column(61, "revision_parent_id")
    case Hidden extends Column(63, "revision_deleted_parts")
    case Bytes extends Column(65, "revision_text_bytes")
    case Delta extends Column(66, "revision_text_bytes_diff")
    case DeletedWithPage extends Column(70, "revision_is_deleted_by_page_deletion")
    case Tags extends Column(77, "revision_tags")

  private def revision(row: Row): RevisionRow =
    val hidden = row.list(Column.Hidden)
    val userHidden = hidden.contains(HiddenUser)
    val tags = row.list(Column.Tags)
    RevisionRow(
      at = row.required(Column.At, row.time(Column.At)),
      revision = RevisionId(row.required(Column.Revision, row.id(Column.Revision))),
      parent = row.id(Column.Parent).map(RevisionId(_)),
      page = PageId(row.required(Column.Page, row.id(Column.Page))),
      namespace = Namespace(
        row.required(Column.PageNamespace, row.value(Column.PageNamespace, _.toIntOption))
      ),
      title = row.required(Column.Title, row.text(Column.Title)).replace('_', ' '),
      pageBegun = row.time(Column.PageBegun),
      user = if userHidden then None else row.text(Column.UserText).map(actor(row, _)),
      userId = if userHidden then None else row.id(Column.User).map(UserId(_)),
      summary =
        if hidden.contains(HiddenSummary) then None
        else row.text(Column.Summary).map(unescaped),
      bytes = row.number(Column.Bytes),
      delta = row.number(Column.Delta),
      tags = tags,
      reverted = tags.contains(RevertedTag)
    )

  private def actor(row: Row, name: String): UserTarget.Actor =
    if name.contains(ImportMark) then UserTarget.Interwiki(name)
    else if row.flag(Column.Anonymous) then UserTarget.Ip(name)
    else if row.flag(Column.Temporary) then UserTarget.Temp(UserName(name))
    else UserTarget.Name(UserName(name))

  /** A summary with its tabs and line ends. The files do not escape a backslash itself, so any
    * other one is the summary's own.
    */
  private def unescaped(summary: String): String =
    summary.replace("\\t", "\t").replace("\\n", "\n").replace("\\r", "\r")

  /** Where each column ends: at its tab, the last one at the line's end. */
  private def columnEnds(
      line: Array[Byte],
      length: Int,
      number: Long,
      name: PartName
  ): Array[Int] =
    val ends = new Array[Int](ColumnCount)
    @tailrec
    def loop(at: Int, column: Int): Int =
      val end = at == length
      if end || line(at) == '\t' then
        if column < ColumnCount then ends(column) = at
        if end then column + 1 else loop(at + 1, column + 1)
      else loop(at + 1, column)
    val columns = loop(0, 0)
    if columns != ColumnCount then
      throw damaged(name, number, s"$columns columns, not $ColumnCount")
    ends

  private def damaged(name: PartName, number: Long, what: String): DumpError.Damaged =
    DumpError.Damaged(s"${name.fileName}: row $number: $what")

  /** The values of one line, each made only when it is asked for; an empty one is `None`. */
  private final class Row(line: Array[Byte], ends: Array[Int], number: Long, name: PartName):

    /** The damage of a column, named by its number, counted from 0, and its name. */
    def damaged(column: Column, what: String): DumpError.Damaged =
      RowReader.damaged(
        name,
        number,
        s"column ${column.index} (${column.title}) $what"
      )

    /** Whether the value is `text`, which is ASCII; no string is made of it. */
    def holds(column: Column, text: String): Boolean =
      val from = start(column)
      ends(column.index) - from == text.length &&
      text.indices.forall(at => toUnsignedInt(line(from + at)) == text.charAt(at))

    def text(column: Column): Option[String] =
      val from = start(column)
      val length = ends(column.index) - from
      Option.when(length > 0)(String(line, from, length, UTF_8))

    /** The value as `read` reads it; one that it does not is damage. */
    def value[A](column: Column, read: String => Option[A]): Option[A] =
      text(column).map(text => read(text).getOrElse(throw unread(column)))

    def required[A](column: Column, value: Option[A]): A =
      value.getOrElse(throw unread(column))

    def number(column: Column): Option[Long] = value(column, _.toLongOption)

    /** An id, for which 0 stands for none. */
    def id(column: Column): Option[Long] =
      value(column, _.toLongOption.filter(_ >= 0)).filter(_ > 0)

    def time(column: Column): Option[Instant] =
      value(
        column,
        text => Try(LocalDateTime.parse(text, Time).toInstant(ZoneOffset.UTC)).toOption
      )

    /** A flag, which is not set when the file leaves it empty. */
    def flag(column: Column): Boolean = value(column, _.toBooleanOption).contains(true)

    def list(column: Column): Set[String] =
      text(column).fold(Set.empty)(_.split(ListSeparator).toSet)

    private def start(column: Column): Int =
      if column.index == 0 then 0 else ends(column.index - 1) + 1

    private def unread(column: Column) = damaged(column, "does not read as what it should be")
