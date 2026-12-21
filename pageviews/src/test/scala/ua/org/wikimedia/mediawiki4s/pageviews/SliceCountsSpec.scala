package ua.org.wikimedia.mediawiki4s.pageviews

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class SliceCountsSpec extends AnyFlatSpec with Matchers:

  private def count(lines: String*): SliceCounts =
    val collector = SliceCounts.Collector()
    lines.foreach(line => collector.add(SliceCounts.Row.parse(line)))
    collector.result("xx.wiki", "pageviews-202601-user.bz2", "v1")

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
    counts.pages shouldBe Vector(
      PageViews(7, "Приклад", Views(desktop = 919, mobile = 21)),
      PageViews(8, "Інша", Views(5, 0))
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
    ).pages shouldBe Vector(PageViews(1, "B", Views(109, 0)))
  }

  it should "refuse a row it cannot read" in {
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
      folder.resolve("xx.wiki").resolve("pageviews-202601-user.tsv.gz"),
      Array[Byte](1, 2)
    )
    SliceStore(folder).load(counts.wiki, counts.file, "v1") shouldBe None
  }

  it should "ignore a damaged file" in inFolder { folder =>
    val store = SliceStore(folder)
    store.save(counts)
    val saved = folder.resolve("xx.wiki").resolve("pageviews-202601-user.tsv.gz")
    Files.write(saved, Files.readAllBytes(saved).dropRight(12))
    store.load(counts.wiki, counts.file, "v1") shouldBe None
  }
