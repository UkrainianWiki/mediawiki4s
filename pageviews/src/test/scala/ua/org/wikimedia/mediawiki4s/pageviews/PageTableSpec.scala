package ua.org.wikimedia.mediawiki4s.pageviews

import scala.compiletime.testing.typeCheckErrors

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.PageTitle

class PageTableSpec extends AnyFlatSpec with Matchers:

  private val table = PageTable(
    Vector(
      PageViews(PageId(9), PageTitle("Дев'ять"), Views(1, 2)),
      PageViews(PageId(3), PageTitle("Три"), Views(30, 0)),
      PageViews(PageId(5), PageTitle("П'ять"), Views(10, 20))
    )
  )

  "PageTable" should "give a title as a page's title, an underscore as a space" in {
    val builder = PageTable.Builder()
    builder.add(PageId(1), "Main_Page", Views(1, 1))
    builder.result().top(1).map(_.title) shouldBe Vector(PageTitle("Main Page"))
  }

  it should "find a page by its id, with its title and views" in {
    table.size shouldBe 3
    table.find(PageId(5)) shouldBe Some(PageViews(PageId(5), PageTitle("П'ять"), Views(10, 20)))
    table.viewsOf(PageId(9)) shouldBe Some(Views(1, 2))
    table.find(PageId(4)) shouldBe None
    table.viewsOf(PageId(10)) shouldBe None
    table.total shouldBe 63
  }

  it should "list the most viewed first, then by page id" in {
    val tied = PageTable(
      Vector(
        PageViews(PageId(8), PageTitle("b"), Views(5, 0)),
        PageViews(PageId(2), PageTitle("a"), Views(0, 5)),
        table.find(PageId(9)).get
      )
    )
    tied.mostViewed shouldBe Seq(2L, 8L, 9L)
    table.mostViewed shouldBe Seq(3L, 5L, 9L)
    table.toVector.map(_.pageId) shouldBe Vector(PageId(3), PageId(5), PageId(9))
  }

  it should "give the most viewed pages, as many as asked and as there are" in {
    table.top(2) shouldBe Vector(
      PageViews(PageId(3), PageTitle("Три"), Views(30, 0)),
      PageViews(PageId(5), PageTitle("П'ять"), Views(10, 20))
    )
    table.top(10) shouldBe table.toVector
    table.top(0) shouldBe Vector.empty
  }

  it should "give every page by page id" in {
    val seen = Vector.newBuilder[PageId]
    table.foreach(page => seen += page.pageId)
    seen.result() shouldBe Vector(PageId(3), PageId(5), PageId(9))
  }

  it should "sum a page given twice, under its later title" in {
    val twice = PageTable(
      Vector(
        PageViews(PageId(1), PageTitle("Old"), Views(1, 2)),
        PageViews(PageId(2), PageTitle("x"), Views(1, 0)),
        PageViews(PageId(1), PageTitle("New"), Views(10, 20))
      )
    )
    twice.size shouldBe 2
    twice.find(PageId(1)) shouldBe Some(PageViews(PageId(1), PageTitle("New"), Views(11, 22)))
  }

  it should "merge a newer table: views summed, the newer title kept" in {
    val newer =
      PageTable(
        Vector(
          PageViews(PageId(5), PageTitle("Нова"), Views(1, 1)),
          PageViews(PageId(1), PageTitle("Один"), Views(7, 0))
        )
      )
    val merged = table.merge(newer)
    merged.toVector shouldBe Vector(
      PageViews(PageId(5), PageTitle("Нова"), Views(11, 21)),
      PageViews(PageId(3), PageTitle("Три"), Views(30, 0)),
      PageViews(PageId(1), PageTitle("Один"), Views(7, 0)),
      PageViews(PageId(9), PageTitle("Дев'ять"), Views(1, 2))
    )
    PageTable.Empty.merge(table) shouldBe table
    table.merge(PageTable.Empty) shouldBe table
  }

  it should "merge into arrays of exactly its rows and titles" in {
    val newer =
      PageTable(
        Vector(
          PageViews(PageId(5), PageTitle("Нова"), Views(1, 1)),
          PageViews(PageId(4), PageTitle("Чотири"), Views(2, 0))
        )
      )
    table.merge(newer) shouldBe PageTable(table.toVector ++ newer.toVector)
  }

  "PageId" should "be neither taken for a plain number nor given as one" in {
    typeCheckErrors("PageTable.Empty.viewsOf(5L)") should not be empty
    typeCheckErrors("val views: Long = PageId(5)") should not be empty
    typeCheckErrors("PageTable.Empty.viewsOf(PageId(5))") shouldBe empty
    PageId(5).value shouldBe 5L
    Vector(PageId(9), PageId(2), PageId(5)).sorted shouldBe Vector(PageId(2), PageId(5), PageId(9))
  }

  "PageTable.Builder" should "give the same table whatever room it is told to expect" in {
    def built(builder: PageTable.Builder) =
      (1 to 50).foreach(id => builder.add(PageId(id), s"Сторінка $id", Views(id, 0)))
      builder.result()
    built(PageTable.Builder(3, 2)) shouldBe built(PageTable.Builder())
    built(PageTable.Builder(50, 1000)) shouldBe built(PageTable.Builder())
  }

  "PageTable.Sum" should "sum tables as merging them one after another does" in {
    val tables = Vector(
      table,
      PageTable(
        Vector(
          PageViews(PageId(5), PageTitle("Нова"), Views(1, 1)),
          PageViews(PageId(1), PageTitle("Один"), Views(7, 0))
        )
      ),
      PageTable.Empty,
      PageTable(
        Vector(
          PageViews(PageId(9), PageTitle("Дев'ять"), Views(4, 4)),
          PageViews(PageId(20), PageTitle("Двадцять"), Views(0, 1))
        )
      )
    )
    val sum = PageTable.Sum()
    tables.foreach(sum.add)
    sum.result() shouldBe tables.foldLeft(PageTable.Empty)(_.merge(_))
    PageTable.Sum().result() shouldBe PageTable.Empty
  }

  it should "grow its arrays when a sum outgrows them" in {
    val days = (1 to 20).map { day =>
      PageTable(
        (1 to day * 7).map(id =>
          PageViews(PageId(id.toLong * day), PageTitle(s"Сторінка $id"), Views(day, 1))
        )
      )
    }
    val sum = PageTable.Sum(2, 3)
    days.foreach(sum.add)
    sum.result() shouldBe days.foldLeft(PageTable.Empty)(_.merge(_))
  }

  it should "give a result that later sums leave as it was" in {
    val sum = PageTable.Sum()
    sum.add(table)
    val first = sum.result()
    sum.add(PageTable(Vector(PageViews(PageId(3), PageTitle("Інша"), Views(1, 1)))))
    sum.add(PageTable(Vector(PageViews(PageId(4), PageTitle("Чотири"), Views(1, 1)))))
    first shouldBe table
  }

  it should "equal a table of the same pages, whatever order they were given in" in {
    PageTable(table.toVector.reverse) shouldBe table
    PageTable(table.toVector.reverse).hashCode shouldBe table.hashCode
    PageTable(
      Vector(PageViews(PageId(3), PageTitle("Інша"), Views(30, 0)))
    ) should not be PageTable(
      Vector(PageViews(PageId(3), PageTitle("Три"), Views(30, 0)))
    )
  }

  it should "sort many rows as a stable sort does" in {
    val keys = Vector.tabulate(1000)(i => (i * 7919) % 13)
    val order = PageTable.sortedRows(keys.size)((one, other) => keys(one) < keys(other))
    order.toVector shouldBe keys.indices.sortBy(keys).toVector
  }
