package ua.org.wikimedia.mediawiki4s.bots.topics

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.categories.ItemId
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.replicas.{AssessedPage, Page}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, Title, TitleText}

class ReplicaProjectsSpec extends AnyFlatSpec with Matchers:

  private val name = ProjectName("yy.wikipedia", "Physics & Co")

  private def page(
      id: Long,
      title: String,
      rating: (quality: Option[String], importance: Option[String]),
      item: Option[String],
      ns: Namespace = Namespace.Main
  ): AssessedPage =
    val of = Page(PageId(id), Title(ns, TitleText(title)), redirect = false, 120, RevisionId(7001))
    AssessedPage(of, rating.quality, rating.importance, item)

  // The project of ProjectSourceSpec, as the replicas have it.
  "The replicas" should "give the articles that the API gives of the same project" in {
    val source = ReplicaProjects { asked =>
      asked shouldBe name
      Vector(
        page(101, "Atom", (Some("B"), Some("Top")), Some("Q101")),
        page(102, "Lens", (Some("Stub"), Some("")), None),
        page(201, "Optics", (Some("Category"), Some("NA")), Some("Q9"), Namespace.Category),
        page(103, "Rook", (None, None), Some("Q103"))
      )
    }
    source.line shouldBe "the replicas"
    source.articles(name) shouldBe Vector(
      TheirArticle(PageTitle("Atom"), Some(ItemId(101)), Some("B"), Some("Top")),
      TheirArticle(PageTitle("Lens"), None, Some("Stub"), None),
      TheirArticle(PageTitle("Rook"), Some(ItemId(103)), None, None)
    )
  }

  they should "take an item that does not read as none" in {
    val source = ReplicaProjects(_ => Vector(page(101, "Atom", (None, None), Some("example"))))
    source.articles(name).map(_.item) shouldBe Vector(None)
  }
