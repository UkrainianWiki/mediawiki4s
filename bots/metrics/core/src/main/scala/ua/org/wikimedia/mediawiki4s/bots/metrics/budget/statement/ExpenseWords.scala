package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement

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
    * addresses and days of birth, in a bank's words and those of an accounting program too. Such a
    * word counts anywhere in a heading, before any other: the `Дебет рахунок` is no money paid.
    * `ФВ` and `ФО` are those who really paid and received, and `СПП` is of their taxes.
    */
  private val Private: Regex =
    val anywhere = """account(?!ing)|card|payee|recipient|beneficiary|counterparty|birth|""" +
      """born|iban|passport|(?<!роз)рахун|""" +
      """народж|народив|народил|паспорт|єдрпоу|рнокпп|кореспонд|контрагент|отримувач|""" +
      """одержувач|платник|найменуван|призначен|картк|карток"""
    val atStart = "description|project|purpose|details|опис|про[єе]кт"
    val whole = """acct?|dob|рах|нар|мфо|іпн|спп[0-9]*|фв|фо|[др]\. ?н"""
    s"$anywhere|(?<!\\p{L})(?:$atStart|(?:$whole)(?!\\p{L}))".r

  /** Words of a number that is a person's however short it is. Money may be paid for some of these,
    * so that a sum is still known under them.
    */
  private val OfPerson: Regex =
    ("(?U)phone|mobile|tax (?:number|code|id|no)\\b|employee|passport|" +
      "\\b(?:staff|(?:person|member|user)s?)\\b|volunteer|" +
      "телефон|мобільн|податков\\w* (?:номер|код)|код платника|табельн|працівник|особов|" +
      "співробітни|волонтер|учасни").r

  /** Tells which money a sum is in, not whose account or card it is. */
  private val OfCurrency = ("валют[аиуі] (?:рахунку|картки)|(?:account|card)(?:'s)? currency|" +
    "currency of (?:the )?(?:account|card)").r

  private val Debit = "debit|дебет".r

  private val Total =
    """(?iU)\b(?:(?:sub-?)?totals?|разом|всього|усього|підсумок)\b""".r

  private val Balance =
    ("""(?iU)\b(?:balance|turnovers?|залишок|залишки|залишку|сальдо|""" +
      """оборот|обороти|оборотів)\b""").r

  private val Latin = "abcehikmoptxy"
  private val SameInCyrillic = "авсенікмортху"

  private val Cyrillic = """\p{IsCyrillic}""".r

  /** A word with a Cyrillic letter, or with nothing but Latin ones that look so. */
  private val MaybeCyrillic = s"(?U)\\w*\\p{IsCyrillic}\\w*|\\b[$Latin]+\\b".r

  private def plainName(heading: String): String =
    PublishedText.name(PublishedText.shortLine(heading))

  /** A heading as it is compared: in one with Cyrillic letters a Latin one is that which looks so.
    */
  private def nameOf(heading: String): String =
    val name = plainName(heading)
    if Cyrillic.findFirstIn(name).isEmpty then name
    else
      MaybeCyrillic.replaceAllIn(
        name,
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

  /** The [[PaymentColumns]] by their headings. They are told apart from the others, since most of
    * them tell of people, and no table is known by them.
    */
  private val Describing: Vector[(ExpenseColumn, Regex)] =
    val person = "(?:payee|recipient|beneficiary|counterparty)"
    val ofPerson = "(?:кореспондент|контрагент|отримувач|одержувач)а"
    Vector(
      TaxNumber -> (s"$person(?:'s)? tax (?:number|code|id)|" +
        s"(?:код )?(?:єдрпоу|рнокпп|іпн) $ofPerson"),
      Payee -> (s"$person(?: name)?|(?:(?:назва|найменування) )?$ofPerson|" +
        "кореспондент|контрагент|отримувач|одержувач"),
      Purpose -> ("(?:payment )?purpose|purpose of (?:the )?payment|" +
        "призначення(?: платежу)?"),
      OtherAccount -> (s"$person(?:'s)? (?:account(?: (?:number|no\\.?))?|iban)|" +
        s"(?:(?:номер|№) )?рахун(?:ок|ку) $ofPerson"),
      OwnAccount -> ("(?:(?:own|our|payer(?:'s)?) )?account(?: (?:number|no\\.?))?|" +
        "(?:(?:номер|№) )?рахун(?:ок|ку)(?: (?:платника|клієнта|власника))?"),
      Document -> "document (?:number|no\\.?)|(?:номер|№) документа?"
    ).map((column, words) => column -> s"(?U)$words".r)

  /** Which of the [[PaymentColumns]] a column is by its heading. */
  def describing(heading: String): Option[ExpenseColumn] =
    val name = nameOf(heading)
    Describing.collectFirst { case (column, words) if words.matches(name) => column }

  /** The place of a column among those of the same heading, in its name. */
  private val Place = """ \([0-9]+\)$""".r

  /** Whether the column of this `name` is one of the [[PaymentColumns]] but the document's. */
  def isOfPeople(name: String): Boolean = describingIn(name).exists(_ != Document)

  /** Whether the column of this `name` has accounts. */
  def isAccount(name: String): Boolean =
    describingIn(name).exists(of => of == OwnAccount || of == OtherAccount)

  private def describingIn(name: String): Option[ExpenseColumn] =
    describing(Place.replaceFirstIn(name.trim, ""))

  /** Whether a column has the debits, beside which a table has its credits. */
  def isDebit(heading: String): Boolean = Debit.findFirstIn(nameOf(heading)).isDefined

  def isKindOfCost(heading: String): Boolean =
    KindOfCost.matches(nameOf(heading))

  /** Whether nothing of a column may be shown, nor the column proposed but as one of the
    * [[PaymentColumns]].
    */
  def isPrivate(heading: String): Boolean =
    // An English word such as `payee` may have only letters that look Cyrillic.
    Vector(plainName(heading), nameOf(heading)).exists(name =>
      Private.findFirstIn(OfCurrency.replaceAllIn(name, "")).isDefined
    )

  /** Whether the heading of a column that is not known tells that its numbers are of persons. */
  def isOfPerson(heading: String): Boolean =
    Vector(plainName(heading), nameOf(heading)).exists(OfPerson.findFirstIn(_).isDefined)

  /** Whether a text tells what an account had, or what went through it. */
  def hasBalance(text: String): Boolean = Balance.findFirstIn(text).isDefined

  def hasTotal(text: String): Boolean = Total.findFirstIn(text).isDefined
