package ua.org.wikimedia.mediawiki4s.wikitext.tools

import java.nio.file.{Files, Path}

import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.TableReader
import ua.org.wikimedia.mediawiki4s.dumps.pages.PageFile
import ua.org.wikimedia.mediawiki4s.wikitext.tools.MadeWiki.*

class MarkupCountSpec extends AnyFlatSpec with Matchers:

  private val wiki = CountedWiki.read(siteInfo)

  private def written[A](bytes: Array[Byte])(use: Path => A): A =
    val file = Files.createTempFile("made-wiki", ".xml.bz2")
    Using.resource(new AutoCloseable { def close(): Unit = Files.delete(file) }): _ =>
      Files.write(file, bytes)
      use(file)

  private def count(threads: Int, links: TableReader, targets: TableReader)(
      pages: String*
  ): Counted =
    val (first, second) = pages.splitAt(pages.size / 2)
    written(file(first*)): one =>
      written(file(second*)): two =>
        MarkupCount(wiki, threads).of(Vector(PageFile(one), PageFile(two)), links, targets)

  private def line(kind: String, name: String, own: Long, all: Long, scans: Long = 0) =
    NameCount(UsedName(kind, name), own, all, scans)

  /** 1 and 2 are articles, each in a file of its own, 3 a redirect, 4 a talk page. */
  private def small(threads: Int): Counted = count(
    threads,
    templateLinks(
      (1, 11, 0),
      (1, 12, 0),
      (2, 13, 0),
      (2, 11, 0),
      (2, 99, 0),
      (4, 14, 1),
      (4, 98, 1)
    ),
    linkTargets(
      (11, 10, "Перший"),
      (12, 10, "Другий_шаблон"),
      (13, 10, "Старий"),
      (14, 10, "Лише_в_обговоренні"),
      (15, 0, "Стаття"),
      (98, 10, "Нема_в_обговоренні"),
      (99, 10, "Нема")
    )
  )(
    page(1, "Стаття", "{{Перший}} {{Другий шаблон}} {{НР:A}} <!-- {{ВР:a}} --> __NOTOC__"),
    redirect(3, "Третя", "Стаття"),
    page(4, "Обговорення:Стаття", "{{Лише в обговоренні}} <poem>x</poem>"),
    page(5, "Шаблон:Перший", "{{lc:A}}<noinclude>{{uc:a}}</noinclude>"),
    page(6, "Шаблон:Другий шаблон", "<includeonly>{{#якщо:x|<ref>y</ref>}}</includeonly>"),
    redirect(7, "Шаблон:Старий", "Шаблон:Перший"),
    page(8, "Шаблон:Лише в обговоренні", "<poem>x</poem>"),
    page(2, "Друга", "{{Старий}} <nowiki>{{НР:A}}</nowiki>")
  )

  private val expected = Vector(
    line("call", "if", own = 0, all = 1),
    line("call", "lc", own = 1, all = 2),
    line("switch", "notoc", own = 1, all = 1),
    line("tag", "nowiki", own = 1, all = 1),
    line("tag", "ref", own = 0, all = 1)
  )

  "The count" should "have each page once for a name, by itself or by its templates" in {
    val counted = small(threads = 1)
    counted.names shouldBe expected
    counted.pages shouldBe 2
  }

  it should "tell how many templates have no page in the files" in {
    small(threads = 1).lacking shouldBe 1
  }

  it should "be the same on several threads" in {
    small(threads = 4) shouldBe small(threads = 1)
  }

  it should "take a scan as a template of the work that shows it" in {
    val counted = count(
      threads = 2,
      templateLinks((1, 21, 0), (21, 23, 250)),
      linkTargets((21, 250, "Книга.djvu/1"), (22, 250, "Книга.djvu/2"), (23, 10, "Перший"))
    )(
      page(1, "Книга", "<poem/>"),
      scan(21, "Сторінка:Книга.djvu/1", "<noinclude><ref/></noinclude>{{lc:A}}"),
      scan(22, "Сторінка:Книга.djvu/2", "{{lc:A}}"),
      page(23, "Індекс:Книга.djvu", "{{uc:a}}")
    )
    counted.pages shouldBe 1
    counted.scans shouldBe 2
    counted.names shouldBe Vector(
      line("call", "lc", own = 0, all = 1, scans = 2),
      line("tag", "poem", own = 1, all = 1),
      line("tag", "ref", own = 0, all = 0, scans = 1)
    )
  }

  it should "count what the modules use that a page calls" in {
    count(
      threads = 2,
      templateLinks((1, 31, 0)),
      linkTargets((31, 828, "A"))
    )(
      page(1, "Стаття", "{{#invoke:A|b}}"),
      module(2, "Модуль:A", "return mw.wikibase.getEntity(), '{{lc:A}}'")
    ).names shouldBe Vector(line("library", "mw.wikibase", own = 0, all = 1))
  }

  "A run of the dumps" should "be refused while its pages are not all there" in {
    val folder = Files.createTempDirectory("made-run")
    val status = folder.resolve("dumpstatus.json")
    Files.writeString(
      status,
      """{"jobs":{"articlesdump":{"status":"in-progress","files":{"a.xml.bz2":{}}}}}"""
    )
    try
      the[IllegalArgumentException] thrownBy
        Main.counted(folder, folder.resolve("none.json")) should have message
        "requirement failed: the job articlesdump of this run is not done: in-progress"
    finally
      Files.delete(status)
      Files.delete(folder)
  }

  "Its lines" should "have the wiki, the numbers and a line for each name" in {
    val lines = small(threads = 1).lines("examplewiki", "20260102")
    lines.take(3) shouldBe Vector(
      "# wiki=examplewiki date=20260102 pages=2 scans=0 lacking=1",
      "kind\tname\town\tall\tscans",
      "call\tif\t0\t1\t0"
    )
    lines should have size (expected.size + 2)
  }
