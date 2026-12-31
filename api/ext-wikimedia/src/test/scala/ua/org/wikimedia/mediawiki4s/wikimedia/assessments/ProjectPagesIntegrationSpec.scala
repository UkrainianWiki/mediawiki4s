package ua.org.wikimedia.mediawiki4s.wikimedia.assessments

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.tags.Slow
import ua.org.wikimedia.mediawiki4s.modules.{PageProps, PagePropsParams}
import ua.org.wikimedia.mediawiki4s.query.PageResult.Found
import ua.org.wikimedia.mediawiki4s.{Integration, Wiki}

/** The assessments of the live English Wikipedia; read-only, run only with
  * `MEDIAWIKI4S_INTEGRATION=1`.
  */
@Slow
class ProjectPagesIntegrationSpec extends AnyFlatSpec with Matchers:

  private val Taken = 20
  private lazy val wiki = Wiki("en.wikipedia.org")

  "A project's first pages" should "have ratings and items" taggedAs Integration in {
    val rated = wiki.pager(ProjectPages("Chess")).take(Taken)
    rated should have size Taken
    rated.flatMap(_.assessment).map(_.quality).filter(_.nonEmpty) should not be empty
    val items = wiki.query
      .generator(ProjectPages("Chess"))
      .prop(PageProps(PagePropsParams().prop("wikibase_item")))
      .pages
      .take(Taken)
      .collect { case Found(_, _, _, p, _) => p.pageprops.get("wikibase_item") }
    items.flatten should not be empty
  }

  "A project that the wiki does not know" should "have no pages" taggedAs Integration in {
    wiki.pager(ProjectPages("No such project")).all shouldBe empty
  }
