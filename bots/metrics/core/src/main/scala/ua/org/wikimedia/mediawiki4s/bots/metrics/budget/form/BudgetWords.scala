package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.form

import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.PublishedText

/** Of what a part of a budget is. */
private[budget] enum Section:
  case Revenues, Expenses

/** The words by which the rows of a budget are told apart. A name in two languages, `…/Total`, is
  * looked at in each of its parts.
  */
private[budget] object BudgetWords:

  private val RevenueName = """(?:total )?(?:revenues?|incomes?|receipts|funding)""".r
  private val ExpenseName = """(?:total )?(?:expenses?|expenditures?|costs|spending)""".r

  private val Overall =
    ("""(?:grand |overall )?totals?(?: (?:revenues?|incomes?|receipts|funding|expenses?|""" +
      """expenditures?|costs?|budget|amount|sum|spending|spent|requested|granted))?""").r

  private val GrandTotal = "(?:grand|overall) total.*".r

  private val SomeTotal = """(?:sub-?)?totals?\b.*|.*\b(?:sub-?)?totals?""".r

  private val Parentheses = """\([^()]*\)""".r

  /** The heading of the revenues or of the expenses. */
  def section(name: String): Option[Section] =
    if isTotal(name) then None else sectionNamed(name)

  /** The same of a text without a sum, which may have a year or a currency beside the word. */
  def sectionOfHeading(text: String): Option[Section] =
    section(
      AnyCode
        .replaceSomeIn(
          Year.replaceAllIn(text, " "),
          of => Option.when(BudgetMoney.isKnown(of.group(1)))(" ")
        )
        .replace(',', ' ')
    )

  private val Year =
    """(?i)(?:\b(?:in|for)\s+)?(?<![0-9])20[0-9]{2}(?:\s*[-–/]\s*[0-9]{2,4})?(?![0-9])""".r
  private val AnyCode = """(?:\bin\s+)?(?<!\p{L})([A-Z]{3})(?!\p{L})""".r

  /** The section that the name of a total tells. */
  def sectionOfTotal(name: String): Option[Section] = sectionNamed(name)

  private def sectionNamed(name: String): Option[Section] =
    if has(name, RevenueName) then Some(Section.Revenues)
    else Option.when(has(name, ExpenseName))(Section.Expenses)

  /** A total of all lines, or of all revenues. */
  def isOverall(name: String): Boolean = has(name, Overall) || has(name, GrandTotal)

  def isGrand(name: String): Boolean = has(name, GrandTotal)

  /** Any total. */
  def isTotal(name: String): Boolean = has(name, SomeTotal)

  private val Total = """(?i)\btotal\b""".r

  /** Whether a heading has the word in it. */
  def hasTotal(text: String): Boolean = Total.findFirstIn(text).isDefined

  private val TotalOf = """(?i)(?:sub-?)?totals?(?: (?:for|of))? (\S.*)""".r

  /** What the name of a total is of: `Staff costs` of `Total Staff costs`. */
  def ofTotal(name: String): String = name match
    case TotalOf(what) => what.capitalize
    case _             => name

  /** Without what stands in parentheses. */
  def bare(text: String): String =
    PublishedText.name(Parentheses.replaceAllIn(PublishedText.line(text), " "))

  private def has(name: String, word: Regex): Boolean =
    val whole = bare(name)
    (whole +: whole.split('/').toVector.map(_.trim)).exists(word.matches)
