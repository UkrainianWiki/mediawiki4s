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

  // The ids of MediaWiki's core namespaces, the same on every wiki.
  val Media = -2
  val Special = -1
  val Main = 0
  val Talk = 1
  val User = 2
  val UserTalk = 3
  val Project = 4
  val ProjectTalk = 5
  val File = 6
  val FileTalk = 7
  val MediaWiki = 8
  val MediaWikiTalk = 9
  val Template = 10
  val TemplateTalk = 11
  val Help = 12
  val HelpTalk = 13
  val Category = 14
  val CategoryTalk = 15

  /** The canonical (English) names of the core namespaces but the main one (`NamespaceInfo`), which
    * every wiki accepts as a prefix whatever its language and its local names.
    */
  val CanonicalNames: Map[Int, String] = Map(
    Media -> "Media",
    Special -> "Special",
    Talk -> "Talk",
    User -> "User",
    UserTalk -> "User talk",
    Project -> "Project",
    ProjectTalk -> "Project talk",
    File -> "File",
    FileTalk -> "File talk",
    MediaWiki -> "MediaWiki",
    MediaWikiTalk -> "MediaWiki talk",
    Template -> "Template",
    TemplateTalk -> "Template talk",
    Help -> "Help",
    HelpTalk -> "Help talk",
    Category -> "Category",
    CategoryTalk -> "Category talk"
  )
