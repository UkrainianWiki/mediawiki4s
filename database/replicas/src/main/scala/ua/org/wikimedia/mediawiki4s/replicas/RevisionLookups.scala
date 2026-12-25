package ua.org.wikimedia.mediawiki4s.replicas

import java.text.Normalizer
import java.time.Instant

import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.record.RevisionRecord
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** The lookups of revisions. */
private[replicas] object RevisionLookups:

  private val About = "the revisions"

  /** What a revision is read from, in the order of a row: `r` is the revision, `a` its user as the
    * view for revisions shows one, `u` the user's account, `c` the summary and `p` the parent.
    */
  private enum Column(val alias: String, val name: String):
    case Id extends Column("r", "rev_id")
    case Page extends Column("r", "rev_page")
    case ParentId extends Column("r", "rev_parent_id")
    case Timestamp extends Column("r", "rev_timestamp")
    case Minor extends Column("r", "rev_minor_edit")
    case Deleted extends Column("r", "rev_deleted")
    case Length extends Column("r", "rev_len")
    case ActorId extends Column("a", "actor_id")
    case ActorUser extends Column("a", "actor_user")
    case ActorName extends Column("a", "actor_name")
    case Temporary extends Column("u", "user_is_temp")
    case Comment extends Column("c", "comment_text")
    case KnownParent extends Column("p", "rev_id")
    case ParentLength extends Column("p", "rev_len")

  private val Columns = Column.values.toVector.map(_.name)

  private val Selected =
    Column.values.map(column => s"${column.alias}.${column.name}").mkString("SELECT ", ", ", "")
  private val AnyRevision =
    " FROM revision r LEFT JOIN actor_revision a ON a.actor_id = r.rev_actor"

  /** Only this view of the revisions is quick to search by user. */
  private val OfUsers =
    " FROM actor_revision a JOIN revision_userindex r ON r.rev_actor = a.actor_id"
  private val Account = " LEFT JOIN user u ON u.user_id = a.actor_user"
  private val Comment = " JOIN comment_revision c ON c.comment_id = r.rev_comment_id"
  private val Parent = " LEFT JOIN revision p ON p.rev_id = r.rev_parent_id WHERE "

  private val Select = Sql(s"$Selected$AnyRevision$Account LEFT$Comment$Parent")
  private val SelectOfUsers = Sql(s"$Selected$OfUsers$Account LEFT$Comment$Parent")
  private val SelectWithSummary = Sql(s"$Selected$AnyRevision$Account$Comment$Parent")

  private val FirstColumns = Vector("rev_id")
  private val SelectFirst =
    Sql("SELECT (SELECT rev_id FROM revision WHERE rev_page = p.page_id ") ++
      Sql("ORDER BY rev_timestamp, rev_id LIMIT 1) FROM page p WHERE ")

  /** In any case, but with й apart from и, which the server's own rules for texts take as one. */
  private val InSummary =
    " AND LOWER(CONVERT(c.comment_text USING utf8mb4)) COLLATE utf8mb4_bin LIKE LOWER("

  /** The first revisions' ids are asked first and then their rows, a part of `pages` at a time. A
    * merge of histories between the two may have moved a revision: to a page that was not asked,
    * where it is dropped, or to one that was, whose earliest revision then counts.
    */
  def first(wiki: WikiReplica, pages: Seq[PageId]): Map[PageId, Revision] =
    if pages.isEmpty then Map.empty
    else
      wiki.main: session =>
        val asked = pages.toSet
        val found = Vector.newBuilder[Placed]
        WikiReplica.inParts(pages): part =>
          val ids = session
            .all(SelectFirst ++ Sql.in("p.page_id", part.map(_.value)), About): row =>
              LookupRow(row, About, FirstColumns).optional(0)(_.long(_))
            .flatten
          if ids.nonEmpty then
            found ++= session.all(Select ++ Sql.in("r.rev_id", ids), About): row =>
              val read = LookupRow(row, About, Columns)
              Placed(pageOf(read), ofRow(read))
        found
          .result()
          .filter(placed => asked(placed.page))
          .groupMapReduce(_.page)(_.revision)(earlier)

  private final case class Placed(page: PageId, revision: Revision)

  private def earlier(one: Revision, other: Revision): Revision =
    Vector(one, other).minBy(it => (it.record.timestamp, it.record.revId.value))

  def ofPages(
      wiki: WikiReplica,
      pages: Seq[PageId],
      from: Instant,
      until: Instant
  ): Rows[Revision] =
    val period = within(from, until)
    wiki.streamed(pages, About, Columns)(part =>
      Select ++ Sql.in("r.rev_page", part.map(_.value)) ++ Sql(" AND ") ++ period
    )(ofRow)

  /** The names are compared as texts, so an account given in two forms is asked for once, and none
    * of its revisions comes twice.
    */
  def byUsers(
      wiki: WikiReplica,
      users: Seq[UserName | UserTarget.Actor],
      from: Instant,
      until: Instant
  ): Rows[Revision] =
    val period = within(from, until)
    wiki.streamed(users.map(UserTarget.wire(_)), About, Columns)(part =>
      SelectOfUsers ++ Sql.in("a.actor_name", part) ++ Sql(" AND ") ++ period
    )(ofRow)

  /** MediaWiki stores its texts in NFC, so `text` is brought to it. */
  def mentioning(wiki: WikiReplica, text: String, from: Instant, until: Instant): Rows[Revision] =
    require(text.nonEmpty, "a text to look for in summaries cannot be empty")
    val stored = Normalizer.normalize(text, Normalizer.Form.NFC)
    val sql = SelectWithSummary ++ within(from, until) ++ Sql(InSummary) ++
      Sql.value(s"%${Sql.like(stored)}%") ++ Sql(")")
    Rows(step => wiki.main(_.rows(sql, About)(row => step(ofRow(LookupRow(row, About, Columns))))))

  /** The condition that a revision was made at `from` or later and before `until`. The tables'
    * times are whole seconds, so both bounds are rounded up to one.
    */
  private def within(from: Instant, until: Instant): Sql =
    require(!from.isAfter(until), "a period cannot end before it starts")
    Sql("r.rev_timestamp >= ") ++ Sql.value(Times.writeUp(from)) ++
      Sql(" AND r.rev_timestamp < ") ++ Sql.value(Times.writeUp(until))

  private def pageOf(row: LookupRow): PageId = PageId(row.long(Column.Page.ordinal))

  private def ofRow(row: LookupRow): Revision =
    def number(column: Column): Option[Long] = row.optional(column.ordinal)(_.long(_))
    def text(column: Column): Option[String] = row.optional(column.ordinal)(_.text(_))
    val visibility = Hidden.of(row.long(Column.Deleted.ordinal))
    val contributor = Contributors.of(
      number(Column.ActorUser),
      text(Column.ActorName),
      temporary = row.optional(Column.Temporary.ordinal)(_.flag(_)).contains(true),
      hidden = visibility.contributorHidden || row.isNull(Column.ActorId.ordinal)
    )
    val parentId = number(Column.ParentId)
    val record = RevisionRecord(
      revId = RevisionId(row.long(Column.Id.ordinal)),
      pageId = Some(pageOf(row)),
      parentId = parentId.filter(_ != 0).map(RevisionId(_)),
      timestamp = row.time(Column.Timestamp.ordinal),
      contributor = Some(contributor),
      comment = text(Column.Comment),
      minor = Some(row.flag(Column.Minor.ordinal)),
      bytes = number(Column.Length),
      sha1 = None,
      content = None,
      contentModel = None,
      visibility = visibility
    )
    Revision(record, parentOf(parentId, number(Column.KnownParent), number(Column.ParentLength)))

  /** The parent `noted` by the revision, 0 for none, of which `id` and `bytes` are what the replica
    * shows.
    */
  private def parentOf(
      noted: Option[Long],
      id: Option[Long],
      bytes: Option[Long]
  ): Revision.Parent =
    if noted.contains(0L) then Revision.Parent.First
    else
      id.zip(bytes)
        .fold(Revision.Parent.Unreadable)((id, bytes) =>
          Revision.Parent.Known(RevisionId(id), bytes)
        )
