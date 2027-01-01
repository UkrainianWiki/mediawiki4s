package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import java.time.LocalDate

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.dumps.wikidata.ItemLinks
import ua.org.wikimedia.mediawiki4s.id.EntityId

class DumpCandidatesSpec extends AnyFlatSpec with Matchers:

  private def found(item: Int, ties: Tie*): Found =
    val source = Source.WikidataDump(LocalDate.of(2026, 12, 21), 1956, ties.toVector)
    Found(EntityId.parse(s"Q$item").get, Vector(source), None, None)

  "DumpCandidates.died" should "name the year's dead with an article or a tie to Ukraine" in
    temporary { root =>
      DumpCandidates.died(ItemLinks.open(MadeDump.in(root)), 1956) shouldBe Vector(
        found(101, Tie.Article, Tie.Born),
        found(110, Tie.Born, Tie.Died),
        found(111, Tie.Died),
        found(112, Tie.Citizen),
        found(113, Tie.Language),
        found(114, Tie.Citizen)
      )
    }

  it should "name nobody in a year without deaths" in temporary { root =>
    DumpCandidates.died(ItemLinks.open(MadeDump.in(root)), 1901) shouldBe Vector.empty
  }

  it should "refuse a dump that was cut, which would lack people without a word" in temporary {
    root =>
      val links = ItemLinks.open(MadeDump.in(root, cut = true))
      the[CutDump] thrownBy DumpCandidates.died(links, 1956) should have message
        "the folder of Wikidata's links is of a dump that was cut: make it of a whole one"
  }
