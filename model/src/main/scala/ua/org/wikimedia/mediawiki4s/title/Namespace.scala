package ua.org.wikimedia.mediawiki4s.title

/** A namespace of one wiki: its local name, its canonical (English) name and its case rule. */
final case class Namespace(
    id: Int,
    name: String,
    canonical: Option[String],
    caseRule: Namespace.Case,
    subpages: Boolean = false,
    content: Boolean = false
)

object Namespace:

  /** How the first letter of a title in the namespace is treated. */
  enum Case:
    /** Wire value `first-letter`: the first letter is upper-cased. */
    case FirstLetter

    /** Wire value `case-sensitive`. */
    case CaseSensitive

  object Case:
    /** An unknown value reads as `FirstLetter`. */
    def fromWire(value: String): Case =
      if value == "case-sensitive" then CaseSensitive else FirstLetter

  val Media = -2
  val Special = -1
  val Main = 0
  val Talk = 1
  val User = 2
  val Project = 4
  val File = 6
  val MediaWiki = 8
  val Template = 10
  val Category = 14
