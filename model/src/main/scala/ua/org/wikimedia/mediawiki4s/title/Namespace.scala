package ua.org.wikimedia.mediawiki4s.title

/** A namespace's number (MediaWiki's `page_namespace`), the same on the wire and in the database: 0
  * is the main namespace, the negative numbers are the virtual `Special` and `Media`, and a wiki
  * may define its own above 99 (`Namespace(100)`). What a wiki says about one (its names, its case
  * rule) is a `NamespaceInfo`. An opaque type over `Int`: the compiler tells it from any other
  * number and refuses one for the other, while the program holds it as a plain `int`, so it costs
  * nothing. It compares with a namespace only: `==` with a plain number or an id does not compile.
  * It is sent and read as the number it is (`core`'s `json.IdCodecs`).
  */
opaque type Namespace = Int

object Namespace:
  def apply(number: Int): Namespace = number

  extension (ns: Namespace) def value: Int = ns

  /** The number, so that a pattern can match a namespace: `case Namespace(100) =>`. */
  def unapply(ns: Namespace): Some[Int] = Some(ns)

  given Ordering[Namespace] = Ordering.Int

  /** A namespace compares with a namespace; without this, `==` with a plain number would compile.
    */
  given CanEqual[Namespace, Namespace] = CanEqual.derived

  // The ids of MediaWiki's core namespaces, the same on every wiki.
  val Media: Namespace = Namespace(-2)
  val Special: Namespace = Namespace(-1)
  val Main: Namespace = Namespace(0)
  val Talk: Namespace = Namespace(1)
  val User: Namespace = Namespace(2)
  val UserTalk: Namespace = Namespace(3)
  val Project: Namespace = Namespace(4)
  val ProjectTalk: Namespace = Namespace(5)
  val File: Namespace = Namespace(6)
  val FileTalk: Namespace = Namespace(7)
  val MediaWiki: Namespace = Namespace(8)
  val MediaWikiTalk: Namespace = Namespace(9)
  val Template: Namespace = Namespace(10)
  val TemplateTalk: Namespace = Namespace(11)
  val Help: Namespace = Namespace(12)
  val HelpTalk: Namespace = Namespace(13)
  val Category: Namespace = Namespace(14)
  val CategoryTalk: Namespace = Namespace(15)

  /** The canonical (English) names of the core namespaces but the main one, which every wiki
    * accepts as a prefix whatever its language and its local names.
    */
  val CanonicalNames: Map[Namespace, String] = Map(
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
