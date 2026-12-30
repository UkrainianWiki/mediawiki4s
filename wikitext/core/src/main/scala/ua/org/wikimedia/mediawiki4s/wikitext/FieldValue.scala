package ua.org.wikimedia.mediawiki4s.wikitext

/** What a template's parameter or a cell of a table's row has for a field; a [[FieldReader]] makes
  * the field of it. One that is empty is no value, so a reader does not get it.
  */
final class FieldValue private (source: Either[String, TableCell]):

  /** Of a parameter what [[TemplateCall.value]] gives, of a cell its [[TableCell.words]]. These are
    * empty for a cell that has only a picture, a footnote or the like.
    */
  def text: String = source.fold(identity, _.words)

  /** The cell, `None` for a parameter. */
  def cell: Option[TableCell] = source.toOption

  /** What tells it to a person: the text, or the source of a cell without words. */
  private[wikitext] def shown: String =
    source.fold(identity, cell => if cell.words.isEmpty then cell.text else cell.words)

private[wikitext] object FieldValue:

  def of(text: String): FieldValue = FieldValue(Left(text))

  def of(cell: TableCell): FieldValue = FieldValue(Right(cell))

  /** `None` for a parameter that is empty or only blanks. */
  def present(text: String): Option[FieldValue] =
    Option.unless(Blanks.trimmed(text).isEmpty)(of(text))

  /** `None` for a cell with nothing in it: no-break spaces are nothing, as for its words. */
  def present(cell: TableCell): Option[FieldValue] =
    val isEmpty = cell.words.isEmpty &&
      CharacterReferences.decoded(cell.text).forall(char => char.isWhitespace || char.isSpaceChar)
    Option.unless(isEmpty)(of(cell))
