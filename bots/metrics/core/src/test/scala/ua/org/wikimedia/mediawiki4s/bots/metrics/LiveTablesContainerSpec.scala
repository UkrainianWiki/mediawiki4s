package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.time.Instant

import scala.concurrent.duration.DurationInt

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.Container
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
    new ReplicaReads(FakeReads(), tables, _ => codec, () => Instant.now())(wiki)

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

  "An account" should "be found by its name" taggedAs Container in {
    val found = reads("commons.wikimedia").accounts(Vector("exampleUploader", "Nobody here"))
    found.keySet shouldBe Set("exampleUploader")
  }
