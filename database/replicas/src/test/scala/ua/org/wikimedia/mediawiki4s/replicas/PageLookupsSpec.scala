package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.record.PageRecord
import ua.org.wikimedia.mediawiki4s.title.{Namespace, Title, TitleText}

class PageLookupsSpec extends AnyFlatSpec with Matchers:

  import FakeReplicas.text

  private val Selected =
    "SELECT `page_id`, `page_namespace`, `page_title`, `page_is_redirect`, `page_len`, " +
      "`page_latest` FROM page WHERE "

  private def row(id: Long, namespace: Long, title: String): Vector[AnyRef] =
    Vector(id, namespace).map(Long.box) ++ Vector(text(title)) ++ Vector(0L, 120L, 7001L)
      .map(Long.box)

  /** The page whose columns start at `from` of `values`. */
  private def pageAt(values: Vector[AnyRef], from: Int): Page =
    val about = "the made-up rows"
    val result = FakeJdbc(_ => Vector.empty).result(Vector(values))
    result.next() shouldBe true
    val columns = Vector.tabulate(from)(index => s"other$index") ++ Page.Columns
    Page.of(LookupRow(ResultRow(result, _ => ReplicaError.Lost(about)), about, columns), from)

  private def title(namespace: Namespace, text: String): Title = Title(namespace, TitleText(text))

  private val example = title(Namespace.Main, "Приклад сторінки")
  private val page = Page(PageId(101), example, redirect = false, 120, RevisionId(7001))

  "pages" should "be found by their ids" in:
    val fake = FakeReplicas(row(101, 0, "Приклад_сторінки"))

    fake.wiki.pages(Seq(PageId(101), PageId(109))) shouldBe Map(PageId(101) -> page)
    fake.queries shouldBe Vector(Selected + "page_id IN (?, ?)")
    fake.jdbc.bound shouldBe Vector(Vector(Long.box(101), Long.box(109)))

  it should "be asked 500 at a time over one connection" in:
    val fake = FakeReplicas()
    val ids = (1L to 501L).map(PageId(_))

    fake.wiki.pages(ids) shouldBe Map.empty
    fake.wiki.pages(ids :+ PageId(1)) shouldBe Map.empty
    fake.jdbc.bound.map(_.size) shouldBe Vector(500, 1, 500, 1)
    fake.jdbc.bound.take(2).flatten shouldBe (1L to 501L).map(Long.box)
    fake.hosts.size shouldBe 2

  it should "ask nothing for none" in:
    val fake = FakeReplicas()

    fake.wiki.pages(Seq.empty) shouldBe Map.empty
    fake.wiki.pagesByTitle(Seq.empty) shouldBe Map.empty
    fake.hosts shouldBe Vector.empty

  it should "be found by their titles, a namespace at a time" in:
    val fake = FakeReplicas(row(101, 0, "Приклад_сторінки"), row(103, 1, "Приклад_сторінки"))
    val talk = title(Namespace.Talk, "Приклад сторінки")
    val missing = title(Namespace.Main, "Missing page")

    val found = fake.wiki.pagesByTitle(Seq(talk, example, missing))

    found.view.mapValues(_.id).toMap shouldBe Map(example -> PageId(101), talk -> PageId(103))
    fake.queries shouldBe Vector(
      Selected + "page_namespace = ? AND page_title IN (?, ?)",
      Selected + "page_namespace = ? AND page_title IN (?)"
    )
    fake.jdbc.bound shouldBe Vector(
      Vector(Long.box(0), "Приклад_сторінки", "Missing_page"),
      Vector(Long.box(1), "Приклад_сторінки")
    )
    fake.hosts.size shouldBe 1

  it should "be asked by title 500 at a time" in:
    val fake = FakeReplicas()
    val titles = (1 to 501).map(number => title(Namespace.Main, s"Example $number"))

    fake.wiki.pagesByTitle(titles ++ titles) shouldBe Map.empty
    fake.jdbc.bound.map(_.size - 1) shouldBe Vector(500, 1)
    fake.hosts.size shouldBe 1

  it should "be asked by title in parts that cross two namespaces" in:
    val fake = FakeReplicas()
    val main = (1 to 499).map(number => title(Namespace.Main, s"Example $number"))
    val talk = (1 to 2).map(number => title(Namespace.Talk, s"Example $number"))

    fake.wiki.pagesByTitle(talk ++ main) shouldBe Map.empty
    fake.jdbc.bound.map(_.head) shouldBe Vector(0L, 1L, 1L).map(Long.box)
    fake.jdbc.bound.map(_.size - 1) shouldBe Vector(499, 1, 1)
    fake.hosts.size shouldBe 1

  it should "have the titles as asked for keys, whose fragment is no part of the question" in:
    val fake = FakeReplicas(row(101, 0, "Приклад_сторінки"))
    val section = example.copy(fragment = Some("Example"))

    fake.wiki.pagesByTitle(Seq(section, example)) shouldBe Map(section -> page, example -> page)
    fake.jdbc.bound shouldBe Vector(Vector(Long.box(0), "Приклад_сторінки"))

  it should "not be asked for by a title of another wiki" in:
    val fake = FakeReplicas(row(101, 0, "Приклад_сторінки"))
    val other = example.copy(interwiki = Some("de"))

    fake.wiki.pagesByTitle(Seq(other)) shouldBe Map.empty
    fake.hosts shouldBe Vector.empty
    fake.wiki.pagesByTitle(Seq(other, example)).keySet shouldBe Set(example)

  it should "name the column of a value that does not read" in:
    val fake = FakeReplicas(row(101, 0, "Приклад").updated(2, FakeJdbc.Null))

    the[ReplicaError] thrownBy fake.wiki.pages(Seq(PageId(101))) shouldBe
      ReplicaError.Unreadable("the pages", "page_title")

  "a page" should "be read from any place of a row" in:
    val before = Vector[AnyRef](text("Example"), Long.box(9))

    pageAt(before ++ row(101, 0, "Приклад_сторінки"), 2) shouldBe page

  it should "name the column that does not read, wherever the page starts" in:
    val before = Vector[AnyRef](text("Example"), Long.box(9))
    val unread = before ++ row(101, 0, "Приклад").updated(4, FakeJdbc.Null)

    the[ReplicaError] thrownBy pageAt(unread, 2) shouldBe
      ReplicaError.Unreadable("the made-up rows", "page_len")

  it should "have a record" in:
    page.toRecord shouldBe PageRecord(
      PageId(101),
      example,
      redirect = Some(false),
      latestRevId = Some(RevisionId(7001)),
      length = Some(120)
    )

  it should "have no latest revision in its record when the wiki names none" in:
    page.copy(latest = RevisionId(0)).toRecord.latestRevId shouldBe None
