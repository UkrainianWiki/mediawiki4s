package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import ua.org.wikimedia.mediawiki4s.bots.topics.Titles
import ua.org.wikimedia.mediawiki4s.bots.topics.book.Mark
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, CategoryNode, LinkId}

/** The entries that the findings offer, for a person to choose from. */
private[cycle] object Lines:

  /** The entry that follows or stops `link`, with the reason `why`. */
  def link(graph: CategoryGraph, direction: Direction, link: LinkId, why: String): Mark.Link =
    Mark.Link(direction, graph.title(graph.parent(link)), graph.title(graph.child(link)), why)

  /** The category's title as a reason names it. */
  def name(graph: CategoryGraph, node: CategoryNode): String = Titles.spaced(graph.title(node))
