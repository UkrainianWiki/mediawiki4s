package ua.org.wikimedia.mediawiki4s.replicas

import ua.org.wikimedia.mediawiki4s.record.*

import Field.equal

/** A revision with the change in bytes, as the lists of a user's edits tell it. */
final case class UserEdit(record: RevisionRecord, delta: Option[Long])

/** The fields by which the lookups' answers are compared with the API's. What is not here one of
  * the two does not tell, and each list says what that is.
  */
object ComparedFields:

  /** How many edits an account may make between the replica's answer and the API's. */
  val EditsBetween: Long = 100

  /** Left out: `redirectTarget`, which neither tells, and `contentModel` and `touched`, which the
    * lookups do not read.
    */
  val Pages: Vector[Field[PageRecord]] = Vector(
    equal("page")(_.pageId),
    equal("title")(_.title),
    equal("redirect")(_.redirect),
    equal("latest")(_.latestRevId),
    equal("length")(_.length)
  )

  /** A category's members. Left out beside what [[Pages]] leaves out: `redirect`, the latest
    * revision and the length, which `list=categorymembers` does not tell.
    */
  val Members: Vector[Field[PageRecord]] = Pages.filter(field => Set("page", "title")(field.name))

  /** The pages with a template: `list=embeddedin` also tells a redirect. */
  val Embedding: Vector[Field[PageRecord]] =
    Pages.filter(field => Set("page", "title", "redirect")(field.name))

  /** Left out: the global id, which neither tells. */
  val Accounts: Vector[Field[Account]] = Vector(
    equal("name")(_.name),
    equal("registered")(_.registered),
    // The API is asked after the replica, and somebody may be editing.
    Field(
      "editCount",
      (replica, api) =>
        replica.editCount == api.editCount ||
          replica.editCount
            .zip(api.editCount)
            .exists((before, after) => before <= after && after - before <= EditsBetween)
    ),
    equal("temporary")(_.temporary),
    equal("groups")(_.groups)
  )

  val Tags: Vector[Field[Set[String]]] = Vector(equal("tags")(identity))

  /** What both ways of listing revisions tell. */
  private val AnyRevision: Vector[Field[RevisionRecord]] = Vector(
    equal("revision")(_.revId),
    equal("page")(_.pageId),
    equal("parent")(_.parentId),
    equal("timestamp")(_.timestamp),
    Field("contributor", sameContributor),
    equal("comment")(_.comment),
    equal("minor")(_.minor),
    Field("bytes", sameLength),
    equal("commentHidden")(_.visibility.commentHidden),
    equal("contributorHidden")(_.visibility.contributorHidden)
  )

  /** Left out: `sha1`, `content` and `contentModel`, which the lookups do not read. */
  val Revisions: Vector[Field[RevisionRecord]] =
    AnyRevision :+ equal("contentHidden")(_.visibility.contentHidden)

  /** A user's edits. Left out beside what [[Revisions]] leaves out: `contentHidden`, which
    * `list=usercontribs` tells and its binding does not read. Nor does the list tell a temporary
    * account from another, so an account is compared by its id and name.
    */
  val Edits: Vector[Field[UserEdit]] =
    AnyRevision
      .filterNot(_.name == "contributor")
      .map(field =>
        Field[UserEdit](field.name, (replica, api) => field.same(replica.record, api.record))
      ) ++ Vector(
      equal[UserEdit, Option[Contributor]]("contributor")(_.record.contributor.map(asNamed)),
      // Where the parent is deleted or not noted, the API gives the whole length as the change.
      Field[UserEdit](
        "delta",
        (replica, api) => replica.delta.isEmpty || replica.delta == api.delta
      )
    )

  /** What is told of a file's version. Left out: `url`, which the lookup never has. Of a version
    * whose file is hidden the lookup gives no size, dimensions or hash, and the API gives some.
    */
  private val Version: Vector[Field[FileVersionRecord]] = Vector(
    equal("timestamp")(_.timestamp),
    Field("contributor", (replica, api) => same(replica.contributor, api.contributor)),
    equal("comment")(_.comment),
    ofContent("bytes")(_.bytes),
    ofContent("width")(_.width),
    ofContent("height")(_.height),
    ofContent("sha1")(_.sha1),
    ofContent("mime")(_.mime),
    ofContent("archiveName")(_.archiveName),
    equal("contentHidden")(_.visibility.contentHidden),
    equal("commentHidden")(_.visibility.commentHidden),
    equal("contributorHidden")(_.visibility.contributorHidden)
  )

  private val OfFile: Vector[Field[FileSummary]] =
    Vector(equal("page")(_.pageId), equal("title")(_.file), equal("versions")(_.versions))

  /** Left out: `fileId`, which the API does not tell, and the first version's `mime`, since the
    * lookup gives the file's type for every version and the API each version's own.
    */
  val Uploads: Vector[Field[FileSummary]] =
    OfFile ++ ofVersion("first", Version.filterNot(_.name == "mime"))(_.first) ++
      ofVersion("latest", Version)(_.latest)

  private def ofVersion(which: String, fields: Vector[Field[FileVersionRecord]])(
      version: FileSummary => Option[FileVersionRecord]
  ): Vector[Field[FileSummary]] =
    fields.map(field =>
      Field(
        s"$which.${field.name}",
        (replica, api) =>
          (version(replica), version(api)) match
            case (Some(one), Some(other)) => field.same(one, other)
            case (one, other)             => one.isEmpty && other.isEmpty
      )
    )

  private def ofContent[B](name: String)(
      value: FileVersionRecord => B
  ): Field[FileVersionRecord] =
    Field(
      name,
      (replica, api) =>
        (replica.visibility.contentHidden && api.visibility.contentHidden) ||
          value(replica) == value(api)
    )

  private def sameContributor(replica: RevisionRecord, api: RevisionRecord): Boolean =
    same(replica.contributor, api.contributor)

  /** The replicas hide an account that a block hides, so a temporary one is a named one there. */
  private def same(replica: Option[Contributor], api: Option[Contributor]): Boolean =
    (replica, api) match
      case (Some(Contributor.Named(id, name)), Some(Contributor.Temporary(otherId, other))) =>
        id == otherId && name == other
      case _ => replica == api

  private def asNamed(contributor: Contributor): Contributor = contributor match
    case Contributor.Temporary(id, name) => Contributor.Named(id, name)
    case other                           => other

  /** The replica shows no length of a hidden text, and an old revision may lack one, for which
    * `prop=revisions` gives 0.
    */
  private def sameLength(replica: RevisionRecord, api: RevisionRecord): Boolean =
    replica.bytes == api.bytes ||
      (replica.bytes.isEmpty &&
        (replica.visibility.contentHidden || api.bytes.contains(0L)))
