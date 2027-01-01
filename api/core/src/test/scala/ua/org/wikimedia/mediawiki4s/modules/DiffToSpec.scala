package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.id.RevisionId

class DiffToSpec extends AnyFlatSpec with Matchers:

  "DiffTo" should "send a revision as its number and the others as words" in {
    Vector(DiffTo.Revision(RevisionId(7)), DiffTo.Prev, DiffTo.Next, DiffTo.Cur)
      .map(_.wire) shouldBe
      Vector("7", "prev", "next", "cur")
  }
