package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import ua.org.wikimedia.mediawiki4s.dumps.wikidata.{ItemLinks, ItemNumbers}
import ua.org.wikimedia.mediawiki4s.id.EntityId

/** The folder of Wikidata's links is of a dump without its end: people would be missing. */
final class CutDump
    extends RuntimeException(
      "the folder of Wikidata's links is of a dump that was cut: make it of a whole one"
    )

/** The dead of a year by Wikidata's dump, from the folder that `ItemLinks.make` writes. */
object DumpCandidates:

  private val Wikipedia = "ukwiki"

  private val InstanceOf = property("P31")
  private val DateOfDeath = property("P570")
  private val PlaceOfBirth = property("P19")
  private val PlaceOfDeath = property("P20")
  private val Country = property("P17")
  private val Citizenship = property("P27")
  private val Languages = property("P1412")

  private val Human = 5
  private val Ukraine = 212

  /** Ukraine and the Ukrainian Soviet Socialist Republic. */
  private val States = Set(Ukraine, 133356)

  /** Ukrainian and Crimean Tatar. */
  private val Spoken = Set(8798, 33357)

  /** The humans who died in `year` by the best dates of death that are no coarser than a year, and
    * who have an article in uk.wikipedia or a tie to Ukraine; in the order of their items, each
    * with what ties them. The dump is some days old, so it only names them: what is true of them is
    * asked of Wikidata itself. Fails with [[CutDump]] on a folder of a dump that was cut.
    */
  def died(links: ItemLinks, year: Int): Vector[Found] =
    if !links.about.isWhole then throw CutDump()
    val dead = humans(links, deadIn(links, year))
    val articles = links.itemsOn(Wikipedia)
    val born = valuesOf(links, PlaceOfBirth, dead)
    val buried = valuesOf(links, PlaceOfDeath, dead)
    val here = inUkraine(links, born.values.flatten.toSet ++ buried.values.flatten)
    val citizens = valuesOf(links, Citizenship, dead)
    val languages = valuesOf(links, Languages, dead)
    def has(values: Map[Int, Set[Int]], item: Int, wanted: Set[Int]) =
      values.get(item).exists(_.exists(wanted.contains))
    for
      item <- dead.toVector.sorted
      ties = Vector(
        Option.when(articles.contains(item))(Tie.Article),
        Option.when(has(born, item, here))(Tie.Born),
        Option.when(has(buried, item, here))(Tie.Died),
        Option.when(has(citizens, item, States))(Tie.Citizen),
        Option.when(has(languages, item, Spoken))(Tie.Language)
      ).flatten
      if ties.nonEmpty
      id <- EntityId.parse(s"Q${item.toString}")
    yield Found(id, Vector(Source.WikidataDump(links.about.dump, year, ties)), None, None)

  private def deadIn(links: ItemLinks, year: Int): Set[Int] =
    val found = Set.newBuilder[Int]
    links.dates.in(DateOfDeath, year, year)(date => if date.isBest then found += date.item)
    found.result()

  private def humans(links: ItemLinks, items: Set[Int]): Set[Int] =
    valuesOf(links, InstanceOf, items).filter((_, kinds) => kinds.contains(Human)).keySet

  /** Those of `places` whose country is Ukraine, and Ukraine itself. */
  private def inUkraine(links: ItemLinks, places: Set[Int]): Set[Int] =
    val inside =
      valuesOf(links, Country, places).filter((_, countries) => countries.contains(Ukraine))
    inside.keySet ++ States

  /** The best values of `property` of each of `items` that has any. */
  private def valuesOf(
      links: ItemLinks,
      property: EntityId,
      items: Set[Int]
  ): Map[Int, Set[Int]] =
    val wanted = ItemNumbers.of(items)
    val found = Vector.newBuilder[(Int, Int)]
    links.of(property)((item, value) => if wanted.contains(item) then found += item -> value)
    found.result().groupMap((item, _) => item)((_, value) => value).view.mapValues(_.toSet).toMap

  private def property(id: String): EntityId =
    EntityId.parse(id).getOrElse(throw IllegalArgumentException(s"$id is not an entity id"))
