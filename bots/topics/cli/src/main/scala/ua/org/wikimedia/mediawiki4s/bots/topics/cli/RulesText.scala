package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import ua.org.wikimedia.mediawiki4s.bots.topics.cycle.{RuleNeed, RulePair, RulePairs}
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.EntryCount
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.tables.{Align, Cell, Column, Columns, TextTable}

/** What `rules` prints. */
private[cli] object RulesText:

  def apply(found: RulePairs): Vector[String] =
    val idle = found.needs.filter(_.isIdle).map(_.rule.name)
    val none =
      if idle.isEmpty then
        "every rule decides a link that the others leave otherwise, or shows that one is contested"
      else
        s"without one of these every link is as it is, and as contested: ${idle.mkString(", ")}; " +
          "of two that say the same take out one, then look again"
    needs(found.needs) ++ Vector("", none, "") ++ pairs(found.pairs) ++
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
