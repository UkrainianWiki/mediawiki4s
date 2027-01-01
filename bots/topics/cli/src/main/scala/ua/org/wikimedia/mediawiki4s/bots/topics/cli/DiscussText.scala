package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import ua.org.wikimedia.mediawiki4s.bots.topics.cycle.{Discussed, DiscussedIn, Judged}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, CategoryNode}
import ua.org.wikimedia.mediawiki4s.tables.*
import ua.org.wikimedia.mediawiki4s.title.Namespace

/** What `discuss` prints: the links whose question the wiki is to decide. */
private[cli] object DiscussText:

  /** What is said of a link that brings nothing to any topic. */
  val Nothing: String = "nothing comes over it today"

  private val NoLinks = "no link is to be discussed"
  private val NoNumber = "-"
  private val Several = "An article may be behind several of these links"

  /** A link and one topic that something is behind it for, `None` when there is no such topic. */
  private final case class Row(of: Discussed, in: Option[DiscussedIn])

  /** The links as a text, at most `most` topics of each. */
  def apply(graph: CategoryGraph, found: Vector[Discussed], most: Int): Vector[String] =
    if found.isEmpty then Vector(NoLinks)
    else
      val names = Names(graph)
      val stop = if found.size == 1 then "it stops" else "they stop"
      Vector(
        s"${Words.counted(found.size, "link")} to discuss; $stop until the wiki has decided. " +
          "What is behind each, by topic, all of them open:",
        s"$Several.",
        ""
      ) ++ table(
        Vector(
          Column.text[Row]("topic")(_.in.fold(Nothing)(in => names.title(in.topic))),
          Column.text[Row]("link")(row => names.link(row.of.link))
        ) ++ counts[Row](_.in) :+ Column.text[Row]("question")(_.of.mark.reason),
        rows(found, most)
      ) ++ Findings.more(leftOut(found, most), "topic", Findings.ByMost)

  /** What a person should know beside the wiki table: that there is none, or what it leaves out. */
  def besideWikitext(found: Vector[Discussed], most: Int): Option[String] =
    if found.isEmpty then Some(NoLinks)
    else
      val left = leftOut(found, most)
      Option.when(left > 0)(
        s"the table leaves out ${Words.counted(left, "topic")}: --most N gives more"
      )

  /** How many topics a limit of `most` for each link leaves out. */
  private def leftOut(found: Vector[Discussed], most: Int): Int =
    found.map(of => math.max(0, of.topics.size - most)).sum

  /** The links as a wiki table to paste, at most `most` topics of each. */
  def wikitext(graph: CategoryGraph, found: Vector[Discussed], most: Int): String =
    def linked(header: String)(node: Row => Option[CategoryNode]): Column[Row] =
      Column.cell(header, Align.Left) { row =>
        node(row).fold(Cell.Text(Nothing)) { category =>
          val name = graph.name(category)
          Cell.PageLink(
            Namespace.Category,
            name.title,
            Some(Cell.Text(name.value))
          )
        }
      }
    def number(header: String)(of: DiscussedIn => Option[Int]): Column[Row] =
      Column.optionalInt(header)(_.in.flatMap(of))
    val numbers = Vector(
      number("Articles")(in => Some(in.articles)),
      number("Only behind")(in => Some(in.onlyBehind)),
      number("Also undecided another way")(in => Some(in.undecidedNow)),
      number("Belong")(_.judged.map(_.belong)),
      number("Differ")(_.judged.map(_.differ)),
      number("Clearly wrong")(_.judged.map(_.wrong))
    )
    val columns = Vector(
      linked("Topic")(_.in.map(_.topic)),
      linked("Category")(row => Some(graph.parent(row.of.link))),
      linked("Subcategory")(row => Some(graph.child(row.of.link))),
      Column.markup[Row]("Question", row => Cell.Text(row.of.mark.reason)) { row =>
        WikiQuestion(row.of.mark.reason)
      }
    ) ++ numbers
    val options = WikiTable.Options.Default
      .copy(caption = Some(Several), formatnum = numbers.map(_.header).toSet)
    WikiTable(options).text(Columns(columns*), rows(found, most))

  /** What is behind one link, by topic. */
  def topics(names: Names, of: Discussed): Vector[String] =
    table(
      Column.text[DiscussedIn]("topic")(in => names.title(in.topic)) +: counts[DiscussedIn](
        Some(_)
      ),
      of.topics
    )

  private def rows(found: Vector[Discussed], most: Int): Vector[Row] =
    found.flatMap { of =>
      if of.topics.isEmpty then Vector(Row(of, None))
      else of.topics.take(most).map(in => Row(of, Some(in)))
    }

  private def counts[R](get: R => Option[DiscussedIn]): Vector[Column[R]] =
    def right(header: String)(of: DiscussedIn => Option[Int]): Column[R] =
      Column.cell(header, Align.Right) { row =>
        Cell.Text(get(row).flatMap(of).fold(NoNumber)(Words.number(_)))
      }
    def judged(header: String)(of: Judged => Int): Column[R] = right(header)(_.judged.map(of))
    Vector(
      right("articles")(in => Some(in.articles)),
      right("only behind")(in => Some(in.onlyBehind)),
      right("also undecided another way")(in => Some(in.undecidedNow)),
      right("would be certain")(in => Some(in.certain)),
      right("would be undecided")(in => Some(in.undecided)),
      judged("belong")(_.belong),
      judged("differ")(_.differ),
      judged("wrong")(_.wrong)
    )

  private def table[R](columns: Vector[Column[R]], rows: Vector[R]): Vector[String] =
    TextTable(None).text(Columns(columns*), rows).linesIterator.toVector
