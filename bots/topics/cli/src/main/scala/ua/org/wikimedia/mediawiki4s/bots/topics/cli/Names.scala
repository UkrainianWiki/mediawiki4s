package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import ua.org.wikimedia.mediawiki4s.bots.topics.cycle.{Judged, Tally}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{
  ArticleNode,
  CategoryGraph,
  CategoryNode,
  ItemId,
  LinkId
}

/** What is in `graph`, by the names a person knows it by. */
private[cli] final class Names(graph: CategoryGraph):

  def title(node: CategoryNode): String = Words.name(graph.name(node))

  def article(node: ArticleNode): String = Words.title(graph.articleTitle(node))

  /** `Physics > Optics`. */
  def link(link: LinkId): String =
    s"${title(graph.parent(link))}${Names.Arrow}${title(graph.child(link))}"

  /** The categories of a way of links, `Physics > Optics > Light`. */
  def way(links: Vector[LinkId]): String =
    (links.headOption.map(graph.parent).toVector ++ links.map(graph.child))
      .map(title)
      .mkString(Names.Arrow)

  /** A way with the three numbers of each category, the one at `marked` in brackets. */
  def tallied(way: Vector[Tally], marked: Option[Int]): String =
    way.zipWithIndex
      .map { (tally, at) =>
        val counts = Vector(tally.belong, tally.differ, tally.wrong).map(Words.number(_))
        val told = s"${title(tally.category)} ${counts.mkString("/")}"
        if marked.contains(at) then s"[$told]" else told
      }
      .mkString(Names.Arrow)

  /** The names of `items`: the titles of the wiki's articles about them, else their numbers. */
  def items(items: Set[ItemId]): ItemId => String =
    val found =
      if items.isEmpty then Map.empty[ItemId, String]
      else
        graph.allArticles.flatMap { node =>
          graph.articleItem(node).filter(items).map(_ -> article(node))
        }.toMap
    item => found.getOrElse(item, item.text)

private[cli] object Names:
  private val Arrow = " > "

/** The parts that the texts of the findings share. */
private[cli] object Findings:

  private val Indent = "    "
  private val Tab = '\t'

  /** The findings, numbered, a blank line before each: the first line of each beside its number,
    * the others under it.
    */
  def numbered(findings: Vector[Vector[String]]): Vector[String] =
    val width = findings.size.toString.length
    findings.zipWithIndex.flatMap { (lines, at) =>
      val number = (at + 1).toString
      val first = s"${" " * (width - number.length)}$number. ${lines.headOption.getOrElse("")}"
      Vector("", first) ++ indented(lines.drop(1))
    }

  /** The lines a step to the right. One with a tab is an entry to copy into a file, since no other
    * text has any, and stays as the file needs it.
    */
  def indented(lines: Vector[String]): Vector[String] =
    lines.map(line => if line.contains(Tab) then line else Indent + line)

  /** A line that says how many further `what` a limit left out and how to see them; none when it
    * left out none.
    */
  def more(count: Int, one: String, says: String): Option[String] =
    Option.when(count > 0) {
      s"and ${Words.counted(count, s"further $one")}$says"
    }

  /** How to have more findings. */
  val ByMost: String = ", not shown: --most N gives more"

  /** What the judges say of some articles. */
  def judged(of: Judged): String =
    s"${Words.number(of.belong)} belong, ${Words.number(of.differ)} differ between the wikis, " +
      s"${Words.number(of.wrong)} clearly wrong, ${Words.number(of.silent)} not judged"
