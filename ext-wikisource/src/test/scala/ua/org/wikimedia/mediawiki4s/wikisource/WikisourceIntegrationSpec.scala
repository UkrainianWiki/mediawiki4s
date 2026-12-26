package ua.org.wikimedia.mediawiki4s.wikisource

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.tags.Slow
import ua.org.wikimedia.mediawiki4s.query.PageResult
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.{Integration, Wiki}

/** The pack's bindings against English Wikisource; read-only, run only with
  * `MEDIAWIKI4S_INTEGRATION=1`.
  */
@Slow
class WikisourceIntegrationSpec extends AnyFlatSpec with Matchers:

  private lazy val wikisource = Wiki("en.wikisource.org")

  /** The work of ProofreadPage's own example. */
  private val work = PageTitle("Index:Sandbox.djvu")

  "English Wikisource" should "have a category for every level" taggedAs Integration in {
    val setup = wikisource.call(ProofreadInfo())
    setup.categories.keySet shouldBe PageLevel.values.toSet
    setup.pageNamespace should not be setup.workNamespace
  }

  "A work's pages" should "have levels, those begun" taggedAs Integration in {
    val rows = wikisource.pager(ProofreadPagesInIndex(work)).all
    rows.map(_.pageoffset) shouldBe rows.indices.map(_ + 1)
    val levels = wikisource.query
      .generator(ProofreadPagesInIndex(work))
      .prop(Proofread())
      .pages
      .all
      .collect { case PageResult.Found(_, _, _, props, _) => props.proofread }
    levels.flatten should not be empty
    levels.size shouldBe rows.flatMap(_.pageid).size
  }
