package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.PublishedText

/** The words by which a table of expenses is known, in English and Ukrainian. They only propose:
  * the columns are chosen by a person.
  */
private[budget] object ExpenseWords:

  import ExpenseColumn.*

  /** What the heading of each column is, the first that fits. The line and the fund only as a
    * whole, since their values are shown: a `Line manager` is a person.
    */
  private val Headings: Vector[(ExpenseColumn, Regex)] = Vector(
    InFund -> """.*\b(?:(?:fund|grant)(?:'s)? currency|валюті (?:гранту|фонду))\b.*""",
    Year -> """.*\b(?:year|рік)\b.*""",
    Date -> """.*\b(?:date|дата)\b.*""",
    Received -> """.*\b(?:received|credit|кредит|надходження|зараховано)\b.*""",
    Amount -> """.*\b(?:amount|sum|debit|сума|дебет|видаток|списано)\b.*""",
    Currency -> """.*\b(?:currency|валюта)\b.*""",
    Line -> ("""(?:(?:budget|expense) )?(?:line|category)(?: (?:name|number|code))?|""" +
      """(?:стаття|рядок|категорія)(?: (?:бюджету|витрат|кошторису))?"""),
    Fund -> ("""(?:fund|grant)(?: name)?|source of funds|""" +
      """(?:назва )?(?:фонд|грант|фонду|гранту)|джерело фінансування""")
  ).map((column, words) => column -> s"(?U)$words".r)

  private val Total =
    """(?iU)\b(?:(?:sub-?)?totals?|разом|всього|усього|підсумок)\b""".r

  private val Balance =
    ("""(?iU)\b(?:balance|turnovers?|залишок|залишки|залишку|сальдо|""" +
      """оборот|обороти|оборотів)\b""").r

  /** What a column is by its heading. */
  def column(heading: String): Option[ExpenseColumn] =
    val name = PublishedText.name(PublishedText.shortLine(heading))
    Headings.collectFirst { case (column, words) if words.matches(name) => column }

  /** Whether a text tells what an account had, or what went through it. */
  def hasBalance(text: String): Boolean = Balance.findFirstIn(text).isDefined

  def hasTotal(text: String): Boolean = Total.findFirstIn(text).isDefined
