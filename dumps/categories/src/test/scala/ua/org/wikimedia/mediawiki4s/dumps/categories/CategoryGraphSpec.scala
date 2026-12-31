package ua.org.wikimedia.mediawiki4s.dumps.categories

import java.nio.ByteBuffer
import java.nio.file.{Files, NoSuchFileException, Path}
import java.time.LocalDate
import java.util.HexFormat

import scala.compiletime.testing.typeCheckErrors
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.dumps.{DumpError, DumpSite}
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.{CategoryName, PageTitle}

class CategoryGraphSpec extends AnyFlatSpec with Matchers:

  private val Date = LocalDate.of(2026, 1, 1)

  private type Row = CategoryGraph.Builder => Unit

  private def category(id: Long, title: String): Row = _.category(PageId(id), CategoryName(title))
  private def article(id: Long, title: String): Row = _.article(PageId(id), PageTitle(title))
  private def item(page: Long, number: Long): Row = _.item(PageId(page), ItemId(number))
  private def hidden(id: Long): Row = _.hidden(PageId(id))
  private def member(page: Long, category: String): Row =
    _.member(PageId(page), CategoryName(category))

  private val categories: Vector[Row] = Vector(
    category(10, "Science"),
    category(20, "Physics"),
    category(30, "Chemistry"),
    category(40, "Physical_chemistry"),
    category(50, "Optics"),
    category(60, "Maintenance"),
    category(70, "Loop"),
    category(80, "Empty")
  )

  private val articles: Vector[Row] = Vector(
    article(101, "Atom"),
    article(102, "Light"),
    article(103, "Lens"),
    article(104, "Molecule"),
    article(105, "Stray"),
    article(106, "Draft")
  )

  private val facts: Vector[Row] = Vector(
    item(10, 101),
    item(20, 102),
    item(101, 103),
    item(999, 104),
    hidden(60)
  )

  private val memberships: Vector[Row] = Vector(
    member(20, "Science"),
    member(30, "Science"),
    member(50, "Physics"),
    member(40, "Physics"),
    member(40, "Chemistry"),
    member(70, "Loop"),
    member(60, "Science"),
    member(50, "Maintenance"),
    member(101, "Physics"),
    member(101, "Chemistry"),
    member(102, "Optics"),
    member(102, "Physics"),
    member(103, "Optics"),
    member(104, "Chemistry"),
    member(106, "Maintenance"),
    member(103, "No_such_category"),
    member(999, "Physics")
  )

  private val rows = categories ++ articles ++ facts ++ memberships

  private def build(rows: Vector[Row]): CategoryGraph =
    val builder = CategoryGraph.Builder("xx.wikipedia", Date)
    rows.foreach(_(builder))
    builder.result()

  private val graph = build(rows)

  private def node(title: String): CategoryNode = graph.category(CategoryName(title)).get

  private def linksOf(graph: CategoryGraph): Vector[(String, String)] =
    Vector.tabulate(graph.links) { number =>
      val link = LinkId(number)
      graph.name(graph.parent(link)).value -> graph.name(graph.child(link)).value
    }

  private def articlesOf(graph: CategoryGraph, node: CategoryNode): Vector[String] =
    val titles = Vector.newBuilder[String]
    graph.foreachArticle(node)(found => titles += graph.articleTitle(found).value)
    titles.result()

  /** Everything a graph tells, by its numbers. */
  private def contents(graph: CategoryGraph): Vector[Any] =
    val categoryRows = graph.allCategories.map { found =>
      (
        found.value,
        graph.name(found),
        graph.pageId(found),
        graph.item(found),
        graph.linksFrom(found),
        graph.linksTo(found).map(_.value).toVector,
        articlesOf(graph, found)
      )
    }.toVector
    val articleRows = graph.allArticles.map { found =>
      (found.value, graph.articleTitle(found), graph.articleId(found), graph.articleItem(found))
    }.toVector
    Vector(categoryRows, articleRows, linksOf(graph))

  "CategoryGraph" should "hold the wiki, the date and the categories in page id order" in {
    graph.wiki shouldBe "xx.wikipedia"
    graph.date shouldBe Date
    graph.categories shouldBe 7
    graph.allCategories.map(graph.name(_).value).toVector shouldBe Vector(
      "Science",
      "Physics",
      "Chemistry",
      "Physical chemistry",
      "Optics",
      "Loop",
      "Empty"
    )
    graph.allCategories.map(graph.pageId).toVector shouldBe
      Vector(10L, 20L, 30L, 40L, 50L, 70L, 80L).map(PageId(_))
    graph.category(CategoryName("No_such_category")) shouldBe None
  }

  it should "give the links between categories, a parent's together and by the child's number" in {
    graph.links shouldBe 6
    linksOf(graph) shouldBe Vector(
      "Science" -> "Physics",
      "Science" -> "Chemistry",
      "Physics" -> "Physical chemistry",
      "Physics" -> "Optics",
      "Chemistry" -> "Physical chemistry",
      "Loop" -> "Loop"
    )
  }

  it should "find a category's links from it and to it" in {
    graph.allCategories.foreach { found =>
      val all = (0 until graph.links).map(LinkId(_))
      graph.linksFrom(found).map(LinkId(_)) shouldBe all.filter(graph.parent(_) == found)
      graph.linksTo(found).toVector shouldBe all.filter(graph.child(_) == found)
    }
    graph.linksFrom(node("Physics")) should have size 2
    graph
      .linksTo(node("Physical_chemistry"))
      .map(l => graph.name(graph.parent(l)).value)
      .toVector shouldBe
      Vector("Physics", "Chemistry")
  }

  it should "give a category's articles, and keep an article that is in no category" in {
    graph.articles shouldBe 6
    graph.allArticles.map(graph.articleTitle(_).value).toVector shouldBe
      Vector("Atom", "Light", "Lens", "Molecule", "Stray", "Draft")
    graph.allArticles.map(graph.articleId).toVector shouldBe
      (101L to 106L).map(PageId(_)).toVector
    articlesOf(graph, node("Physics")) shouldBe Vector("Atom", "Light")
    articlesOf(graph, node("Chemistry")) shouldBe Vector("Atom", "Molecule")
    articlesOf(graph, node("Optics")) shouldBe Vector("Light", "Lens")
    articlesOf(graph, node("Empty")) shouldBe empty
  }

  it should "give the item of a category and of an article that has one" in {
    graph.item(node("Science")) shouldBe Some(ItemId(101))
    graph.item(node("Physics")) shouldBe Some(ItemId(102))
    graph.item(node("Optics")) shouldBe None
    graph.allArticles.map(graph.articleItem).toVector shouldBe
      Some(ItemId(103)) +: Vector.fill(5)(None)
  }

  it should "leave out a hidden category, with its links on either side and its articles" in {
    graph.category(CategoryName("Maintenance")) shouldBe None
    linksOf(graph).flatMap((parent, child) =>
      Vector(parent, child)
    ) should not contain "Maintenance"
    graph.allArticles.map(graph.articleTitle(_).value).toVector should contain("Draft")
    graph.allCategories.flatMap(articlesOf(graph, _)).toVector should not contain "Draft"
  }

  it should "count a membership given twice once" in {
    val twice = build(rows ++ memberships)
    contents(twice) shouldBe contents(graph)
  }

  it should "keep its builder usable after a result, however many rows it was given" in {
    // Sixteen of each fills an array builder exactly, which then hands out its own array.
    val builder = CategoryGraph.Builder("xx.wikipedia", Date)
    (1L to 16L).foreach { number =>
      builder.category(PageId(number), CategoryName(s"C$number"))
      builder.article(PageId(100 + number), PageTitle(s"A$number"))
      builder.item(PageId(number), ItemId(100 + number))
      builder.member(PageId(100 + number), CategoryName("C1"))
    }
    val first = builder.result()
    val told = contents(first)
    contents(builder.result()) shouldBe told

    builder.category(PageId(17), CategoryName("C17"))
    builder.article(PageId(117), PageTitle("A17"))
    builder.item(PageId(17), ItemId(117))
    builder.member(PageId(117), CategoryName("C1"))
    val third = builder.result()
    (third.categories, third.articles) shouldBe ((17, 17))
    articlesOf(third, third.category(CategoryName("C1")).get) should have size 17
    contents(first) shouldBe told
  }

  it should "give the same graph for the rows in any order" in {
    contents(build(rows.reverse)) shouldBe contents(graph)
    contents(build(memberships ++ facts ++ articles ++ categories)) shouldBe contents(graph)
  }

  it should "keep the last title of a page declared twice" in {
    val renamed = build(rows :+ category(20, "Natural_physics") :+ article(101, "Atoms"))
    renamed.category(CategoryName("Natural_physics")).map(renamed.pageId) shouldBe Some(PageId(20))
    renamed.category(CategoryName("Physics")) shouldBe None
    renamed.allArticles.map(renamed.articleTitle(_).value).toVector should contain("Atoms")
    renamed.allArticles.map(renamed.articleTitle(_).value).toVector should not contain "Atom"
  }

  it should "build an empty graph from no rows" in {
    val empty = build(Vector.empty)
    (empty.categories, empty.articles, empty.links) shouldBe ((0, 0, 0))
  }

  // A run of today's form: every membership names its category by the id of a link target.

  private def page(id: Long, namespace: Int, title: String, redirect: Boolean = false): String =
    s"($id,$namespace,'$title',${if redirect then 1 else 0},0,0.5,'20260101000000',NULL,1,1," +
      "NULL,NULL)"

  private val Pages = Vector(
    page(10, 14, "Наука"),
    page(20, 14, "Фізика"),
    page(30, 14, "Прихована"),
    page(40, 14, "Переспрямована_категорія", redirect = true),
    page(101, 0, "Атом"),
    page(102, 0, "Світло"),
    page(103, 0, "Атоми", redirect = true),
    page(104, 0, "Лінза"),
    page(201, 6, "Example.png"),
    page(301, 1, "Атом")
  ).mkString(",")

  private val Targets =
    "(1,14,'Наука'),(2,14,'Фізика'),(3,14,'Прихована'),(4,14,'Переспрямована_категорія')," +
      "(5,0,'Наука'),(6,14,'Без_сторінки')"

  /** Page, the parent's link target and title, and the type of the membership. */
  private val Memberships: Vector[(Long, Int, String, String)] = Vector(
    (20, 1, "Наука", "subcat"),
    (30, 1, "Наука", "subcat"),
    (40, 1, "Наука", "subcat"),
    (101, 2, "Фізика", "page"),
    (102, 2, "Фізика", "page"),
    (103, 2, "Фізика", "page"),
    (102, 3, "Прихована", "page"),
    (104, 4, "Переспрямована_категорія", "page"),
    (104, 2, "Фізика", "file"),
    (201, 2, "Фізика", "file"),
    (301, 2, "Фізика", "page"),
    (101, 6, "Без_сторінки", "page")
  )

  private val Today = Memberships
    .map((from, target, _, kind) => s"($from,'K','2026-01-01 00:00:00','','$kind',1,$target)")
    .mkString(",")

  private val Older = Memberships
    .map((from, _, to, kind) => s"($from,'$to','K','2026-01-01 00:00:00','','uca','$kind')")
    .mkString(",")

  private val OlderCreate =
    """CREATE TABLE `categorylinks` (
      |  `cl_from` int(8) unsigned NOT NULL DEFAULT 0,
      |  `cl_to` varbinary(255) NOT NULL DEFAULT '',
      |  `cl_sortkey` varbinary(230) NOT NULL DEFAULT '',
      |  `cl_timestamp` timestamp NOT NULL,
      |  `cl_sortkey_prefix` varbinary(255) NOT NULL DEFAULT '',
      |  `cl_collation` varbinary(32) NOT NULL DEFAULT '',
      |  `cl_type` enum('page','subcat','file') NOT NULL DEFAULT 'page',
      |  PRIMARY KEY (`cl_from`,`cl_to`)
      |) ENGINE=InnoDB DEFAULT CHARSET=binary;""".stripMargin

  private val BothCreate = OlderCreate.replace(
    "  PRIMARY KEY",
    "  `cl_target_id` bigint(20) unsigned DEFAULT NULL,\n  PRIMARY KEY"
  )

  /** A run of the schema's migration: the title and the target's id of each membership, as
    * `columns` gives them.
    */
  private def both(columns: (String, Int) => (String, String)): DumpSite.Job =
    val rows = Memberships.map { (from, target, to, kind) =>
      val (title, id) = columns(to, target)
      s"($from,'$title','K','2026-01-01 00:00:00','','uca','$kind',$id)"
    }
    DumpSite.written("categorylinks", BothCreate, rows.mkString(","))

  private val Properties = "(10,'wikibase_item','Q101',NULL),(101,'wikibase_item','Q103',NULL)," +
    "(102,'wikibase_item','not an item',NULL),(104,'displaytitle','Q5',NULL)," +
    "(30,'hiddencat','',NULL)"

  private val PageJob = DumpSite.done("page", Pages)
  private val PropertiesJob = DumpSite.done("page_props", Properties)
  private val TargetsJob = DumpSite.done("linktarget", Targets)
  private val TodayJob = DumpSite.done("categorylinks", Today)
  private val OlderJob = DumpSite.written("categorylinks", OlderCreate, Older)

  private val RunDay = LocalDate.of(2026, 12, 1)
  private val Stamp = "20261201"

  private def siteOf(jobs: DumpSite.Job*): DumpSite = DumpSite(Map(Stamp -> jobs.toVector))

  private def read(site: DumpSite): CategoryGraph =
    CategoryGraph.read(site.dumps.run("xx.wikipedia", RunDay))

  private def todays: CategoryGraph = read(siteOf(PageJob, TodayJob, PropertiesJob, TargetsJob))

  "The graph of a run" should "read links by their target's id" in {
    val read = todays
    read.wiki shouldBe "xx.wikipedia"
    read.date shouldBe RunDay
    read.allCategories.map(read.name(_).value).toVector shouldBe
      Vector("Наука", "Фізика", "Переспрямована категорія")
    linksOf(read) shouldBe
      Vector("Наука" -> "Фізика", "Наука" -> "Переспрямована категорія")
    articlesOf(read, read.category(CategoryName("Фізика")).get) shouldBe Vector("Атом", "Світло")
    articlesOf(read, read.category(CategoryName("Переспрямована_категорія")).get) shouldBe Vector(
      "Лінза"
    )
  }

  it should "read an older run, which names the parent by title" in {
    val site = siteOf(PageJob, OlderJob, PropertiesJob, TargetsJob)
    contents(read(site)) shouldBe contents(todays)
    site.requests.filter(_.contains("linktarget")) shouldBe empty
    contents(read(siteOf(PageJob, OlderJob, PropertiesJob))) shouldBe contents(todays)
  }

  it should "read a run with both columns whose ids are not filled in, by title" in {
    val site =
      siteOf(PageJob, both((title, _) => title -> "NULL"), PropertiesJob, TargetsJob)
    contents(read(site)) shouldBe contents(todays)
    site.requests.filter(_.contains("linktarget")) shouldBe empty
  }

  it should "read a run with both columns filled by title, without linktarget" in {
    val site =
      siteOf(PageJob, both((title, id) => title -> id.toString), PropertiesJob, TargetsJob)
    contents(read(site)) shouldBe contents(todays)
    site.requests.filter(_.contains("linktarget")) shouldBe empty
  }

  it should "read a membership with an empty title by its target's id" in {
    val job = both((_, id) => "" -> id.toString)
    contents(read(siteOf(PageJob, job, PropertiesJob, TargetsJob))) shouldBe contents(todays)
    the[DumpError.NoTable] thrownBy read(siteOf(PageJob, job, PropertiesJob)) shouldBe
      DumpError.NoTable("linktarget", s"xxwiki $Stamp")
  }

  it should "drop a membership with an empty title and no target's id" in {
    val site = siteOf(PageJob, both((_, _) => "" -> "NULL"), PropertiesJob, TargetsJob)
    val graph = read(site)
    graph.links shouldBe 0
    graph.allCategories.flatMap(articlesOf(graph, _)).toVector shouldBe empty
    site.requests.filter(_.contains("linktarget")) shouldBe empty
  }

  it should "read an empty categorylinks of each form" in {
    Vector(
      DumpSite.done("categorylinks", ""),
      DumpSite.written("categorylinks", OlderCreate, ""),
      DumpSite.written("categorylinks", BothCreate, "")
    ).foreach { job =>
      val site = siteOf(PageJob, job, PropertiesJob, TargetsJob)
      val graph = read(site)
      (graph.categories, graph.links) shouldBe ((3, 0))
      site.requests.filter(_.contains("linktarget")) shouldBe empty
    }
  }

  it should "tell an older row without a page id as damaged" in {
    val bad = DumpSite.written(
      "categorylinks",
      OlderCreate,
      "(NULL,'Наука','K','2026-01-01 00:00:00','','uca','page')"
    )
    a[DumpError.Damaged] should be thrownBy read(siteOf(PageJob, bad, PropertiesJob))
  }

  it should "take the item and the hidden mark from page_props" in {
    val read = todays
    read.category(CategoryName("Прихована")) shouldBe None
    read.item(read.category(CategoryName("Наука")).get) shouldBe Some(ItemId(101))
    read.item(read.category(CategoryName("Фізика")).get) shouldBe None
    read.allArticles
      .map(found => read.articleTitle(found) -> read.articleItem(found))
      .toVector shouldBe
      Vector("Атом" -> Some(ItemId(103)), "Світло" -> None, "Лінза" -> None)
  }

  it should "say that linktarget is missing" in {
    val site = siteOf(PageJob, TodayJob, PropertiesJob)
    the[DumpError.NoTable] thrownBy read(site) shouldBe
      DumpError.NoTable("linktarget", s"xxwiki $Stamp")
  }

  it should "leave out redirects" in {
    val read = todays
    read.allArticles.map(read.articleTitle(_).value).toVector shouldBe Vector(
      "Атом",
      "Світло",
      "Лінза"
    )
  }

  it should "pass on a missing column other than cl_target_id" in {
    val create =
      OlderCreate.replace("`cl_type` enum('page','subcat','file') NOT NULL DEFAULT 'page',", "")
    val bad = DumpSite.written(
      "categorylinks",
      create,
      "(101,'Наука','K','2026-01-01 00:00:00','','uca')"
    )
    the[DumpError.NoColumn] thrownBy read(siteOf(PageJob, bad, PropertiesJob)) shouldBe
      DumpError.NoColumn("categorylinks", "cl_type")
  }

  it should "name the tables a run of each form must have" in {
    CategoryGraph.Tables.map(_.tableName) shouldBe
      Set("page", "categorylinks", "linktarget", "page_props")
    CategoryGraph.OlderTables.map(_.tableName) shouldBe
      Set("page", "categorylinks", "page_props")
  }

  // A kept graph

  /** A graph as the first version of the format was saved, when a graph's titles still had
    * underscores in memory too.
    */
  private val KeptWithUnderscores: Array[Byte] = HexFormat.of.parseHex(
    Vector(
      "000000010000000c78782e77696b6970656469610000000000004fe600000002000000000000000a",
      "00000000000000140000000000000000000000000000006600000000000000100000002c53636965",
      "6e63655f62795f6669656c644578616d706c655ff09d849e5fd0bcd183d0b7d0b8d0bad0b05fd18b",
      "0000000100000000000000650000000000000000000000000000000c4f6c645fd0b0d182d0bed0bc",
      "00000000000000010000000100000001000000000000000000000001000000000000000000000000",
      "00000001000000006d77347343477068"
    ).mkString
  )

  /** The bytes of `graph` as [[CategoryGraph.save]] writes them. */
  private def bytesOf(graph: CategoryGraph, folder: Path): Array[Byte] =
    val file = folder.resolve("graph")
    CategoryGraph.save(graph, file)
    Files.readAllBytes(file)

  private def loaded(folder: Path, bytes: Array[Byte]): Option[CategoryGraph] =
    CategoryGraph.load(Files.write(folder.resolve("changed"), bytes))

  private def toldBy(graph: CategoryGraph): Vector[Any] =
    Vector(graph.wiki, graph.date, graph.categories, graph.articles, contents(graph))

  "A kept graph" should "come back the same" in temporary { folder =>
    Vector(graph, todays, build(Vector.empty)).foreach { saved =>
      val file = folder.resolve("kept").resolve("graph")
      CategoryGraph.save(saved, file)
      val back = CategoryGraph.load(file).get
      toldBy(back) shouldBe toldBy(saved)
      back.allCategories.foreach(node => back.category(back.name(node)) shouldBe Some(node))
    }
    Using.resource(Files.list(folder.resolve("kept")))(_.count()) shouldBe 1L
  }

  it should "give none for a file cut at any length, or with more after its end" in temporary {
    folder =>
      val bytes = bytesOf(graph, folder)
      (0 until bytes.length).foreach { length =>
        withClue(length)(loaded(folder, bytes.take(length)) shouldBe None)
      }
      loaded(folder, bytes :+ 0.toByte) shouldBe None
  }

  it should "give none for another format version or another end mark" in temporary { folder =>
    val bytes = bytesOf(graph, folder)
    val version0 = ByteBuffer.wrap(bytes.clone()).putInt(0, 0).array()
    loaded(folder, version0) shouldBe None
    val last = bytes.length - 1
    loaded(folder, bytes.updated(last, (bytes(last) + 1).toByte)) shouldBe None
  }

  it should "not trust a length or a number in the file" in temporary { folder =>
    val bytes = bytesOf(graph, folder)
    // Every four bytes in turn hold a huge number, then a negative one.
    Vector(Int.MaxValue, -1).foreach { number =>
      (4 to bytes.length - 4).foreach { at =>
        val changed = ByteBuffer.wrap(bytes.clone()).putInt(at, number).array()
        loaded(folder, changed).foreach(toldBy(_))
      }
    }
  }

  it should "keep the bytes that it had with underscores" in temporary { folder =>
    val file = Files.write(folder.resolve("kept"), KeptWithUnderscores)
    val kept = CategoryGraph.load(file).get
    kept.allCategories.map(kept.name(_).value).toVector shouldBe
      Vector("Science by field", "Example 𝄞 музика ы")
    kept.allArticles.map(kept.articleTitle).toVector shouldBe Vector(PageTitle("Old атом"))
    kept.category(CategoryName("Example_𝄞_музика_ы")).map(kept.pageId) shouldBe Some(PageId(20))
    bytesOf(kept, folder) shouldBe KeptWithUnderscores
  }

  it should "leave a file that cannot be read as the failure it is" in temporary { folder =>
    a[NoSuchFileException] should be thrownBy CategoryGraph.load(folder.resolve("missing"))
  }

  "The graph's numbers" should "not compare with another kind or a plain number" in {
    typeCheckErrors("CategoryNode(1) == ArticleNode(1)") should not be empty
    typeCheckErrors("LinkId(1) == CategoryNode(1)") should not be empty
    typeCheckErrors("LinkId(1) == 1") should not be empty
    typeCheckErrors("ItemId(1) == PageId(1)") should not be empty
    typeCheckErrors("LinkId(1) == LinkId(1)") shouldBe empty
  }

  "The graph's names" should "not compare with a text or with an article's title" in {
    typeCheckErrors("""graph.name(node("Physics")) == "Physics"""") should not be empty
    typeCheckErrors("""graph.name(node("Physics")) == PageTitle("Physics")""") should not be empty
    typeCheckErrors("""graph.name(node("Physics")) == CategoryName("Physics")""") shouldBe empty
  }

  "ItemId.parse" should "read Q and a number" in {
    ItemId.parse("Q42") shouldBe Some(ItemId(42))
    ItemId.parse(s"Q${Long.MaxValue}") shouldBe Some(ItemId(Long.MaxValue))
    ItemId(42).text shouldBe "Q42"
  }

  it should "refuse anything else" in {
    Vector(
      "P31",
      "q42",
      "Q042",
      "Q0",
      "L1",
      "Q",
      "",
      "42",
      "Q-1",
      "Q+1",
      "Q 1",
      "Q1 ",
      "Q9223372036854775808",
      "Q١"
    ).foreach(text => withClue(text)(ItemId.parse(text) shouldBe None))
  }
