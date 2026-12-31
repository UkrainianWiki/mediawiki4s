package ua.org.wikimedia.mediawiki4s.bots.topics.facts

import java.time.LocalDate

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.dumps.DatabaseDumps
import ua.org.wikimedia.mediawiki4s.dumps.categories.ItemId
import ua.org.wikimedia.mediawiki4s.dumps.wikidata.{ItemLinks, ItemNumbers}
import ua.org.wikimedia.mediawiki4s.id.EntityId

/** Statements from the `links` between the items of a dump of Wikidata, for any wiki and any
  * property, without the network.
  */
final class DumpStatements(links: ItemLinks) extends StatementAnswers:
  import DumpStatements.*

  val origin: StatementOrigin = StatementOrigin.Dump(links.about.isWhole)

  /** The day of the dump, whatever `today` is. */
  def day(today: LocalDate): LocalDate = links.about.dump

  /** Whether the dump was there to its end. */
  def isWhole: Boolean = links.about.isWhole

  def fetch(
      wiki: String,
      wanted: Vector[Wanted],
      today: LocalDate,
      report: Progress => Unit
  ): Statements =
    val builder = Statements.builder(wiki, day(today), wanted, origin)
    lazy val pages = links.itemsOn(DatabaseDumps.database(wiki))
    lazy val topics = topicsOf(pages)
    wanted.foreach { set =>
      report(Progress(set, 1, None))
      val rows = set.scope match
        case Scope.Whole       => add(builder, set.property, _ => true)
        case Scope.PagesOf(_)  => add(builder, set.property, pages.contains)
        case Scope.TopicsOf(_) => add(builder, set.property, topics.contains)
      if rows == 0 && set == Wanted(Property.InstanceOf, Scope.PagesOf(wiki)) then
        throw StatementAnswers.noPages(wiki)
      report(Progress(set, 1, Some(rows)))
    }
    builder.result()

  /** Adds the statements with `property` of the items that are `wanted`, and gives their number. */
  private def add(builder: Statements.Builder, property: Property, wanted: Int => Boolean): Int =
    var rows = 0 // scalafix:ok DisableSyntax.var
    links.of(idOf(property)) { (item, value) =>
      if wanted(item) then
        builder.add(property, ItemId(item), ItemId(value))
        rows += 1
    }
    rows

  /** The items that the items of `pages`, of which the categories have such statements, name. */
  private def topicsOf(pages: ItemNumbers): mutable.BitSet =
    val named = mutable.BitSet.empty
    OfCategories.foreach { property =>
      links.of(idOf(property)) { (item, value) =>
        if pages.contains(item) then named += value
      }
    }
    named

private[topics] object DumpStatements:

  private val OfCategories =
    Vector(Property.MainTopic, Property.CombinesTopics, Property.Contains)

  private def idOf(property: Property): EntityId =
    EntityId
      .parse(property.text)
      .getOrElse(throw IllegalStateException(s"${property.text} is no id"))
