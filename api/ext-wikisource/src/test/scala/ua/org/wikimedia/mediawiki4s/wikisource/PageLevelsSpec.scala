package ua.org.wikimedia.mediawiki4s.wikisource

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.wikisource.PageLevel.*
import ua.org.wikimedia.mediawiki4s.wikisource.PageLevels.Change

class PageLevelsSpec extends AnyFlatSpec with Matchers:

  private val page = PageId(101)

  "A level" should "have ProofreadPage's number" in {
    (0 to 4).flatMap(PageLevel.ofNumber) shouldBe
      Vector(WithoutText, NotProofread, Problematic, Proofread, Validated)
    PageLevel.values.map(_.number).toVector shouldBe (0 to 4)
    PageLevel.ofNumber(5) shouldBe None
    PageLevel.ofNumber(-1) shouldBe None
  }

  it should "be read from the tag of an edit among others" in {
    PageLevel.ofTags(Set("visualeditor", "proofreadpage-quality3")) shouldBe Some(Proofread)
    PageLevel.ofTags(Vector("proofreadpage-quality0")) shouldBe Some(WithoutText)
  }

  it should "be none without a tag of a level" in {
    PageLevel.ofTags(Set.empty) shouldBe None
    PageLevel.ofTags(Set("mw-reverted", "proofreadpage-quality", "proofreadpage-quality5")) shouldBe
      None
  }

  it should "be the highest of several" in {
    PageLevel.ofTags(Vector("proofreadpage-quality4", "proofreadpage-quality1")) shouldBe
      Some(Validated)
  }

  "The levels" should "tell what each edit of a page did, a lowering too" in {
    val levels = PageLevels()
    levels.add(page, Set("proofreadpage-quality1")) shouldBe Some(Change(None, NotProofread))
    levels.add(page, Set("proofreadpage-quality3")) shouldBe
      Some(Change(Some(NotProofread), Proofread))
    levels.add(page, Set("proofreadpage-quality3")) shouldBe Some(
      Change(Some(Proofread), Proofread)
    )
    levels.add(page, Set("proofreadpage-quality2")) shouldBe
      Some(Change(Some(Proofread), Problematic))
  }

  it should "keep a page's level past an edit that tells none" in {
    val levels = PageLevels()
    levels.add(page, Set("proofreadpage-quality3")): Unit
    levels.add(page, Set("mw-rollback")) shouldBe None
    levels.add(page, Set("proofreadpage-quality4")) shouldBe Some(
      Change(Some(Proofread), Validated)
    )
  }

  it should "keep the pages apart" in {
    val levels = PageLevels()
    levels.add(page, Set("proofreadpage-quality3")): Unit
    levels.add(PageId(102), Set("proofreadpage-quality4")) shouldBe Some(Change(None, Validated))
  }
