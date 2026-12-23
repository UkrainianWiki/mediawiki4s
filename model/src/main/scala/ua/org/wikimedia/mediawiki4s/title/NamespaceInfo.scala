package ua.org.wikimedia.mediawiki4s.title

/** A namespace of one wiki as the wiki describes it: its number, its local name, its canonical
  * (English) name and its case rule.
  */
final case class NamespaceInfo(
    id: Namespace,
    name: String,
    canonical: Option[String],
    caseRule: NamespaceInfo.Case,
    subpages: Boolean = false,
    content: Boolean = false
)

object NamespaceInfo:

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
