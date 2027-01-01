package ua.org.wikimedia.mediawiki4s.replicas

import java.time.Instant
import java.util.concurrent.atomic.{AtomicBoolean, AtomicLong}
import javax.sql.DataSource

import scala.concurrent.duration.{DurationLong, FiniteDuration}
import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.dumps.{DumpTable, RowView, TableFields}
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.record.FileSummary
import ua.org.wikimedia.mediawiki4s.title.{CategoryForm, FileName, Namespace, Title}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** The replica of one wiki, from [[Replicas.wiki]].
  *
  * A replica shows what anybody may see: hidden and deleted things are left out or empty. An answer
  * is everything it shows, or the lookup fails with a [[ReplicaError]]; [[Replicas]] says how many
  * lookups run at once and how one is stopped. A host that the tunnel lacks fails as
  * [[ReplicaError.NoPort]] when it is needed.
  */
final class WikiReplica private[replicas] (
    mainHost: Host,
    linksHost: Host,
    address: Host => Address,
    connections: Connections,
    seconds: Option[Long]
):

  /** The selected columns of every row of `table`, from whichever host has it. It reads the whole
    * table, which for a large wiki is many millions of rows; the dumps give the same without a load
    * on the replicas.
    *
    * {{{
    * wiki.read(PageTable)(PageTable.id ++ PageTable.title).take(10).map(_.title)
    * }}}
    *
    * Reading fails as [[ReplicaError.NoTable]] or [[ReplicaError.NoColumn]] before the first row
    * when the server lacks the table or a column, and as [[ReplicaError.Unreadable]] at a value
    * that is not of its column's type.
    */
  def read[T <: DumpTable, N <: Tuple, V <: Tuple](table: T)(
      fields: TableFields[T, N, V]
  ): Rows[fields.Row] =
    val about = s"the ${table.tableName} table"
    val names = fields.columns
    val sql = Sql("SELECT ") ++ Sql.columns(names) ++ Sql(" FROM ") ++
      Sql.columns(Vector(table.tableName))
    val decode = fields.reader(
      table.tableName,
      names,
      (column, _, failure) =>
        failure match
          case error: ReplicaError => error
          case _                   => ReplicaError.Unreadable(about, column)
    )
    Rows: step =>
      on(if Host.LinksTables(table.tableName) then linksHost else mainHost):
        _.rows(sql, about)(row => step(decode(row)))

  /** The pages of `ids`, by id. A page that is not found, a deleted one too, is not in the map. */
  def pages(ids: Seq[PageId]): Map[PageId, Page] = PageLookups.byId(this, ids)

  /** The pages of `titles`, by title as asked. A page that is not found, a deleted one too, is not
    * in the map.
    *
    * A title is looked for as it is, so write it as the wiki does, its first letter's case too; a
    * redirect is found as itself. Its fragment is no part of the question, so two titles that
    * differ in it alone are both in the map, and a title of another wiki is never found.
    */
  def pagesByTitle(titles: Seq[Title]): Map[Title, Page] = PageLookups.byTitle(this, titles)

  /** The accounts of `names`, by name. An account that is not found is not in the map, and one that
    * a block hides is not found. A name is looked for as it is, its first letter's case too.
    *
    * A group whose time is over is left out, as this machine's clock tells, not the server's.
    */
  def accounts(names: Seq[UserName]): Map[UserName, Account] = AccountLookups.byName(this, names)

  /** The accounts of `ids`, by id, as [[accounts]] finds them. */
  def accountsById(ids: Seq[UserId]): Map[UserId, Account] = AccountLookups.byId(this, ids)

  /** The tags of `revisions`, such as `mw-reverted`, by revision. A revision without a tag is not
    * in the map, nor is one that does not exist. The tags that MediaWiki keeps private
    * (`mw-private-…`) are left out.
    *
    * MediaWiki keeps the tags of a deleted revision, so they are given too, unlike anything else of
    * it: a revision in the map may be one that the other lookups do not find.
    */
  def tagsOf(revisions: Seq[RevisionId]): Map[RevisionId, Set[String]] =
    TagLookups.ofRevisions(this, revisions)

  /** The first revision of each of `pages`, by page: the earliest by time, and of several in one
    * second the one with the lowest id. A page that is not found, a deleted one too, is not in the
    * map, nor is one whose first revision is deleted, or moved to another page, between the
    * lookup's two queries. After a merge of histories the first revision may have a higher id than
    * later ones.
    */
  def firstRevisions(pages: Seq[PageId]): Map[PageId, Revision] =
    RevisionLookups.first(this, pages)

  /** The revisions of `pages` made at `from` or later and before `until`. Deleted revisions are not
    * among them.
    *
    * @throws IllegalArgumentException
    *   for `from` after `until`, and for a year that four digits do not hold
    */
  def revisionsOf(pages: Seq[PageId], from: Instant, until: Instant): Rows[Revision] =
    RevisionLookups.ofPages(this, pages, from, until)

  /** The revisions that `users`, accounts, addresses or imported authors, made at `from` or later
    * and before `until`. Neither deleted revisions nor those whose user is hidden are among them.
    *
    * A name is looked for as it is, its first letter's case too, and an IPv6 address as the wiki
    * writes it, in upper case and with every group. A name given twice, also in two forms, is asked
    * for once.
    *
    * @throws IllegalArgumentException
    *   as [[revisionsOf]]
    */
  def revisionsBy(
      users: Seq[UserName | UserTarget.Actor],
      from: Instant,
      until: Instant
  ): Rows[Revision] = RevisionLookups.byUsers(this, users, from, until)

  /** The revisions made at `from` or later and before `until` whose summary holds `text`, in any
    * case. No sign of `text` is a pattern, and it is found inside a word too: look for whole words
    * in what comes. The server folds the case sign by sign: `STRASSE` does not find `straße`, nor
    * do capitals find a word that ends in `ς`. Neither deleted revisions nor hidden summaries are
    * searched.
    *
    * The server reads every revision of the period, since summaries have no index, so ask for
    * months, not for a wiki's whole history: 30 days of `ukwiki`, with 8,308 revisions found, took
    * 3.8 s, the opening of the connection included.
    *
    * @throws IllegalArgumentException
    *   for an empty `text`, and as [[revisionsOf]]
    */
  def revisionsMentioning(text: String, from: Instant, until: Instant): Rows[Revision] =
    RevisionLookups.mentioning(this, text, from, until)

  /** The members of `category`: pages, files and subcategories, each once. The category needs no
    * page of its own; one without members, or that does not exist, has no rows.
    *
    * Its name is looked for as it is, so write it as the wiki does, its first letter's case too. A
    * redirect page that is in the category is a member. A page belongs to the categories that its
    * text, or a template in it, names: one that names a redirect to `category` is not among the
    * members, and asking by a redirect's name is not turned into asking for its target. Neither the
    * members of the subcategories nor deleted pages are given.
    */
  def categoryMembers[A](category: A)(using form: CategoryForm[A]): Rows[Page] =
    MemberLookups.ofCategory(this, form.name(category), None)

  /** The members of `category` in `namespace`, as the other form gives them: its files in
    * `Namespace.File`, its subcategories in `Namespace.Category`.
    */
  def categoryMembers[A](category: A, namespace: Namespace)(using
      form: CategoryForm[A]
  ): Rows[Page] = MemberLookups.ofCategory(this, form.name(category), Some(namespace))

  /** The pages that show `page`, mostly a template, in their text, each once: directly or through
    * another template.
    *
    * The title is looked for as it is, so write it as the wiki does, its first letter's case too.
    * Its fragment is no part of the question, and a title of another wiki has no rows. A redirect
    * page with the template is a row. So is a page that calls the template by the name of a
    * redirect to it, since the wiki notes both names; asking by a redirect's name is not turned
    * into asking for its target. Deleted pages are not given.
    *
    * A widely used template can take many seconds when it is asked for first.
    */
  def embeddedIn(page: Title): Rows[Page] = MemberLookups.withTemplate(this, page, None)

  /** The pages of `namespace` that show `page`, as the other form gives them.
    *
    * The wiki notes a page's namespace beside its links too, and corrects it by an update that runs
    * after a move. Until then a page moved to another namespace is found in neither, while the
    * other form gives it. Should that update fail, this lasts until the wiki notes the page's use
    * of the template anew.
    */
  def embeddedIn(page: Title, namespace: Namespace): Rows[Page] =
    MemberLookups.withTemplate(this, page, Some(namespace))

  /** The pages of every namespace that the project named `project` has rated, each once, with what
    * it says of them and with their Wikidata items: `Chess` for WikiProject Chess of `enwiki`.
    *
    * Only wikis with the extension PageAssessments have such ratings, among them the English
    * Wikipedia; on any other it fails as [[ReplicaError.NoTable]]. The name is looked for as it is,
    * so write it as the wiki does, its letters' case too; a project that is not found has no rows.
    * A project's subprojects are projects of their own. Deleted pages are not given.
    */
  def pagesOfProject(project: String): Rows[AssessedPage] =
    AssessmentLookups.ofProject(this, project)

  /** The first and the latest version of each of `files` and how many there are, by name as asked:
    * who uploaded it, when, the summary, the size, the dimensions, the hash and the type.
    *
    * A name is looked for as it is, so write it as the wiki does, its first letter's case too. A
    * file that is not found, a deleted one too, is not in the map, nor is one of Commons that
    * another wiki only shows: ask Commons for it. `pageId` is `None` for a file without a page.
    *
    * Deleted versions are missing, and nothing tells that there were any: `first` is the earliest
    * version that is left, and `versions` counts those that are left. So of a file that was deleted
    * and uploaded again, `first` is by who uploaded it again, not by who did so originally.
    *
    * `archiveName` is `None` for the file's current version alone. An old version whose archive
    * name the wiki lost has an empty one, as in the API's answer. Of versions made in one second
    * the latest is the current one, and then the one with the highest id.
    *
    * A hidden version counts as any other. Of one whose file is hidden the size, the dimensions and
    * the hash are `None`; a hidden summary is `None`, and a user who is hidden or cannot be read is
    * `Contributor.Hidden`. As in [[Revision]], a version's `visibility` is the wiki's flags alone:
    * a user or a summary for which the replica has no row is `Hidden` or `None` without a flag. And
    * an account that a block hides may still be named, as `Contributor.Named` also when it is a
    * temporary one. Without being hidden, a hash is `None` when the wiki did not note one, and
    * `mime` when it does not know the file's type; `mime` is the file's, the same for each version.
    * A width and a height of 0 are given as they are: a sound has them. `url` is always `None`.
    */
  def uploads(files: Seq[FileName]): Map[FileName, FileSummary] =
    UploadLookups.ofFiles(this, files)

  /** How far the replica is behind the wiki. */
  def lag: FiniteDuration = main(WikiReplica.lagOf)

  /** How far the links tables are behind the wiki. On Commons, whose links are on a host of their
    * own, it may differ from [[lag]].
    */
  def linksLag: FiniteDuration = links(WikiReplica.lagOf)

  /** Connections to the wiki's database for the caller's own SQL, by any library over JDBC. They
    * are set up as the lookups' are: read only, times in UTC, and with the time limit of
    * [[Replicas.within]], after which and half a minute more a silent server ends the connection.
    * For a longer limit of your own in the session, raise the connection's `setNetworkTimeout` too.
    *
    * They do not count toward the lookups' number, and the caller closes each. Two things are the
    * caller's to set: a fetch size, without which the driver holds an answer in memory whole, and
    * `abort` in place of `close` to stop before the end of an answer, since closing the statement
    * reads the rest into memory. A connection that cannot be opened is an `SQLException` with a
    * [[ReplicaError]] as its cause; when it fails because the thread was interrupted,
    * `getConnection` throws an `InterruptedException` in its place and clears the thread's flag.
    *
    * The source's login timeout is 10 s, or less when `setLoginTimeout` says so. It limits the
    * connecting and then each wait for the server until the login is done, not their sum, and
    * neither the look-up of the host's name nor the session's settings after the login.
    *
    * The errors of the caller's own SQL are the driver's, whose messages may hold the SQL, values
    * and the account's name: do not publish them.
    */
  def dataSource: DataSource = connections.dataSource(address(mainHost), seconds)

  /** As [[dataSource]], its errors too, to the host of the wiki's links tables. */
  def linksDataSource: DataSource = connections.dataSource(address(linksHost), seconds)

  /** Runs `f` over a session on the host of most tables. */
  private[replicas] def main[A](f: Session => A): A = on(mainHost)(f)

  /** Runs `f` over a session on the host of the links tables. */
  private[replicas] def links[A](f: Session => A): A = on(linksHost)(f)

  /** The rows of a list's lookup on the host of most tables, over one connection, which is not
    * opened for an empty list. `ask` gives the queries of each part of `values`, which select
    * `columns`, and `about` says in an error what was asked.
    */
  private[replicas] def listed[A, B](values: Seq[A], about: String, columns: Vector[String])(
      ask: Vector[A] => Vector[Sql]
  )(read: LookupRow => B): Vector[B] =
    if values.isEmpty then Vector.empty
    else
      main: session =>
        val found = Vector.newBuilder[B]
        WikiReplica.inParts(values): part =>
          for sql <- ask(part) do
            found ++= session.all(sql, about)(row => read(LookupRow(row, about, columns)))
        found.result()

  /** As [[listed]], but the rows are given as they come, and `ask` gives one query of each part.
    * When the caller stops, the parts left are not asked.
    */
  private[replicas] def streamed[A, B](values: Seq[A], about: String, columns: Vector[String])(
      ask: Vector[A] => Sql
  )(read: LookupRow => B): Rows[B] =
    Rows: step =>
      if values.isEmpty then 0L
      else
        main: session =>
          val going = AtomicBoolean(true)
          val count = AtomicLong()
          WikiReplica.inParts(values): part =>
            if going.get then
              count.addAndGet(session.rows(ask(part), about): row =>
                going.set(step(read(LookupRow(row, about, columns))))
                going.get): Unit
          count.get

  private def on[A](host: Host)(f: Session => A): A = connections.use(address(host), seconds)(f)

  override def toString: String = s"WikiReplica(${mainHost.database})"

private[replicas] object WikiReplica:

  /** How many values of a list go out in one query. */
  val ListSize: Int = 500

  /** Gives `f` the distinct `values`, [[ListSize]] at a time; nothing for none. */
  def inParts[A](values: Seq[A])(f: Vector[A] => Unit): Unit =
    values.distinct.grouped(ListSize).foreach(part => f(part.toVector))

  private val LagAbout = "the replica's lag"
  private val LagColumn = "lag"
  private val LagQuery = Sql(s"SELECT $LagColumn FROM heartbeat_p.heartbeat")
  private val MicrosPerSecond = 1000000L

  /** The greatest lag that the session's server tells, since its table may have several sources. */
  private def lagOf(session: Session): FiniteDuration =
    session
      .all(LagQuery, LagAbout)(duration)
      .maxOption
      .getOrElse(throw ReplicaError.Unreadable(LagAbout, LagColumn))

  private def duration(row: RowView): FiniteDuration =
    try (BigDecimal(row.text(0)) * MicrosPerSecond).toLong.micros
    catch
      case error: ReplicaError => throw error
      case NonFatal(_)         => throw ReplicaError.Unreadable(LagAbout, LagColumn)
