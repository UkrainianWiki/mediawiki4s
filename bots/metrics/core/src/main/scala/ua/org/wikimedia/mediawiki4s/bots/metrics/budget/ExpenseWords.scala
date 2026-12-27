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
    Received -> """.*\b(?:received|credit|кредит(?:у|ом)?|надходження|зараховано)\b.*""",
    Amount -> """.*\b(?:amount|sum|debit|сума|дебет(?:у|ом)?|видаток|витрати|списано)\b.*""",
    Currency -> """.*\b(?:currency|валюта)\b.*""",
    Line -> ("""(?:(?:budget|expense|grant) )?(?:line|category)(?: (?:name|number|code))?|""" +
      """grant ?item(?: (?:name|number|code))?|""" +
      """(?:стаття|рядок|категорія)(?: (?:бюджету|витрат|кошторису|гранту))?"""),
    Fund -> ("""(?:fund|grant)(?: name)?|source of funds|""" +
      """(?:назва )?(?:фонд|грант|фонду|гранту)|джерело фінансування""")
  ).map((column, words) => column -> s"(?U)$words".r)

  /** What a payment was for, whatever line it is of: such a column is the line where none is. */
  private val KindOfCost = """(?U)(?:.* )?(?:category|категорія)\b.*|стаття витрат""".r

  /** What may tell of people or accounts, whatever its values look like: they, their numbers,
    * addresses and days of birth, in a bank's words too. `ФВ` and `ФО` are those who really paid
    * and received, and `СПП` is of their taxes.
    */
  private val Private = ("""(?U)(?:account|description|project|purpose|details|payee)|""" +
    """.*\b(?:birth|народження).*|.*_(?:фв|фо)|спп.*|(?:мфо|єдрпоу|рахунок|кореспондент|""" +
    """найменування|опис|про[єе]кт|призначення|контрагент|отримувач|платник)\b.*""").r

  private val Total =
    """(?iU)\b(?:(?:sub-?)?totals?|разом|всього|усього|підсумок)\b""".r

  private val Balance =
    ("""(?iU)\b(?:balance|turnovers?|залишок|залишки|залишку|сальдо|""" +
      """оборот|обороти|оборотів)\b""").r

  private val Cyrillic = """(?U)\w*\p{IsCyrillic}\w*""".r
  private val Latin = "aceiopxy"
  private val SameInCyrillic = "асеіорху"

  /** A heading as it is compared: a Latin letter in a Cyrillic word is the one that looks so. */
  private def nameOf(heading: String): String =
    Cyrillic.replaceAllIn(
      PublishedText.name(PublishedText.shortLine(heading)),
      word =>
        word.matched.map { letter =>
          val at = Latin.indexOf(letter.toInt)
          if at < 0 then letter else SameInCyrillic.charAt(at)
        }
    )

  /** What a column is by its heading. */
  def column(heading: String): Option[ExpenseColumn] =
    val name = nameOf(heading)
    Headings.collectFirst { case (column, words) if words.matches(name) => column }

  def isKindOfCost(heading: String): Boolean =
    KindOfCost.matches(nameOf(heading))

  /** Whether nothing of a column may be shown. */
  def isPrivate(heading: String): Boolean =
    Private.matches(nameOf(heading))

  /** Whether a text tells what an account had, or what went through it. */
  def hasBalance(text: String): Boolean = Balance.findFirstIn(text).isDefined

  def hasTotal(text: String): Boolean = Total.findFirstIn(text).isDefined
