package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import ua.org.wikimedia.mediawiki4s.bots.popular.Options
import ua.org.wikimedia.mediawiki4s.pageviews.Dumps

/** What the Run step's fields are for, in the words of someone who never used the bot. */
private[ui] object FieldHelp:

  /** The explanation the help button of the field `name` opens. */
  def of(name: String): Option[String] = Explained.get(name)

  /** The line always shown under the label of the field `name`. */
  def line(name: String): Option[String] = Lines.get(name)

  private val Lines = Map(
    "year" -> "The current year is counted up to yesterday.",
    "review" -> "Leave it empty: your decisions are kept for each wiki.",
    "table" -> "The decisions have a file of their own. Leave it empty unless you want a copy elsewhere."
  )

  private val Explained = Map(
    "spare" -> (
      "Articles counted beyond the list, to take the place of those you leave out. With 50 " +
        "articles and 50 extra ones the bot counts the 100 most read; leave two out, and the " +
        "51st and 52nd move up. If you leave out more than this, the list comes out short and is " +
        s"not written. ${Options.DefaultSpare.toString} suits most lists."
    ),
    "min-views" -> "Every article read at least this many times in the period is in the list.",
    "review" -> (
      "What you decide in the Review step is kept in a file, review-{language}.{project}.tsv in " +
        "the folder the bot was started in, and used again for the next list of that wiki. Give " +
        "the path of another file to use one you have already, such as a table that somebody " +
        "sent you or that you edit in a spreadsheet."
    ),
    "flag-below" -> (
      "Views by programs often come from one kind of device only. An article with a smaller " +
        "percentage of mobile views than this gets a warning sign in the review, for you to look at."
    ),
    "flag-above" -> (
      "An article with a larger percentage of mobile views than this gets a warning sign in the " +
        "review, for you to look at."
    ),
    "connections" -> (
      "How many connections the bot opens to Wikimedia's dumps at once, 1 to " +
        s"${Dumps.SiteConnections.toString}. Lower it on a slow connection. When the dumps are in " +
        "a folder of this computer, it is how many parts of them are read at once."
    ),
    "card-rows" -> "How many articles, from the top of the list, a card shows.",
    "bar-width" -> (
      "Only for cards made in Figma from the file cards.csv: the width in pixels of your " +
        "template's longest bar. Leave it empty for the cards the bot draws itself."
    )
  )
