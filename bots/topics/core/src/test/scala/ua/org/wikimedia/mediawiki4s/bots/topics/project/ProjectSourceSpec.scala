package ua.org.wikimedia.mediawiki4s.bots.topics.project

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.categories.ItemId
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.{HttpError, Wiki}

class ProjectSourceSpec extends AnyFlatSpec with Matchers:

  private val name = ProjectName("yy.wikipedia", "Physics & Co")

  private def ratings(rows: String)(more: Boolean = false) =
    val next = if more then ""","continue":{"wppcontinue":"7|103","continue":"-||"}""" else ""
    Reply.json(
      s"""{"batchcomplete":true$next,"query":{"projects":{"Physics & Co":[$rows]}}}"""
    )

  private val listed = Seq(
    "action" -> "query",
    "list" -> "projectpages",
    "wppprojects" -> name.project,
    "wppassessments" -> "",
    "wpplimit" -> "max"
  )
  private val generated = Seq(
    "action" -> "query",
    "generator" -> "projectpages",
    "gwppprojects" -> name.project,
    "gwpplimit" -> "max",
    "prop" -> "pageprops",
    "ppprop" -> "wikibase_item"
  )

  private def page(id: Int, title: String, item: String = "") =
    val props = if item.isEmpty then "" else s""","pageprops":{"wikibase_item":"$item"}"""
    s"""{"pageid":$id,"ns":0,"title":"$title"$props}"""

  private def rated(id: Int, title: String, quality: String, importance: String, ns: Int = 0) =
    s"""{"pageid":$id,"ns":$ns,"title":"$title",
       |"assessment":{"class":"$quality","importance":"$importance"}}""".stripMargin

  private def pages(rows: String*) =
    Reply.json(s"""{"batchcomplete":true,"query":{"pages":[${rows.mkString(",")}]}}""")

  private def articles(steps: Step*): Vector[TheirArticle] =
    val backend = ScriptedBackend.sync(steps*)
    val source = ProjectSource.api { wiki =>
      wiki shouldBe name.wiki
      Wiki(TestWiki.config, backend)
    }
    val found = source.articles(name)
    backend.assertExhausted()
    found

  "The API" should "give a project's articles with their ratings and items" in {
    articles(
      Step.api(listed*)(
        ratings(
          Vector(
            rated(101, "Atom", "B", "Top"),
            rated(102, "Lens", "Stub", ""),
            rated(201, "Category:Optics", "Category", "NA", 14)
          ).mkString(",")
        )(true)
      ),
      Step.api((listed ++ Seq("wppcontinue" -> "7|103", "continue" -> "-||"))*)(
        ratings(page(103, "Rook"))()
      ),
      Step.api(generated*)(
        pages(
          page(101, "Atom", "Q101"),
          page(102, "Lens"),
          page(103, "Rook", "Q103"),
          """{"pageid":201,"ns":14,"title":"Category:Optics","pageprops":{"wikibase_item":"Q9"}}"""
        )
      )
    ) shouldBe Vector(
      TheirArticle(PageTitle("Atom"), Some(ItemId(101)), Some("B"), Some("Top")),
      TheirArticle(PageTitle("Lens"), None, Some("Stub"), None),
      TheirArticle(PageTitle("Rook"), Some(ItemId(103)), None, None)
    )
  }

  it should "keep an article that only one of the two passes has" in {
    articles(
      Step.api(listed*)(ratings(rated(101, "Atom", "B", "Top"))()),
      Step.api(generated*)(pages(page(104, "Prism", "Q104")))
    ) shouldBe Vector(
      TheirArticle(PageTitle("Atom"), None, Some("B"), Some("Top")),
      TheirArticle(PageTitle("Prism"), Some(ItemId(104)), None, None)
    )
  }

  it should "give nothing for a project that the wiki does not know, without a second question" in {
    articles(
      Step.api(listed*)(Reply.json("""{"batchcomplete":true,"query":{"projects":{}}}"""))
    ) shouldBe empty
  }

  it should "fail when the second pass does" in {
    an[HttpError] should be thrownBy articles(
      Step.api(listed*)(ratings(rated(101, "Atom", "B", "Top"))()),
      Step.api(generated*)(Reply.status(404, "gone"))
    )
  }
