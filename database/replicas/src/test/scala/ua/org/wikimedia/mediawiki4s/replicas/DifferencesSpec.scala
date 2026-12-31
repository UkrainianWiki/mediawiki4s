package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.record.*
import ua.org.wikimedia.mediawiki4s.session.UserGroup
import ua.org.wikimedia.mediawiki4s.title.{Namespace, Title, TitleText}
import ua.org.wikimedia.mediawiki4s.user.UserName

class DifferencesSpec extends AnyFlatSpec with Matchers:

  private val at = Instant.parse("2026-01-02T03:04:05Z")

  private val revision = RevisionRecord(
    revId = RevisionId(7001),
    pageId = Some(PageId(101)),
    parentId = Some(RevisionId(7000)),
    timestamp = at,
    contributor = Some(Contributor.Named(UserId(1001), UserName("ExampleUser"))),
    comment = Some("Example summary"),
    minor = Some(false),
    bytes = Some(120),
    sha1 = None,
    content = None,
    contentModel = None
  )

  private val version = FileVersionRecord(
    file = Title(Namespace.File, TitleText("Example.jpg")),
    timestamp = Some(at),
    contributor = revision.contributor,
    comment = revision.comment,
    bytes = Some(4000),
    width = Some(40),
    height = Some(30),
    sha1 = Sha1.fromBase36("1"),
    mime = Some("image/jpeg"),
    url = None,
    archiveName = None
  )

  private def upload(first: FileVersionRecord): FileSummary =
    FileSummary(version.file, Some(PageId(201)), None, Some(first), Some(version), Some(2))

  private def ofRevisions(replica: RevisionRecord, api: RevisionRecord): Vector[Difference] =
    Differences.of(
      Sides(Map(7001L -> replica), Map(7001L -> api)),
      ComparedFields.Revisions
    )

  private def fields(names: String*): Vector[Difference] =
    Vector(Difference(7001, Difference.What.Fields(names.toVector)))

  "Differences" should "be none between equal items" in {
    ofRevisions(revision, revision) shouldBe empty
  }

  it should "name each field that differs" in {
    ofRevisions(revision, revision.copy(minor = Some(true), comment = Some("Another"))) shouldBe
      fields("comment", "minor")
  }

  it should "leave out what the lookup does not read" in {
    val api = revision.copy(sha1 = Sha1.fromBase36("1"), contentModel = Some("wikitext"))
    ofRevisions(revision, api) shouldBe empty
  }

  it should "find a user whom only one side hides" in {
    val hidden = revision.copy(
      contributor = Some(Contributor.Hidden),
      visibility = Visibility(contributorHidden = true)
    )
    ofRevisions(hidden, hidden) shouldBe empty
    ofRevisions(hidden, revision) shouldBe fields("contributor", "contributorHidden")
  }

  it should "take a temporary account that the replica cannot tell for one" in {
    val temporary =
      revision.copy(contributor =
        Some(Contributor.Temporary(UserId(1001), UserName("ExampleUser")))
      )
    ofRevisions(revision, temporary) shouldBe empty
    ofRevisions(temporary, revision) shouldBe fields("contributor")
  }

  it should "take a length that the replica does not show, but no other length" in {
    val without = revision.copy(bytes = None)
    val hidden = without.copy(visibility = Visibility(contentHidden = true))
    ofRevisions(without, revision.copy(bytes = Some(0))) shouldBe empty
    ofRevisions(hidden, revision.copy(visibility = hidden.visibility)) shouldBe empty
    ofRevisions(without, revision) shouldBe fields("bytes")
  }

  it should "tell an item that one side lacks" in {
    val sides = Sides(Map(1L -> revision, 2L -> revision), Map(2L -> revision, 3L -> revision))
    Differences.of(sides, ComparedFields.Revisions) shouldBe Vector(
      Difference(1, Difference.What.OnlyReplica),
      Difference(3, Difference.What.OnlyApi)
    )
  }

  private def edit(
      delta: Option[Long],
      parent: Option[Revision.Parent] = None,
      record: RevisionRecord = revision,
      parentHidden: Boolean = false
  ): UserEdit = UserEdit(record, delta, parent, parentHidden)

  private def ofEdits(replica: UserEdit, api: UserEdit): Vector[Difference] =
    Differences.of(Sides(Map(7001L -> replica), Map(7001L -> api)), ComparedFields.Edits)

  private val known = Some(Revision.Parent.Known(RevisionId(7000), 115))
  private val unreadable = Some(Revision.Parent.Unreadable)

  it should "compare the change in bytes where the replica tells it" in {
    ofEdits(edit(Some(5), known), edit(Some(5))) shouldBe empty
    ofEdits(edit(Some(4), known), edit(Some(5))) shouldBe fields("delta")
    ofEdits(edit(Some(5), known), edit(None)) shouldBe fields("delta")
  }

  it should "take no change for the whole length, which the API gives for a deleted parent" in {
    ofEdits(edit(None, unreadable), edit(Some(120))) shouldBe empty
  }

  it should "take no change where the API says that the parent's text is hidden" in {
    ofEdits(edit(None, unreadable), edit(Some(5), parentHidden = true)) shouldBe empty
    ofEdits(edit(None, known), edit(Some(5), parentHidden = true)) shouldBe fields("delta")
  }

  it should "take no change of a revision whose own length is not shown" in {
    val hidden = revision.copy(bytes = None, visibility = Visibility(contentHidden = true))
    ofEdits(edit(None, known, hidden), edit(Some(5))) shouldBe empty
  }

  it should "find no change against an unrelated one of the API" in {
    ofEdits(edit(None, unreadable), edit(Some(5))) shouldBe fields("delta")
    ofEdits(edit(None, known), edit(Some(120))) shouldBe fields("delta")
  }

  it should "name the parents to ask about, of the changes that nothing explains yet" in {
    val sides = Sides(
      Map(1L -> edit(None, unreadable), 2L -> edit(None, unreadable), 3L -> edit(Some(5), known)),
      Map(1L -> edit(Some(5)), 2L -> edit(Some(120)), 3L -> edit(Some(4)))
    )
    ComparedFields.doubtfulParents(sides) shouldBe Vector(RevisionId(7000))
    ComparedFields.doubtfulParents(sides.without(Set(1L))) shouldBe empty
  }

  it should "compare the user of an edit without its kind, which the API does not tell" in {
    def of(replica: Contributor) = Differences.of(
      Sides(
        Map(7001L -> edit(None, record = revision.copy(contributor = Some(replica)))),
        Map(7001L -> edit(None))
      ),
      ComparedFields.Edits
    )
    of(Contributor.Temporary(UserId(1001), UserName("ExampleUser"))) shouldBe empty
    of(Contributor.Named(UserId(1002), UserName("ExampleUser"))) shouldBe fields("contributor")
  }

  it should "compare a file's first and latest versions" in {
    def of(replica: FileSummary, api: FileSummary) =
      Differences.of(Sides(Map(7001L -> replica), Map(7001L -> api)), ComparedFields.Uploads)
    val hidden = version.copy(visibility = Visibility(contentHidden = true))
    val hiddenInReplica = hidden.copy(bytes = None, width = None, height = None, sha1 = None)
    val withUrl = version.copy(url = Some("https://example.org/Example.jpg"))
    of(upload(version), upload(withUrl)) shouldBe empty
    of(upload(hiddenInReplica), upload(hidden)) shouldBe empty
    of(upload(version), upload(version.copy(width = Some(41)))) shouldBe fields("first.width")
    of(upload(version), upload(version).copy(latest = None, versions = Some(1))).map(_.what) should
      matchPattern { case Vector(Difference.What.Fields("versions" +: _)) => }
  }

  it should "take a hash that the API lacks of an old version whose archive name was lost" in {
    def of(replica: FileVersionRecord, api: FileVersionRecord) = Differences.of(
      Sides(Map(7001L -> upload(replica)), Map(7001L -> upload(api))),
      ComparedFields.Uploads
    )
    val lost = version.copy(archiveName = Some(""))
    val archived = version.copy(archiveName = Some("20260102030405!Example.jpg"))
    of(lost, lost.copy(sha1 = None)) shouldBe empty
    of(lost, lost.copy(sha1 = Sha1.fromBase36("2"))) shouldBe fields("first.sha1")
    of(lost.copy(sha1 = None), lost) shouldBe fields("first.sha1")
    of(archived, archived.copy(sha1 = None)) shouldBe fields("first.sha1")
    of(version, version.copy(sha1 = None)) shouldBe fields("first.sha1")
    of(version, lost.copy(sha1 = None)) shouldBe fields("first.sha1", "first.archiveName")
  }

  it should "take a file's type and archive name that the API does not tell of a hidden file" in {
    def of(replica: FileVersionRecord, api: FileVersionRecord) =
      Differences.of(
        Sides(
          Map(7001L -> upload(version).copy(latest = Some(replica))),
          Map(7001L -> upload(version).copy(latest = Some(api)))
        ),
        ComparedFields.Uploads
      )
    val hidden = version.copy(
      visibility = Visibility(contentHidden = true),
      archiveName = Some("20260102030405!Example.jpg")
    )
    of(hidden, hidden.copy(mime = None, archiveName = None)) shouldBe empty
    of(hidden, hidden.copy(mime = Some("image/png"))) shouldBe fields("latest.mime")
    of(hidden, hidden.copy(archiveName = Some("20250102030405!Example.jpg"))) shouldBe
      fields("latest.archiveName")
    of(version, version.copy(mime = None)) shouldBe fields("latest.mime")
  }

  private val account = Account(
    UserId(1001),
    UserName("ExampleUser"),
    Some(at),
    Some(10),
    temporary = false,
    Set(UserGroup.of("sysop"))
  )

  private def withEdits(count: Long): Sides[Account] =
    Sides(Map(7001L -> account), Map(7001L -> account.copy(editCount = Some(count))))

  it should "let an account's edits grow between the two answers, not shrink" in {
    def of(count: Long) = Differences.of(withEdits(count), ComparedFields.Accounts)
    of(10) shouldBe empty
    of(12) shouldBe empty
    of(9) shouldBe fields("editCount")
    of(10 + ComparedFields.EditsBetween + 1) shouldBe fields("editCount")
  }

  it should "count the accounts whose edits grew as far as is allowed" in {
    ComparedFields.grown(withEdits(10)) shouldBe 0
    ComparedFields.grown(withEdits(12)) shouldBe 1
    ComparedFields.grown(withEdits(9)) shouldBe 0
    ComparedFields.grown(withEdits(10 + ComparedFields.EditsBetween + 1)) shouldBe 0
    ComparedFields.grown(Sides(Map(7001L -> account), Map.empty)) shouldBe 0
  }

  "Lasting differences" should "be those that a second reading of the same items still has" in {
    val other = revision.copy(minor = Some(true))
    val first = Sides(Map(1L -> revision, 2L -> revision), Map(1L -> other, 2L -> other))
    val second = Sides(
      Map(1L -> revision, 2L -> revision, 3L -> revision),
      Map(1L -> revision, 2L -> other)
    )
    Differences.lasting(first, ComparedFields.Revisions) { ids =>
      ids shouldBe Set(1L, 2L)
      second
    } shouldBe Lasting(Vector(Difference(2, Difference.What.Fields(Vector("minor")))), 0)
  }

  it should "count the items that the second reading no longer has" in {
    val first = Sides(Map(1L -> revision, 2L -> revision), Map(3L -> revision))
    val second = Sides(Map(2L -> revision), Map(2L -> revision))
    Differences.lasting(first, ComparedFields.Revisions)(_ => second) shouldBe
      Lasting(Vector.empty, 2)
  }

  it should "need no second reading when the first has none" in {
    val same = Map(1L -> revision)
    Differences.lasting(Sides(same, same), ComparedFields.Revisions)(_ =>
      fail("read again")
    ) shouldBe Lasting(Vector.empty, 0)
  }

  "The pages of a project" should "differ in a rating or an item, but not in what the API leaves out" in {
    val record =
      PageRecord(PageId(101), Title(Namespace.Main, TitleText("Example page")), latestRevId = None)
    val both = AssessedRecord(record, Some("B"), Some(""), Some("Q101"))
    def differing(replica: AssessedRecord, api: AssessedRecord) =
      Differences.of(Sides(Map(101L -> replica), Map(101L -> api)), ComparedFields.Assessed)
    differing(both, both) shouldBe empty
    // The API says nothing of the two when one is missing.
    val half = both.copy(quality = None)
    differing(half, half.copy(importance = None)) shouldBe empty
    differing(both, both.copy(quality = None, importance = None)) should not be empty
    val other = both.copy(quality = Some("C"), importance = Some("Top"), item = None)
    differing(both, other) shouldBe
      Vector(Difference(101, Difference.What.Fields(Vector("quality", "importance", "item"))))
  }

  "Sides" should "leave out the items that changed later than a time" in {
    val old = revision.copy(timestamp = at.minusSeconds(1))
    val sides = Sides(Map(1L -> old, 2L -> old), Map(1L -> old, 2L -> revision))
    sides.before(at)(item => Some(item.timestamp)) shouldBe Sides(Map(1L -> old), Map(1L -> old))
  }

  "The text of differences" should "have ids and fields, ten at most, and their number" in {
    val many = (1L to 12L).toVector.map(Difference(_, Difference.What.OnlyApi))
    Differences.told(many.take(1)) shouldBe "1 difference: 1 only in the API"
    val told = Differences.told(
      Difference(7, Difference.What.Fields(Vector("title", "length"))) +: many
    )
    told should startWith("13 differences: 7 title, length; 1 only in the API; ")
    told should endWith("; 9 only in the API; and 3 more")
  }

  it should "hold no value" in {
    val replica = revision.copy(
      contributor = Some(Contributor.Hidden),
      comment = None,
      timestamp = at.plusSeconds(1),
      bytes = Some(77)
    )
    val told = Differences.told(ofRevisions(replica, revision))
    told shouldBe "1 difference: 7001 timestamp, contributor, comment, bytes"
  }
