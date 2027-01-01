package ua.org.wikimedia.mediawiki4s.dumps.history

import java.lang.Byte.toUnsignedInt
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Instant, LocalDateTime, ZoneOffset}

import scala.annotation.tailrec
import scala.util.Try

import ua.org.wikimedia.mediawiki4s.dumps.DumpError
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, TitleText}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** Reads one line of an edit history file. The files have no header, so a line is checked against
  * the layout of
  * https://wikitech.wikimedia.org/wiki/Data_Platform/Data_Lake/Edits/MediaWiki_history_dumps: the
  * number of its columns, the wiki in the first, its time, and in a row of the time asked for every
  * value that is used, whose text must be UTF-8. One that does not read is a [[DumpError.Damaged]]
  * with the file, the row's number and the column, never the value.
  */
private[history] object RowReader:

  /** What a line holds. */
  enum Line:
    case Revision(row: RevisionRow)

    /** A revision of a deleted page, or one deleted with its page. `row` reads its values, from the
      * line's own bytes, so only while these are there.
      */
    case Deleted(at: Instant, row: () => DeletedRow)

    /** An event of a page or of a user, which may have no time. */
    case Other(at: Option[Instant])

    /** An event of any kind at a time that is not asked for; no other value of it was read. */
    case Outside(at: Instant)

    /** The time of the event. */
    def time: Option[Instant] = this match
      case Revision(row)  => Some(row.at)
      case Deleted(at, _) => Some(at)
      case Other(at)      => at
      case Outside(at)    => Some(at)

  /** Reads the bytes of `buffer` from `from` to `until`, a row without its line end; `number` is
    * the row's in the file of `part`. A row whose time is not `inside` is not read further.
    */
  def read(buffer: Array[Byte], from: Int, until: Int, number: Long, part: HistoryPart)(
      inside: Instant => Boolean
  ): Line =
    val row = Row(buffer, from, columnEnds(buffer, from, until, number, part), number, part)
    if !row.holds(Column.Wiki, part.name.database) then
      throw row.damaged(Column.Wiki, "is not the file's wiki")
    val time = row.time(Column.At)
    time.filterNot(inside) match
      case Some(at)                                          => Line.Outside(at)
      case None if !row.holds(Column.Entity, RevisionEntity) => Line.Other(time)
      case None => edit(row, row.required(Column.At, time))

  /** The damage of the row `number`, whose time is before that of an earlier row. */
  def early(part: HistoryPart, number: Long): DumpError.Damaged =
    damaged(part, number, Column.At, "is earlier than in a row before it")

  def damaged(part: HistoryPart, number: Long, what: String): DumpError.Damaged =
    DumpError.Damaged(s"${part.path}: row $number: $what")

  /** The damage of a column, named by its number, counted from 0, and its name. */
  private def damaged(
      part: HistoryPart,
      number: Long,
      column: Column,
      what: String
  ): DumpError.Damaged =
    damaged(part, number, s"column ${column.index} (${column.title}) $what")

  private val ColumnCount = 78

  private val RevisionEntity = "revision"
  private val RevertedTag = "mw-reverted"

  /** The words of the column of hidden parts. */
  private val HiddenParts =
    Map("text" -> HiddenPart.Text, "comment" -> HiddenPart.Summary, "user" -> HiddenPart.User)

  private val ListSeparator = ','

  /** What decoding writes in place of bytes that are not UTF-8. */
  private val Replacement = '\uFFFD'

  /** What the name of an imported edit's author has, and no account's or address does. */
  private val ImportMark = '>'

  /** How a time is written, each digit as 0. */
  private val TimeShape = "0000-00-00 00:00:00.0"

  /** The numbers of a time: where in [[TimeShape]] each begins and how many digits it has. */
  private enum TimePart(val at: Int, val length: Int):
    case Year extends TimePart(0, 4)
    case Month extends TimePart(5, 2)
    case Day extends TimePart(8, 2)
    case Hour extends TimePart(11, 2)
    case Minute extends TimePart(14, 2)
    case Second extends TimePart(17, 2)
    case Tenth extends TimePart(20, 1)

  private val NanosInTenth = 100_000_000
  private val Decimal = 10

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
    case TitleThen extends Column(29, "page_title_historical")
    case Title extends Column(30, "page_title")
    case NamespaceThen extends Column(31, "page_namespace_historical")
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

  private def edit(row: Row, at: Instant): Line =
    if row.flag(Column.PageDeleted) || row.flag(Column.DeletedWithPage) then
      Line.Deleted(at, () => deleted(row, at))
    else Line.Revision(revision(row, at))

  private def revision(row: Row, at: Instant): RevisionRow =
    val hidden = hiddenIn(row)
    val tags = row.list(Column.Tags)
    RevisionRow(
      at = at,
      revision = RevisionId(row.required(Column.Revision, row.id(Column.Revision))),
      parent = row.id(Column.Parent).map(RevisionId(_)),
      page = page(row),
      namespace = namespace(row),
      title = title(row),
      pageBegun = row.time(Column.PageBegun),
      user = user(row, hidden),
      userId = userId(row, hidden),
      summary =
        if hidden.contains(HiddenPart.Summary) then None
        else row.text(Column.Summary).map(unescaped),
      bytes = row.number(Column.Bytes),
      delta = row.number(Column.Delta),
      tags = tags,
      reverted = tags.contains(RevertedTag),
      hidden = hidden
    )

  private def deleted(row: Row, at: Instant): DeletedRow =
    val hidden = hiddenIn(row)
    val titled = title(row)
    // The two go together: a namespace of one time with a title of another could be no page's.
    val (inNamespace, named) =
      if titled.nonEmpty then (namespace(row), titled)
      else (namespace(row, Column.NamespaceThen), title(row, Column.TitleThen))
    DeletedRow(
      at = at,
      revision = RevisionId(row.required(Column.Revision, row.id(Column.Revision))),
      parent = row.id(Column.Parent).map(RevisionId(_)),
      page = row.id(Column.Page).map(PageId(_)),
      namespace = inNamespace,
      title = named,
      titleIsOfEditTime = titled.isEmpty && (inNamespace.nonEmpty || named.nonEmpty),
      pageBegun = row.time(Column.PageBegun),
      user = user(row, hidden),
      userId = userId(row, hidden),
      bytes = row.number(Column.Bytes),
      delta = row.number(Column.Delta),
      tags = row.list(Column.Tags),
      hidden = hidden
    )

  private def hiddenIn(row: Row): Set[HiddenPart] =
    row.list(Column.Hidden).map(part => row.required(Column.Hidden, HiddenParts.get(part)))

  private def page(row: Row): PageId = PageId(row.required(Column.Page, row.id(Column.Page)))

  private def namespace(row: Row, column: Column = Column.PageNamespace): Option[Namespace] =
    row.value(column, _.toIntOption).map(Namespace(_))

  private def title(row: Row, column: Column = Column.Title): Option[TitleText] =
    row.text(column).map(TitleText(_))

  private def user(row: Row, hidden: Set[HiddenPart]): Option[UserTarget.Actor] =
    if hidden(HiddenPart.User) then None else row.text(Column.UserText).map(actor(row, _))

  private def userId(row: Row, hidden: Set[HiddenPart]): Option[UserId] =
    if hidden(HiddenPart.User) then None else row.id(Column.User).map(UserId(_))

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
      buffer: Array[Byte],
      from: Int,
      until: Int,
      number: Long,
      part: HistoryPart
  ): Array[Int] =
    val ends = new Array[Int](ColumnCount)
    @tailrec
    def loop(at: Int, column: Int): Int =
      val end = at == until
      if end || buffer(at) == '\t' then
        if column < ColumnCount then ends(column) = at
        if end then column + 1 else loop(at + 1, column + 1)
      else loop(at + 1, column)
    val columns = loop(from, 0)
    if columns != ColumnCount then
      throw damaged(part, number, s"$columns columns, not $ColumnCount")
    ends

  /** The values of one line, each made only when it is asked for; an empty one is `None`. */
  private final class Row(
      buffer: Array[Byte],
      from: Int,
      ends: Array[Int],
      number: Long,
      part: HistoryPart
  ):

    def damaged(column: Column, what: String): DumpError.Damaged =
      RowReader.damaged(part, number, column, what)

    /** Whether the value is `text`, which is ASCII; no string is made of it. */
    def holds(column: Column, text: String): Boolean =
      val first = start(column)
      ends(column.index) - first == text.length &&
      text.indices.forall(at => toUnsignedInt(buffer(first + at)) == text.charAt(at))

    def text(column: Column): Option[String] =
      val first = start(column)
      val length = ends(column.index) - first
      Option.when(length > 0)(decoded(column, first, length))

    /** The bytes as UTF-8; other bytes are damage. `String` puts [[Replacement]] for them without a
      * word, so only a text that has one is decoded again, by a decoder that reports them: the file
      * may have the character itself.
      */
    private def decoded(column: Column, first: Int, length: Int): String =
      val text = String(buffer, first, length, UTF_8)
      if text.indexOf(Replacement) >= 0 &&
        Try(UTF_8.newDecoder().decode(ByteBuffer.wrap(buffer, first, length))).isFailure
      then throw damaged(column, "is not UTF-8")
      text

    /** The value as `read` reads it; one that it does not is damage. */
    def value[A](column: Column, read: String => Option[A]): Option[A] =
      text(column).map(text => read(text).getOrElse(throw unread(column)))

    /** `value`, read from `column`; none is damage, told apart from a column that is empty. */
    def required[A](column: Column, value: Option[A]): A =
      value.getOrElse(
        throw if ends(column.index) == start(column) then damaged(column, "is empty")
        else unread(column)
      )

    def number(column: Column): Option[Long] = value(column, _.toLongOption)

    /** An id, for which 0 stands for none. */
    def id(column: Column): Option[Long] =
      value(column, _.toLongOption.filter(_ >= 0)).filter(_ > 0)

    /** The value as a time, read without making a string of it. */
    def time(column: Column): Option[Instant] =
      val first = start(column)
      val length = ends(column.index) - first
      Option.when(length > 0) {
        if length == TimeShape.length && isTime(first) then
          Try(instant(first)).getOrElse(throw unread(column))
        else throw unread(column)
      }

    private def isTime(first: Int): Boolean =
      TimeShape.indices.forall { at =>
        val byte = buffer(first + at)
        if TimeShape(at) == '0' then '0' <= byte && byte <= '9' else byte == TimeShape(at)
      }

    /** The time whose digits are at `first`; a `DateTimeException` for a day or an hour that there
      * is not.
      */
    private def instant(first: Int): Instant =
      def number(part: TimePart): Int =
        (first + part.at until first + part.at + part.length)
          .foldLeft(0)((value, at) => value * Decimal + buffer(at) - '0')
      LocalDateTime
        .of(
          number(TimePart.Year),
          number(TimePart.Month),
          number(TimePart.Day),
          number(TimePart.Hour),
          number(TimePart.Minute),
          number(TimePart.Second),
          number(TimePart.Tenth) * NanosInTenth
        )
        .toInstant(ZoneOffset.UTC)

    /** A flag, which is not set when the file leaves it empty. */
    def flag(column: Column): Boolean = value(column, _.toBooleanOption).contains(true)

    def list(column: Column): Set[String] =
      text(column).fold(Set.empty)(_.split(ListSeparator).toSet)

    private def start(column: Column): Int =
      if column.index == 0 then from else ends(column.index - 1) + 1

    private def unread(column: Column) = damaged(column, "does not read as what it should be")
