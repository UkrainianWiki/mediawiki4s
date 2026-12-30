package ua.org.wikimedia.mediawiki4s.pageviews

import java.io.{IOException, OutputStreamWriter}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.YearMonth
import java.util.zip.GZIPOutputStream

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.PageTitle

class SliceCountsSpec extends AnyFlatSpec with Matchers:
  import SliceCounts.Row

  private val GzipMagic = Array[Byte](0x1f, 0x8b.toByte, 8)

  private def count(lines: String*): SliceCounts =
    val collector = SliceCounts.Collector()
    lines.foreach(line => collector.add(SliceCounts.Row.parse(line)))
    collector.result("xx.wiki", DumpFile(DumpSpan.Month(YearMonth.of(2026, 1)), Agent.User), "v1")

  private val counts = count(
    "xx.wiki Приклад 7 desktop 10 A10",
    "xx.wiki Приклад 7 mobile-web 20 A20",
    "xx.wiki Приклад 7 mobile-app 1 A1",
    "xx.wiki Стара_назва 7 desktop 4 A4", // a redirect: the target's id
    "xx.wiki - 7 desktop 900 A900", // a title that was not recorded
    "xx.wiki Приклад null desktop 2 A2", // no id, but the title is a page's
    "xx.wiki Приклад desktop 3 A3", // no id column at all
    "xx.wiki Спеціальна:Пошук null desktop 50 A50",
    "xx.wiki Інша 8 desktop 5 A5"
  )

  "Collector" should "sum a page's views under every title and access method" in {
    counts.pages.toVector shouldBe Vector(
      PageViews(PageId(7), PageTitle("Приклад"), Views(desktop = 919, mobile = 21)),
      PageViews(PageId(8), PageTitle("Інша"), Views(5, 0))
    )
  }

  it should "keep the views that belong to no page as a sum" in {
    counts.unattributed shouldBe 50
    counts.total shouldBe 995
  }

  it should "name a page by its most viewed title, views without an id included" in {
    count(
      "xx.wiki A 1 desktop 5 A5",
      "xx.wiki B 1 desktop 4 A4",
      "xx.wiki B null desktop 100 A100"
    ).pages.toVector shouldBe Vector(PageViews(PageId(1), PageTitle("B"), Views(109, 0)))
  }

  it should "break a tie of views by title, then by the lower page id" in {
    count("xx.wiki Б 1 desktop 5 A5", "xx.wiki А 1 desktop 5 A5").pages.toVector shouldBe
      Vector(PageViews(PageId(1), PageTitle("А"), Views(10, 0)))
    // One title read under two ids, as often: the views without an id go to the lower id.
    count(
      "xx.wiki Спільна 2 desktop 5 A5",
      "xx.wiki Спільна 1 desktop 5 A5",
      "xx.wiki Спільна null desktop 7 A7"
    ).pages.toVector shouldBe
      Vector(
        PageViews(PageId(1), PageTitle("Спільна"), Views(12, 0)),
        PageViews(PageId(2), PageTitle("Спільна"), Views(5, 0))
      )
  }

  "Row.parse" should "read a row with an id, with null for one and without the column" in {
    Row.parse("xx.wiki Приклад 7 desktop 10 A10") shouldBe Row(
      "Приклад",
      Some(PageId(7)),
      Views(10, 0)
    )
    Row.parse("xx.wiki Приклад 7 mobile-web 20 A20") shouldBe Row(
      "Приклад",
      Some(PageId(7)),
      Views(0, 20)
    )
    Row.parse("xx.wiki Приклад 7 mobile-app 1 A1") shouldBe Row(
      "Приклад",
      Some(PageId(7)),
      Views(0, 1)
    )
    Row.parse("xx.wiki Приклад null desktop 2 A2") shouldBe Row("Приклад", None, Views(2, 0))
    Row.parse("xx.wiki Приклад desktop 3 A3") shouldBe Row("Приклад", None, Views(3, 0))
  }

  it should "leave out spaces at the end of a row, as split does" in {
    Row.parse("xx.wiki A 7 desktop 1 A1  ") shouldBe Row("A", Some(PageId(7)), Views(1, 0))
    Row.parse("xx.wiki A desktop 1 A1 ") shouldBe Row("A", None, Views(1, 0))
    a[PageviewsError.Damaged] should be thrownBy Row.parse("xx.wiki A desktop 1 ")
  }

  it should "read an id that is not a whole number, or is too large for one, as none" in {
    Row.parse("xx.wiki A x7 desktop 1 A1").pageId shouldBe None
    Row.parse("xx.wiki A 7x desktop 1 A1").pageId shouldBe None
    Row.parse("xx.wiki A 99999999999999999999 desktop 1 A1").pageId shouldBe None
    Row.parse("xx.wiki A +7 desktop 1 A1").pageId shouldBe Some(PageId(7))
    Row.parse("xx.wiki A \u0667 desktop 1 A1").pageId shouldBe Some(
      PageId(7)
    ) // ARABIC-INDIC DIGIT SEVEN
    Row.parse("xx.wiki A - desktop 1 A1").pageId shouldBe None
  }

  it should "refuse a count that is not a whole number, and a row of other columns" in {
    Vector(
      "",
      "xx.wiki A desktop",
      "xx.wiki A 7 desktop 1.5 A1",
      "xx.wiki A 7 desktop  A1",
      "xx.wiki A 7 desktop 99999999999999999999 A1",
      "xx.wiki A 7 desktop 1 A1 more",
      "xx.wiki A desktop x A1"
    ).foreach(line => a[PageviewsError.Damaged] should be thrownBy Row.parse(line))
  }

  "Collector" should "refuse a row it cannot read" in {
    a[PageviewsError.Damaged] should be thrownBy count("xx.wiki Приклад")
    a[PageviewsError.Damaged] should be thrownBy count("xx.wiki Приклад 7 desktop many A1")
  }

  private def inFolder(test: Path => Unit): Unit =
    val folder = Files.createTempDirectory("slices")
    try test(folder)
    finally
      val files = Files.walk(folder)
      try files.iterator.asScala.toVector.reverse.foreach(Files.delete)
      finally files.close()

  "SliceStore" should "give back what it saved, for the same version only" in inFolder { folder =>
    val store = SliceStore(folder)
    store.load(counts.wiki, counts.file, "v1") shouldBe None
    store.save(counts)
    store.load(counts.wiki, counts.file, "v1") shouldBe Some(counts)
    store.load(counts.wiki, counts.file, "v2") shouldBe None
    store.load("yy.wiki", counts.file, "v1") shouldBe None
  }

  it should "ignore a file that is not gzipped" in inFolder { folder =>
    Files.createDirectories(folder.resolve("xx.wiki"))
    Files.write(
      folder.resolve("xx.wiki").resolve("pageviews-202601-user.counts-2.tsv.gz"),
      Array[Byte](1, 2)
    )
    SliceStore(folder).load(counts.wiki, counts.file, "v1") shouldBe None
  }

  it should "leave the counts of another format where they are" in inFolder { folder =>
    val other = folder.resolve("xx.wiki").resolve("pageviews-202601-user.counts-1.tsv.gz")
    Files.createDirectories(other.getParent)
    Files.write(other, Array[Byte](1, 2, 3))
    SliceStore(folder).save(counts)
    Files.readAllBytes(other).toVector shouldBe Vector[Byte](1, 2, 3)
  }

  "SliceStore" should "give back the kept lines of the same version only" in inFolder { folder =>
    val store = SliceStore(folder)
    val lines =
      Vector("xx.wiki A 1 desktop 5 A5", "xx.wiki B 2 desktop 4 A4", "xx.wiki C 3 desktop 1 A1")
    store.writeLines("xx.wiki", counts.file, "v1") { keep =>
      keep(SliceStore.pack(lines.take(2)))
      keep(SliceStore.pack(lines.drop(2)))
    }
    def read(version: String) =
      val got = Vector.newBuilder[String]
      val kept = store.readLines("xx.wiki", counts.file, version)(got += _)
      (kept, got.result())
    read("v1") shouldBe (true, lines)
    read("v2") shouldBe (false, Vector.empty)
  }

  it should "read kept lines in one gzip stream, as they were first kept" in inFolder { folder =>
    val path = folder.resolve("xx.wiki").resolve("pageviews-202601-user.lines.gz")
    Files.createDirectories(path.getParent)
    Using.resource(OutputStreamWriter(GZIPOutputStream(Files.newOutputStream(path)), UTF_8))(
      _.write("pageviews-lines-1\tv1\nxx.wiki A 1 desktop 5 A5\n")
    )
    val got = Vector.newBuilder[String]
    SliceStore(folder).readLines("xx.wiki", counts.file, "v1")(got += _) shouldBe true
    got.result() shouldBe Vector("xx.wiki A 1 desktop 5 A5")
  }

  it should "remove kept lines that lack their end, and say so" in inFolder { folder =>
    val store = SliceStore(folder)
    store.writeLines("xx.wiki", counts.file, "v1")(
      _(SliceStore.pack(Vector("xx.wiki A 1 desktop 5 A5")))
    )
    val path = folder.resolve("xx.wiki").resolve("pageviews-202601-user.lines.gz")
    val bytes = Files.readAllBytes(path)
    // Each member starts with gzip's magic bytes: without the last one, the end mark is gone.
    val lastMember = bytes.indices.filter(i => bytes.slice(i, i + 3).sameElements(GzipMagic)).last
    Files.write(path, bytes.take(lastMember))
    a[PageviewsError.Damaged] should be thrownBy store.readLines("xx.wiki", counts.file, "v1")(_ =>
      ()
    )
    Files.exists(path) shouldBe false
  }

  it should "leave a failure of the caller's own to the caller" in inFolder { folder =>
    val store = SliceStore(folder)
    store.writeLines("xx.wiki", counts.file, "v1")(
      _(SliceStore.pack(Vector("xx.wiki A 1 desktop 5 A5")))
    )
    an[IOException] should be thrownBy
      store.readLines("xx.wiki", counts.file, "v1")(_ => throw IOException("the caller's disk"))
    store.readLines("xx.wiki", counts.file, "v1")(_ => ()) shouldBe true
  }

  "defaultFolder" should "follow XDG_CACHE_HOME, else the home folder" in {
    SliceStore.defaultFolder(Map("XDG_CACHE_HOME" -> "/cache")) shouldBe
      Path.of("/cache", "mediawiki4s", "pageviews")
    SliceStore.defaultFolder(Map("XDG_CACHE_HOME" -> "")) shouldBe
      Path.of(sys.props("user.home"), ".cache", "mediawiki4s", "pageviews")
  }

  it should "ignore a file with more rows than its header counts, also of one page" in inFolder {
    folder =>
      val saved = folder.resolve("xx.wiki").resolve("pageviews-202601-user.counts-2.tsv.gz")
      Files.createDirectories(saved.getParent)
      def write(text: String): Unit =
        val gzip = GZIPOutputStream(Files.newOutputStream(saved))
        try gzip.write(text.getBytes(UTF_8))
        finally gzip.close()
      val store = SliceStore(folder)
      write("counts-2\tv1\t1\t0\n1\t10\t0\tA\n")
      store.load(counts.wiki, counts.file, "v1").map(_.pages.toVector) shouldBe
        Some(Vector(PageViews(PageId(1), PageTitle("A"), Views(10, 0))))
      write("counts-2\tv1\t1\t0\n1\t10\t0\tA\n1\t10\t0\tA\n")
      store.load(counts.wiki, counts.file, "v1") shouldBe None
      // A damaged header that claims far more rows than the file holds is refused, without
      // asking for arrays of the size it claims.
      write("counts-2\tv1\t2000000000\t0\n1\t10\t0\tA\n")
      store.load(counts.wiki, counts.file, "v1") shouldBe None
      // Nor one that claims a negative count, whose title bytes would wrap round to billions.
      write("counts-2\tv1\t-50000000\t0\n1\t10\t0\tA\n")
      store.load(counts.wiki, counts.file, "v1") shouldBe None
  }

  "SliceStore" should "ignore a damaged file" in inFolder { folder =>
    val store = SliceStore(folder)
    store.save(counts)
    val saved = folder.resolve("xx.wiki").resolve("pageviews-202601-user.counts-2.tsv.gz")
    Files.write(saved, Files.readAllBytes(saved).dropRight(12))
    store.load(counts.wiki, counts.file, "v1") shouldBe None
  }
