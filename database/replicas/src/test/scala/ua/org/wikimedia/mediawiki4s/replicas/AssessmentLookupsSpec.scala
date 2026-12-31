package ua.org.wikimedia.mediawiki4s.replicas

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, Title, TitleText}

class AssessmentLookupsSpec extends AnyFlatSpec with Matchers:

  import FakeReplicas.text

  private val Asked =
    "SELECT `page_id`, `page_namespace`, `page_title`, `page_is_redirect`, `page_len`, " +
      "`page_latest`, `pa_class`, `pa_importance`, `pp_value` " +
      "FROM page_assessments_projects j " +
      "JOIN page_assessments a ON a.pa_project_id = j.pap_project_id " +
      "JOIN page p ON p.page_id = a.pa_page_id " +
      "LEFT JOIN page_props i ON i.pp_page = p.page_id AND i.pp_propname = 'wikibase_item' " +
      "WHERE j.pap_project_title = ?"

  private def row(id: Long, last: Option[String]*): Vector[AnyRef] =
    Vector(Long.box(id), Long.box(0), text(s"Приклад_$id")) ++
      Vector(0L, 120L, 7001L).map(Long.box) ++
      last.map(_.map(text).orNull) // scalafix:ok DisableSyntax.null

  private def page(id: Long): Page =
    val title = Title(Namespace.Main, TitleText(s"Приклад $id"))
    Page(PageId(id), title, redirect = false, 120, RevisionId(7001))

  "a project's pages" should "come with what it says of them and their items" in:
    val fake = FakeReplicas(
      row(101, Some("B"), Some("High"), Some("Q101")),
      row(102, Some("Stub"), Some(""), None),
      row(103, None, None, Some("Q103"))
    )
    val pages = fake.wiki.pagesOfProject("Example & Co/One's")
    fake.hosts shouldBe Vector.empty

    pages.toVector shouldBe Vector(
      AssessedPage(page(101), Some("B"), Some("High"), Some("Q101")),
      AssessedPage(page(102), Some("Stub"), Some(""), None),
      AssessedPage(page(103), None, None, Some("Q103"))
    )
    fake.queries shouldBe Vector(Asked)
    fake.jdbc.bound shouldBe Vector(Vector("Example & Co/One's"))

  they should "stop when the caller does" in:
    val fake = FakeReplicas((101L to 105L).map(row(_, None, None, None))*)

    fake.wiki.pagesOfProject("Example").take(2).size shouldBe 2
