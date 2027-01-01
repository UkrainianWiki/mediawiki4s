package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import ua.org.wikimedia.mediawiki4s.bots.topics.cycle.{RuleNeed, RulePair, RulePairs}
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.EntryCount
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.tables.{Align, Cell, Column, Columns, TextTable}

/** What `rules` prints. */
private[cli] object RulesText:

  /** The rules of a rulebook; of those named in `unfetched` not all the statements that they ask
    * for are kept.
    */
  def apply(found: RulePairs, unfetched: Set[String]): Vector[String] =
    if found.needs.isEmpty then Vector("the rulebook has no rule")
    else
      val (unknown, idle) =
        found.needs.filter(_.isIdle).map(_.rule.name).partition(unfetched)
      val needless = Option.when(idle.nonEmpty) {
        "without one of these every link is as it is, and as contested, for the wiki, the subjects " +
          s"and the topics with a file: ${idle.mkString(", ")}; of two that say the same take out " +
          "one, then look again"
      }
      val silent = Option.when(unknown.nonEmpty) {
        "nothing is known of these, as not all the statements that they ask for are fetched: " +
          unknown.mkString(", ")
      }
      val all = Option.when(idle.isEmpty && unknown.isEmpty) {
        "every rule decides a link that the others leave otherwise, or shows that one is contested"
      }
      (needs(found.needs) :+ "") ++ needless ++ silent ++ all ++ Vector("") ++
        pairs(found.pairs) ++
        Vector("", s"${Words.counted(found.apart, "pair")} of rules with no link in common")

  private def needs(all: Vector[RuleNeed]): Vector[String] = lines(
    Columns[RuleNeed](
      Column.text("rule")(_.rule.name),
      Column.text("says")(need => says(need.rule)),
      number("selects")(_.rule.selects),
      number("decides")(_.rule.decides),
      number("alone")(_.alone),
      number("alone in topics")(_.inTopics),
      number("contested alone")(_.contested)
    ),
    all
  )

  private def pairs(all: Vector[RulePair]): Vector[String] = lines(
    Columns[RulePair](
      Column.text("rule")(_.one.name),
      Column.text("other rule")(_.other.name),
      number("both select")(_.both),
      right("of the rule's")(pair => Words.percent(pair.both, pair.one.selects)),
      right("of the other's")(pair => Words.percent(pair.both, pair.other.selects)),
      Column.text("they say")(pair => if pair.agree then says(pair.one) else "the opposite")
    ),
    all
  )

  private def says(rule: EntryCount): String =
    if rule.direction.contains(Direction.Follow) then "follow" else "stop"

  private def number[R](header: String)(count: R => Int): Column[R] =
    right(header)(row => Words.number(count(row)))

  private def right[R](header: String)(text: R => String): Column[R] =
    Column.cell(header, Align.Right)(row => Cell.Text(text(row)))

  private def lines[R](columns: Columns[R], rows: Vector[R]): Vector[String] =
    TextTable(None).text(columns, rows).linesIterator.toVector
