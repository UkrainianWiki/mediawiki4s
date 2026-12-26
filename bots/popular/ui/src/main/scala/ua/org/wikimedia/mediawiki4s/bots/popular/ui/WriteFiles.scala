package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.nio.file.Path
import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.bots.popular.{Format, Options}

/** The names a count's files have in the folder they are written to, by its wiki and its period, so
  * that the lists of two wikis or of two years are kept side by side.
  */
private[ui] final case class WriteFiles(list: String, table: String, cards: String):

  /** The files' places in `folder`. */
  def in(folder: Path): WritePlaces =
    WritePlaces(folder.resolve(list), folder.resolve(table), folder.resolve(cards))

/** Where a write puts the list, the copy of the review table and the cards' folder. */
private[ui] final case class WritePlaces(list: Path, table: Path, cards: Path)

private[ui] object WriteFiles:

  /** The names for a count of `options` whose list is in `format`. */
  def of(options: Options, format: Format): WriteFiles =
    val named = s"${options.wiki}-${period(options.from, options.to)}"
    val extension = format match
      case Format.Tsv                => "tsv"
      case Format.Text | Format.Wiki => "txt"
    WriteFiles(s"list-$named.$extension", s"review-$named.tsv", s"cards-$named")

  /** How a file names the period: its year when it is a whole year, else `{from}-to-{to}`. */
  def period(from: LocalDate, to: LocalDate): String =
    val wholeYear = from.getDayOfYear == 1 && to == from.withDayOfYear(from.lengthOfYear)
    if wholeYear then from.getYear.toString else s"${from.toString}-to-${to.toString}"
