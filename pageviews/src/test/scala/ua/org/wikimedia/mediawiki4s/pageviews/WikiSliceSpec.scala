package ua.org.wikimedia.mediawiki4s.pageviews

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class WikiSliceSpec extends AnyFlatSpec with Matchers:

  private val earlier = DumpBytes.rows("aa.example", 60000)
  private val first = DumpBytes.rows("xx.examplea", 3)
  private val wanted = DumpBytes.rows("xx.wiki", 20000)
  private val later = DumpBytes.rows("zz.example", 120000)
  private lazy val file = DumpBytes.bzip2(earlier ++ first ++ wanted ++ later)

  private def read(source: RangeSource, wiki: String): Vector[String] =
    val lines = Vector.newBuilder[String]
    WikiSlice(source, wiki, 3).foreach(lines += _)
    lines.result()

  "foreach" should "give a wiki's lines and no other, in order" in {
    read(DumpBytes.InMemory(file), "xx.wiki") shouldBe wanted
    read(DumpBytes.InMemory(file), "xx.examplea") shouldBe first
  }

  it should "give the first and the last wiki of a file whole" in {
    read(DumpBytes.InMemory(file), "aa.example") shouldBe earlier
    read(DumpBytes.InMemory(file), "zz.example") shouldBe later
  }

  it should "give nothing for a wiki the file lacks" in {
    for wiki <- Vector("a", "mm.example", "zzz") do
      read(DumpBytes.InMemory(file), wiki) shouldBe empty
  }

  "foreachPart" should "give the work's results in the file's order, every line once" in {
    val parts = Vector.newBuilder[Vector[String]]
    WikiSlice(DumpBytes.InMemory(file), "xx.wiki", 3).foreachPart(identity)(parts += _)
    val all = parts.result()
    all.size should be > 1
    all.flatten shouldBe wanted
  }

  "foreach" should "refuse a file that ends inside a block" in {
    val cut = DumpBytes.InMemory(file.dropRight(5000))
    a[PageviewsError.Damaged] should be thrownBy read(cut, "zz.example")
  }
