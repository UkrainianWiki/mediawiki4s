package ua.org.wikimedia.mediawiki4s.bots.topics.book

import ua.org.wikimedia.mediawiki4s.bots.topics.facts.Property
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.dumps.categories.ItemId
import ua.org.wikimedia.mediawiki4s.tables.ReadError
import ua.org.wikimedia.mediawiki4s.title.CategoryName

/** A line of a file of a rulebook, and the readings of its cells. */
private[book] final case class Line(file: String, number: Long, cells: Vector[String]):

  def place: Place = Place(file, Some(number))

  def word: String = cells.headOption.getOrElse("")

  def error(message: String): ReadError = BookFiles.error(file, Some(number), message)

  /** The error of a line whose cells are not those of `usage`. */
  def wrongCells(usage: String): ReadError = error(s"a line is: $usage")

  def reason(cell: String): Either[ReadError, String] =
    Either.cond(cell.nonEmpty, cell, error("no reason"))

  def category(wiki: WikiFile, cell: String): Either[ReadError, CategoryName] =
    wiki.category(cell).toRight(error("no category"))

  def direction(cell: String): Either[ReadError, Direction] =
    Mark.Directions.get(cell).toRight(error(s"$cell is not follow or stop"))

  def percent(cell: String): Either[ReadError, Percent] =
    Percent.parse(cell).toRight(error(s"$cell is not a whole percentage from 0% to 100%"))

  def property(cell: String): Either[ReadError, Property] =
    Property.parse(cell).toRight(error(s"$cell is not a property"))

  def item(cell: String): Either[ReadError, ItemId] =
    ItemId.parse(cell).toRight(error(s"$cell is not an item"))
