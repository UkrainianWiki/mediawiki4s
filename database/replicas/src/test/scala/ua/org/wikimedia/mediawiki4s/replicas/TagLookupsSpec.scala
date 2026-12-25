package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.id.RevisionId

class TagLookupsSpec extends AnyFlatSpec with Matchers:

  import FakeReplicas.text

  "tags" should "be found by their revisions" in:
    val fake = FakeReplicas(
      Vector(Long.box(7001), text("mw-reverted")),
      Vector(Long.box(7002), text("example")),
      Vector(Long.box(7001), text("example"))
    )

    fake.wiki.tagsOf(Seq(7001L, 7002L, 7003L).map(RevisionId(_))) shouldBe Map(
      RevisionId(7001) -> Set("mw-reverted", "example"),
      RevisionId(7002) -> Set("example")
    )
    fake.queries shouldBe Vector(
      "SELECT `ct_rev_id`, `ctd_name` FROM change_tag t " +
        "JOIN change_tag_def d ON d.ctd_id = t.ct_tag_id WHERE t.ct_rev_id IN (?, ?, ?)"
    )

  it should "be asked 500 at a time over one connection, and not at all for none" in:
    val fake = FakeReplicas()
    fake.wiki.tagsOf(Seq.empty) shouldBe Map.empty
    fake.hosts shouldBe Vector.empty

    fake.wiki.tagsOf((1L to 501L).map(RevisionId(_))) shouldBe Map.empty
    fake.jdbc.bound.map(_.size) shouldBe Vector(500, 1)
    fake.hosts.size shouldBe 1

  it should "name the column of a value that does not read" in:
    val fake = FakeReplicas(Vector(Long.box(7001), FakeJdbc.Null))

    the[ReplicaError] thrownBy fake.wiki.tagsOf(Seq(RevisionId(7001))) shouldBe
      ReplicaError.Unreadable("the revisions' tags", "ctd_name")
