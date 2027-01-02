package ua.org.wikimedia.mediawiki4s.wikitext.expand

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class ScanJoinsSpec extends AnyFlatSpec with Matchers:

  "The Japanese, Thai and Chinese Wikisource" should "put nothing between two scans" in:
    for wiki <- Vector("jawikisource", "thwikisource", "zhwikisource") do
      withClue(wiki)(ScanJoins.on(wiki).separator shouldBe empty)

  "The Chinese one" should "keep a hyphen at the end of a scan" in:
    ScanJoins.on("zhwikisource").joiner shouldBe "__PAGEJOIN__"
    ScanJoins.on("jawikisource").joiner shouldBe "-"

  "Other wikis" should "have the settings of the extension" in:
    for wiki <- Vector("frwikisource", "zhwiki", "") do
      ScanJoins.on(wiki) shouldBe ScanJoins.Default
