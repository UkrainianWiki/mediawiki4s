package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.id.{PageId, UserId}
import ua.org.wikimedia.mediawiki4s.record.*
import ua.org.wikimedia.mediawiki4s.title.{FileName, Namespace, Title, TitleText}
import ua.org.wikimedia.mediawiki4s.user.UserName

class UploadLookupsSpec extends AnyFlatSpec with Matchers:

  import FakeJdbc.Null
  import FakeReplicas.text

  private val Asked =
    "SELECT f.file_name, f.file_id, p.page_id, t.ft_major_mime, t.ft_minor_mime, v.fr_id, " +
      "v.fr_timestamp, v.fr_deleted, v.fr_size, v.fr_width, v.fr_height, v.fr_sha1, " +
      "v.fr_archive_name, a.actor_id, a.actor_user, a.actor_name, u.user_is_temp, " +
      "c.comment_text, f.file_latest FROM file f JOIN filerevision v ON v.fr_file = f.file_id " +
      "LEFT JOIN filetypes t ON t.ft_id = f.file_type " +
      "LEFT JOIN actor a ON a.actor_id = v.fr_actor " +
      "LEFT JOIN user u ON u.user_id = a.actor_user " +
      "LEFT JOIN comment c ON c.comment_id = v.fr_description_id " +
      "LEFT JOIN page p ON p.page_namespace = 6 AND p.page_title = f.file_name " +
      "WHERE f.file_name IN (?, ?) AND f.file_deleted = 0"

  // The places of a row's columns that the cases change.
  private val Page = 2
  private val MajorMime = 3
  private val MinorMime = 4
  private val Version = 5
  private val Timestamp = 6
  private val Deleted = 7
  private val Width = 9
  private val Height = 10
  private val Hash = 11
  private val ArchiveName = 12
  private val ActorId = 13
  private val ActorUser = 14
  private val ActorName = 15
  private val Temporary = 16
  private val Summary = 17
  private val Latest = 18

  // The hash of the text "abc", as the tables hold it and in hexadecimal digits.
  private val Stored = "jt72fo5t4yobf0qugwuczbwj07max7h"
  private val Hex = "a9993e364706816aba3e25717850c26c9cd0d89d"

  private val plain: Vector[AnyRef] = Vector(
    text("Example_file.jpg"),
    Long.box(401),
    Long.box(201),
    text("image"),
    text("jpeg"),
    Long.box(501),
    text("20260102030405"),
    Long.box(0),
    Long.box(1000),
    Long.box(640),
    Long.box(480),
    text(Stored),
    text(""),
    Long.box(21),
    Long.box(1101),
    text("ExampleUploader"),
    Long.box(0),
    text("приклад"),
    Long.box(501)
  )
  private val noActor =
    Vector(ActorId, ActorUser, ActorName, Temporary).foldLeft(plain)(_.updated(_, Null))

  private val name = FileName("Example file.jpg")
  private val title = Title(Namespace.File, TitleText("Example file.jpg"))
  private val id = UserId(1101)
  private val account = UserName("ExampleUploader")
  private val uploader = Contributor.Named(id, account)
  private val version = FileVersionRecord(
    file = title,
    timestamp = Some(Instant.parse("2026-01-02T03:04:05Z")),
    contributor = Some(uploader),
    comment = Some("приклад"),
    bytes = Some(1000),
    width = Some(640),
    height = Some(480),
    sha1 = Sha1.fromHex(Hex),
    mime = Some("image/jpeg"),
    url = None,
    archiveName = None
  )

  private def summary(rows: Vector[AnyRef]*): FileSummary =
    FakeReplicas(rows*).wiki.uploads(Seq(name))(name)

  private def read(row: Vector[AnyRef]): FileVersionRecord = summary(row).latest.get

  "uploads" should "be asked by the files' names as the tables hold them" in:
    val fake = FakeReplicas(plain)
    val found = fake.wiki.uploads(Seq(name, FileName("Example_file.jpg"), FileName("Приклад'.jpg")))

    found shouldBe Map(
      name -> FileSummary(
        title,
        Some(PageId(201)),
        Some(401),
        first = Some(version),
        latest = Some(version),
        versions = Some(1)
      )
    )
    fake.queries shouldBe Vector(Asked)
    fake.jdbc.bound shouldBe Vector(Vector("Example_file.jpg", "Приклад'.jpg"))

  they should "ask 500 files at a time over one connection, and nothing for none" in:
    val fake = FakeReplicas()
    fake.wiki.uploads(Seq.empty) shouldBe Map.empty
    fake.hosts shouldBe Vector.empty

    fake.wiki.uploads((1 to 501).map(n => FileName(s"$n.jpg"))) shouldBe Map.empty
    fake.jdbc.bound.map(_.size) shouldBe Vector(500, 1)
    fake.hosts.size shouldBe 1

  they should "be asked of the host of most tables" in:
    val fake = FakeReplicas()
    fake.replicas.wiki("commonswiki").uploads(Seq(name)) shouldBe Map.empty

    fake.hosts.map(_.host) shouldBe Vector("commonswiki.analytics.db.svc.wikimedia.cloud")

  "a file" should "have its first and its latest version, whatever the order of the rows" in:
    def at(id: Long, time: String): Vector[AnyRef] =
      plain.updated(Version, Long.box(id)).updated(Timestamp, text(time))
    val rows =
      Vector(at(502, "20260102030406"), at(503, "20250102030405"), at(501, "20260102030405"))

    for order <- rows.permutations do
      val file = summary(order*)
      file.first.flatMap(_.timestamp) shouldBe Some(Instant.parse("2025-01-02T03:04:05Z"))
      file.latest.flatMap(_.timestamp) shouldBe Some(Instant.parse("2026-01-02T03:04:06Z"))
      file.versions shouldBe Some(3)

  it should "have two versions of one second in the order of their ids" in:
    def of(id: Long, summary: String): Vector[AnyRef] =
      plain
        .updated(Version, Long.box(id))
        .updated(Summary, text(summary))
        .updated(Latest, Long.box(100))

    // The higher id has more digits, so an order of texts would not do.
    for order <- Vector(of(99, "one"), of(100, "two")).permutations do
      val file = summary(order*)
      file.first.flatMap(_.comment) shouldBe Some("one")
      file.latest.flatMap(_.comment) shouldBe Some("two")

  it should "have the version without an archive name as the latest of one second" in:
    val old = plain.updated(Version, Long.box(502)).updated(ArchiveName, text("2026!Example.jpg"))
    val file = summary(plain, old)

    file.first.flatMap(_.archiveName) shouldBe Some("2026!Example.jpg")
    file.latest.flatMap(_.archiveName) shouldBe None

  it should "have an old version whose archive name was lost before the current one" in:
    // Of the same second, and with the higher id.
    val lost = plain.updated(Version, Long.box(502)).updated(Hash, text(""))
    for order <- Vector(plain, lost).permutations do
      val file = summary(order*)

      file.first shouldBe Some(version.copy(sha1 = None, archiveName = Some("")))
      file.latest shouldBe Some(version)

  it should "need no page" in:
    summary(plain.updated(Page, Null)).pageId shouldBe None

  it should "be told from the others of the answer" in:
    val other = plain.updated(0, text("Приклад'.jpg")).updated(1, Long.box(402))
    val found =
      FakeReplicas(plain, other, plain).wiki.uploads(Seq(name, FileName("Приклад'.jpg")))

    found.view.mapValues(_.versions).toMap shouldBe
      Map(name -> Some(2), FileName("Приклад'.jpg") -> Some(1))
    found(FileName("Приклад'.jpg")).fileId shouldBe Some(402)

  "a version" should "be without the parts that the wiki hides" in:
    def hidden(bits: Long): FileVersionRecord = read(plain.updated(Deleted, Long.box(bits)))
    val noFile = version.copy(bytes = None, width = None, height = None, sha1 = None)

    hidden(1) shouldBe noFile.copy(visibility = Visibility(contentHidden = true))
    hidden(2) shouldBe version.copy(comment = None, visibility = Visibility(commentHidden = true))
    hidden(4) shouldBe version.copy(
      contributor = Some(Contributor.Hidden),
      visibility = Visibility(contributorHidden = true)
    )
    // Bit 8 hides the parts from administrators too; it names no part.
    hidden(15) shouldBe noFile.copy(
      comment = None,
      contributor = Some(Contributor.Hidden),
      visibility = Visibility(true, true, true)
    )
    summary(plain, plain.updated(Deleted, Long.box(15))).versions shouldBe Some(2)

  it should "tell who uploaded it as far as the replica shows" in:
    val noAccount = plain.updated(ActorUser, Null).updated(Temporary, Null)
    val cases = Vector(
      plain -> uploader,
      noActor -> Contributor.Hidden,
      plain.updated(Temporary, Long.box(1)) -> Contributor.Temporary(id, account),
      plain.updated(Temporary, Null) -> uploader,
      noAccount.updated(ActorName, text("192.0.2.1")) -> Contributor.Ip("192.0.2.1"),
      noAccount.updated(ActorName, text("w>Example")) -> Contributor.Unregistered("w>Example")
    )
    for (row, contributor) <- cases do read(row).contributor shouldBe Some(contributor)

  it should "keep a width and a height of 0, as the API gives them" in:
    val sound = plain.updated(Width, Long.box(0)).updated(Height, Long.box(0))

    read(sound) shouldBe version.copy(width = Some(0), height = Some(0))
    read(sound.updated(Deleted, Long.box(1))).width shouldBe None

  it should "have none of what the wiki did not note" in:
    read(plain.updated(Hash, text(""))).sha1 shouldBe None
    read(plain.updated(MajorMime, Null).updated(MinorMime, Null)).mime shouldBe None
    read(plain.updated(Summary, Null)).comment shouldBe None
    read(plain.updated(Summary, text(""))).comment shouldBe Some("")

  it should "name the column of a value that does not read" in:
    val cases = Vector(
      plain.updated(Timestamp, text("secret")) -> "fr_timestamp",
      plain.updated(Hash, text("not a hash")) -> "fr_sha1",
      plain.updated(Width, Long.box(1L << 32)) -> "fr_width"
    )
    for (row, column) <- cases do
      the[ReplicaError] thrownBy read(row) shouldBe
        ReplicaError.Unreadable("the uploads", column)
