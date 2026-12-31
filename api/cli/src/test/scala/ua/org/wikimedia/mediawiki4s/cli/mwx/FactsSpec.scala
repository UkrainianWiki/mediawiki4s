package ua.org.wikimedia.mediawiki4s.cli.mwx

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class FactsSpec extends AnyFlatSpec with Matchers:

  "The tool's facts" should "have the metadata of every module that the docs have" in {
    Facts.default.modules.modules.map(_.path) should contain theSameElementsAs
      Facts.default.docs.modules.map(_.path)
  }
