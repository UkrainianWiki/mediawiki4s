package ua.org.wikimedia.mediawiki4s.bots.oversight.site

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.compiletime.testing.typeCheckErrors
import sttp.client4.*
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.id.{LogId, RevisionId}

/** An item's kind decides the type of its id. */
class KindSpec extends AnyFlatSpec with Matchers:

  private val site = Site("example", uri"http://localhost/api.php")

  "Kind.refine" should "give an item of its kind and nothing of another" in {
    val rev: ItemRef[?] = ItemRef(site, Kind.Revision, RevisionId(5), None, None)
    Kind.refine(Kind.Revision, rev) shouldBe Some(rev)
    Kind.refine(Kind.Archive, rev) shouldBe None
    Kind.refine(Kind.Logging, rev) shouldBe None
    val log: ItemRef[?] = ItemRef(site, Kind.Logging, LogId(5), None, None)
    Kind.refine(Kind.Logging, log).map(_.id) shouldBe Some(LogId(5))
    Kind.refine(Kind.Revision, log) shouldBe None
  }

  "an ItemKey" should "not mix kinds" in {
    typeCheckErrors("ItemKey(Kind.Logging, RevisionId(5))") should not be empty
    typeCheckErrors("ItemKey(Kind.Revision, 5L)") should not be empty
    typeCheckErrors("ItemKey(Kind.Logging, 5L)") should not be empty
    typeCheckErrors("ItemKey(Kind.Revision, LogId(5))") should not be empty
    typeCheckErrors("ItemKey(Kind.Archive, RevisionId(5))") shouldBe empty
  }

  it should "tell a revision from a deleted revision of the same id" in {
    ItemKey(Kind.Revision, RevisionId(5)) should not be ItemKey(Kind.Archive, RevisionId(5))
  }

  it should "tell a log entry from a revision of the same number" in {
    ItemKey(Kind.Logging, LogId(5)) should not be ItemKey(Kind.Revision, RevisionId(5))
  }
