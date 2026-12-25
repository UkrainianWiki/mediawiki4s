package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.record.{Contributor, RevisionRecord, Visibility}
import ua.org.wikimedia.mediawiki4s.replicas.Revision.Parent
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

class RevisionLookupsSpec extends AnyFlatSpec with Matchers:

  import FakeJdbc.Null
  import FakeReplicas.text

  private val Columns =
    "SELECT r.rev_id, r.rev_page, r.rev_parent_id, r.rev_timestamp, r.rev_minor_edit, " +
      "r.rev_deleted, r.rev_len, a.actor_id, a.actor_user, a.actor_name, u.user_is_temp, " +
      "c.comment_text, p.rev_id, p.rev_len "
  private val User = "LEFT JOIN user u ON u.user_id = a.actor_user "
  private val Comment = "comment_revision c ON c.comment_id = r.rev_comment_id "
  private val ParentRow = "LEFT JOIN revision p ON p.rev_id = r.rev_parent_id WHERE "
  private val Actor =
    "FROM revision r LEFT JOIN actor_revision a ON a.actor_id = r.rev_actor " + User
  private val Selected = Columns + Actor + "LEFT JOIN " + Comment + ParentRow
  private val Period = "r.rev_timestamp >= ? AND r.rev_timestamp < ?"

  // The places of a row's columns that the cases change.
  private val ParentId = 2
  private val Deleted = 5
  private val Length = 6
  private val ActorId = 7
  private val ActorUser = 8
  private val ActorName = 9
  private val Temporary = 10
  private val Summary = 11
  private val ParentLength = 13

  private def row(id: Long, page: Long): Vector[AnyRef] = Vector(
    Long.box(id),
    Long.box(page),
    Long.box(7000),
    text("20260102030405"),
    Long.box(1),
    Long.box(0),
    Long.box(120),
    Long.box(11),
    Long.box(1001),
    text("ExampleUser"),
    Long.box(0),
    text("приклад"),
    Long.box(7000),
    Long.box(100)
  )

  private val plain = row(7001, 101)
  private val noActor =
    Vector(ActorId, ActorUser, ActorName, Temporary).foldLeft(plain)(_.updated(_, Null))
  private val noAccount = plain.updated(ActorUser, Null).updated(Temporary, Null)
  private val noParentRow = plain.updated(12, Null).updated(ParentLength, Null)

  private val from = Instant.parse("2026-01-01T00:00:00Z")
  private val until = Instant.parse("2026-02-01T00:00:00Z")
  private val bounds = Vector("20260101000000", "20260201000000")

  private val name = UserName("ExampleUser")
  private val revision = Revision(
    RevisionRecord(
      RevisionId(7001),
      Some(PageId(101)),
      Some(RevisionId(7000)),
      Instant.parse("2026-01-02T03:04:05Z"),
      Some(Contributor.Named(UserId(1001), name)),
      Some("приклад"),
      minor = Some(true),
      bytes = Some(120),
      sha1 = None,
      content = None,
      contentModel = None
    ),
    Parent.Known(RevisionId(7000), 100)
  )

  private def read(values: Vector[AnyRef]): Revision =
    FakeReplicas(values).wiki.revisionsOf(Seq(PageId(101)), from, until).toVector.head

  "a revision" should "be read from its row, without a text, a hash or a content model" in:
    read(plain) shouldBe revision
    revision.toRecord shouldBe revision.record

  it should "be without the parts that the wiki hides" in:
    val cases = Vector(
      0L -> Visibility(),
      1L -> Visibility(contentHidden = true),
      2L -> Visibility(commentHidden = true),
      4L -> Visibility(contributorHidden = true),
      7L -> Visibility(true, true, true),
      // Bit 8 hides the parts from administrators too; it names no part.
      12L -> Visibility(contributorHidden = true)
    )
    for (bits, visibility) <- cases do
      read(plain.updated(Deleted, Long.box(bits))).record.visibility shouldBe visibility

  it should "tell who made it as far as the replica shows" in:
    val account = Contributor.Named(UserId(1001), name)
    val zero = noAccount.updated(ActorUser, Long.box(0))
    val address = text("192.0.2.1")
    val imported = text("w>Example")
    val cases = Vector(
      plain -> account,
      plain.updated(Deleted, Long.box(4)) -> Contributor.Hidden,
      noActor -> Contributor.Hidden,
      plain.updated(Temporary, Long.box(1)) -> Contributor.Temporary(UserId(1001), name),
      // The view of the accounts leaves out one that a block hides.
      plain.updated(Temporary, Null) -> account,
      noAccount.updated(ActorName, address) -> Contributor.Ip("192.0.2.1"),
      zero.updated(ActorName, address) -> Contributor.Ip("192.0.2.1"),
      noAccount.updated(ActorName, imported) -> Contributor.Unregistered("w>Example"),
      zero.updated(ActorName, imported) -> Contributor.Unregistered("w>Example")
    )
    for (values, contributor) <- cases do read(values).record.contributor shouldBe Some(contributor)

  it should "tell its parent and the change in length" in:
    val first = noParentRow.updated(ParentId, Long.box(0))
    val cases = Vector(
      (plain, Parent.Known(RevisionId(7000), 100), Some(20L)),
      (plain.updated(Length, Long.box(70)), Parent.Known(RevisionId(7000), 100), Some(-30L)),
      (plain.updated(Length, Null), Parent.Known(RevisionId(7000), 100), None),
      (first, Parent.First, Some(120L)),
      (first.updated(Length, Null), Parent.First, None),
      (noParentRow, Parent.Unreadable, None),
      (noParentRow.updated(ParentId, Null), Parent.Unreadable, None),
      (plain.updated(ParentLength, Null), Parent.Unreadable, None)
    )
    for (values, parent, delta) <- cases do
      read(values).parent shouldBe parent
      read(values).delta shouldBe delta
    read(first).record.parentId shouldBe None
    read(noParentRow).record.parentId shouldBe Some(RevisionId(7000))
    read(noParentRow.updated(ParentId, Null)).record.parentId shouldBe None

  it should "have neither a length nor a summary where the replica has none" in:
    read(plain.updated(Length, Null)).record.bytes shouldBe None
    read(plain.updated(Summary, Null)).record.comment shouldBe None
    read(plain.updated(Summary, text(""))).record.comment shouldBe Some("")

  it should "name the column of a value that does not read, and not the value" in:
    val unread = the[ReplicaError] thrownBy read(plain.updated(3, text("secret")))

    unread shouldBe ReplicaError.Unreadable("the revisions", "rev_timestamp")
    unread.getMessage should not include "secret"

  "revisions of pages" should "be asked with their users, summaries and parents" in:
    val fake = FakeReplicas(plain)
    val pages = Seq(101L, 102L).map(PageId(_))

    fake.wiki.revisionsOf(pages, from, until).toVector shouldBe Vector(revision)
    fake.queries shouldBe Vector(Selected + "r.rev_page IN (?, ?) AND " + Period)
    fake.jdbc.bound shouldBe Vector(Vector(Long.box(101), Long.box(102)) ++ bounds)

  it should "have a fraction of a second rounded up at both ends" in:
    val fake = FakeReplicas()
    val pages = Seq(PageId(101))
    fake.wiki.revisionsOf(pages, from.plusMillis(1), until.plusNanos(1)).toVector: Unit

    fake.jdbc.bound.head.drop(1) shouldBe Vector("20260101000001", "20260201000001")

  it should "be asked 500 pages at a time over one connection, and not at all for none" in:
    val fake = FakeReplicas(plain)
    fake.wiki.revisionsOf(Seq.empty, from, until).toVector shouldBe Vector.empty
    fake.hosts shouldBe Vector.empty

    val pages = (1L to 501L).map(PageId(_))
    fake.wiki.revisionsOf(pages ++ pages, from, until).foreach(_ => ()) shouldBe 2L
    fake.jdbc.bound.map(_.size - 2) shouldBe Vector(500, 1)
    fake.hosts.size shouldBe 1
    fake.jdbc.ended shouldBe Vector("close")

  it should "ask nothing more after those taken, and leave the rest unread" in:
    val pages = (1L to 501L).map(PageId(_))
    val many = FakeReplicas(plain, plain, plain)

    many.wiki.revisionsOf(pages, from, until).take(2).size shouldBe 2
    many.queries.size shouldBe 1
    many.jdbc.ended shouldBe Vector("abort")

    // The last one taken is the last of its part.
    val one = FakeReplicas(plain)
    one.wiki.revisionsOf(pages, from, until).take(1).size shouldBe 1
    one.queries.size shouldBe 1
    one.jdbc.ended shouldBe Vector("abort")

    val both = FakeReplicas(plain)
    both.wiki.revisionsOf(pages, from, until).take(2).size shouldBe 2
    both.queries.size shouldBe 2
    both.jdbc.ended shouldBe Vector("abort")

  "a period" should "be refused before any connection when it ends before it starts" in:
    val fake = FakeReplicas(plain)
    val wiki = fake.wiki
    val asked = Vector[(Instant, Instant) => Rows[Revision]](
      wiki.revisionsOf(Seq(PageId(101)), _, _),
      wiki.revisionsBy(Seq(name), _, _),
      wiki.revisionsMentioning("secret", _, _)
    )
    for ask <- asked do
      val refused = the[IllegalArgumentException] thrownBy ask(until, from)
      refused.getMessage should (not include "2026" and not include "secret")
      an[IllegalArgumentException] should be thrownBy ask(from, Instant.MAX)
      ask(from, from): Unit
    fake.hosts shouldBe Vector.empty

  "revisions by users" should "be found by the names that the view of their users has" in:
    val fake = FakeReplicas(plain)
    val users = Seq[UserName | UserTarget.Actor](
      name,
      UserTarget.Name(name),
      UserTarget.Temp(UserName("~2026_1")),
      UserTarget.Ip("192.0.2.1"),
      UserTarget.Interwiki("w>Example")
    )

    fake.wiki.revisionsBy(users, from, until).toVector shouldBe Vector(revision)
    fake.queries shouldBe Vector(
      Columns + "FROM actor_revision a JOIN revision_userindex r ON r.rev_actor = a.actor_id " +
        User + "LEFT JOIN " + Comment + ParentRow + "a.actor_name IN (?, ?, ?, ?) AND " + Period
    )
    fake.jdbc.bound shouldBe
      Vector(Vector("ExampleUser", "~2026 1", "192.0.2.1", "w>Example") ++ bounds)

  it should "ask each name once, 500 at a time, and nothing for none" in:
    val fake = FakeReplicas()
    fake.wiki.revisionsBy(Seq.empty, from, until).toVector shouldBe Vector.empty
    fake.hosts shouldBe Vector.empty

    val names = (1 to 501).map(number => UserName(s"ExampleUser$number"))
    // The same accounts again, in another form, would come in later parts.
    val users: Seq[UserName | UserTarget.Actor] = names ++ names.map(UserTarget.Name(_))
    fake.wiki.revisionsBy(users, from, until).toVector: Unit
    fake.jdbc.bound.map(_.size - 2) shouldBe Vector(500, 1)
    fake.jdbc.bound.flatMap(_.dropRight(2)) shouldBe names.map(_.value)

  "revisions mentioning a text" should "be asked with the text escaped" in:
    val fake = FakeReplicas(plain)

    fake.wiki.revisionsMentioning("50%_\\", from, until).toVector shouldBe Vector(revision)
    fake.queries shouldBe Vector(
      Columns + Actor + "JOIN " + Comment + ParentRow + Period +
        " AND LOWER(CONVERT(c.comment_text USING utf8mb4)) COLLATE utf8mb4_bin LIKE LOWER(?)"
    )
    fake.jdbc.bound shouldBe Vector(bounds :+ "%50\\%\\_\\\\%")

  it should "be asked with the text composed, as the wiki stores one" in:
    val fake = FakeReplicas()
    fake.wiki.revisionsMentioning("\u0438\u0306", from, until).toVector: Unit

    fake.jdbc.bound shouldBe Vector(bounds :+ "%\u0439%")

  it should "be refused for an empty text, before any connection" in:
    val fake = FakeReplicas(plain)

    an[IllegalArgumentException] should be thrownBy fake.wiki.revisionsMentioning("", from, until)
    fake.hosts shouldBe Vector.empty

  private val FirstIds =
    "SELECT (SELECT rev_id FROM revision WHERE rev_page = p.page_id " +
      "ORDER BY rev_timestamp, rev_id LIMIT 1) FROM page p WHERE p.page_id IN "

  "first revisions" should "be found by their ids, over the same connection" in:
    val fake = FakeReplicas.answering: asked =>
      if asked.startsWith(FirstIds) then Vector(Vector(Long.box(7001)), Vector(Null))
      else Vector(plain)

    fake.wiki.firstRevisions(Seq(101L, 102L, 103L).map(PageId(_))) shouldBe
      Map(PageId(101) -> revision)
    fake.queries shouldBe Vector(FirstIds + "(?, ?, ?)", Selected + "r.rev_id IN (?)")
    fake.jdbc.bound shouldBe
      Vector(Vector(101L, 102L, 103L).map(Long.box), Vector(Long.box(7001)))
    fake.hosts.size shouldBe 1

  it should "be of the asked pages alone when histories are merged between the two queries" in:
    val later = row(7002, 101).updated(3, text("20260103030405"))
    val sameSecond = row(7009, 101)
    val fake = FakeReplicas.answering: asked =>
      if asked.startsWith(FirstIds) then
        Vector(7001L, 7002L, 7009L, 7005L).map(id => Vector(Long.box(id)))
      else Vector(sameSecond, plain, later, row(7005, 109))

    // Page 102's first revision is now on page 101, and page 103's on one that was not asked.
    fake.wiki.firstRevisions(Seq(101L, 102L, 103L).map(PageId(_))) shouldBe
      Map(PageId(101) -> revision)

  it should "be asked 500 pages at a time, and not at all for none" in:
    val fake = FakeReplicas()
    fake.wiki.firstRevisions(Seq.empty) shouldBe Map.empty
    fake.hosts shouldBe Vector.empty

    // No page has a revision, so the second query of each part is not asked.
    fake.wiki.firstRevisions((1L to 501L).map(PageId(_))) shouldBe Map.empty
    fake.jdbc.bound.map(_.size) shouldBe Vector(500, 1)
    fake.hosts.size shouldBe 1
