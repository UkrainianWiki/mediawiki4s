package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{Property, Scope, Statements, Wanted}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, CategoryNode, ItemId, LinkId}

/** What Wikidata says of the main topics of a link's two categories.
  *
  * @param property
  *   one of [[Relation.Read]]
  * @param ofChild
  *   whether it is the subcategory's main topic that has the statement, whose value is the
  *   parent's; else it is the parent's
  */
final case class Relation(property: Property, ofChild: Boolean)

/** What was found of a link's two categories, and what was not looked for.
  *
  * @param found
  *   those that the subcategory's topic states first; none when a category has no main topic
  * @param notFetched
  *   those of [[Relation.Read]] that `found` lacks and that were not fetched of the topics of the
  *   wiki's categories: that it lacks them says nothing
  */
final case class Relations(found: Vector[Relation], notFetched: Vector[Property])

object Relation:

  /** The properties looked for: kind of, part of, facet of and studied by, which mostly keep a way
    * in its topic, and has use, which mostly does not.
    */
  val Read: Vector[Property] = Vector(
    Property.SubclassOf,
    Property.PartOf,
    Property.FacetOf,
    Property.StudiedBy,
    Property.HasUse
  )

  /** The relations of the two ends of `link`. */
  def of(graph: CategoryGraph, statements: Statements, link: LinkId): Relations =
    def about(node: CategoryNode): Vector[ItemId] =
      graph.item(node).toVector.flatMap(statements.values(Property.MainTopic, _))
    val parents = about(graph.parent(link))
    val children = about(graph.child(link))
    def states(property: Property, of: Vector[ItemId], values: Vector[ItemId]): Boolean =
      of.exists(statements.values(property, _).exists(values.contains))
    val found = Read.filter(states(_, children, parents)).map(Relation(_, true)) ++
      Read.filter(states(_, parents, children)).map(Relation(_, false))
    // A property may be fetched of other items alone, such as those with a page.
    def isFetched(property: Property): Boolean =
      statements.isFetched(Wanted(property, Scope.TopicsOf(statements.wiki)))
    Relations(found, Read.filterNot(p => isFetched(p) || found.exists(_.property == p)))
