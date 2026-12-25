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

  it should "compare the change in bytes where the replica knows the parent" in {
    def edit(delta: Option[Long]) = UserEdit(revision, delta)
    def of(replica: UserEdit, api: UserEdit) =
      Differences.of(Sides(Map(7001L -> replica), Map(7001L -> api)), ComparedFields.Edits)
    of(edit(Some(5)), edit(Some(5))) shouldBe empty
    of(edit(None), edit(Some(120))) shouldBe empty
    of(edit(Some(4)), edit(Some(5))) shouldBe fields("delta")
  }

  it should "compare the user of an edit without its kind, which the API does not tell" in {
    def of(replica: Contributor) = Differences.of(
      Sides(
        Map(7001L -> UserEdit(revision.copy(contributor = Some(replica)), None)),
        Map(7001L -> UserEdit(revision, None))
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

  it should "let an account's edits grow between the two answers, not shrink" in {
    val account = Account(
      UserId(1001),
      UserName("ExampleUser"),
      Some(at),
      Some(10),
      temporary = false,
      Set(UserGroup.of("sysop"))
    )
    def of(count: Long) = Differences.of(
      Sides(Map(7001L -> account), Map(7001L -> account.copy(editCount = Some(count)))),
      ComparedFields.Accounts
    )
    of(10) shouldBe empty
    of(12) shouldBe empty
    of(9) shouldBe fields("editCount")
    of(10 + ComparedFields.EditsBetween + 1) shouldBe fields("editCount")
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
    } shouldBe Vector(Difference(2, Difference.What.Fields(Vector("minor"))))
  }

  it should "need no second reading when the first has none" in {
    val same = Map(1L -> revision)
    Differences.lasting(Sides(same, same), ComparedFields.Revisions)(_ =>
      fail("read again")
    ) shouldBe empty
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
