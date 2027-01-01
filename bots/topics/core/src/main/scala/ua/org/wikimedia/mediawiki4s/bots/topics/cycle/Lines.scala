package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import ua.org.wikimedia.mediawiki4s.bots.topics.book.Mark
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, CategoryNode, LinkId}

/** The entries that the findings offer, for a person to choose from. */
private[cycle] object Lines:

  /** The entry that follows or stops `link`, with the reason `why`. */
  def link(graph: CategoryGraph, direction: Direction, link: LinkId, why: String): Mark.Link =
    Mark.Link(direction, graph.name(graph.parent(link)), graph.name(graph.child(link)), why)

  /** What the judges say of some articles, as a reason tells it. */
  def numbers(of: Judged): String =
    s"${of.belong.toString} belong, ${of.wrong.toString} clearly wrong, " +
      s"${of.differ.toString} differ, ${of.silent.toString} not judged"

  /** The category's name as a reason names it. */
  def name(graph: CategoryGraph, node: CategoryNode): String = graph.name(node).value
