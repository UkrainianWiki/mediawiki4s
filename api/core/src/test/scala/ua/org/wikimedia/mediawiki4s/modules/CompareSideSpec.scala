package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{File, FileName}

class CompareSideSpec extends AnyFlatSpec with Matchers:

  "Compare.Side" should "give a side built from a file name the type from takes" in {
    val side = Compare.Side.page(FileName("Example.png"))
    val from: Compare.Side.Title | Compare.Side.Id | Compare.Side.Rev = side
    from shouldBe Compare.Side.Title(File("Example.png"))
  }

  it should "send a relative side as its word" in {
    Vector(Compare.Relative.Prev, Compare.Relative.Next, Compare.Relative.Cur).map(_.wire) shouldBe
      Vector("prev", "next", "cur")
  }
