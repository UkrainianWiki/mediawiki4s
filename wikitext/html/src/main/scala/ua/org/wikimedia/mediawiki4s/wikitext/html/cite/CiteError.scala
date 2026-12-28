package ua.org.wikimedia.mediawiki4s.wikitext.html.cite

/** Something wrong with a reference: Cite's message `cite_error_…` and what it is filled with. With
  * one that is fatal the reference is not used.
  */
final private[html] case class CiteError(key: String, values: Vector[String], isFatal: Boolean):

  def isSame(other: CiteError): Boolean = key == other.key && values == other.values

private[html] object CiteError:

  def warning(key: String, values: String*): CiteError =
    CiteError(s"cite_error_$key", values.toVector, isFatal = false)

  def fatal(key: String, values: String*): CiteError =
    CiteError(s"cite_error_$key", values.toVector, isFatal = true)

  /** `all` with `more`, each once: one that comes again as a fatal one becomes so in its place. */
  def joined(all: Vector[CiteError], more: Vector[CiteError]): Vector[CiteError] =
    more.foldLeft(all): (known, one) =>
      known.indexWhere(_.isSame(one)) match
        case -1 => known :+ one
        case at => if one.isFatal then known.updated(at, one) else known
