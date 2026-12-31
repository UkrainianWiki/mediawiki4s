package ua.org.wikimedia.mediawiki4s.bots.metrics.reads

import java.time.Instant

import scala.concurrent.duration.DurationInt

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.FakeReads
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Hashtag, Period}
import ua.org.wikimedia.mediawiki4s.Container
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.replicas.{NeedsReplicaContainer, ReplicaContainer}
import ua.org.wikimedia.mediawiki4s.title.*
import ua.org.wikimedia.mediawiki4s.title.NamespaceInfo.Case.FirstLetter

/** The bot's reads on the servers that stand for the replicas (`scripts/replica-container.sh`). */
class LiveTablesContainerSpec extends AnyFlatSpec with Matchers with NeedsReplicaContainer:

  private val codec = TitleCodec(
    Vector(
      NamespaceInfo(Namespace.Main, "", None, FirstLetter),
      NamespaceInfo(Namespace.Talk, "Обговорення", Some("Talk"), FirstLetter),
      NamespaceInfo(Namespace.File, "File", Some("File"), FirstLetter),
      NamespaceInfo(Namespace.Template, "Шаблон", Some("Template"), FirstLetter),
      NamespaceInfo(Namespace.Category, "Category", Some("Category"), FirstLetter)
    )
  )

  /** The replicas' lag there is that of a clock that stands still, so the reads are made as if at
    * its time.
    */
  private def tables(wiki: String): WikiTables =
    val live = LiveTables(ReplicaContainer.replicas.wiki(wiki))
    new WikiTables:
      export live.{lag as _, linksLag as _, *}
      def lag = 1.second
      def linksLag = 1.second

  private def reads(wiki: String): WikiReads =
    new ReplicaReads(FakeReads(), tables, _ => codec, (_, _, _) => Map.empty, () => Instant.now())(
      wiki
    )

  "The lags" should "be asked of both servers" taggedAs Container in {
    val live = LiveTables(ReplicaContainer.replicas.wiki("commons.wikimedia"))
    live.lag should be >= 0.seconds
    live.linksLag should be >= 0.seconds
  }

  "A category" should "be read from the links' server" taggedAs Container in {
    val read = reads("commons.wikimedia").category("example files")
    read.pages.map(_.ns) shouldBe Vector(Namespace.File)
    read.subcategories shouldBe 1
  }

  "The files of a category" should "have who uploaded them first" taggedAs Container in {
    val files = reads("commons.wikimedia").files("Example files", false)
    files.foreach(_.uploaded should not be empty)
    files.size should be <= 1
  }

  "The pages with a template" should "be articles and talk pages" taggedAs Container in {
    reads("uk.wikipedia").template("приклад з 'лапками'").map(_.ns) shouldBe
      Vector(Namespace.Main, Namespace.Main, Namespace.Talk)
  }

  private val All =
    Period(Instant.parse("2000-01-01T00:00:00Z"), Instant.parse("2027-01-01T00:00:00Z"))

  private val page =
    PageFacts(PageId(101), Namespace.Main, PageTitle("Example"), redirect = false)

  "The edits of a page" should "be in order, the first by who began it" taggedAs Container in {
    val wiki = reads("uk.wikipedia")
    val edits = wiki.edits(Vector(page), All)(page.id)
    edits should have size 3
    edits.map(_.at) shouldBe sorted
    edits.map(_.actor) should contain(Actor.Ip)
    wiki.creators(Vector(page)).get(page.id) shouldBe edits.headOption.map(_.actor)
    wiki.begun(Vector(page), All).get(page.id).map(_.at) shouldBe edits.headOption.map(_.at)
  }

  "Who edited" should "be found among names" taggedAs Container in {
    reads("uk.wikipedia").editedIn(Set("192.0.2.1", "Nobody here"), All) shouldBe Set("192.0.2.1")
  }

  "Edits with a hashtag" should "be found in any case, with their pages" taggedAs Container in {
    val January =
      Period(Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-02-01T00:00:00Z"))
    def found(tag: String) =
      reads("uk.wikipedia").allTagged(Hashtag.of(tag).get, January).toVector.flatMap(_.edits)
    found("#ПРИКЛАД").map((actor, edit) => (actor, edit.pageId, edit.reverted)) shouldBe
      Vector((Actor.Ip, Some(page.id), true))
    found("#при") shouldBe empty
  }

  "An account" should "be found by its name" taggedAs Container in {
    val found = reads("commons.wikimedia").accounts(Vector("exampleUploader", "Nobody here"))
    found.keySet shouldBe Set("exampleUploader")
  }
