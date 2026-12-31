package ua.org.wikimedia.mediawiki4s.replicas

import ua.org.wikimedia.mediawiki4s.id.RevisionId
import ua.org.wikimedia.mediawiki4s.record.*

import Field.equal

/** A revision with the change in bytes, as the lists of a user's edits tell it. `parent` is what
  * the replica knows of the revision before it, nothing for the API's edits; `parentHidden` is
  * whether the API says that the text of that revision is hidden, `false` where it was not asked.
  */
final case class UserEdit(
    record: RevisionRecord,
    delta: Option[Long],
    parent: Option[Revision.Parent],
    parentHidden: Boolean
)

/** A page of a project with what the project says of it. */
final case class AssessedRecord(
    page: PageRecord,
    quality: Option[String],
    importance: Option[String],
    item: Option[String]
)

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

  /** The pages of a project. Left out beside what [[Members]] leaves out: a rating of which one of
    * the two words is not noted, since `list=projectpages` then tells neither
    * (`ApiQueryProjectPages::generateResultVals`).
    */
  val Assessed: Vector[Field[AssessedRecord]] =
    Members.map(field =>
      Field[AssessedRecord](field.name, (replica, api) => field.same(replica.page, api.page))
    ) ++ Vector(
      Field("quality", (replica, api) => replica.quality == api.quality || halfNoted(replica, api)),
      Field(
        "importance",
        (replica, api) => replica.importance == api.importance || halfNoted(replica, api)
      ),
      equal("item")(_.item)
    )

  private def halfNoted(replica: AssessedRecord, api: AssessedRecord): Boolean =
    api.quality.isEmpty && api.importance.isEmpty &&
      (replica.quality.isEmpty || replica.importance.isEmpty)

  /** Left out: the global id, which neither tells. */
  val Accounts: Vector[Field[Account]] = Vector(
    equal("name")(_.name),
    equal("registered")(_.registered),
    Field(
      "editCount",
      (replica, api) => replica.editCount == api.editCount || grew(replica, api)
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
      Field[UserEdit](
        "delta",
        (replica, api) =>
          replica.delta == api.delta || (replica.delta.isEmpty && untold(replica, api))
      )
    )

  /** The parents of the edits whose change the replica does not tell and the API's answer does not
    * explain: the API has to be asked whether their text is hidden.
    */
  def doubtfulParents(sides: Sides[UserEdit]): Vector[RevisionId] =
    sides.replica.toVector
      .flatMap((id, replica) => sides.api.get(id).map(api => (replica, api)))
      .collect {
        case (replica, api)
            if replica.delta.isEmpty && api.delta.nonEmpty && !untold(replica, api) =>
          replica.record.parentId
      }
      .flatten
      .distinct

  /** How many accounts made edits between the two answers, as many as [[Accounts]] allows. */
  def grown(sides: Sides[Account]): Int =
    sides.replica.count((id, replica) => sides.api.get(id).exists(grew(replica, _)))

  private val hash: Field[FileVersionRecord] = ofContent("sha1")(_.sha1)

  /** What is told of a file's version. Left out: `url`, which the lookup never has. Of a version
    * whose file is hidden the lookup gives no size, dimensions or hash, and the API gives some. It
    * does give the type and the archive name, which the API leaves out: it stops before them
    * (`ApiQueryImageInfo::getInfo`). Of an old version whose file was lost with its archive name
    * the API gives no hash, since it finds no file, while the table may still have one.
    */
  private val Version: Vector[Field[FileVersionRecord]] = Vector(
    equal("timestamp")(_.timestamp),
    Field("contributor", (replica, api) => same(replica.contributor, api.contributor)),
    equal("comment")(_.comment),
    ofContent("bytes")(_.bytes),
    ofContent("width")(_.width),
    ofContent("height")(_.height),
    Field("sha1", (replica, api) => hash.same(replica, api) || lostFile(replica, api)),
    untoldOfHidden("mime")(_.mime),
    untoldOfHidden("archiveName")(_.archiveName),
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

  private def untoldOfHidden[B](name: String)(
      value: FileVersionRecord => Option[B]
  ): Field[FileVersionRecord] =
    Field(
      name,
      (replica, api) =>
        value(replica) == value(api) ||
          (value(api).isEmpty && replica.visibility.contentHidden && api.visibility.contentHidden)
    )

  /** The API is asked after the replica, and somebody may be editing. */
  private def grew(replica: Account, api: Account): Boolean =
    replica.editCount
      .zip(api.editCount)
      .exists((before, after) => before < after && after - before <= EditsBetween)

  /** Whether the replica is right to tell no change where the API tells one: it shows no length of
    * the revision itself, or cannot read the parent. The API then gives the whole length for a
    * parent that is deleted or has no length noted, and the change for one whose text is hidden.
    */
  private def untold(replica: UserEdit, api: UserEdit): Boolean =
    replica.record.bytes.isEmpty ||
      (replica.parent.contains(Revision.Parent.Unreadable) &&
        (api.delta == api.record.bytes || api.parentHidden))

  private def lostFile(replica: FileVersionRecord, api: FileVersionRecord): Boolean =
    api.sha1.isEmpty && Vector(replica, api).forall(_.archiveName.contains(""))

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
