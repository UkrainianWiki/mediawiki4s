package ua.org.wikimedia.mediawiki4s.pageviews

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class PageTableSpec extends AnyFlatSpec with Matchers:

  private val table = PageTable(
    Vector(
      PageViews(9, "Дев'ять", Views(1, 2)),
      PageViews(3, "Три", Views(30, 0)),
      PageViews(5, "П'ять", Views(10, 20))
    )
  )

  "PageTable" should "find a page by its id, with its title and views" in {
    table.size shouldBe 3
    table.find(5) shouldBe Some(PageViews(5, "П'ять", Views(10, 20)))
    table.viewsOf(9) shouldBe Some(Views(1, 2))
    table.find(4) shouldBe None
    table.viewsOf(10) shouldBe None
    table.total shouldBe 63
  }

  it should "list the most viewed first, then by page id" in {
    val tied = PageTable(
      Vector(PageViews(8, "b", Views(5, 0)), PageViews(2, "a", Views(0, 5)), table.find(9).get)
    )
    tied.mostViewed shouldBe Seq(2L, 8L, 9L)
    table.mostViewed shouldBe Seq(3L, 5L, 9L)
    table.toVector.map(_.pageId) shouldBe Vector(3L, 5L, 9L)
  }

  it should "give the most viewed pages, as many as asked and as there are" in {
    table.top(2) shouldBe Vector(
      PageViews(3, "Три", Views(30, 0)),
      PageViews(5, "П'ять", Views(10, 20))
    )
    table.top(10) shouldBe table.toVector
    table.top(0) shouldBe Vector.empty
  }

  it should "give every page by page id" in {
    val seen = Vector.newBuilder[Long]
    table.foreach(page => seen += page.pageId)
    seen.result() shouldBe Vector(3L, 5L, 9L)
  }

  it should "sum a page given twice, under its later title" in {
    val twice = PageTable(
      Vector(
        PageViews(1, "Old", Views(1, 2)),
        PageViews(2, "x", Views(1, 0)),
        PageViews(1, "New", Views(10, 20))
      )
    )
    twice.size shouldBe 2
    twice.find(1) shouldBe Some(PageViews(1, "New", Views(11, 22)))
  }

  it should "merge a newer table: views summed, the newer title kept" in {
    val newer =
      PageTable(Vector(PageViews(5, "Нова", Views(1, 1)), PageViews(1, "Один", Views(7, 0))))
    val merged = table.merge(newer)
    merged.toVector shouldBe Vector(
      PageViews(5, "Нова", Views(11, 21)),
      PageViews(3, "Три", Views(30, 0)),
      PageViews(1, "Один", Views(7, 0)),
      PageViews(9, "Дев'ять", Views(1, 2))
    )
    PageTable.Empty.merge(table) shouldBe table
    table.merge(PageTable.Empty) shouldBe table
  }

  it should "equal a table of the same pages, whatever order they were given in" in {
    PageTable(table.toVector.reverse) shouldBe table
    PageTable(table.toVector.reverse).hashCode shouldBe table.hashCode
    PageTable(Vector(PageViews(3, "Інша", Views(30, 0)))) should not be PageTable(
      Vector(PageViews(3, "Три", Views(30, 0)))
    )
  }

  it should "sort many rows as a stable sort does" in {
    val keys = Vector.tabulate(1000)(i => (i * 7919) % 13)
    val order = PageTable.sortedRows(keys.size)((one, other) => keys(one) < keys(other))
    order.toVector shouldBe keys.indices.sortBy(keys).toVector
  }
