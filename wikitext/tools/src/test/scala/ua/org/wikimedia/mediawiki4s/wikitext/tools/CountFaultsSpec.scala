package ua.org.wikimedia.mediawiki4s.wikitext.tools

import java.nio.file.{Files, Path}

import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.pages.PageFile
import ua.org.wikimedia.mediawiki4s.wikitext.Span
import ua.org.wikimedia.mediawiki4s.wikitext.tools.MadeWiki.*

class CountFaultsSpec extends AnyFlatSpec with Matchers:

  private val wiki = CountedWiki.read(siteInfo)

  private def counted(pages: String*)(
      every: Int = 1,
      drawn: Int = 9,
      seed: Int = 1,
      threads: Int = 2
  ): FaultsFound =
    Using.resource(MadeFile(file(pages*))): made =>
      CountFaults(wiki, threads, every, drawn, seed).of(Vector(PageFile(made.path)))

  private final class MadeFile(bytes: Array[Byte]) extends AutoCloseable:
    val path: Path = Files.write(Files.createTempFile("made-wiki", ".xml.bz2"), bytes)
    def close(): Unit = Files.delete(path)

  private val made = Vector(
    page(1, "Стаття", "{{Перший|a=1|a=1}} {{Перший|a=1|a=2}} [[b"),
    page(2, "Друга", "a]] [[b]] c]] d}} <ref>e"),
    page(3, "Третя", "{{Перший|a=1}}"),
    redirect(4, "Четверта", "Друга"),
    page(5, "Шаблон:Перший", "{{a"),
    page(6, "П'ята", "<ref>a</ref></ref> -->")
  )

  "The count" should "have the articles with each kind of fault, and how many faults" in {
    val found = counted(made*)()
    found.pages shouldBe 4
    found.broken shouldBe 3
    found.counts.map((name, count) => (name.kind, name.detail, count.pages, count.faults)) shouldBe
      Vector(
        ("DoubledParameter", "other value", 1, 1),
        ("DoubledParameter", "same value", 1, 1),
        ("StrayEnd -->", "", 1, 1),
        ("StrayEnd ]]", "", 1, 2),
        ("StrayEnd of a tag", "</ref>", 1, 1),
        ("StrayEnd }}", "", 1, 1),
        ("UnclosedLink", "", 1, 1),
        ("UnclosedTag", "<ref>", 1, 1)
      )
  }

  it should "be the same on one thread and on several" in {
    counted(made*)(threads = 1) shouldBe counted(made*)(threads = 4)
  }

  it should "take the articles whose ids every so many have" in {
    counted(made*)(every = 2).pages shouldBe 2
  }

  "The sample" should "have so many faults of each kind, each with its place" in {
    val drawn = counted(made*)(drawn = 1).sample
    drawn.map(_.name.kind) shouldBe Vector(
      "DoubledParameter",
      "StrayEnd -->",
      "StrayEnd ]]",
      "StrayEnd of a tag",
      "StrayEnd }}",
      "UnclosedLink",
      "UnclosedTag"
    )
    val all = counted(made*)().sample
    all should have size 9
    all.filter(_.name.kind == "StrayEnd }}").map(one => (one.page, one.span)) shouldBe
      Vector((2L, Span(15, 17)))
  }

  it should "be the same for one seed, and another for another" in {
    val many = (1 to 50).map(n => page(n.toLong, s"Стаття $n", "a]]"))
    def drawn(seed: Int) = counted(many*)(drawn = 5, seed = seed).sample.map(_.page)
    drawn(seed = 1) shouldBe drawn(seed = 1)
    drawn(seed = 1) should not be drawn(seed = 2)
  }

  "Its lines" should "have the wiki and a line for each kind" in {
    counted(made*)().lines("examplewiki").take(3) shouldBe Vector(
      "# wiki=examplewiki pages=4 broken=3",
      "kind\tdetail\tpages\tfaults",
      "DoubledParameter\t\t1\t2"
    )
  }

  it should "give the sample with the text around each fault" in {
    val line = counted(made*)().sample.filter(_.name.detail == "<ref>").map(_.toJson)
    line.map(one => (one("id").num, one("fault").str, one("after").str)) shouldBe
      Vector((2.0, "<ref>", "e"))
    line.head("before").str should endWith("d}} ")
  }
