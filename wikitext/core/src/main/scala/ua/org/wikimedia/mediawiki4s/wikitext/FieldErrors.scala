package ua.org.wikimedia.mediawiki4s.wikitext

/** A field that could not be read.
  *
  * @param name
  *   what the wiki calls it
  * @param text
  *   what the page has there, `None` when that is nothing
  */
final case class FieldError(name: String, text: Option[String], reason: String):

  /** In one line; a long text is cut. */
  def message: String =
    val written = text
      .map(FieldError.inLine)
      .map: line =>
        if line.length > FieldError.MostShown then s"${line.take(FieldError.MostShown)}…" else line
    (Vector(name, reason).map(FieldError.inLine) ++ written).mkString(": ")

object FieldError:
  private val MostShown = 100

  private def inLine(text: String): String = text.split("\\s+").mkString(" ")

/** All the fields of a call or a row that could not be read, in the order of the type's fields. */
final case class FieldErrors(errors: Vector[FieldError]):
  require(errors.nonEmpty, "no errors")

  /** A line for each. */
  def message: String = errors.map(_.message).mkString("\n")
