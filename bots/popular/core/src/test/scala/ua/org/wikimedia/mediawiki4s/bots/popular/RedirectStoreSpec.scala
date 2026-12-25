package ua.org.wikimedia.mediawiki4s.bots.popular

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import java.io.{BufferedReader, InputStreamReader, OutputStreamWriter}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.{Duration, Instant, LocalDate}
import java.util.zip.{GZIPInputStream, GZIPOutputStream}

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.PageId

class RedirectStoreSpec extends AnyFlatSpec with Matchers:

  private val At = Instant.parse("2026-01-02T03:04:05Z")
  private val Wiki = "xx.wikipedia"

  private def targets(pairs: (Long, String)*): RedirectTargets =
    targetsFrom(RedirectSource.Api, pairs*)

  private def targetsFrom(source: RedirectSource, pairs: (Long, String)*): RedirectTargets =
    val builder = RedirectTargets.builder(At, source)
    pairs.foreach((id, target) => builder.add(PageId(id), PageTitle(target)))
    builder.result()

  private def listed(redirects: RedirectTargets): Vector[(PageId, String)] =
    val rows = Vector.newBuilder[(PageId, String)]
    redirects.foreach((id, target) => rows += (id -> target.value))
    rows.result()

  private def folder(): Path = Files.createTempDirectory("redirect-store")

  private def lines(path: Path): Vector[String] =
    Using.resource(
      BufferedReader(InputStreamReader(GZIPInputStream(Files.newInputStream(path)), UTF_8))
    )(
      _.lines.iterator.asScala.toVector
    )

  private def rewrite(path: Path, content: Vector[String]): Unit =
    Using.resource(OutputStreamWriter(GZIPOutputStream(Files.newOutputStream(path)), UTF_8))(out =>
      content.foreach(line => out.write(line + "\n"))
    )

  "RedirectTargets" should "keep each redirect once, in id order, with its target" in {
    val redirects = targets(9L -> "B", 3L -> "A", 5L -> "A", 9L -> "C")
    redirects.size shouldBe 3
    redirects.targetOf(PageId(9)) shouldBe Some("C")
    redirects.targetOf(PageId(4)) shouldBe None
    listed(redirects) shouldBe Vector(PageId(3) -> "A", PageId(5) -> "A", PageId(9) -> "C")
    redirects.readAt shouldBe At
  }

  it should "store a target title once however many redirects lead to it" in {
    val redirects = targets((1L to 10000L).map(_ -> "A")*)
    redirects.size shouldBe 10000
    redirects.titleByteCount shouldBe "A".getBytes(UTF_8).length
  }

  "RedirectStore" should "give back the redirects it saved, with the time they were read" in {
    val store = RedirectStore(folder())
    store.saveRedirects(Wiki, targets(3L -> "A", 5L -> "Приклад сторінки"))
    val loaded = store.loadRedirects(Wiki, At.plusSeconds(60))
    loaded.map(listed) shouldBe Some(Vector(PageId(3) -> "A", PageId(5) -> "Приклад сторінки"))
    loaded.map(_.readAt) shouldBe Some(At)
  }

  it should "not use a list a day old or more" in {
    val store = RedirectStore(folder())
    store.saveRedirects(Wiki, targets(3L -> "A"))
    store.loadRedirects(Wiki, At.plus(RedirectStore.MaxAge)) shouldBe None
  }

  it should "not use a list first read a day ago or more, however lately it was brought up to date" in {
    val store = RedirectStore(folder())
    val later = At.plus(Duration.ofHours(23))
    store.saveRedirects(Wiki, targets(3L -> "A").updated(RedirectChanges.None, later))
    val loaded = store.loadRedirects(Wiki, later.plusSeconds(60))
    loaded.map(_.readAt) shouldBe Some(later)
    loaded.map(_.firstReadAt) shouldBe Some(At)
    store.loadRedirects(Wiki, At.plus(RedirectStore.MaxAge)) shouldBe None
  }

  it should "not use a list dated after now" in {
    val store = RedirectStore(folder())
    store.saveRedirects(Wiki, targets(3L -> "A"))
    store.loadRedirects(Wiki, At.minusSeconds(1)) shouldBe None
  }

  it should "not give one wiki's list for another" in {
    val store = RedirectStore(folder())
    store.saveRedirects(Wiki, targets(3L -> "A"))
    store.loadRedirects("yy.wikipedia", At.plusSeconds(60)) shouldBe None
  }

  it should "not use a file cut short or of another format" in {
    val root = folder()
    val store = RedirectStore(root)
    store.saveRedirects(Wiki, targets(3L -> "A", 5L -> "B"))
    val path = root.resolve(s"$Wiki.redirects.tsv.gz")
    val saved = lines(path)
    rewrite(path, saved.dropRight(1))
    store.loadRedirects(Wiki, At.plusSeconds(60)) shouldBe None
    rewrite(path, saved.updated(0, saved.head.replace("\t3\t", "\t2\t")))
    store.loadRedirects(Wiki, At.plusSeconds(60)) shouldBe None
  }

  it should "keep where the redirects came from" in {
    val store = RedirectStore(folder())
    val dumped = RedirectSource.Dump(LocalDate.of(2026, 1, 1))
    store.saveRedirects(Wiki, targetsFrom(dumped, 3L -> "A"))
    store.loadRedirects(Wiki, At.plusSeconds(60)).map(_.source) shouldBe Some(dumped)
    store.saveRedirects(Wiki, targets(3L -> "A"))
    store.loadRedirects(Wiki, At.plusSeconds(60)).map(_.source) shouldBe Some(RedirectSource.Api)
  }

  it should "leave no temporary file behind" in {
    val root = folder()
    RedirectStore(root).saveRedirects(Wiki, targets(3L -> "A"))
    Using.resource(Files.list(root))(
      _.iterator.asScala.map(_.getFileName.toString).toVector
    ) shouldBe
      Vector(s"$Wiki.redirects.tsv.gz")
  }

  it should "keep a resolved title named end, which a case-sensitive wiki may have" in {
    val store = RedirectStore(folder())
    val articles =
      Map(PageTitle("end") -> Resolution(Some(Article(PageId(7), PageTitle("end"))), Vector.empty))
    store.saveArticles(Wiki, At, articles)
    store.loadArticles(Wiki, At) shouldBe articles
  }

  it should "give back the resolved titles, with the titles they passed, for the same list only" in {
    val store = RedirectStore(folder())
    val articles = Map(
      PageTitle("A") -> Resolution(
        Some(Article(PageId(7), PageTitle("Приклад"))),
        Vector(PageTitle("Приклад"))
      ),
      PageTitle("Old A") -> Resolution(
        Some(Article(PageId(7), PageTitle("Приклад"))),
        Vector(PageTitle("A"), PageTitle("Приклад"))
      ),
      PageTitle("Elsewhere") -> Resolution(None, Vector(PageTitle("Project:Elsewhere"))),
      PageTitle("Main Page") -> Resolution(None, Vector.empty)
    )
    store.saveArticles(Wiki, At, articles)
    store.loadArticles(Wiki, At) shouldBe articles
    store.loadArticles(Wiki, At.plusSeconds(1)) shouldBe empty
    store.loadArticles("yy.wikipedia", At) shouldBe empty
  }
