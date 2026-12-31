package ua.org.wikimedia.mediawiki4s.bots.topics.facts

import java.time.LocalDate

/** Where statements are from. */
enum StatementOrigin:

  /** Wikidata's query service, on the day they were asked for. */
  case Service

  /** A dump of Wikidata, on the dump's day. One that was cut short lacks the statements after the
    * cut.
    */
  case Dump(isWhole: Boolean)

/** What gives Wikidata's statements: the query service ([[StatementSource]]) or a dump
  * ([[DumpStatements]]). Both give the best statements of an item, those of `wdt:`.
  */
trait StatementAnswers:

  def origin: StatementOrigin

  /** The day that the statements are of when they are asked for `today`. */
  def day(today: LocalDate): LocalDate

  /** The statements of `wanted`, sets for `wiki`, as they were on the [[day]]; a statement of two
    * sets is held once. `report` is told of each set.
    *
    * Fails with a [[StatementsError]] at the first set that cannot be had whole, and then gives
    * nothing. A wiki's pages without a single P31 are refused too, since a wiki's name that is
    * mistyped gives that.
    */
  def fetch(
      wiki: String,
      wanted: Vector[Wanted],
      today: LocalDate,
      report: Progress => Unit
  ): Statements

private[topics] object StatementAnswers:

  /** The error of a `wiki` on which no page has a P31. */
  def noPages(wiki: String): StatementsError =
    val reason = s"no page of $wiki has a statement: is the wiki's name right?"
    StatementsError(Property.InstanceOf, reason, false)
