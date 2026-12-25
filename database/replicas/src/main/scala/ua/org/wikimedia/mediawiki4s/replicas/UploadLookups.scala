package ua.org.wikimedia.mediawiki4s.replicas

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.record.{FileSummary, FileVersionRecord, Sha1}
import ua.org.wikimedia.mediawiki4s.title.{FileName, Namespace, Title, TitleText}

/** The lookup of files' uploads. */
private[replicas] object UploadLookups:

  private val About = "the uploads"

  /** What a version is read from, in the order of a row: `f` is the file, `p` its page, `t` its
    * type, `v` the version, `a` who uploaded it, `u` the user's account and `c` the summary.
    */
  private enum Column(val alias: String, val name: String):
    case FileName extends Column("f", "file_name")
    case FileId extends Column("f", "file_id")
    case Page extends Column("p", "page_id")
    case MajorMime extends Column("t", "ft_major_mime")
    case MinorMime extends Column("t", "ft_minor_mime")
    case Id extends Column("v", "fr_id")
    case Timestamp extends Column("v", "fr_timestamp")
    case Deleted extends Column("v", "fr_deleted")
    case Size extends Column("v", "fr_size")
    case Width extends Column("v", "fr_width")
    case Height extends Column("v", "fr_height")
    case Hash extends Column("v", "fr_sha1")
    case ArchiveName extends Column("v", "fr_archive_name")
    case ActorId extends Column("a", "actor_id")
    case ActorUser extends Column("a", "actor_user")
    case ActorName extends Column("a", "actor_name")
    case Temporary extends Column("u", "user_is_temp")
    case Comment extends Column("c", "comment_text")
    case Latest extends Column("f", "file_latest")

  private val Columns = Column.values.toVector.map(_.name)

  private val Selected =
    Column.values.map(column => s"${column.alias}.${column.name}").mkString("SELECT ", ", ", "")

  /** The view shows neither the user nor the summary of a version that hides them. */
  private val Select = Sql(
    s"$Selected FROM file f JOIN filerevision v ON v.fr_file = f.file_id" +
      " LEFT JOIN filetypes t ON t.ft_id = f.file_type" +
      " LEFT JOIN actor a ON a.actor_id = v.fr_actor" +
      " LEFT JOIN user u ON u.user_id = a.actor_user" +
      " LEFT JOIN comment c ON c.comment_id = v.fr_description_id" +
      s" LEFT JOIN page p ON p.page_namespace = ${Namespace.File.value}" +
      " AND p.page_title = f.file_name WHERE "
  )
  private val NotDeleted = Sql(" AND f.file_deleted = 0")

  /** A row: one version, with what the row says of its file. */
  private final case class Upload(
      name: FileName,
      fileId: Long,
      pageId: Option[PageId],
      id: Long,
      version: FileVersionRecord
  )

  def ofFiles(wiki: WikiReplica, files: Seq[FileName]): Map[FileName, FileSummary] =
    wiki
      .listed(files, About, Columns)(part =>
        Vector(Select ++ Sql.in("f.file_name", part.map(stored)) ++ NotDeleted)
      )(ofRow)
      .groupBy(_.name)
      .flatMap((name, uploads) => summary(uploads).map(name -> _))

  /** `name` as the tables hold it. */
  private def stored(name: FileName): String = Sql.title(TitleText(name.value))

  /** The file of `uploads`, which are all its versions. Those of one second are told apart by their
    * places in the list, which is to have the latest first.
    */
  private def summary(uploads: Vector[Upload]): Option[FileSummary] =
    val latestFirst = uploads.sortBy(upload => (upload.version.timestamp, upload.id)).reverse
    for
      upload <- latestFirst.headOption
      file <- FileSummary
        .fromVersions(upload.version.file, latestFirst.map(_.version), upload.pageId)
    yield file.copy(fileId = Some(upload.fileId))

  private def ofRow(row: LookupRow): Upload =
    val name = FileName(row.text(Column.FileName.ordinal))
    Upload(
      name,
      row.long(Column.FileId.ordinal),
      row.optional(Column.Page.ordinal)(_.long(_)).map(PageId(_)),
      row.long(Column.Id.ordinal),
      versionOf(name, row)
    )

  /** One version. The current one is that which the file's row names, and it alone is without an
    * archive name: an old version may have an empty one, which the wiki lost, sometimes with the
    * version's file.
    */
  private def versionOf(name: FileName, row: LookupRow): FileVersionRecord =
    def text(column: Column): Option[String] = row.optional(column.ordinal)(_.text(_))
    def noted(column: Column): Option[String] = text(column).filter(_.nonEmpty)
    val current = row.long(Column.Id.ordinal) == row.long(Column.Latest.ordinal)
    val visibility = Hidden.of(row.long(Column.Deleted.ordinal))
    // The view gives these of a version whose file is hidden too.
    def shown[A](value: => Option[A]): Option[A] =
      Option.when(!visibility.contentHidden)(value).flatten
    def pixels(column: Column): Option[Int] =
      shown(Some(row.parsed(column.ordinal)(_.toIntOption)))
    val contributor = Contributors.of(
      row.optional(Column.ActorUser.ordinal)(_.long(_)),
      text(Column.ActorName),
      temporary = row.optional(Column.Temporary.ordinal)(_.flag(_)).contains(true),
      hidden = visibility.contributorHidden || row.isNull(Column.ActorId.ordinal)
    )
    FileVersionRecord(
      file = Title(Namespace.File, TitleText(name.value)),
      timestamp = Some(row.time(Column.Timestamp.ordinal)),
      contributor = Some(contributor),
      comment = text(Column.Comment).filterNot(_ => visibility.commentHidden),
      bytes = shown(Some(row.long(Column.Size.ordinal))),
      width = pixels(Column.Width),
      height = pixels(Column.Height),
      sha1 = shown(noted(Column.Hash).map(_ => row.parsed(Column.Hash.ordinal)(Sha1.fromBase36))),
      mime = text(Column.MajorMime)
        .zip(text(Column.MinorMime))
        .map((major, minor) => s"$major/$minor"),
      url = None,
      archiveName = Option.when(!current)(row.text(Column.ArchiveName.ordinal)),
      visibility = visibility
    )
