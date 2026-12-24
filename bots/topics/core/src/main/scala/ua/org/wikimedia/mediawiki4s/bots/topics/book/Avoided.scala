package ua.org.wikimedia.mediawiki4s.bots.topics.book

import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Rule
import ua.org.wikimedia.mediawiki4s.tables.ReadError

/** The properties that `avoid` lines name, each with the reason, and what they refuse. */
private[book] final case class Avoided(reasons: Map[String, String]):

  /** What is wrong with a use of `property`. */
  def message(property: String): Option[String] =
    reasons.get(property).map(why => s"$property is avoided: $why")

  /** An error for each avoided property that each of `rules` uses. */
  def errors(rules: Vector[Rule]): Vector[ReadError] =
    for
      rule <- rules
      property <- rule.properties.toVector.sorted
      message <- message(property)
    yield BookFiles.error(
      BookReader.ruleFile(rule.name),
      rule.line(property).map(_.toLong),
      message
    )

private[book] object Avoided:

  def of(marks: Vector[Mark]): Avoided =
    Avoided(marks.collect { case Mark.Avoid(property, why) => property -> why }.toMap)
