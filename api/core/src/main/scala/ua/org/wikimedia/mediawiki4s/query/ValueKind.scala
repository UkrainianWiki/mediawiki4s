package ua.org.wikimedia.mediawiki4s.query

import ua.org.wikimedia.mediawiki4s.id.*
import ua.org.wikimedia.mediawiki4s.title.*
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** What a field's value is, when it names a thing of the shared model: the name of an id type
  * (`PageId`, `RevisionId`, `UserId`, `GlobalUserId`, `LogId`, `RecentChangeId`, `BlockId`,
  * `AbuseLogId`, `AbuseFilterId`, `FileArchiveId`), `Namespace`, the name of a title type
  * (`PageTitle`, `FileTitle`, `CategoryTitle`, `FileName`, `CategoryName`, `TitleText`), `UserName`
  * (an account's name) or `Actor` (whoever did something, `UserTarget.Actor`), else `None`.
  *
  * A field records it where it is built ([[Fields.Define]], `BindingSupport.optionalBy`), because
  * an opaque id is a `Long` (and a title a `String`) at run time and its type cannot be told
  * afterwards. The names are the ones `id-keys.tsv` and `id-params.tsv` use, so a test can compare
  * the key a binding reads with the kind the table gives that key.
  */
trait ValueKind[A]:
  def name: Option[String]

object ValueKind extends ValueKind.Fallback:

  /** The names of the title types, each a text in an answer. */
  private[mediawiki4s] val TitleNames: Set[String] =
    Set("PageTitle", "FileTitle", "CategoryTitle", "FileName", "CategoryName", "TitleText")

  /** The names of the user types, each a text in an answer. */
  private[mediawiki4s] val UserNames: Set[String] = Set("UserName", "Actor")

  /** The names a kind may have: the id types of the shared model, `Namespace`, the title types and
    * the user types.
    */
  val Names: Set[String] = TitleNames ++ UserNames ++ Set(
    "PageId",
    "RevisionId",
    "UserId",
    "GlobalUserId",
    "LogId",
    "RecentChangeId",
    "BlockId",
    "AbuseLogId",
    "AbuseFilterId",
    "FileArchiveId",
    "Namespace"
  )

  private def named[A](kind: String): ValueKind[A] =
    new ValueKind[A]:
      val name: Option[String] = Some(kind)

  given ValueKind[PageId] = named("PageId")

  given ValueKind[RevisionId] = named("RevisionId")

  given ValueKind[UserId] = named("UserId")

  given ValueKind[GlobalUserId] = named("GlobalUserId")

  given ValueKind[LogId] = named("LogId")

  given ValueKind[RecentChangeId] = named("RecentChangeId")

  given ValueKind[BlockId] = named("BlockId")

  given ValueKind[AbuseLogId] = named("AbuseLogId")

  given ValueKind[AbuseFilterId] = named("AbuseFilterId")

  given ValueKind[FileArchiveId] = named("FileArchiveId")

  given ValueKind[Namespace] = named("Namespace")

  given ValueKind[PageTitle] = named("PageTitle")

  given ValueKind[FileTitle] = named("FileTitle")

  given ValueKind[CategoryTitle] = named("CategoryTitle")

  given ValueKind[FileName] = named("FileName")

  given ValueKind[CategoryName] = named("CategoryName")

  given ValueKind[TitleText] = named("TitleText")

  given ValueKind[UserName] = named("UserName")

  given ValueKind[UserTarget.Actor] = named("Actor")

  /** Every other value: no kind. */
  trait Fallback:
    given other[A]: ValueKind[A] =
      new ValueKind[A]:
        val name: Option[String] = None
