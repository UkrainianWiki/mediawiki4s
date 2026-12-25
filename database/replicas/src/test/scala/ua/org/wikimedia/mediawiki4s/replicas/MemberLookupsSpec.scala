package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.{Category, CategoryName, Namespace, Title, TitleText}

class MemberLookupsSpec extends AnyFlatSpec with Matchers:

  import FakeReplicas.text

  private val Selected =
    "SELECT `page_id`, `page_namespace`, `page_title`, `page_is_redirect`, `page_len`, " +
      "`page_latest` FROM linktarget l "
  private val Asked = " WHERE l.lt_namespace = ? AND l.lt_title = ?"
  private val OfCategory = Selected + "JOIN categorylinks c ON c.cl_target_id = l.lt_id " +
    "JOIN page p ON p.page_id = c.cl_from" + Asked
  private val OfTemplate = Selected + "JOIN templatelinks c ON c.tl_target_id = l.lt_id " +
    "JOIN page p ON p.page_id = c.tl_from" + Asked

  private val category = CategoryName("Example files")
  private val template = Title(Namespace.Template, TitleText("Example box"))

  private def row(id: Long): Vector[AnyRef] =
    Vector(Long.box(id), Long.box(0), text(s"Приклад_$id")) ++ Vector(1L, 120L, 7001L).map(Long.box)

  private def page(id: Long): Page =
    val title = Title(Namespace.Main, TitleText(s"Приклад $id"))
    Page(PageId(id), title, redirect = true, 120, RevisionId(7001))

  "a category's members" should "be asked by its name in the category namespace" in:
    val fake = FakeReplicas(row(101), row(102))
    val members = fake.wiki.categoryMembers(category)
    fake.hosts shouldBe Vector.empty

    members.toVector shouldBe Vector(page(101), page(102))
    fake.queries shouldBe Vector(OfCategory)
    fake.jdbc.bound shouldBe Vector(Vector(Long.box(14), "Example_files"))

  it should "be asked the same by its title" in:
    val fake = FakeReplicas()

    fake.wiki.categoryMembers(Category("Example files")).toVector shouldBe Vector.empty
    fake.queries shouldBe Vector(OfCategory)
    fake.jdbc.bound shouldBe Vector(Vector(Long.box(14), "Example_files"))

  it should "be those of one namespace when it is given" in:
    val fake = FakeReplicas()
    fake.wiki.categoryMembers(category, Namespace.File).toVector shouldBe Vector.empty
    fake.wiki.categoryMembers(Category("Example files"), Namespace.Main).toVector shouldBe
      Vector.empty

    fake.queries shouldBe Vector.fill(2)(OfCategory + " AND p.page_namespace = ?")
    fake.jdbc.bound shouldBe
      Vector(6L, 0L).map(ns => Vector(Long.box(14), "Example_files", Long.box(ns)))

  "the pages with a template" should "be asked by its title" in:
    val fake = FakeReplicas(row(101))

    fake.wiki.embeddedIn(template).toVector shouldBe Vector(page(101))
    fake.wiki.embeddedIn(template, Namespace.Talk).toVector shouldBe Vector(page(101))
    // The first of the two conditions has an index, the second is the page's own namespace.
    fake.queries shouldBe Vector(
      OfTemplate,
      OfTemplate + " AND c.tl_from_namespace = ? AND p.page_namespace = ?"
    )
    fake.jdbc.bound shouldBe Vector(
      Vector(Long.box(10), "Example_box"),
      Vector(Long.box(10), "Example_box", Long.box(1), Long.box(1))
    )

  it should "be asked without the title's fragment" in:
    val fake = FakeReplicas()
    fake.wiki.embeddedIn(template.copy(fragment = Some("Example"))).toVector shouldBe Vector.empty

    fake.jdbc.bound shouldBe Vector(Vector(Long.box(10), "Example_box"))

  it should "be none for a title of another wiki, which is not asked for" in:
    val fake = FakeReplicas(row(101))
    val other = template.copy(interwiki = Some("de"))

    fake.wiki.embeddedIn(other).toVector shouldBe Vector.empty
    fake.wiki.embeddedIn(other, Namespace.Main).foreach(_ => ()) shouldBe 0L
    fake.hosts shouldBe Vector.empty

  "both lookups" should "ask the host of the links tables" in:
    def hosts(wiki: String): Vector[String] =
      val fake = FakeReplicas()
      val replica = fake.replicas.wiki(wiki)
      replica.categoryMembers(category).toVector shouldBe Vector.empty
      replica.embeddedIn(template).toVector shouldBe Vector.empty
      fake.hosts.map(_.host).toVector

    hosts("commonswiki") shouldBe
      Vector.fill(2)("links.commonswiki.analytics.db.svc.wikimedia.cloud")
    hosts("ukwiki") shouldBe Vector.fill(2)("ukwiki.analytics.db.svc.wikimedia.cloud")

  they should "stop where the caller does" in:
    val members = FakeReplicas(row(101), row(102))
    members.wiki.categoryMembers(category).take(1) shouldBe Vector(page(101))
    members.jdbc.ended shouldBe Vector("abort")

    val users = FakeReplicas(row(101), row(102))
    users.wiki.embeddedIn(template).take(1) shouldBe Vector(page(101))
    users.jdbc.ended shouldBe Vector("abort")

  they should "name what was asked and the column of a value that does not read" in:
    val fake = FakeReplicas(row(101).updated(2, FakeJdbc.Null))

    the[ReplicaError] thrownBy fake.wiki.categoryMembers(category).toVector shouldBe
      ReplicaError.Unreadable("the category's members", "page_title")
    the[ReplicaError] thrownBy fake.wiki.embeddedIn(template).toVector shouldBe
      ReplicaError.Unreadable("the pages with the template", "page_title")
