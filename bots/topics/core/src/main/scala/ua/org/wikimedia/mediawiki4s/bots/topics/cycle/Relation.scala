package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import ua.org.wikimedia.mediawiki4s.bots.topics.{Property, Statements}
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

object Relation:

  /** The properties looked for: kind of, part of, facet of and studied by, which mostly keep a way
    * in its topic, and has use, which mostly does not. One that was not fetched is never found.
    */
  val Read: Vector[Property] = Vector(
    Property.SubclassOf,
    Property.PartOf,
    Property.FacetOf,
    Property.StudiedBy,
    Property.HasUse
  )

  /** Every relation of the two ends of `link`, those that the subcategory's topic states first;
    * none when a category has no main topic.
    */
  def of(graph: CategoryGraph, statements: Statements, link: LinkId): Vector[Relation] =
    def about(node: CategoryNode): Vector[ItemId] =
      graph.item(node).toVector.flatMap(statements.values(Property.MainTopic, _))
    val parents = about(graph.parent(link))
    val children = about(graph.child(link))
    def states(property: Property, of: Vector[ItemId], values: Vector[ItemId]): Boolean =
      of.exists(statements.values(property, _).exists(values.contains))
    Read.filter(states(_, children, parents)).map(Relation(_, true)) ++
      Read.filter(states(_, parents, children)).map(Relation(_, false))
