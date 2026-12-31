package ua.org.wikimedia.mediawiki4s.bots.topics.facts

import java.time.LocalDate

import scala.collection.mutable.ArrayBuffer

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.MadeLinks
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary
import ua.org.wikimedia.mediawiki4s.dumps.wikidata.ItemLinks

class DumpStatementsSpec extends AnyFlatSpec with Matchers:

  private val Wiki = "xx.wikipedia"
  private val Today = LocalDate.of(2026, 12, 24)
  private val PartOf = Property.parse("P361").get

  private def rows(wanted: Wanted*): Vector[(String, Long, Long)] =
    var found = Vector.empty[(String, Long, Long)] // scalafix:ok DisableSyntax.var
    temporary { root =>
      val source = DumpStatements(ItemLinks.open(MadeLinks.in(root)))
      found = source
        .fetch(Wiki, wanted.toVector, Today, _ => ())
        .rows
        .map((property, item, value) => (property.text, item.value, value.value))
        .toVector
    }
    found

  "The statements of a dump" should "be those of every item" in {
    rows(Wanted(Property.SubclassOf, Scope.Whole)) shouldBe Vector(("P279", 2, 3), ("P279", 3, 4))
  }

  they should "be those of the items with a page on the wiki, the best ones" in {
    rows(
      Wanted(Property.InstanceOf, Scope.PagesOf(Wiki)),
      Wanted(Property.MainTopic, Scope.PagesOf(Wiki)),
      Wanted(PartOf, Scope.PagesOf(Wiki))
    ) shouldBe Vector(("P31", 1, 5), ("P31", 10, 100), ("P301", 10, 1), ("P361", 1, 2))
  }

  they should "be those of the items that the wiki's categories name" in {
    // Q1 is a P301, Q3 a P971 without a P31, Q6 a P4224; Q7 is named on another wiki alone
    rows(Wanted(Property.InstanceOf, Scope.TopicsOf(Wiki))) shouldBe
      Vector(("P31", 1, 5), ("P31", 6, 5))
  }

  they should "be those of P361 for these items too" in {
    rows(StatementSource.forTopics(Wiki, Set(PartOf))*) shouldBe
      Vector(("P361", 1, 2), ("P361", 6, 8))
  }

  they should "be of the dump's day, and tell where they are from" in temporary { root =>
    val source = DumpStatements(ItemLinks.open(MadeLinks.in(root)))
    val told = ArrayBuffer.empty[Progress]
    val wanted = Wanted(Property.InstanceOf, Scope.PagesOf(Wiki))
    val made = source.fetch(Wiki, Vector(wanted), Today, told += _)
    source.day(Today) shouldBe MadeLinks.Day
    source.isWhole shouldBe true
    DumpStatements(ItemLinks.open(MadeLinks.in(root, cut = true))).origin shouldBe
      StatementOrigin.Dump(isWhole = false)
    made.date shouldBe MadeLinks.Day
    made.origin shouldBe StatementOrigin.Dump(isWhole = true)
    made.fetched shouldBe Vector(wanted)
    told.toVector shouldBe Vector(Progress(wanted, 1, None), Progress(wanted, 1, Some(2)))
  }

  they should "be refused for a wiki without a page, as the service refuses it" in temporary {
    root =>
      val source = DumpStatements(ItemLinks.open(MadeLinks.in(root)))
      val error = the[StatementsError] thrownBy
        source.fetch("zz.wikipedia", StatementSource.forRules("zz.wikipedia"), Today, _ => ())
      error.getMessage shouldBe
        "P31: no page of zz.wikipedia has a statement: is the wiki's name right?"
      error.unreachable shouldBe false
  }
